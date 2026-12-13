package io.github.mangi.eta.agent.overlay

import android.graphics.Bitmap
import com.google.android.gms.tasks.Task
import com.google.mlkit.common.model.DownloadConditions
import com.google.mlkit.common.model.RemoteModelManager
import com.google.mlkit.nl.languageid.LanguageIdentification
import com.google.mlkit.nl.languageid.LanguageIdentificationOptions
import com.google.mlkit.nl.translate.TranslateLanguage
import com.google.mlkit.nl.translate.TranslateRemoteModel
import com.google.mlkit.nl.translate.Translation
import com.google.mlkit.nl.translate.TranslatorOptions
import com.google.mlkit.vision.common.InputImage
import com.google.mlkit.vision.text.TextRecognition
import com.google.mlkit.vision.text.latin.TextRecognizerOptions
import io.github.mangi.eta.core.AndroidAgentLogger
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withTimeoutOrNull
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

/**
 * OCR offline + tradução para português do recorte de "marcar área", via ML Kit.
 *
 * OCR: artefato bundled `com.google.mlkit:text-recognition` (script latino),
 * modelo embutido no APK — funciona 100% offline, sem download.
 *
 * Tradução: `com.google.mlkit:translate` + `com.google.mlkit:language-id`.
 * A detecção de idioma roda no aparelho; os modelos de tradução (idioma
 * detectado + português, ~30 MB cada) são baixados sob demanda na primeira
 * vez e depois a tradução também funciona offline. O download NÃO exige
 * Wi-Fi (pode usar dados móveis), para não travar o recurso em quem só tem
 * rede móvel; o painel avisa que está baixando o modelo.
 *
 * Todas as funções são seguras para falha: retornam resultado de erro/vazio
 * em vez de lançar (exceto [CancellationException] do chamador), e fecham
 * recognizer/identificador/tradutor ao terminar.
 */
internal object EtaOcrTranslator {

    /**
     * O OCR só roda quando o texto de acessibilidade tem menos que isto
     * (vazio ou curto demais para ser confiável). Com texto de acessibilidade
     * bom, o OCR é pulado: economiza tempo/bateria e evita duplicar conteúdo.
     */
    const val OCR_FALLBACK_MAX_CHARS = 20

    private const val OCR_TIMEOUT_MS = 20_000L
    private const val LANGUAGE_ID_TIMEOUT_MS = 10_000L

    // Modelo de tradução tem ~30 MB; em rede lenta o download pode demorar.
    private const val MODEL_DOWNLOAD_TIMEOUT_MS = 180_000L
    private const val TRANSLATE_TIMEOUT_MS = 60_000L

    // Amostra suficiente para o language-id sem processar texto gigante.
    private const val LANGUAGE_ID_SAMPLE_CHARS = 1_000

    // O ML Kit Translate tem limite prático por chamada; textos longos são
    // traduzidos em pedaços (quebrando em parágrafos/frases quando possível).
    private const val TRANSLATE_CHUNK_CHARS = 1_500

    /** Etapas da tradução, para o painel mostrar o estado atual. */
    enum class TranslateStage { DETECTING_LANGUAGE, DOWNLOADING_MODEL, TRANSLATING }

    sealed interface TranslateResult {
        data class Success(val translatedText: String) : TranslateResult

        /** O texto já está em português; nada a traduzir. */
        data object AlreadyPortuguese : TranslateResult

        /** Idioma não identificado ou sem suporte no ML Kit Translate. */
        data object LanguageUndetermined : TranslateResult

        /** Modelo não baixou (ex.: sem rede na primeira vez). */
        data object ModelDownloadFailed : TranslateResult

        /** Qualquer outra falha (timeout, erro do ML Kit etc.). */
        data object Failed : TranslateResult
    }

    /**
     * Reconhece o texto de [bitmap] offline. Retorna o texto (pode ser vazio
     * se nada for reconhecido) ou null em falha/timeout.
     *
     * Trabalha sobre uma cópia ARGB_8888: o recorte pode ser HARDWARE (que o
     * ML Kit não lê direto) e pode ser reciclado pelo overlay se a sessão
     * fechar no meio do reconhecimento.
     */
    suspend fun recognizeText(bitmap: Bitmap): String? {
        if (bitmap.isRecycled) return null
        val copy = runCatching { bitmap.copy(Bitmap.Config.ARGB_8888, false) }
            .getOrNull() ?: return null
        val recognizer = TextRecognition.getClient(TextRecognizerOptions.DEFAULT_OPTIONS)
        try {
            val image = InputImage.fromBitmap(copy, 0)
            val result = withTimeoutOrNull(OCR_TIMEOUT_MS) {
                recognizer.process(image).awaitTask()
            } ?: run {
                AndroidAgentLogger.warn("Eta OCR timed out")
                return null
            }
            return result.text.trim()
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (throwable: Throwable) {
            AndroidAgentLogger.warn(
                "Eta OCR failed: type=${throwable.javaClass.simpleName}",
            )
            return null
        } finally {
            runCatching { recognizer.close() }
            if (!copy.isRecycled) runCatching { copy.recycle() }
        }
    }

    /**
     * Detecta o idioma de [text] e traduz para português no aparelho,
     * baixando os modelos (detectado + português) se ainda não existirem.
     * [onStage] é chamado a cada mudança de etapa, na thread do chamador.
     */
    suspend fun translateToPortuguese(
        text: String,
        onStage: (TranslateStage) -> Unit = {},
    ): TranslateResult {
        val trimmed = text.trim()
        if (trimmed.isEmpty()) return TranslateResult.Failed

        onStage(TranslateStage.DETECTING_LANGUAGE)
        val sourceLanguage = detectSourceLanguage(trimmed)
            ?: return TranslateResult.LanguageUndetermined
        if (sourceLanguage == TranslateLanguage.PORTUGUESE) {
            return TranslateResult.AlreadyPortuguese
        }

        val options = TranslatorOptions.Builder()
            .setSourceLanguage(sourceLanguage)
            .setTargetLanguage(TranslateLanguage.PORTUGUESE)
            .build()
        val translator = Translation.getClient(options)
        try {
            if (!areModelsDownloaded(sourceLanguage)) {
                onStage(TranslateStage.DOWNLOADING_MODEL)
            }
            // Sem exigir Wi-Fi: DownloadConditions vazio aceita dados móveis.
            val conditions = DownloadConditions.Builder().build()
            val downloaded = try {
                withTimeoutOrNull(MODEL_DOWNLOAD_TIMEOUT_MS) {
                    translator.downloadModelIfNeeded(conditions).awaitTask()
                    true
                } ?: false
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (throwable: Throwable) {
                AndroidAgentLogger.warn(
                    "Eta translate model download failed: " +
                        "type=${throwable.javaClass.simpleName}",
                )
                false
            }
            if (!downloaded) return TranslateResult.ModelDownloadFailed

            onStage(TranslateStage.TRANSLATING)
            val translated = withTimeoutOrNull(TRANSLATE_TIMEOUT_MS) {
                chunkText(trimmed)
                    .map { chunk -> translator.translate(chunk).awaitTask().trim() }
                    .joinToString(separator = "\n\n")
            } ?: return TranslateResult.Failed
            return if (translated.isBlank()) {
                TranslateResult.Failed
            } else {
                TranslateResult.Success(translated)
            }
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (throwable: Throwable) {
            AndroidAgentLogger.warn(
                "Eta translate failed: type=${throwable.javaClass.simpleName}",
            )
            return TranslateResult.Failed
        } finally {
            runCatching { translator.close() }
        }
    }

    /**
     * Retorna o código de idioma do ML Kit Translate (ex.: "en", "pt") ou
     * null se o idioma não foi identificado ("und") ou não tem suporte.
     */
    private suspend fun detectSourceLanguage(text: String): String? {
        val options = LanguageIdentificationOptions.Builder()
            .setConfidenceThreshold(0.5f)
            .build()
        val identifier = LanguageIdentification.getClient(options)
        try {
            val tag = withTimeoutOrNull(LANGUAGE_ID_TIMEOUT_MS) {
                identifier.identifyLanguage(text.take(LANGUAGE_ID_SAMPLE_CHARS)).awaitTask()
            } ?: return null
            if (tag.isBlank() || tag == UNDETERMINED_LANGUAGE_TAG) return null
            // Converte a tag BCP-47 do language-id para o código do Translate
            // (null quando o idioma não é suportado para tradução).
            return TranslateLanguage.fromLanguageTag(tag)
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (throwable: Throwable) {
            AndroidAgentLogger.warn(
                "Eta language identification failed: " +
                    "type=${throwable.javaClass.simpleName}",
            )
            return null
        } finally {
            runCatching { identifier.close() }
        }
    }

    /** True só se os modelos do idioma de origem e do português já existem. */
    private suspend fun areModelsDownloaded(sourceLanguage: String): Boolean {
        val manager = RemoteModelManager.getInstance()
        return try {
            listOf(sourceLanguage, TranslateLanguage.PORTUGUESE).all { language ->
                val model = TranslateRemoteModel.Builder(language).build()
                withTimeoutOrNull(LANGUAGE_ID_TIMEOUT_MS) {
                    manager.isModelDownloaded(model).awaitTask()
                } == true
            }
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (throwable: Throwable) {
            // Na dúvida, assume que vai baixar para o painel avisar o usuário.
            false
        }
    }

    /** Quebra [text] em pedaços de até [TRANSLATE_CHUNK_CHARS] caracteres. */
    private fun chunkText(text: String): List<String> {
        if (text.length <= TRANSLATE_CHUNK_CHARS) return listOf(text)
        val chunks = mutableListOf<String>()
        var current = StringBuilder()
        fun flush() {
            if (current.isNotEmpty()) {
                chunks += current.toString()
                current = StringBuilder()
            }
        }
        for (paragraph in text.split(Regex("\n\\s*\n"))) {
            val trimmedParagraph = paragraph.trim()
            if (trimmedParagraph.isEmpty()) continue
            if (trimmedParagraph.length > TRANSLATE_CHUNK_CHARS) {
                flush()
                // Parágrafo gigante: corta em fatias duras no limite.
                trimmedParagraph.chunked(TRANSLATE_CHUNK_CHARS).forEach { chunks += it }
                continue
            }
            val separatorLength = if (current.isEmpty()) 0 else 2
            if (current.length + separatorLength + trimmedParagraph.length >
                TRANSLATE_CHUNK_CHARS
            ) {
                flush()
            }
            if (current.isNotEmpty()) current.append("\n\n")
            current.append(trimmedParagraph)
        }
        flush()
        return chunks.ifEmpty { listOf(text) }
    }

    private const val UNDETERMINED_LANGUAGE_TAG = "und"
}

/**
 * Ponte Task (Play Services) -> corrotina, sem depender de
 * kotlinx-coroutines-play-services. O cancelamento da corrotina não cancela
 * a Task do ML Kit (ela termina em segundo plano e o resultado é descartado);
 * quem chama fecha o cliente no finally e usa timeout para não travar a UI.
 */
private suspend fun <T> Task<T>.awaitTask(): T = suspendCancellableCoroutine { continuation ->
    addOnSuccessListener { result ->
        if (continuation.isActive) continuation.resume(result)
    }
    addOnFailureListener { throwable ->
        if (continuation.isActive) continuation.resumeWithException(throwable)
    }
    addOnCanceledListener {
        if (continuation.isActive) {
            continuation.resumeWithException(
                CancellationException("ML Kit task was cancelled"),
            )
        }
    }
}
