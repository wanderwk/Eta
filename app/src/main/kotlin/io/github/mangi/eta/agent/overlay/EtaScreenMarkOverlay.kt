package io.github.mangi.eta.agent.overlay

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.PixelFormat
import android.graphics.Rect
import android.net.Uri
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import android.view.Gravity
import android.view.View
import android.view.WindowManager
import android.window.OnBackInvokedCallback
import android.window.OnBackInvokedDispatcher
import android.widget.Toast
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.painter.Painter
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.ComposeView
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.ViewCompositionStrategy
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.FileProvider
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.setViewTreeLifecycleOwner
import androidx.savedstate.SavedStateRegistryOwner
import androidx.savedstate.setViewTreeSavedStateRegistryOwner
import io.github.mangi.eta.R
import io.github.mangi.eta.agent.accessibility.AgentAccessibilityService
import io.github.mangi.eta.core.AndroidAgentLogger
import io.github.mangi.eta.data.model.AppearanceSettings
import io.github.mangi.eta.data.repository.AppearanceSettingsRepository
import io.github.mangi.eta.data.repository.RuntimeConfigRepository
import io.github.mangi.eta.ui.MainActivity
import io.github.mangi.eta.ui.app.AgentAppTheme
import java.io.File
import java.io.FileOutputStream
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import top.yukonga.miuix.kmp.basic.Icon
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.icon.MiuixIcons
import top.yukonga.miuix.kmp.icon.symbol.Ai
import top.yukonga.miuix.kmp.icon.symbol.Close1
import top.yukonga.miuix.kmp.icon.symbol.Copy
import top.yukonga.miuix.kmp.icon.symbol.Ok
import top.yukonga.miuix.kmp.icon.symbol.Scan
import top.yukonga.miuix.kmp.icon.symbol.ScreenCapture
import top.yukonga.miuix.kmp.squircle.LocalSquircleEnabled
import top.yukonga.miuix.kmp.symbol.rememberSymbolPainter
import top.yukonga.miuix.kmp.theme.MiuixTheme

/**
 * Overlay de "marcar área": o usuário arrasta um retângulo sobre outros apps,
 * o texto da região vem da árvore de acessibilidade e o recorte da tela vai
 * como imagem. Se o texto de acessibilidade vier vazio/curto e o OCR estiver
 * ligado nas configurações, o painel reconhece o texto do recorte offline
 * (ML Kit, ver [EtaOcrTranslator]) e pode traduzi-lo para português.
 *
 * Contrato de [onFinished]: chamado exatamente uma vez por sessão iniciada em
 * [show] quando ela termina por dentro (cancelar, voltar, timeout, fechar o
 * resultado ou enviar ao Eta), para a bolha reaparecer. Sem permissão de
 * overlay, [show] também chama [onFinished] uma vez e não abre nada.
 * [dismiss] externo (onDestroy do serviço) limpa tudo SEM chamar
 * [onFinished], pois o serviço está morrendo e a bolha não deve reaparecer.
 *
 * Coordenadas: a janela de marcação é fullscreen com FLAG_LAYOUT_IN_SCREEN +
 * FLAG_LAYOUT_NO_LIMITS + fitInsets 0 + cutout ALWAYS, então as coordenadas
 * do arrasto (px da janela) são tratadas como px da tela, na mesma base do
 * screenshot de acessibilidade e dos bounds da árvore.
 */
internal class EtaScreenMarkOverlay(
    private val context: Context,
    private val lifecycleOwner: LifecycleOwner,
    private val savedStateRegistryOwner: SavedStateRegistryOwner,
    private val onFinished: () -> Unit,
) {
    private enum class Phase { IDLE, MARKING, PROCESSING, RESULT }

    private val appContext: Context = context.applicationContext
    private val mainHandler = Handler(Looper.getMainLooper())

    // Scope próprio na Main; trabalho pesado vai para Dispatchers.Default.
    private var scope: CoroutineScope = newScope()

    @Volatile
    private var phase: Phase = Phase.IDLE

    // Verdadeiro entre show() aceito e finish()/dismiss(); garante onFinished único.
    private var sessionActive = false

    // Invalida corrotinas de sessões anteriores (dismiss/finish no meio do caminho).
    private var generation = 0L

    private var windowView: ComposeView? = null
    private var backInvokedDispatcher: OnBackInvokedDispatcher? = null
    private var backInvokedCallback: OnBackInvokedCallback? = null
    private var timeoutJob: Job? = null
    private var processingJob: Job? = null
    private var cropBitmap: Bitmap? = null
    private var askInProgress = false

    val isShowing: Boolean
        get() = phase != Phase.IDLE

    fun show() = runOnMain { showInternal() }

    /** Limpeza externa (serviço morrendo): remove janelas e NÃO chama onFinished. */
    fun dismiss() = runOnMain { dismissInternal() }

    private fun showInternal() {
        if (phase != Phase.IDLE) return
        if (!Settings.canDrawOverlays(appContext)) {
            AndroidAgentLogger.warn("Eta screen mark overlay permission is missing")
            onFinished()
            return
        }
        ensureScope()
        sessionActive = true
        generation++
        phase = Phase.MARKING
        val view = createComposeView {
            MarkingContent(
                onConfirm = ::onConfirmSelection,
                onCancel = ::finish,
                onInteraction = ::restartInactivityTimeout,
            )
        }
        if (!addWindow(view, markingWindowParams())) {
            finish()
            return
        }
        restartInactivityTimeout()
    }

    private fun dismissInternal() {
        generation++
        sessionActive = false
        phase = Phase.IDLE
        askInProgress = false
        timeoutJob?.cancel()
        timeoutJob = null
        processingJob?.cancel()
        processingJob = null
        removeWindow()
        recycleCrop()
        scope.cancel()
    }

    /** Fechamento interno: limpa e avisa uma única vez para a bolha voltar. */
    private fun finish() {
        if (!sessionActive) return
        sessionActive = false
        generation++
        phase = Phase.IDLE
        askInProgress = false
        timeoutJob?.cancel()
        timeoutJob = null
        removeWindow()
        recycleCrop()
        onFinished()
    }

    private fun onConfirmSelection(selection: Rect) {
        if (phase != Phase.MARKING) return
        phase = Phase.PROCESSING
        timeoutJob?.cancel()
        timeoutJob = null
        // Remove a janela ANTES de capturar: o screenshot de acessibilidade só
        // exclui TYPE_ACCESSIBILITY_OVERLAY, não TYPE_APPLICATION_OVERLAY.
        removeWindow()
        val gen = generation
        processingJob = scope.launch { processSelection(gen, selection) }
    }

    private suspend fun processSelection(gen: Long, selection: Rect) {
        val available = withContext(Dispatchers.Default) {
            runCatching { EtaScreenTextExtractor.isAccessibilityAvailable() }
                .getOrDefault(false)
        }
        if (!isCurrent(gen)) return
        if (!available) {
            showResult(
                gen,
                accessibilityNeeded = true,
                text = "",
                crop = null,
                ocrEnabled = false,
                screenTranslateEnabled = false,
            )
            return
        }
        var crop: Bitmap? = null
        try {
            // Espera a janela sumir da tela antes do screenshot.
            delay(SCREENSHOT_DELAY_MS)
            // Captura antes de extrair o texto: a imagem deve refletir o
            // momento da marcação, e a extração pode demorar mais.
            crop = withContext(Dispatchers.Default) { captureCrop(selection) }
            if (!isCurrent(gen)) {
                crop?.recycleSafely()
                return
            }
            val text = withContext(Dispatchers.Default) {
                runCatching {
                    EtaScreenTextExtractor.extractText(selection, appContext.packageName)
                }.getOrDefault("")
            }
            if (!isCurrent(gen)) {
                crop?.recycleSafely()
                return
            }
            // Toggles lidos no momento do uso; falha de leitura cai nos
            // padrões do contrato (ambos ligados).
            val overlaySettings = runCatching {
                RuntimeConfigRepository.assistantOverlaySettingsFlow().first()
            }.getOrNull()
            if (!isCurrent(gen)) {
                crop?.recycleSafely()
                return
            }
            cropBitmap = crop
            crop = null // posse transferida para cropBitmap/finish/dismiss
            showResult(
                gen,
                accessibilityNeeded = false,
                text = text,
                crop = cropBitmap,
                ocrEnabled = overlaySettings?.ocrEnabled ?: true,
                screenTranslateEnabled = overlaySettings?.screenTranslateEnabled ?: true,
            )
        } catch (cancelled: CancellationException) {
            crop?.recycleSafely()
            throw cancelled
        }
    }

    /** Roda fora da main thread (captureScreenshotExcludingOverlays exige). */
    private fun captureCrop(selection: Rect): Bitmap? {
        val service = AgentAccessibilityService.current() ?: return null
        val result = runCatching { service.captureScreenshotExcludingOverlays() }
            .getOrNull() ?: return null
        val bitmap = result.bitmap ?: return null
        val left = selection.left.coerceIn(0, bitmap.width)
        val top = selection.top.coerceIn(0, bitmap.height)
        val right = selection.right.coerceIn(0, bitmap.width)
        val bottom = selection.bottom.coerceIn(0, bitmap.height)
        if (right - left <= 0 || bottom - top <= 0) {
            bitmap.recycleSafely()
            return null
        }
        val cropped = runCatching {
            Bitmap.createBitmap(bitmap, left, top, right - left, bottom - top)
        }.getOrNull()
        if (cropped == null) {
            bitmap.recycleSafely()
            return null
        }
        // createBitmap pode devolver o próprio bitmap quando o recorte é total.
        if (cropped !== bitmap) bitmap.recycleSafely()
        return cropped
    }

    private fun showResult(
        gen: Long,
        accessibilityNeeded: Boolean,
        text: String,
        crop: Bitmap?,
        ocrEnabled: Boolean,
        screenTranslateEnabled: Boolean,
    ) {
        if (!isCurrent(gen)) {
            recycleCrop()
            return
        }
        phase = Phase.RESULT
        askInProgress = false
        val metrics = appContext.resources.displayMetrics
        val widthPx = (metrics.widthPixels * RESULT_WIDTH_FRACTION).roundToInt()
            .coerceAtLeast(1)
        val maxHeightDp = (metrics.heightPixels / metrics.density * RESULT_MAX_HEIGHT_FRACTION)
            .roundToInt()
            .coerceIn(RESULT_MIN_HEIGHT_DP, RESULT_MAX_HEIGHT_DP)
        val view = createComposeView {
            ResultContent(
                accessibilityNeeded = accessibilityNeeded,
                text = text,
                crop = crop,
                maxHeightDp = maxHeightDp,
                ocrEnabled = ocrEnabled,
                screenTranslateEnabled = screenTranslateEnabled,
                onCopy = { copyText(it) },
                onCopyTranslation = {
                    copyText(it, toastRes = R.string.screen_mark_translate_copied)
                },
                onAskEta = { askEta(it, crop) },
                onClose = ::finish,
            )
        }
        if (!addWindow(view, resultWindowParams(widthPx))) {
            finish()
        }
    }

    private fun copyText(
        text: String,
        toastRes: Int = R.string.screen_mark_copied,
    ) {
        if (text.isBlank()) return
        val clipboard = appContext.getSystemService(Context.CLIPBOARD_SERVICE)
            as? ClipboardManager ?: return
        clipboard.setPrimaryClip(
            ClipData.newPlainText(
                appContext.getString(R.string.screen_mark_result_title),
                text,
            ),
        )
        Toast.makeText(appContext, toastRes, Toast.LENGTH_SHORT).show()
    }

    private fun askEta(text: String, crop: Bitmap?) {
        if (phase != Phase.RESULT || askInProgress) return
        askInProgress = true
        val gen = generation
        scope.launch {
            val imageUri = if (crop != null) {
                withContext(Dispatchers.Default) { saveCropPng(crop) }
            } else {
                null
            }
            if (!isCurrent(gen)) return@launch
            if (text.isBlank() && imageUri == null) {
                // Nada para enviar (botão já fica desabilitado nesse caso).
                askInProgress = false
                return@launch
            }
            val prompt = if (text.isNotBlank()) {
                appContext.getString(R.string.screen_mark_prompt_with_text, text)
            } else {
                appContext.getString(R.string.screen_mark_prompt_image_only)
            }
            val intent = Intent(Intent.ACTION_SEND).apply {
                setClass(context, MainActivity::class.java)
                type = if (imageUri != null) "image/png" else "text/plain"
                putExtra(Intent.EXTRA_TEXT, prompt)
                if (imageUri != null) {
                    putExtra(Intent.EXTRA_STREAM, imageUri)
                    // ClipData reforça a concessão de leitura do Uri ao destino.
                    clipData = ClipData.newUri(
                        appContext.contentResolver,
                        appContext.getString(R.string.screen_mark_result_title),
                        imageUri,
                    )
                }
                addFlags(
                    Intent.FLAG_GRANT_READ_URI_PERMISSION or
                        Intent.FLAG_ACTIVITY_NEW_TASK or
                        Intent.FLAG_ACTIVITY_CLEAR_TOP or
                        Intent.FLAG_ACTIVITY_SINGLE_TOP,
                )
            }
            val started = runCatching { context.startActivity(intent) }
                .onFailure { throwable ->
                    AndroidAgentLogger.warn(
                        "Eta screen mark ask-eta launch failed: " +
                            "type=${throwable.javaClass.simpleName}",
                    )
                }
                .isSuccess
            if (started) {
                finish()
            } else {
                // Mantém o painel aberto para o usuário copiar/fechar.
                askInProgress = false
            }
        }
    }

    /** Salva o recorte em cache/shared_images (já exposto no FileProvider). */
    private fun saveCropPng(bitmap: Bitmap): Uri? = runCatching {
        val dir = File(appContext.cacheDir, SHARED_IMAGES_DIR).apply { mkdirs() }
        // Mantém só os recortes recentes; o arquivo enviado é lido de forma
        // assíncrona pela MainActivity, então não pode ser apagado já.
        dir.listFiles()
            ?.filter { it.isFile && it.name.startsWith(CROP_FILE_PREFIX) }
            ?.sortedByDescending { it.lastModified() }
            ?.drop(MAX_KEPT_CROPS)
            ?.forEach { runCatching { it.delete() } }
        val file = File(dir, "$CROP_FILE_PREFIX${System.currentTimeMillis()}.png")
        val toSave = if (bitmap.config == Bitmap.Config.HARDWARE) {
            bitmap.copy(Bitmap.Config.ARGB_8888, false) ?: return@runCatching null
        } else {
            bitmap
        }
        try {
            FileOutputStream(file).use { out ->
                check(toSave.compress(Bitmap.CompressFormat.PNG, 100, out))
            }
        } finally {
            if (toSave !== bitmap) toSave.recycleSafely()
        }
        FileProvider.getUriForFile(
            appContext,
            "${appContext.packageName}.fileprovider",
            file,
        )
    }.getOrNull()

    // --- Janelas -----------------------------------------------------------

    private fun markingWindowParams(): WindowManager.LayoutParams =
        WindowManager.LayoutParams(
            WindowManager.LayoutParams.MATCH_PARENT,
            WindowManager.LayoutParams.MATCH_PARENT,
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
            WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN or
                WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS or
                WindowManager.LayoutParams.FLAG_HARDWARE_ACCELERATED,
            PixelFormat.TRANSLUCENT,
        ).apply {
            gravity = Gravity.TOP or Gravity.START
            setFitInsetsTypes(0)
            layoutInDisplayCutoutMode =
                WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_ALWAYS
            title = "EtaScreenMarkOverlay"
        }

    private fun resultWindowParams(widthPx: Int): WindowManager.LayoutParams =
        WindowManager.LayoutParams(
            widthPx,
            WindowManager.LayoutParams.WRAP_CONTENT,
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
            WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN or
                WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS or
                WindowManager.LayoutParams.FLAG_HARDWARE_ACCELERATED or
                WindowManager.LayoutParams.FLAG_DIM_BEHIND,
            PixelFormat.TRANSLUCENT,
        ).apply {
            gravity = Gravity.CENTER
            dimAmount = 0.35f
            setFitInsetsTypes(0)
            layoutInDisplayCutoutMode =
                WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_ALWAYS
            title = "EtaScreenMarkResult"
        }

    private fun addWindow(view: ComposeView, params: WindowManager.LayoutParams): Boolean {
        val wm = windowManager() ?: return false
        val added = runCatching { wm.addView(view, params) }
            .onFailure { throwable ->
                AndroidAgentLogger.warn(
                    "Eta screen mark overlay addView failed: " +
                        "type=${throwable.javaClass.simpleName}",
                )
            }
            .isSuccess
        if (!added) return false
        windowView = view
        registerBackCallback(view)
        view.requestFocus()
        return true
    }

    private fun removeWindow() {
        unregisterBackCallback()
        val view = windowView ?: return
        windowView = null
        runCatching {
            windowManager()?.removeView(view)
            view.disposeComposition()
        }.onFailure { throwable ->
            AndroidAgentLogger.warn(
                "Eta screen mark overlay removeView failed: " +
                    "type=${throwable.javaClass.simpleName}",
            )
        }
    }

    private fun registerBackCallback(view: View) {
        unregisterBackCallback()
        val dispatcher = view.findOnBackInvokedDispatcher() ?: run {
            AndroidAgentLogger.warn("Eta screen mark overlay back dispatcher unavailable")
            return
        }
        // Voltar cancela a marcação e fecha o resultado (ambos via finish()).
        val callback = OnBackInvokedCallback(::finish)
        dispatcher.registerOnBackInvokedCallback(
            OnBackInvokedDispatcher.PRIORITY_OVERLAY,
            callback,
        )
        backInvokedDispatcher = dispatcher
        backInvokedCallback = callback
    }

    private fun unregisterBackCallback() {
        val dispatcher = backInvokedDispatcher
        val callback = backInvokedCallback
        backInvokedDispatcher = null
        backInvokedCallback = null
        if (dispatcher != null && callback != null) {
            runCatching { dispatcher.unregisterOnBackInvokedCallback(callback) }
        }
    }

    private fun createComposeView(content: @Composable () -> Unit): ComposeView =
        ComposeView(context).apply {
            setLayerType(View.LAYER_TYPE_HARDWARE, null)
            isFocusableInTouchMode = true
            setViewTreeLifecycleOwner(lifecycleOwner)
            setViewTreeSavedStateRegistryOwner(savedStateRegistryOwner)
            setViewCompositionStrategy(
                ViewCompositionStrategy.DisposeOnViewTreeLifecycleDestroyed,
            )
            setContent {
                OverlayTheme(content)
            }
        }

    // --- Utilidades --------------------------------------------------------

    /** Timeout de inatividade só na marcação; o resultado não expira. */
    private fun restartInactivityTimeout() {
        if (phase != Phase.MARKING) return
        timeoutJob?.cancel()
        timeoutJob = scope.launch {
            delay(INACTIVITY_TIMEOUT_MS)
            if (phase == Phase.MARKING) {
                AndroidAgentLogger.info("Eta screen mark overlay inactivity timeout")
                finish()
            }
        }
    }

    private fun isCurrent(gen: Long): Boolean = sessionActive && gen == generation

    private fun recycleCrop() {
        cropBitmap?.recycleSafely()
        cropBitmap = null
    }

    private fun windowManager(): WindowManager? =
        appContext.getSystemService(Context.WINDOW_SERVICE) as? WindowManager

    private fun ensureScope() {
        if (!scope.isActive) scope = newScope()
    }

    private fun runOnMain(block: () -> Unit) {
        if (Looper.myLooper() == Looper.getMainLooper()) {
            block()
        } else {
            mainHandler.post(block)
        }
    }

    private companion object {
        const val INACTIVITY_TIMEOUT_MS = 60_000L
        const val SCREENSHOT_DELAY_MS = 200L
        const val RESULT_WIDTH_FRACTION = 0.92f
        const val RESULT_MAX_HEIGHT_FRACTION = 0.85f
        const val RESULT_MIN_HEIGHT_DP = 240
        const val RESULT_MAX_HEIGHT_DP = 640
        const val SHARED_IMAGES_DIR = "shared_images"
        const val CROP_FILE_PREFIX = "screen_mark_"
        const val MAX_KEPT_CROPS = 6

        fun newScope(): CoroutineScope =
            CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    }
}

private fun Bitmap.recycleSafely() {
    if (!isRecycled) runCatching { recycle() }
}

@Composable
private fun OverlayTheme(content: @Composable () -> Unit) {
    val appearance by AppearanceSettingsRepository.settingsFlow()
        .collectAsStateWithLifecycle(initialValue = AppearanceSettings())
    AgentAppTheme(
        appearance = appearance,
        applyDensityScale = false,
    ) {
        // Mesmo motivo do overlay do assistente: evitar RuntimeShader/squircle
        // em janela overlay, que pode cair para canvas de software.
        CompositionLocalProvider(LocalSquircleEnabled provides false) {
            content()
        }
    }
}

/**
 * Tela de marcação: escurece tudo, o arrasto desenha o retângulo e a área
 * selecionada fica clara. Sem laço livre de propósito: retângulo é o que o
 * extrator de texto e o recorte consomem, e evita ambiguidade de coordenadas.
 * Toque sem arrastar não faz nada (detectDragGestures exige touch slop).
 */
@Composable
private fun MarkingContent(
    onConfirm: (Rect) -> Unit,
    onCancel: () -> Unit,
    onInteraction: () -> Unit,
) {
    var start by remember { mutableStateOf<Offset?>(null) }
    var end by remember { mutableStateOf<Offset?>(null) }
    val density = LocalDensity.current
    val minSelectionPx = with(density) { 24.dp.toPx() }
    val primary = MiuixTheme.colorScheme.primary

    val startPoint = start
    val endPoint = end
    val left = if (startPoint != null && endPoint != null) {
        min(startPoint.x, endPoint.x)
    } else {
        0f
    }
    val top = if (startPoint != null && endPoint != null) {
        min(startPoint.y, endPoint.y)
    } else {
        0f
    }
    val right = if (startPoint != null && endPoint != null) {
        max(startPoint.x, endPoint.x)
    } else {
        0f
    }
    val bottom = if (startPoint != null && endPoint != null) {
        max(startPoint.y, endPoint.y)
    } else {
        0f
    }
    val hasSelection = startPoint != null && endPoint != null && right > left && bottom > top
    val isValidSelection = hasSelection &&
        right - left >= minSelectionPx &&
        bottom - top >= minSelectionPx

    Box(modifier = Modifier.fillMaxSize()) {
        Canvas(
            modifier = Modifier
                .fillMaxSize()
                .pointerInput(Unit) {
                    detectDragGestures(
                        onDragStart = { offset ->
                            start = offset
                            end = offset
                            onInteraction()
                        },
                        onDragEnd = {
                            // Arrasto curto demais não vira seleção.
                            val s = start
                            val e = end
                            val valid = s != null && e != null &&
                                max(s.x, e.x) - min(s.x, e.x) >= minSelectionPx &&
                                max(s.y, e.y) - min(s.y, e.y) >= minSelectionPx
                            if (!valid) {
                                start = null
                                end = null
                            }
                            onInteraction()
                        },
                        onDragCancel = {
                            start = null
                            end = null
                            onInteraction()
                        },
                    ) { change, dragAmount ->
                        change.consume()
                        val current = end
                        if (current != null) {
                            end = Offset(
                                x = (current.x + dragAmount.x)
                                    .coerceIn(0f, size.width.toFloat()),
                                y = (current.y + dragAmount.y)
                                    .coerceIn(0f, size.height.toFloat()),
                            )
                            onInteraction()
                        }
                    }
                },
        ) {
            val dim = Color.Black.copy(alpha = 0.45f)
            if (!hasSelection) {
                drawRect(color = dim, size = size)
            } else {
                // Escurecimento em 4 retângulos ao redor da seleção (recorte).
                drawRect(color = dim, size = Size(size.width, top))
                drawRect(
                    color = dim,
                    topLeft = Offset(0f, bottom),
                    size = Size(size.width, size.height - bottom),
                )
                drawRect(
                    color = dim,
                    topLeft = Offset(0f, top),
                    size = Size(left, bottom - top),
                )
                drawRect(
                    color = dim,
                    topLeft = Offset(right, top),
                    size = Size(size.width - right, bottom - top),
                )
                drawRect(
                    color = primary,
                    topLeft = Offset(left, top),
                    size = Size(right - left, bottom - top),
                    style = Stroke(width = 2.dp.toPx()),
                )
                // Cantos marcados, mais grossos que a borda.
                val cornerLength = 18.dp.toPx()
                val cornerWidth = 3.5.dp.toPx()
                val corners = listOf(
                    Offset(left, top) to Offset(1f, 1f),
                    Offset(right, top) to Offset(-1f, 1f),
                    Offset(left, bottom) to Offset(1f, -1f),
                    Offset(right, bottom) to Offset(-1f, -1f),
                )
                corners.forEach { (corner, direction) ->
                    drawLine(
                        color = primary,
                        start = corner,
                        end = Offset(corner.x + direction.x * cornerLength, corner.y),
                        strokeWidth = cornerWidth,
                        cap = StrokeCap.Round,
                    )
                    drawLine(
                        color = primary,
                        start = corner,
                        end = Offset(corner.x, corner.y + direction.y * cornerLength),
                        strokeWidth = cornerWidth,
                        cap = StrokeCap.Round,
                    )
                }
            }
        }

        Box(
            modifier = Modifier
                .align(Alignment.TopCenter)
                .padding(top = 56.dp, start = 24.dp, end = 24.dp)
                .clip(RoundedCornerShape(percent = 50))
                .background(Color.Black.copy(alpha = 0.55f))
                .padding(horizontal = 16.dp, vertical = 10.dp),
        ) {
            Text(
                text = stringResource(R.string.screen_mark_hint),
                color = Color.White,
                fontSize = 14.sp,
                textAlign = TextAlign.Center,
            )
        }

        Row(
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .fillMaxWidth()
                .padding(16.dp)
                .clip(RoundedCornerShape(24.dp))
                .background(MiuixTheme.colorScheme.surface.copy(alpha = 0.96f))
                .padding(12.dp),
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            MarkActionButton(
                text = stringResource(R.string.screen_mark_cancel),
                painter = rememberSymbolPainter(MiuixIcons.Symbol.Close1),
                primary = false,
                modifier = Modifier.weight(1f),
                onClick = onCancel,
            )
            MarkActionButton(
                text = stringResource(R.string.screen_mark_confirm),
                painter = rememberSymbolPainter(MiuixIcons.Symbol.Ok),
                primary = true,
                enabled = isValidSelection,
                modifier = Modifier.weight(1f),
                onClick = {
                    val rectLeft = left.roundToInt()
                    val rectTop = top.roundToInt()
                    onConfirm(
                        Rect(
                            rectLeft,
                            rectTop,
                            max(rectLeft + 1, right.roundToInt()),
                            max(rectTop + 1, bottom.roundToInt()),
                        ),
                    )
                },
            )
        }
    }
}

/**
 * Painel de resultado. [text] é o texto de acessibilidade; se ele for
 * vazio/curto, houver recorte e o OCR estiver ligado, o OCR roda aqui no
 * painel (com indicação de progresso) e o texto final passa a ser o do OCR
 * quando ele reconhece mais que a acessibilidade. Copiar/Perguntar/Traduzir
 * sempre usam o texto final. Com OCR desligado, nada de OCR aparece; com a
 * tradução desligada, o botão Traduzir não aparece.
 */
@Composable
private fun ResultContent(
    accessibilityNeeded: Boolean,
    text: String,
    crop: Bitmap?,
    maxHeightDp: Int,
    ocrEnabled: Boolean,
    screenTranslateEnabled: Boolean,
    onCopy: (String) -> Unit,
    onCopyTranslation: (String) -> Unit,
    onAskEta: (String) -> Unit,
    onClose: () -> Unit,
) {
    val imageBitmap = remember(crop) {
        crop?.takeIf { !it.isRecycled }?.asImageBitmap()
    }
    var finalText by remember { mutableStateOf(text) }
    var textFromOcr by remember { mutableStateOf(false) }
    val shouldRunOcr = ocrEnabled && crop != null &&
        text.trim().length < EtaOcrTranslator.OCR_FALLBACK_MAX_CHARS
    var ocrRunning by remember { mutableStateOf(shouldRunOcr) }

    LaunchedEffect(Unit) {
        val ocrCrop = crop
        if (!shouldRunOcr || ocrCrop == null) return@LaunchedEffect
        val ocrText = withContext(Dispatchers.Default) {
            EtaOcrTranslator.recognizeText(ocrCrop)
        }
        ocrRunning = false
        // Só substitui se o OCR achou mais texto que a acessibilidade;
        // falha/vazio mantém o comportamento anterior, sem erro na tela.
        if (!ocrText.isNullOrBlank() && ocrText.length > finalText.trim().length) {
            finalText = ocrText
            textFromOcr = true
        }
    }

    var translateStage by remember {
        mutableStateOf<EtaOcrTranslator.TranslateStage?>(null)
    }
    var translatedText by remember { mutableStateOf<String?>(null) }
    var translateMessageRes by remember { mutableStateOf<Int?>(null) }
    val translateScope = rememberCoroutineScope()
    val translating = translateStage != null

    fun startTranslation() {
        if (translating || ocrRunning || finalText.isBlank()) return
        translatedText = null
        translateMessageRes = null
        translateStage = EtaOcrTranslator.TranslateStage.DETECTING_LANGUAGE
        val sourceText = finalText
        translateScope.launch {
            val result = EtaOcrTranslator.translateToPortuguese(sourceText) { stage ->
                translateStage = stage
            }
            translateStage = null
            when (result) {
                is EtaOcrTranslator.TranslateResult.Success ->
                    translatedText = result.translatedText
                EtaOcrTranslator.TranslateResult.AlreadyPortuguese ->
                    translateMessageRes = R.string.screen_mark_translate_already_portuguese
                EtaOcrTranslator.TranslateResult.LanguageUndetermined ->
                    translateMessageRes = R.string.screen_mark_translate_undetermined
                EtaOcrTranslator.TranslateResult.ModelDownloadFailed ->
                    translateMessageRes = R.string.screen_mark_translate_model_failed
                EtaOcrTranslator.TranslateResult.Failed ->
                    translateMessageRes = R.string.screen_mark_translate_failed
            }
        }
    }

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(max = maxHeightDp.dp)
            .clip(RoundedCornerShape(28.dp))
            .background(MiuixTheme.colorScheme.surface)
            .padding(20.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Box(
                modifier = Modifier
                    .size(32.dp)
                    .clip(RoundedCornerShape(10.dp))
                    .background(MiuixTheme.colorScheme.primaryContainer),
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    painter = rememberSymbolPainter(MiuixIcons.Symbol.ScreenCapture),
                    contentDescription = null,
                    modifier = Modifier.size(18.dp),
                    tint = MiuixTheme.colorScheme.primary,
                )
            }
            Spacer(Modifier.size(10.dp))
            Text(
                text = stringResource(R.string.screen_mark_result_title),
                color = MiuixTheme.colorScheme.onSurface,
                fontSize = 17.sp,
                fontWeight = FontWeight.SemiBold,
            )
        }
        Spacer(Modifier.height(14.dp))

        // Miolo rolável; os botões ficam sempre visíveis embaixo.
        Column(
            modifier = Modifier
                .weight(1f, fill = false)
                .verticalScroll(rememberScrollState()),
        ) {
            if (accessibilityNeeded) {
                Text(
                    text = stringResource(R.string.screen_mark_accessibility_needed),
                    color = MiuixTheme.colorScheme.onSurfaceSecondary,
                    fontSize = 15.sp,
                )
            } else {
                if (imageBitmap != null) {
                    Image(
                        bitmap = imageBitmap,
                        contentDescription = null,
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(max = 220.dp)
                            .clip(RoundedCornerShape(16.dp))
                            .background(MiuixTheme.colorScheme.surfaceContainer),
                        contentScale = ContentScale.Fit,
                    )
                    Spacer(Modifier.height(12.dp))
                }
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(16.dp))
                        .background(MiuixTheme.colorScheme.surfaceContainer)
                        .padding(14.dp),
                ) {
                    when {
                        finalText.isNotBlank() -> SelectionContainer {
                            Text(
                                text = finalText,
                                color = MiuixTheme.colorScheme.onSurface,
                                fontSize = 14.sp,
                            )
                        }
                        ocrRunning -> Text(
                            text = stringResource(R.string.screen_mark_ocr_running),
                            color = MiuixTheme.colorScheme.onSurfaceSecondary,
                            fontSize = 14.sp,
                        )
                        else -> Text(
                            text = stringResource(
                                if (imageBitmap != null) {
                                    R.string.screen_mark_no_text
                                } else {
                                    R.string.floating_bubble_no_screen_text
                                },
                            ),
                            color = MiuixTheme.colorScheme.onSurfaceSecondary,
                            fontSize = 14.sp,
                        )
                    }
                }
                if (ocrRunning && finalText.isNotBlank()) {
                    Spacer(Modifier.height(8.dp))
                    Text(
                        text = stringResource(R.string.screen_mark_ocr_running),
                        color = MiuixTheme.colorScheme.onSurfaceSecondary,
                        fontSize = 13.sp,
                    )
                }
                if (textFromOcr) {
                    Spacer(Modifier.height(8.dp))
                    Box(
                        modifier = Modifier
                            .clip(RoundedCornerShape(percent = 50))
                            .background(MiuixTheme.colorScheme.primaryContainer)
                            .padding(horizontal = 10.dp, vertical = 4.dp),
                    ) {
                        Text(
                            text = stringResource(R.string.screen_mark_ocr_badge),
                            color = MiuixTheme.colorScheme.primary,
                            fontSize = 12.sp,
                            fontWeight = FontWeight.SemiBold,
                        )
                    }
                }

                val stage = translateStage
                val translation = translatedText
                val messageRes = translateMessageRes
                if (stage != null || translation != null || messageRes != null) {
                    Spacer(Modifier.height(12.dp))
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(16.dp))
                            .background(MiuixTheme.colorScheme.surfaceContainer)
                            .padding(14.dp),
                    ) {
                        Column {
                            when {
                                stage != null -> Text(
                                    text = stringResource(
                                        when (stage) {
                                            EtaOcrTranslator.TranslateStage.DETECTING_LANGUAGE ->
                                                R.string.screen_mark_translate_detecting
                                            EtaOcrTranslator.TranslateStage.DOWNLOADING_MODEL ->
                                                R.string.screen_mark_translate_downloading
                                            EtaOcrTranslator.TranslateStage.TRANSLATING ->
                                                R.string.screen_mark_translate_running
                                        },
                                    ),
                                    color = MiuixTheme.colorScheme.onSurfaceSecondary,
                                    fontSize = 14.sp,
                                )
                                translation != null -> {
                                    Text(
                                        text = stringResource(
                                            R.string.screen_mark_translate_result_title,
                                        ),
                                        color = MiuixTheme.colorScheme.onSurfaceSecondary,
                                        fontSize = 12.sp,
                                        fontWeight = FontWeight.SemiBold,
                                    )
                                    Spacer(Modifier.height(6.dp))
                                    SelectionContainer {
                                        Text(
                                            text = translation,
                                            color = MiuixTheme.colorScheme.onSurface,
                                            fontSize = 14.sp,
                                        )
                                    }
                                }
                                messageRes != null -> Text(
                                    text = stringResource(messageRes),
                                    color = MiuixTheme.colorScheme.onSurfaceSecondary,
                                    fontSize = 14.sp,
                                )
                            }
                        }
                    }
                    if (translation != null) {
                        Spacer(Modifier.height(10.dp))
                        MarkActionButton(
                            text = stringResource(R.string.screen_mark_translate_copy),
                            painter = rememberSymbolPainter(MiuixIcons.Symbol.Copy),
                            primary = false,
                            modifier = Modifier.fillMaxWidth(),
                            onClick = { onCopyTranslation(translation) },
                        )
                    }
                }
            }
        }
        Spacer(Modifier.height(16.dp))

        if (accessibilityNeeded) {
            MarkActionButton(
                text = stringResource(R.string.screen_mark_close),
                painter = rememberSymbolPainter(MiuixIcons.Symbol.Close1),
                primary = true,
                modifier = Modifier.fillMaxWidth(),
                onClick = onClose,
            )
        } else if (finalText.isNotBlank() && screenTranslateEnabled) {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    MarkActionButton(
                        text = stringResource(R.string.screen_mark_copy),
                        painter = rememberSymbolPainter(MiuixIcons.Symbol.Copy),
                        primary = false,
                        modifier = Modifier.weight(1f),
                        onClick = { onCopy(finalText) },
                    )
                    MarkActionButton(
                        text = stringResource(R.string.screen_mark_translate),
                        painter = rememberSymbolPainter(MiuixIcons.Symbol.Scan),
                        primary = false,
                        enabled = !translating && !ocrRunning,
                        modifier = Modifier.weight(1f),
                        onClick = { startTranslation() },
                    )
                }
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    MarkActionButton(
                        text = stringResource(R.string.screen_mark_ask_eta),
                        painter = rememberSymbolPainter(MiuixIcons.Symbol.Ai),
                        primary = true,
                        modifier = Modifier.weight(1f),
                        onClick = { onAskEta(finalText) },
                    )
                    MarkActionButton(
                        text = stringResource(R.string.screen_mark_close),
                        painter = rememberSymbolPainter(MiuixIcons.Symbol.Close1),
                        primary = false,
                        modifier = Modifier.weight(1f),
                        onClick = onClose,
                    )
                }
            }
        } else {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                if (finalText.isNotBlank()) {
                    MarkActionButton(
                        text = stringResource(R.string.screen_mark_copy),
                        painter = rememberSymbolPainter(MiuixIcons.Symbol.Copy),
                        primary = false,
                        modifier = Modifier.weight(1f),
                        onClick = { onCopy(finalText) },
                    )
                }
                MarkActionButton(
                    text = stringResource(R.string.screen_mark_ask_eta),
                    painter = rememberSymbolPainter(MiuixIcons.Symbol.Ai),
                    primary = true,
                    enabled = finalText.isNotBlank() || imageBitmap != null,
                    modifier = Modifier.weight(1f),
                    onClick = { onAskEta(finalText) },
                )
                MarkActionButton(
                    text = stringResource(R.string.screen_mark_close),
                    painter = rememberSymbolPainter(MiuixIcons.Symbol.Close1),
                    primary = false,
                    modifier = Modifier.weight(1f),
                    onClick = onClose,
                )
            }
        }
    }
}

@Composable
private fun MarkActionButton(
    text: String,
    painter: Painter,
    primary: Boolean,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    onClick: () -> Unit,
) {
    val background = if (primary) {
        MiuixTheme.colorScheme.primary
    } else {
        MiuixTheme.colorScheme.secondaryContainer
    }
    val foreground = if (primary) {
        MiuixTheme.colorScheme.onPrimary
    } else {
        MiuixTheme.colorScheme.onSurface
    }
    val alpha = if (enabled) 1f else 0.45f
    Row(
        modifier = modifier
            .height(48.dp)
            .clip(RoundedCornerShape(16.dp))
            .background(background.copy(alpha = alpha))
            .clickable(enabled = enabled, onClick = onClick)
            .padding(horizontal = 12.dp),
        horizontalArrangement = Arrangement.Center,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(
            painter = painter,
            contentDescription = null,
            modifier = Modifier.size(18.dp),
            tint = foreground.copy(alpha = alpha),
        )
        Spacer(Modifier.size(8.dp))
        Text(
            text = text,
            color = foreground.copy(alpha = alpha),
            fontSize = 15.sp,
            fontWeight = FontWeight.SemiBold,
            maxLines = 1,
        )
    }
}
