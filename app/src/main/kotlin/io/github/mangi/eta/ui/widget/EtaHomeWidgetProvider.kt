package io.github.mangi.eta.ui.widget

import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.provider.Settings
import android.widget.RemoteViews
import io.github.mangi.eta.R
import io.github.mangi.eta.agent.overlay.EtaBubbleToggleResult
import io.github.mangi.eta.agent.overlay.EtaFeatureComponents
import io.github.mangi.eta.agent.overlay.EtaFloatingBubbleService
import io.github.mangi.eta.agent.voice.EtaAssistantOverlayService
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch

/**
 * Widget da tela inicial (RemoteViews clássico; o projeto não usa Glance)
 * com três atalhos:
 * - Perguntar: abre o assistente flutuante
 *   ([EtaAssistantOverlayService.show] sem contexto de tela).
 * - Marcar área: abre direto a marcação de área
 *   ([EtaFloatingBubbleService.requestScreenMark]); sem a permissão de
 *   sobreposição, abre o Eta em vez disso.
 * - Bolha liga/desliga: alterna `floatingBubbleEnabled` pelo mesmo caminho
 *   do tile ([EtaFeatureComponents.toggleFloatingBubble]); o rótulo mostra
 *   o estado atual. Ligar sem a permissão de sobreposição abre o Eta sem
 *   persistir nada.
 *
 * Os botões disparam PendingIntents para este próprio receiver
 * (exported=false: só o sistema e os PendingIntents do próprio app o
 * alcançam). Desabilitar o componente em
 * [EtaFeatureComponents.setWidgetEnabled] faz o launcher remover os
 * widgets já colocados; reabilitar exige colocar o widget de novo.
 */
internal class EtaHomeWidgetProvider : AppWidgetProvider() {

    override fun onUpdate(
        context: Context,
        appWidgetManager: AppWidgetManager,
        appWidgetIds: IntArray,
    ) {
        val pendingResult = goAsync()
        CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate).launch {
            try {
                val bubbleEnabled = EtaFeatureComponents.floatingBubbleEnabled() ?: false
                appWidgetIds.forEach { appWidgetId ->
                    appWidgetManager.updateAppWidget(
                        appWidgetId,
                        buildRemoteViews(context, bubbleEnabled),
                    )
                }
            } finally {
                pendingResult.finish()
            }
        }
    }

    override fun onReceive(context: Context, intent: Intent) {
        when (intent.action) {
            ACTION_ASK -> EtaAssistantOverlayService.show(context, null)
            ACTION_MARK_AREA -> {
                if (Settings.canDrawOverlays(context)) {
                    EtaFloatingBubbleService.requestScreenMark(context)
                } else {
                    EtaFeatureComponents.openEtaApp(context)
                }
            }
            ACTION_TOGGLE_BUBBLE -> {
                val pendingResult = goAsync()
                CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate).launch {
                    try {
                        val result = EtaFeatureComponents.toggleFloatingBubble(context)
                        if (result == EtaBubbleToggleResult.NEEDS_OVERLAY_PERMISSION) {
                            EtaFeatureComponents.openEtaApp(context)
                        }
                        // toggleFloatingBubble já avisa os widgets no
                        // sucesso; aqui cobre permissão/falha e garante o
                        // rótulo coerente, ainda dentro do goAsync.
                        updateAllNow(context)
                    } finally {
                        pendingResult.finish()
                    }
                }
            }
            else -> super.onReceive(context, intent)
        }
    }

    companion object {
        private const val ACTION_ASK = "io.github.mangi.eta.ui.widget.action.ASK"
        private const val ACTION_MARK_AREA = "io.github.mangi.eta.ui.widget.action.MARK_AREA"
        private const val ACTION_TOGGLE_BUBBLE =
            "io.github.mangi.eta.ui.widget.action.TOGGLE_BUBBLE"

        /** Re-renderiza todos os widgets colocados com o estado atual. */
        internal suspend fun updateAllNow(context: Context) {
            val appContext = context.applicationContext
            val manager = AppWidgetManager.getInstance(appContext)
            val ids = manager.getAppWidgetIds(
                ComponentName(appContext, EtaHomeWidgetProvider::class.java),
            )
            if (ids.isEmpty()) return
            val bubbleEnabled = EtaFeatureComponents.floatingBubbleEnabled() ?: false
            ids.forEach { appWidgetId ->
                manager.updateAppWidget(
                    appWidgetId,
                    buildRemoteViews(appContext, bubbleEnabled),
                )
            }
        }

        private fun buildRemoteViews(context: Context, bubbleEnabled: Boolean): RemoteViews {
            val views = RemoteViews(context.packageName, R.layout.widget_eta_home)
            views.setTextViewText(
                R.id.widget_button_bubble,
                context.getString(
                    if (bubbleEnabled) {
                        R.string.home_widget_action_bubble_on
                    } else {
                        R.string.home_widget_action_bubble_off
                    },
                ),
            )
            views.setOnClickPendingIntent(
                R.id.widget_button_ask,
                actionPendingIntent(context, ACTION_ASK, requestCode = 1),
            )
            views.setOnClickPendingIntent(
                R.id.widget_button_mark_area,
                actionPendingIntent(context, ACTION_MARK_AREA, requestCode = 2),
            )
            views.setOnClickPendingIntent(
                R.id.widget_button_bubble,
                actionPendingIntent(context, ACTION_TOGGLE_BUBBLE, requestCode = 3),
            )
            return views
        }

        private fun actionPendingIntent(
            context: Context,
            action: String,
            requestCode: Int,
        ): PendingIntent = PendingIntent.getBroadcast(
            context,
            requestCode,
            Intent(context, EtaHomeWidgetProvider::class.java).setAction(action),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
    }
}
