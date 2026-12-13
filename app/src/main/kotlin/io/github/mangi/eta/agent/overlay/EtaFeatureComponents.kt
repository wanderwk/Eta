package io.github.mangi.eta.agent.overlay

import android.appwidget.AppWidgetManager
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.provider.Settings
import android.service.quicksettings.TileService
import io.github.mangi.eta.data.repository.RuntimeConfigRepository
import io.github.mangi.eta.ui.MainActivity
import io.github.mangi.eta.ui.widget.EtaHomeWidgetProvider
import kotlinx.coroutines.flow.first

/** Resultado de alternar a bolha a partir do tile ou do widget. */
internal enum class EtaBubbleToggleResult {
    TURNED_ON,
    TURNED_OFF,

    /** Ligar exige a permissão de sobreposição; nada foi persistido. */
    NEEDS_OVERLAY_PERMISSION,
    FAILED,
}

/**
 * Liga/desliga de verdade os componentes opcionais do Eta (tile das
 * configurações rápidas e widget da tela inicial), conforme os toggles
 * `quickSettingsTileEnabled` / `homeWidgetEnabled` de
 * `AssistantOverlaySettings`. A tela de configurações persiste o toggle e
 * chama estes helpers; o efeito é imediato, sem matar o processo
 * ([PackageManager.DONT_KILL_APP]).
 *
 * Comportamento do Android ao desabilitar:
 * - Tile: some da cortina e da lista de tiles editáveis. Ao reabilitar,
 *   volta a ficar disponível para o usuário adicionar de novo (o sistema
 *   não recoloca o tile na cortina sozinho).
 * - Widget: os widgets já colocados na tela inicial são removidos pelo
 *   launcher. Ao reabilitar, o widget volta ao seletor de widgets, mas o
 *   usuário precisa colocá-lo de novo na tela inicial.
 */
object EtaFeatureComponents {

    fun setTileEnabled(context: Context, enabled: Boolean) {
        setComponentEnabled(context, EtaQuickSettingsTileService::class.java, enabled)
    }

    fun setWidgetEnabled(context: Context, enabled: Boolean) {
        setComponentEnabled(context, EtaHomeWidgetProvider::class.java, enabled)
    }

    private fun setComponentEnabled(context: Context, component: Class<*>, enabled: Boolean) {
        val appContext = context.applicationContext
        appContext.packageManager.setComponentEnabledSetting(
            ComponentName(appContext, component),
            if (enabled) {
                PackageManager.COMPONENT_ENABLED_STATE_ENABLED
            } else {
                PackageManager.COMPONENT_ENABLED_STATE_DISABLED
            },
            PackageManager.DONT_KILL_APP,
        )
    }

    /** Estado persistido da bolha, ou `null` se a leitura falhar. */
    internal suspend fun floatingBubbleEnabled(): Boolean? =
        runCatching {
            RuntimeConfigRepository.assistantOverlaySettingsFlow().first().floatingBubbleEnabled
        }.getOrNull()

    /**
     * Alterna `floatingBubbleEnabled` seguindo o mesmo padrão da tela de
     * configurações do assistente flutuante: persiste via
     * [RuntimeConfigRepository], atualiza o espelho síncrono
     * ([EtaFloatingBubbleService.cacheSettings]) e aplica na hora com
     * `refresh` (ligar) ou `stop` (desligar). Ligar sem a permissão de
     * sobreposição não persiste nada e devolve
     * [EtaBubbleToggleResult.NEEDS_OVERLAY_PERMISSION] para quem chamou
     * abrir o Eta; desligar funciona mesmo sem a permissão.
     */
    internal suspend fun toggleFloatingBubble(context: Context): EtaBubbleToggleResult {
        val appContext = context.applicationContext
        val current = runCatching {
            RuntimeConfigRepository.assistantOverlaySettingsFlow().first()
        }.getOrNull() ?: return EtaBubbleToggleResult.FAILED
        val target = !current.floatingBubbleEnabled
        if (target && !Settings.canDrawOverlays(appContext)) {
            return EtaBubbleToggleResult.NEEDS_OVERLAY_PERMISSION
        }
        val persisted = runCatching {
            RuntimeConfigRepository.setAssistantOverlaySettings(
                current.copy(floatingBubbleEnabled = target),
            )
        }.isSuccess
        if (!persisted) return EtaBubbleToggleResult.FAILED
        EtaFloatingBubbleService.cacheSettings(
            appContext,
            enabled = target,
            alwaysActive = current.floatingBubbleAlwaysActive,
        )
        if (target) {
            // Só sobe o serviço agora se o modo for sempre ativa ou já
            // houver tarefa ativa; no modo padrão sem tarefa, a bolha
            // aparece sozinha na próxima tarefa em segundo plano.
            EtaFloatingBubbleService.refresh(appContext)
        } else {
            EtaFloatingBubbleService.stop(appContext)
        }
        notifyTileAndWidgets(appContext)
        return if (target) EtaBubbleToggleResult.TURNED_ON else EtaBubbleToggleResult.TURNED_OFF
    }

    /** Intent para abrir o Eta (sem destino de configurações dedicado). */
    internal fun mainActivityIntent(context: Context): Intent =
        Intent(context.applicationContext, MainActivity::class.java)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP)

    internal fun openEtaApp(context: Context) {
        runCatching { context.applicationContext.startActivity(mainActivityIntent(context)) }
    }

    /**
     * Mantém tile e widget coerentes quando a bolha é alternada por um
     * deles (ex.: desligar pelo widget atualiza o tile na próxima abertura
     * da cortina, e vice-versa). Componente desabilitado apenas ignora.
     */
    private fun notifyTileAndWidgets(context: Context) {
        runCatching {
            TileService.requestListeningState(
                context,
                ComponentName(context, EtaQuickSettingsTileService::class.java),
            )
        }
        runCatching {
            val manager = AppWidgetManager.getInstance(context)
            val ids = manager.getAppWidgetIds(
                ComponentName(context, EtaHomeWidgetProvider::class.java),
            )
            if (ids.isNotEmpty()) {
                context.sendBroadcast(
                    Intent(context, EtaHomeWidgetProvider::class.java)
                        .setAction(AppWidgetManager.ACTION_APPWIDGET_UPDATE)
                        .putExtra(AppWidgetManager.EXTRA_APPWIDGET_IDS, ids),
                )
            }
        }
    }
}
