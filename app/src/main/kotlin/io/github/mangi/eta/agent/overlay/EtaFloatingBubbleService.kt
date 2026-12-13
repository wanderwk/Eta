package io.github.mangi.eta.agent.overlay

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.graphics.PixelFormat
import android.net.Uri
import android.os.IBinder
import android.os.SystemClock
import android.provider.Settings
import android.view.Gravity
import android.view.View
import android.view.WindowManager
import android.widget.Toast
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.PointerEventType
import androidx.compose.ui.input.pointer.AwaitPointerEventScope
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.ComposeView
import androidx.compose.ui.platform.ViewCompositionStrategy
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.LifecycleRegistry
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.setViewTreeLifecycleOwner
import androidx.savedstate.SavedStateRegistry
import androidx.savedstate.SavedStateRegistryController
import androidx.savedstate.SavedStateRegistryOwner
import androidx.savedstate.setViewTreeSavedStateRegistryOwner
import io.github.mangi.eta.R
import io.github.mangi.eta.agent.runtime.AgentExecutionService
import io.github.mangi.eta.agent.voice.EtaAssistantOverlayService
import io.github.mangi.eta.core.AndroidAgentLogger
import io.github.mangi.eta.core.safeLogType
import io.github.mangi.eta.data.model.AppearanceSettings
import io.github.mangi.eta.data.repository.AppearanceSettingsRepository
import io.github.mangi.eta.data.repository.RuntimeConfigRepository
import io.github.mangi.eta.ui.MainActivity
import io.github.mangi.eta.ui.app.AgentAppTheme
import kotlin.math.hypot
import kotlin.math.roundToInt
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.collect
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import top.yukonga.miuix.kmp.basic.Icon
import top.yukonga.miuix.kmp.basic.IconButton
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.icon.MiuixIcons
import top.yukonga.miuix.kmp.icon.symbol.Ai
import top.yukonga.miuix.kmp.icon.symbol.Close1
import top.yukonga.miuix.kmp.icon.symbol.Copy
import top.yukonga.miuix.kmp.icon.symbol.Hide
import top.yukonga.miuix.kmp.icon.symbol.Scan
import top.yukonga.miuix.kmp.icon.symbol.Show
import top.yukonga.miuix.kmp.squircle.LocalSquircleEnabled
import top.yukonga.miuix.kmp.symbol.VariableSymbol
import top.yukonga.miuix.kmp.symbol.rememberSymbolPainter
import top.yukonga.miuix.kmp.theme.MiuixTheme

/**
 * Bolha flutuante do Eta sobre outros apps (TYPE_APPLICATION_OVERLAY), mantida
 * por um serviço em primeiro plano do tipo specialUse, como o servidor MCP.
 *
 * Dois modos, escolhidos nas configurações do assistente flutuante:
 * - Padrão (`floatingBubbleAlwaysActive=false`): a bolha só existe enquanto
 *   houver uma tarefa do agente ativa E o Eta estiver em segundo plano.
 *   Sem tarefa não há janela, serviço nem notificação da bolha: o serviço é
 *   iniciado na transição de [AgentExecutionService.hasActiveRun] para
 *   verdadeiro e encerra sozinho quando a última tarefa termina. Voltar ao
 *   Eta esconde a janela (o serviço segue vivo durante a tarefa, para a
 *   bolha reaparecer na posição salva ao sair de novo).
 * - Sempre ativa (`floatingBubbleAlwaysActive=true`): comportamento original,
 *   bolha presente o tempo todo enquanto o toggle principal estiver ligado,
 *   inclusive sobre o próprio Eta, com serviço e notificação permanentes.
 *
 * A visibilidade é reavaliada por polling leve ([VISIBILITY_POLL_MS]) e a
 * cada mudança das configurações. Se a tarefa terminar com o painel aberto,
 * arrastando, copiando texto ou no meio da marcação de área, a interação
 * atual não é interrompida: a bolha só some e o serviço só encerra depois
 * que ela termina.
 *
 * Gestos: toque abre/fecha o painel rápido; arrastar move a bolha (soltar perto
 * da zona de descarte inferior desliga; soltar em outro lugar gruda na borda
 * mais próxima e salva a posição); toque longo desliga a bolha.
 *
 * Com `bubbleGesturesEnabled` ligado (padrão) há dois gestos extras:
 * - Toque duplo abre direto a marcação de área, sem passar pelo painel. Para
 *   isso o toque simples espera a janela de duplo toque
 *   ([DOUBLE_TAP_WINDOW_MS], 300ms) antes de alternar o painel; se o segundo
 *   toque começa dentro da janela, a decisão espera ele soltar.
 * - Deslize rápido horizontal curto (fling: ver [isHorizontalFling]) alterna
 *   o painel rápido e devolve a bolha à posição anterior ao gesto, sem salvar
 *   posição nova. Arrasto lento, longo, vertical ou para a zona de descarte
 *   continua sendo arrasto comum.
 * Com os gestos desligados o comportamento é exatamente o original: toque
 * simples imediato, arrasto, toque longo e zona X, sem espera nem fling.
 *
 * [requestScreenMark] é a entrada externa (tile/widget) para a marcação de
 * área: sobe este serviço só para marcar, mesmo sem bolha visível ou tarefa,
 * e o serviço encerra ao fim da marcação se não devia estar vivo pelas regras
 * normais dos modos (ver [externalMarkOnly]).
 *
 * "Desligar" (toque longo, arrastar para o X, botão no painel e ação da
 * notificação) sempre persiste `floatingBubbleEnabled=false` antes de parar o
 * serviço, nos dois modos. Já "ocultar" no painel é temporário: some por
 * [TEMP_HIDE_MS] e volta sozinha se ainda devesse estar visível; no modo
 * padrão o ocultamento é limitado à tarefa atual.
 */
internal class EtaFloatingBubbleService : Service(), LifecycleOwner, SavedStateRegistryOwner {

    private val lifecycleRegistry = LifecycleRegistry(this)
    private val savedStateRegistryController = SavedStateRegistryController.create(this)
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)

    override val lifecycle: Lifecycle get() = lifecycleRegistry
    override val savedStateRegistry: SavedStateRegistry
        get() = savedStateRegistryController.savedStateRegistry

    private var windowManager: WindowManager? = null
    private var bubbleView: ComposeView? = null
    private var bubbleParams: WindowManager.LayoutParams? = null
    private var panelView: ComposeView? = null
    private var panelParams: WindowManager.LayoutParams? = null
    private var dismissZoneView: ComposeView? = null
    private var dismissZoneParams: WindowManager.LayoutParams? = null

    // Overlay de marcação de área, criado uma única vez sob demanda.
    private var markOverlay: EtaScreenMarkOverlay? = null

    private var foregroundActive = false
    private var disabling = false
    private var dragging = false
    private var temporarilyHidden = false
    private var copyInProgress = false

    // Configurações da bolha, observadas via DataStore; null = ainda não lidas.
    private var bubbleEnabled: Boolean? = null
    private var alwaysActive = false

    // Gestos extras (toque duplo/fling), observados do mesmo flow; a bolha só
    // aparece depois da primeira leitura, então o padrão aqui nunca vaza para
    // uma bolha visível com os gestos desligados nas configurações.
    private var gesturesEnabled by mutableStateOf(true)

    // Toque simples aguardando a janela de duplo toque (só com gestos ligados).
    private var pendingSingleTapJob: Job? = null

    // O segundo toque já começou dentro da janela: o toque simples pendente
    // fica retido até ele soltar (toque = marcação; arrasto/longo/cancelar =
    // descarta o pendente e vale só o gesto atual).
    private var singleTapHeldForSecondPress = false

    // Marcação pedida de fora (tile/widget) via requestScreenMark: o serviço
    // pode ter subido só para isso, fora das regras dos modos. Enquanto a
    // marcação não termina, evaluateVisibility não encerra o serviço; ao
    // terminar, ele só continua se as regras normais o manteriam vivo
    // (bolha ligada e modo sempre ativa ou tarefa ativa).
    private var externalMarkOnly = false
    private var sawActiveRun = false
    private var lastActiveRun = false
    private var restartedWithoutIntent = false
    private var pendingStopAfterInteraction = false
    private var notificationAlwaysActive: Boolean? = null
    private val serviceStartedAtMs = SystemClock.elapsedRealtime()

    private var side = BubbleSide.RIGHT
    private var bubbleX = 0
    private var bubbleY = 0

    // Estados lidos pela composição das janelas.
    private var idleDimmed by mutableStateOf(false)
    private var agentRunning by mutableStateOf(false)
    private var dragOverDismiss by mutableStateOf(false)

    private var idleJob: Job? = null
    private var hideJob: Job? = null
    private var snapJob: Job? = null
    private var visibilityJob: Job? = null
    private var settingsJob: Job? = null

    private val bubbleSizePx: Int get() = dp(BUBBLE_SIZE_DP)

    override fun onCreate() {
        super.onCreate()
        instance = this
        savedStateRegistryController.performRestore(null)
        lifecycleRegistry.handleLifecycleEvent(Lifecycle.Event.ON_CREATE)
        lifecycleRegistry.handleLifecycleEvent(Lifecycle.Event.ON_START)
        lifecycleRegistry.handleLifecycleEvent(Lifecycle.Event.ON_RESUME)
        windowManager = getSystemService(Context.WINDOW_SERVICE) as? WindowManager
        loadSavedPosition()
        createNotificationChannel()
        // startForeground precisa acontecer mesmo sem permissão de overlay,
        // senão o sistema derruba o processo por não ter entrado em primeiro plano.
        if (!startForegroundSafely()) {
            stopSelf()
            return
        }
        if (!Settings.canDrawOverlays(this)) {
            AndroidAgentLogger.warn("Eta floating bubble overlay permission is missing")
            stopSelf()
            return
        }
        // A janela só aparece depois de ler as configurações e avaliar a
        // regra de visibilidade (modo, tarefa ativa, Eta em segundo plano).
        observeSettings()
        startVisibilityPolling()
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (!foregroundActive) return START_NOT_STICKY
        if (intent?.action == ACTION_STOP) {
            // Ação da notificação: desliga de verdade (persiste false), igual ao
            // arrastar para o X, para não reaparecer sozinha depois.
            disableAndStop()
            return START_NOT_STICKY
        }
        if (intent?.action == ACTION_MARK_AREA) {
            // Entrada externa (tile/widget): marcação direta, mesmo com a
            // bolha oculta, sem tarefa ou com o toggle da bolha desligado.
            // Não cancela um ocultamento temporário em curso: ao terminar, a
            // visibilidade volta a seguir as regras normais.
            if (!disabling && markOverlay?.isShowing != true) {
                externalMarkOnly = true
                startMarkArea()
            }
            return START_STICKY
        }
        if (intent == null) {
            // Reinício pelo sistema (START_STICKY): sem tarefa ativa e fora do
            // modo sempre ativa, evaluateVisibility encerra o serviço assim que
            // as configurações forem lidas, sem período de graça.
            restartedWithoutIntent = true
        } else if (!disabling) {
            // Start explícito (tarefa começou, toggle/modo ligado): cancela um
            // ocultamento temporário anterior e reavalia a visibilidade.
            hideJob?.cancel()
            temporarilyHidden = false
        }
        evaluateVisibility()
        // STICKY nos dois modos: no modo sempre ativa a bolha deve voltar se o
        // sistema matar o serviço; no modo padrão, o reinício sem tarefa é
        // barrado pela regra acima e por evaluateVisibility.
        return START_STICKY
    }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onDestroy() {
        disabling = true
        idleJob?.cancel()
        hideJob?.cancel()
        snapJob?.cancel()
        visibilityJob?.cancel()
        settingsJob?.cancel()
        cancelPendingSingleTap()
        closePanel()
        hideDismissZone()
        hideBubbleWindow()
        markOverlay?.dismiss()
        markOverlay = null
        scope.cancel()
        lifecycleRegistry.handleLifecycleEvent(Lifecycle.Event.ON_DESTROY)
        if (instance === this) instance = null
        super.onDestroy()
    }

    // ------------------------------------------------------------------ janelas

    private fun showBubble() {
        if (disabling || bubbleView != null) return
        if (!Settings.canDrawOverlays(this)) {
            AndroidAgentLogger.warn("Eta floating bubble overlay permission is missing")
            stopSelf()
            return
        }
        clampBubblePosition()
        idleDimmed = false
        val view = createThemedComposeView { BubbleContent() }
        val params = overlayParams(
            width = bubbleSizePx,
            height = bubbleSizePx,
            flags = WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL,
            windowTitle = "EtaFloatingBubble",
        ).apply {
            x = bubbleX
            y = bubbleY
        }
        if (!addWindow(view, params)) {
            view.disposeComposition()
            stopSelf()
            return
        }
        bubbleView = view
        bubbleParams = params
        scheduleIdle()
    }

    private fun hideBubbleWindow() {
        bubbleView?.let { removeWindow(it) }
        bubbleView = null
        bubbleParams = null
    }

    private fun openPanel() {
        if (disabling || panelView != null || bubbleView == null) return
        agentRunning = AgentExecutionService.hasActiveRun()
        idleJob?.cancel()
        if (idleDimmed) {
            idleDimmed = false
            applyBubbleLayout()
        }
        val panelWidthPx = dp(PANEL_WIDTH_DP)
        val gapPx = dp(8)
        val preferredX = if (side == BubbleSide.RIGHT) {
            bubbleX - panelWidthPx - gapPx
        } else {
            bubbleX + bubbleSizePx + gapPx
        }
        val view = createThemedComposeView { PanelContent() }
        val params = overlayParams(
            width = panelWidthPx,
            height = WindowManager.LayoutParams.WRAP_CONTENT,
            flags = WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL,
            windowTitle = "EtaFloatingBubblePanel",
        ).apply {
            x = preferredX.coerceIn(gapPx, maxOf(gapPx, screenWidthPx() - panelWidthPx - gapPx))
            // Altura do painel é wrap; limita o topo para ele caber na tela.
            y = bubbleY.coerceIn(gapPx, maxOf(gapPx, screenHeightPx() - dp(400)))
        }
        if (!addWindow(view, params)) {
            view.disposeComposition()
            scheduleIdle()
            return
        }
        panelView = view
        panelParams = params
    }

    private fun closePanel() {
        panelView?.let { removeWindow(it) }
        panelView = null
        panelParams = null
        if (!disabling && bubbleView != null && !dragging) scheduleIdle()
    }

    private fun togglePanel() {
        if (panelView != null) closePanel() else openPanel()
    }

    private fun showDismissZone() {
        if (dismissZoneView != null) return
        val zoneWidthPx = dp(DISMISS_ZONE_WIDTH_DP)
        val zoneHeightPx = dp(DISMISS_ZONE_HEIGHT_DP)
        val view = createThemedComposeView { DismissZoneContent() }
        val params = overlayParams(
            width = zoneWidthPx,
            height = zoneHeightPx,
            flags = WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE or
                WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL,
            windowTitle = "EtaFloatingBubbleDismissZone",
        ).apply {
            x = (screenWidthPx() - zoneWidthPx) / 2
            y = screenHeightPx() - zoneHeightPx - dp(DISMISS_ZONE_BOTTOM_MARGIN_DP)
        }
        if (!addWindow(view, params)) {
            view.disposeComposition()
            return
        }
        dismissZoneView = view
        dismissZoneParams = params
    }

    private fun hideDismissZone() {
        dismissZoneView?.let { removeWindow(it) }
        dismissZoneView = null
        dismissZoneParams = null
        dragOverDismiss = false
    }

    private fun overlayParams(
        width: Int,
        height: Int,
        flags: Int,
        windowTitle: String,
    ): WindowManager.LayoutParams = WindowManager.LayoutParams(
        width,
        height,
        WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
        flags or
            WindowManager.LayoutParams.FLAG_HARDWARE_ACCELERATED or
            WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN or
            WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS,
        PixelFormat.TRANSLUCENT,
    ).apply {
        gravity = Gravity.TOP or Gravity.START
        title = windowTitle
    }

    private fun addWindow(view: ComposeView, params: WindowManager.LayoutParams): Boolean {
        val wm = windowManager ?: return false
        return runCatching {
            wm.addView(view, params)
            true
        }.getOrElse { failure ->
            AndroidAgentLogger.warn(
                "Eta floating bubble addView failed: type=${failure.safeLogType()}",
            )
            false
        }
    }

    private fun removeWindow(view: ComposeView) {
        val wm = windowManager ?: return
        runCatching {
            wm.removeView(view)
            view.disposeComposition()
        }.onFailure { failure ->
            AndroidAgentLogger.warn(
                "Eta floating bubble removeView failed: type=${failure.safeLogType()}",
            )
        }
    }

    private fun createThemedComposeView(content: @Composable () -> Unit): ComposeView =
        ComposeView(this).apply {
            setLayerType(View.LAYER_TYPE_HARDWARE, null)
            setViewTreeLifecycleOwner(this@EtaFloatingBubbleService)
            setViewTreeSavedStateRegistryOwner(this@EtaFloatingBubbleService)
            setViewCompositionStrategy(ViewCompositionStrategy.DisposeOnViewTreeLifecycleDestroyed)
            setContent {
                val appearance by AppearanceSettingsRepository.settingsFlow()
                    .collectAsStateWithLifecycle(initialValue = AppearanceSettings())
                AgentAppTheme(
                    appearance = appearance,
                    applyDensityScale = false,
                ) {
                    // Mesmo motivo do overlay do assistente: evitar squircle em
                    // janela overlay, que pode cair em canvas de software.
                    CompositionLocalProvider(LocalSquircleEnabled provides false) {
                        content()
                    }
                }
            }
        }

    // ------------------------------------------------------------- posição/idle

    private fun applyBubbleLayout() {
        val view = bubbleView ?: return
        val params = bubbleParams ?: return
        // Ociosa: recua ~40% da largura para fora da borda (FLAG_LAYOUT_NO_LIMITS
        // permite x fora da tela) e fica semitransparente via estado Compose.
        val tuckPx = dp(TUCK_DP)
        params.x = when {
            !idleDimmed -> bubbleX
            side == BubbleSide.LEFT -> bubbleX - tuckPx
            else -> bubbleX + tuckPx
        }
        params.y = bubbleY
        runCatching { windowManager?.updateViewLayout(view, params) }
            .onFailure { failure ->
                AndroidAgentLogger.warn(
                    "Eta floating bubble updateViewLayout failed: type=${failure.safeLogType()}",
                )
            }
    }

    private fun clampBubblePosition() {
        bubbleX = bubbleX.coerceIn(0, maxOf(0, screenWidthPx() - bubbleSizePx))
        bubbleY = bubbleY.coerceIn(0, maxOf(0, screenHeightPx() - bubbleSizePx))
    }

    private fun scheduleIdle() {
        idleJob?.cancel()
        idleJob = scope.launch {
            delay(IDLE_DELAY_MS)
            if (bubbleView != null && !dragging && panelView == null &&
                !temporarilyHidden && !disabling && markOverlay?.isShowing != true
            ) {
                idleDimmed = true
                applyBubbleLayout()
            }
        }
    }

    private fun loadSavedPosition() {
        val prefs = getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        side = if (prefs.getString(KEY_SIDE, null) == SIDE_LEFT) {
            BubbleSide.LEFT
        } else {
            BubbleSide.RIGHT
        }
        val savedX = prefs.getInt(KEY_X, -1)
        val savedY = prefs.getInt(KEY_Y, -1)
        bubbleX = if (savedX >= 0) {
            savedX
        } else {
            screenWidthPx() - bubbleSizePx - dp(EDGE_MARGIN_DP)
        }
        bubbleY = if (savedY >= 0) {
            savedY
        } else {
            screenHeightPx() / 2 - bubbleSizePx / 2
        }
        clampBubblePosition()
    }

    private fun savePosition() {
        getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .edit()
            .putInt(KEY_X, bubbleX)
            .putInt(KEY_Y, bubbleY)
            .putString(KEY_SIDE, if (side == BubbleSide.LEFT) SIDE_LEFT else SIDE_RIGHT)
            .apply()
    }

    private fun screenWidthPx(): Int = resources.displayMetrics.widthPixels

    private fun screenHeightPx(): Int = resources.displayMetrics.heightPixels

    private fun dp(value: Int): Int = (value * resources.displayMetrics.density).roundToInt()

    // ------------------------------------------------------------------ gestos

    private suspend fun AwaitPointerEventScope.detectBubbleGestures() {
        while (true) {
            val down = awaitFirstDown()
            down.consume()
            // Estado no início do gesto, para classificar um possível fling
            // ao soltar: o arrasto fecha o painel e move a bolha antes de
            // sabermos se era fling, então a decisão usa o estado de origem
            // e a posição é restaurada se for fling.
            val panelWasOpen = panelView != null
            val startBubbleX = bubbleX
            val startBubbleY = bubbleY
            onBubblePressDown()
            var isDragging = false
            var longPressed = false
            var lastPosition = down.position
            val downTimeMs = down.uptimeMillis
            while (true) {
                val longPressTimeoutMs = if (!isDragging && !longPressed) {
                    (viewConfiguration.longPressTimeoutMillis -
                        (SystemClock.uptimeMillis() - downTimeMs)).coerceAtLeast(0L)
                } else {
                    null
                }
                val event = if (longPressTimeoutMs == null) {
                    awaitPointerEvent()
                } else {
                    withTimeoutOrNull(longPressTimeoutMs) { awaitPointerEvent() }
                }
                if (event == null) {
                    // Toque longo sem arrastar: desliga a bolha (persiste false).
                    longPressed = true
                    onBubbleLongPress()
                    break
                }
                val change = event.changes.firstOrNull { it.id == down.id } ?: continue
                if (!change.pressed) {
                    change.consume()
                    // Cancelamento do ponteiro não é toque nem soltar sobre o X.
                    val released = event.type == PointerEventType.Release
                    when {
                        isDragging -> onBubbleDragEnd(
                            allowDismiss = released,
                            isFling = released && gesturesEnabled &&
                                isHorizontalFling(
                                    totalDelta = change.position - down.position,
                                    durationMs = change.uptimeMillis - downTimeMs,
                                ),
                            panelWasOpen = panelWasOpen,
                            startBubbleX = startBubbleX,
                            startBubbleY = startBubbleY,
                        )
                        released && !longPressed -> onBubbleTap()
                        !longPressed -> {
                            // Ponteiro cancelado: descarta um toque simples
                            // retido esperando o segundo toque.
                            cancelPendingSingleTap()
                            scheduleIdle()
                        }
                    }
                    break
                }
                val delta = change.position - lastPosition
                lastPosition = change.position
                if (!isDragging &&
                    (change.position - down.position).getDistance() > viewConfiguration.touchSlop
                ) {
                    isDragging = true
                    onBubbleDragStart()
                }
                if (isDragging) {
                    change.consume()
                    if (delta != Offset.Zero) onBubbleDrag(delta)
                }
            }
        }
    }

    /**
     * Fling horizontal curto: gesto rápido (até [FLING_MAX_DURATION_MS]),
     * deslocamento horizontal pequeno mas claro (entre [FLING_MIN_DX_DP] e
     * [FLING_MAX_DX_DP]), predominantemente horizontal (|dx| >= 2|dy|) e com
     * velocidade média mínima. Fora disso é arrasto comum: arrastar devagar,
     * longe (atravessar a tela), na vertical ou para a zona de descarte
     * nunca vira fling. A zona de descarte ainda tem precedência ao soltar
     * (ver [onBubbleDragEnd]).
     */
    private fun isHorizontalFling(totalDelta: Offset, durationMs: Long): Boolean {
        if (durationMs <= 0L || durationMs > FLING_MAX_DURATION_MS) return false
        val absDxPx = kotlin.math.abs(totalDelta.x)
        val absDyPx = kotlin.math.abs(totalDelta.y)
        if (absDxPx < dp(FLING_MIN_DX_DP) || absDxPx > dp(FLING_MAX_DX_DP)) return false
        if (absDyPx > dp(FLING_MAX_DY_DP) || absDxPx < 2f * absDyPx) return false
        val velocityDpPerMs = (absDxPx / resources.displayMetrics.density) / durationMs
        return velocityDpPerMs >= FLING_MIN_VELOCITY_DP_PER_MS
    }

    private fun onBubblePressDown() {
        if (disabling) return
        snapJob?.cancel()
        idleJob?.cancel()
        if (idleDimmed) {
            idleDimmed = false
            applyBubbleLayout()
        }
        // Segundo toque dentro da janela do duplo toque: retém o toque
        // simples pendente até este gesto resolver (ver onBubbleTap e os
        // descartes em arrasto/toque longo/cancelamento).
        if (pendingSingleTapJob?.isActive == true) {
            pendingSingleTapJob?.cancel()
            pendingSingleTapJob = null
            singleTapHeldForSecondPress = true
        }
    }

    private fun onBubbleTap() {
        if (disabling) return
        if (!gesturesEnabled) {
            // Gestos desligados: toque imediato, exatamente como antes.
            cancelPendingSingleTap()
            togglePanel()
            return
        }
        if (singleTapHeldForSecondPress) {
            // Segundo toque dentro da janela: marcação direta, sem painel.
            cancelPendingSingleTap()
            markArea()
            return
        }
        // Primeiro toque: espera a janela de duplo toque antes de alternar o
        // painel, para o toque simples não disparar duas vezes nem abrir o
        // painel antes de um toque duplo.
        cancelPendingSingleTap()
        pendingSingleTapJob = scope.launch {
            delay(DOUBLE_TAP_WINDOW_MS)
            pendingSingleTapJob = null
            if (!disabling) togglePanel()
        }
    }

    private fun cancelPendingSingleTap() {
        pendingSingleTapJob?.cancel()
        pendingSingleTapJob = null
        singleTapHeldForSecondPress = false
    }

    private fun onBubbleLongPress() {
        cancelPendingSingleTap()
        if (disabling) return
        disableAndStop()
    }

    private fun onBubbleDragStart() {
        // Arrastar descarta um toque simples retido: vale só o arrasto/fling.
        cancelPendingSingleTap()
        if (disabling) return
        dragging = true
        closePanel()
        showDismissZone()
        dragOverDismiss = isNearDismissZone()
    }

    private fun onBubbleDrag(delta: Offset) {
        if (disabling) return
        bubbleX += delta.x.roundToInt()
        bubbleY += delta.y.roundToInt()
        clampBubblePosition()
        applyBubbleLayout()
        dragOverDismiss = isNearDismissZone()
    }

    private fun onBubbleDragEnd(
        allowDismiss: Boolean,
        isFling: Boolean = false,
        panelWasOpen: Boolean = false,
        startBubbleX: Int = bubbleX,
        startBubbleY: Int = bubbleY,
    ) {
        dragging = false
        hideDismissZone()
        if (disabling) return
        when {
            // A zona de descarte tem precedência sobre o fling: soltar sobre
            // o X desliga, como sempre.
            allowDismiss && isNearDismissZone() -> disableAndStop()
            isFling -> {
                // Fling alterna o painel sem mover a bolha: restaura a
                // posição de origem (o arrasto já a tinha deslocado um
                // pouco) e não salva posição nova. O arrasto já fechou o
                // painel; se ele estava fechado, o fling abre; se estava
                // aberto, permanece fechado.
                bubbleX = startBubbleX
                bubbleY = startBubbleY
                clampBubblePosition()
                applyBubbleLayout()
                if (panelWasOpen) scheduleIdle() else openPanel()
            }
            else -> snapToNearestEdge()
        }
    }

    private fun isNearDismissZone(): Boolean {
        val bubbleCenterX = bubbleX + bubbleSizePx / 2f
        val bubbleCenterY = bubbleY + bubbleSizePx / 2f
        val zoneCenterX = screenWidthPx() / 2f
        val zoneCenterY = screenHeightPx() -
            dp(DISMISS_ZONE_BOTTOM_MARGIN_DP) - dp(DISMISS_ZONE_HEIGHT_DP) / 2f
        val distance = hypot(bubbleCenterX - zoneCenterX, bubbleCenterY - zoneCenterY)
        return distance <= dp(DISMISS_RADIUS_DP)
    }

    private fun snapToNearestEdge() {
        val screenWidth = screenWidthPx()
        side = if (bubbleX + bubbleSizePx / 2 < screenWidth / 2) {
            BubbleSide.LEFT
        } else {
            BubbleSide.RIGHT
        }
        val targetX = if (side == BubbleSide.LEFT) {
            dp(EDGE_MARGIN_DP)
        } else {
            screenWidth - bubbleSizePx - dp(EDGE_MARGIN_DP)
        }
        clampBubblePosition()
        snapJob?.cancel()
        snapJob = scope.launch {
            val startX = bubbleX
            val steps = 12
            for (step in 1..steps) {
                bubbleX = startX + (targetX - startX) * step / steps
                applyBubbleLayout()
                delay(16L)
            }
            bubbleX = targetX
            clampBubblePosition()
            applyBubbleLayout()
            savePosition()
            scheduleIdle()
        }
    }

    // ------------------------------------------------------------------- ações

    private fun askEta() {
        closePanel()
        runCatching { EtaAssistantOverlayService.show(this, null) }
            .onFailure { failure ->
                AndroidAgentLogger.warn(
                    "Eta floating bubble assistant show failed: type=${failure.safeLogType()}",
                )
            }
        scheduleIdle()
    }

    private fun markArea() {
        // Toque duplo ou botão do painel: mesmo fluxo de marcação.
        cancelPendingSingleTap()
        startMarkArea()
    }

    /**
     * Abre a marcação de área escondendo painel e bolha. Usado pelo painel,
     * pelo toque duplo e pela entrada externa ([requestScreenMark]); quem
     * decide o que acontece ao terminar é [showBubbleAfterMark], conforme o
     * serviço devesse ou não continuar vivo pelas regras normais.
     */
    private fun startMarkArea() {
        closePanel()
        idleJob?.cancel()
        hideBubbleWindow()
        runCatching { markOverlay().show() }
            .onFailure { failure ->
                AndroidAgentLogger.warn(
                    "Eta floating bubble mark overlay failed: type=${failure.safeLogType()}",
                )
                // Sem sessão de marcação não virá onFinished: resolve já a
                // volta da bolha ou o encerramento do serviço externo.
                showBubbleAfterMark()
            }
    }

    private fun markOverlay(): EtaScreenMarkOverlay =
        markOverlay ?: EtaScreenMarkOverlay(
            context = this,
            lifecycleOwner = this,
            savedStateRegistryOwner = this,
            onFinished = { showBubbleAfterMark() },
        ).also { markOverlay = it }

    private fun showBubbleAfterMark() {
        // Fim da marcação: se a tarefa acabou no meio dela, a bolha não volta
        // e o serviço encerra; se ainda devia estar visível, ela reaparece.
        evaluateVisibility()
    }

    private fun copyScreenText() {
        closePanel()
        // Interação em curso: não encerrar o serviço (e cancelar esta
        // corrotina) se a tarefa terminar enquanto o texto é extraído.
        copyInProgress = true
        scope.launch {
          try {
            if (!EtaScreenTextExtractor.isAccessibilityAvailable()) {
                toast(R.string.floating_bubble_accessibility_needed)
                return@launch
            }
            // Consulta à árvore de acessibilidade fora da thread principal.
            val text = withContext(Dispatchers.Default) {
                EtaScreenTextExtractor.extractText(selection = null, ownPackage = packageName)
            }
            if (text.isBlank()) {
                toast(R.string.floating_bubble_no_screen_text)
            } else {
                val clipboard = getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
                clipboard?.setPrimaryClip(
                    ClipData.newPlainText(
                        getString(R.string.floating_bubble_panel_title),
                        text,
                    ),
                )
                toast(R.string.floating_bubble_copied_screen_text)
            }
          } finally {
            copyInProgress = false
            evaluateVisibility()
          }
        }
        scheduleIdle()
    }

    private fun openEta() {
        closePanel()
        val intent = Intent(this, MainActivity::class.java).addFlags(
            Intent.FLAG_ACTIVITY_NEW_TASK or
                Intent.FLAG_ACTIVITY_CLEAR_TOP or
                Intent.FLAG_ACTIVITY_SINGLE_TOP,
        )
        runCatching { startActivity(intent) }
            .onFailure { failure ->
                AndroidAgentLogger.warn(
                    "Eta floating bubble open app failed: type=${failure.safeLogType()}",
                )
            }
        scheduleIdle()
    }

    private fun hideTemporarily() {
        hideBubbleWindow()
        closePanel()
        idleJob?.cancel()
        temporarilyHidden = true
        hideJob?.cancel()
        hideJob = scope.launch {
            delay(TEMP_HIDE_MS)
            temporarilyHidden = false
            // Só volta se ainda devia estar visível (no modo padrão, tarefa
            // ainda ativa e Eta em segundo plano).
            evaluateVisibility()
        }
    }

    /**
     * Desliga a bolha de vez: persiste `floatingBubbleEnabled=false` (para não
     * voltar sozinha) e para o serviço. Usado pelo toque longo, arrastar para o
     * X, botão "desligar" do painel e ação da notificação.
     */
    private fun disableAndStop() {
        if (disabling) return
        disabling = true
        idleJob?.cancel()
        hideJob?.cancel()
        snapJob?.cancel()
        cancelPendingSingleTap()
        closePanel()
        hideDismissZone()
        scope.launch {
            runCatching {
                withTimeoutOrNull(PERSIST_TIMEOUT_MS) {
                    val current = RuntimeConfigRepository.assistantOverlaySettingsFlow().first()
                    RuntimeConfigRepository.setAssistantOverlaySettings(
                        current.copy(floatingBubbleEnabled = false),
                    )
                    cacheSettings(this@EtaFloatingBubbleService, enabled = false, alwaysActive = current.floatingBubbleAlwaysActive)
                }
            }.onFailure { failure ->
                AndroidAgentLogger.warn(
                    "Eta floating bubble disable persist failed: type=${failure.safeLogType()}",
                )
            }
            stopSelf()
        }
    }

    private fun toast(resId: Int) {
        Toast.makeText(this, getString(resId), Toast.LENGTH_SHORT).show()
    }

    private fun observeSettings() {
        settingsJob?.cancel()
        settingsJob = scope.launch {
            RuntimeConfigRepository.assistantOverlaySettingsFlow().collect { settings ->
                bubbleEnabled = settings.floatingBubbleEnabled
                alwaysActive = settings.floatingBubbleAlwaysActive
                // Efeito imediato ao alternar os gestos: o detector lê
                // gesturesEnabled a cada gesto. Ao desligar com um toque
                // simples esperando a janela de duplo toque, executa o toque
                // já (ele aconteceu com os gestos ligados; só a espera deixa
                // de fazer sentido) em vez de descartá-lo.
                val gesturesWereEnabled = gesturesEnabled
                gesturesEnabled = settings.bubbleGesturesEnabled
                if (gesturesWereEnabled && !gesturesEnabled &&
                    pendingSingleTapJob?.isActive == true
                ) {
                    cancelPendingSingleTap()
                    if (!disabling && bubbleView != null) togglePanel()
                }
                cacheSettings(
                    this@EtaFloatingBubbleService,
                    enabled = settings.floatingBubbleEnabled,
                    alwaysActive = settings.floatingBubbleAlwaysActive,
                )
                refreshNotificationIfModeChanged()
                evaluateVisibility()
            }
        }
    }

    private fun startVisibilityPolling() {
        visibilityJob?.cancel()
        visibilityJob = scope.launch {
            // Polling leve a cada 500ms: lê um contador em memória, um boolean
            // de primeiro plano e a permissão de sobreposição. É o mecanismo
            // que faz a bolha aparecer ao sair do Eta no meio da tarefa, sumir
            // ao voltar e encerrar o serviço quando a tarefa termina.
            while (true) {
                evaluateVisibility()
                delay(VISIBILITY_POLL_MS)
            }
        }
    }

    private fun interactionInProgress(): Boolean =
        panelView != null || dragging || copyInProgress || markOverlay?.isShowing == true

    /**
     * Regra de visibilidade: toggle ligado, permissão de sobreposição e
     * (modo sempre ativa OU tarefa ativa com o Eta em segundo plano).
     * Fora disso a janela é removida; no modo padrão sem tarefa o serviço
     * também encerra, respeitando uma interação em curso e um breve período
     * de graça na partida (a tarefa pode ter começado antes de o contador de
     * execuções ser publicado).
     */
    private fun evaluateVisibility() {
        if (disabling || !foregroundActive) return
        val active = AgentExecutionService.hasActiveRun()
        agentRunning = active
        if (active) sawActiveRun = true
        if (active != lastActiveRun) {
            lastActiveRun = active
            if (!alwaysActive) {
                // Ocultar é limitado à tarefa atual: não vaza para a próxima
                // nem segura a bolha depois que a tarefa termina.
                hideJob?.cancel()
                temporarilyHidden = false
            }
        }
        if (externalMarkOnly) {
            // Marcação externa em curso: não encerrar nem mostrar a bolha,
            // mesmo sem tarefa, com o toggle desligado ou sem permissão
            // revogada no meio (o próprio overlay encerra a sessão).
            if (markOverlay?.isShowing == true) return
            val enabledForMark = bubbleEnabled ?: return // espera as configurações
            if (enabledForMark && (alwaysActive || active)) {
                // O serviço devia estar vivo pelas regras normais mesmo sem o
                // pedido externo: segue o fluxo comum daqui em diante.
                externalMarkOnly = false
            } else {
                // Só estava vivo para marcar: encerra já, sem período de
                // graça e sem deixar bolha/notificação residual. Uma cópia de
                // texto anterior ainda em curso termina antes (ela reavalia
                // ao concluir).
                if (interactionInProgress()) return
                closePanel()
                hideDismissZone()
                hideBubbleWindow()
                stopSelf()
                return
            }
        }
        val enabled = bubbleEnabled ?: return // configurações ainda não lidas
        if (!enabled || !Settings.canDrawOverlays(this)) {
            stopAfterInteractionOrNow()
            return
        }
        val shouldShow = alwaysActive || (active && !MainActivity.isInForeground)
        if (shouldShow) {
            pendingStopAfterInteraction = false
            if (!temporarilyHidden && markOverlay?.isShowing != true && bubbleView == null) {
                showBubble()
            }
            return
        }
        if (interactionInProgress()) {
            // Painel aberto, arrastando, copiando ou marcando área: não
            // arrancar a tela do usuário no meio da ação.
            if (!alwaysActive && !active) pendingStopAfterInteraction = true
            return
        }
        closePanel()
        hideDismissZone()
        hideBubbleWindow()
        if (!alwaysActive && !active) {
            val inStartupGrace = !sawActiveRun && !restartedWithoutIntent &&
                SystemClock.elapsedRealtime() - serviceStartedAtMs < STARTUP_GRACE_MS
            if (!inStartupGrace) stopSelf()
        }
        // Tarefa ativa com o Eta em primeiro plano: sem janela, mas o serviço
        // continua vivo para a bolha reaparecer ao sair do Eta.
    }

    private fun stopAfterInteractionOrNow() {
        if (interactionInProgress()) {
            pendingStopAfterInteraction = true
            return
        }
        closePanel()
        hideDismissZone()
        hideBubbleWindow()
        stopSelf()
    }

    private fun refreshNotificationIfModeChanged() {
        if (!foregroundActive || notificationAlwaysActive == alwaysActive) return
        notificationAlwaysActive = alwaysActive
        runCatching {
            getSystemService(NotificationManager::class.java).let { manager ->
                if (manager.areNotificationsEnabled()) {
                    manager.notify(NOTIFICATION_ID, buildNotification())
                }
            }
        }
    }

    // -------------------------------------------------------------- notificação

    private fun createNotificationChannel() {
        val manager = getSystemService(NotificationManager::class.java)
        manager.createNotificationChannel(
            NotificationChannel(
                CHANNEL_ID,
                getString(R.string.floating_bubble_notification_title),
                NotificationManager.IMPORTANCE_LOW,
            ).apply {
                setShowBadge(false)
            },
        )
    }

    private fun startForegroundSafely(): Boolean = try {
        startForeground(
            NOTIFICATION_ID,
            buildNotification(),
            ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE,
        )
        foregroundActive = true
        true
    } catch (failure: RuntimeException) {
        AndroidAgentLogger.warn(
            "Eta floating bubble foreground start failed: type=${failure.safeLogType()}",
        )
        false
    }

    private fun buildNotification(): Notification {
        val openPending = PendingIntent.getActivity(
            this,
            NOTIFICATION_ID,
            Intent(this, MainActivity::class.java).addFlags(
                Intent.FLAG_ACTIVITY_NEW_TASK or
                    Intent.FLAG_ACTIVITY_CLEAR_TOP or
                    Intent.FLAG_ACTIVITY_SINGLE_TOP,
            ),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
        val stopPending = PendingIntent.getService(
            this,
            NOTIFICATION_ID,
            Intent(this, EtaFloatingBubbleService::class.java).setAction(ACTION_STOP),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
        return Notification.Builder(this, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_notification)
            .setContentTitle(getString(R.string.floating_bubble_notification_title))
            .setContentText(
                getString(
                    if (alwaysActive) {
                        R.string.floating_bubble_notification_text_always
                    } else {
                        R.string.floating_bubble_notification_text_task
                    },
                ),
            )
            .setContentIntent(openPending)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .addAction(
                Notification.Action.Builder(
                    null,
                    getString(R.string.floating_bubble_action_stop),
                    stopPending,
                ).build(),
            )
            .build()
    }

    // ----------------------------------------------------------------- conteúdo

    @Composable
    private fun BubbleContent() {
        val alpha by animateFloatAsState(
            targetValue = if (idleDimmed) IDLE_ALPHA else 1f,
            label = "floating_bubble_alpha",
        )
        val description = stringResource(
            if (gesturesEnabled) {
                R.string.floating_bubble_gestures_content_description
            } else {
                R.string.floating_bubble_content_description
            },
        )
        Box(
            modifier = Modifier
                .size(BUBBLE_SIZE_DP.dp)
                .graphicsLayer { this.alpha = alpha }
                .clip(CircleShape)
                .background(MiuixTheme.colorScheme.surfaceContainer)
                .border(
                    width = 1.dp,
                    color = MiuixTheme.colorScheme.onSurface.copy(alpha = 0.12f),
                    shape = CircleShape,
                )
                .semantics { contentDescription = description }
                .pointerInput(Unit) { awaitPointerEventScope { detectBubbleGestures() } },
            contentAlignment = Alignment.Center,
        ) {
            Icon(
                painter = rememberSymbolPainter(MiuixIcons.Symbol.Ai),
                contentDescription = null,
                modifier = Modifier.size(26.dp),
                tint = MiuixTheme.colorScheme.primary,
            )
            // Ponto de status: primary quando o agente está executando algo.
            Box(
                modifier = Modifier
                    .align(Alignment.TopEnd)
                    .padding(top = 9.dp, end = 9.dp)
                    .size(10.dp)
                    .clip(CircleShape)
                    .background(
                        if (agentRunning) {
                            MiuixTheme.colorScheme.primary
                        } else {
                            MiuixTheme.colorScheme.onSurfaceVariantSummary.copy(alpha = 0.45f)
                        },
                    )
                    .border(
                        width = 1.5.dp,
                        color = MiuixTheme.colorScheme.surfaceContainer,
                        shape = CircleShape,
                    ),
            )
        }
    }

    @Composable
    private fun PanelContent() {
        Column(
            modifier = Modifier
                .width(PANEL_WIDTH_DP.dp)
                .clip(RoundedCornerShape(20.dp))
                .background(MiuixTheme.colorScheme.surfaceContainer)
                .border(
                    width = 1.dp,
                    color = MiuixTheme.colorScheme.onSurface.copy(alpha = 0.10f),
                    shape = RoundedCornerShape(20.dp),
                )
                .padding(12.dp),
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    text = stringResource(R.string.floating_bubble_panel_title),
                    color = MiuixTheme.colorScheme.onSurface,
                    fontSize = 15.sp,
                    fontWeight = FontWeight.Medium,
                    modifier = Modifier.weight(1f),
                )
                IconButton(onClick = { closePanel() }) {
                    Icon(
                        painter = rememberSymbolPainter(MiuixIcons.Symbol.Close1),
                        contentDescription = stringResource(R.string.action_close),
                        modifier = Modifier.size(18.dp),
                        tint = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                    )
                }
            }
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier.padding(horizontal = 4.dp),
            ) {
                Box(
                    modifier = Modifier
                        .size(8.dp)
                        .clip(CircleShape)
                        .background(
                            if (agentRunning) {
                                MiuixTheme.colorScheme.primary
                            } else {
                                MiuixTheme.colorScheme.onSurfaceVariantSummary.copy(alpha = 0.45f)
                            },
                        ),
                )
                Spacer(Modifier.width(8.dp))
                Text(
                    text = stringResource(
                        if (agentRunning) {
                            R.string.floating_bubble_status_running
                        } else {
                            R.string.floating_bubble_status_idle
                        },
                    ),
                    color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                    fontSize = 12.sp,
                )
            }
            Spacer(Modifier.height(8.dp))
            PanelAction(
                icon = MiuixIcons.Symbol.Ai,
                labelRes = R.string.floating_bubble_action_ask,
                tint = MiuixTheme.colorScheme.primary,
                textColor = MiuixTheme.colorScheme.onSurface,
                onClick = { askEta() },
            )
            PanelAction(
                icon = MiuixIcons.Symbol.Scan,
                labelRes = R.string.floating_bubble_action_mark_area,
                tint = MiuixTheme.colorScheme.primary,
                textColor = MiuixTheme.colorScheme.onSurface,
                onClick = { markArea() },
            )
            PanelAction(
                icon = MiuixIcons.Symbol.Copy,
                labelRes = R.string.floating_bubble_action_copy_screen_text,
                tint = MiuixTheme.colorScheme.primary,
                textColor = MiuixTheme.colorScheme.onSurface,
                onClick = { copyScreenText() },
            )
            PanelAction(
                icon = MiuixIcons.Symbol.Show,
                labelRes = R.string.floating_bubble_action_open_eta,
                tint = MiuixTheme.colorScheme.primary,
                textColor = MiuixTheme.colorScheme.onSurface,
                onClick = { openEta() },
            )
            PanelAction(
                icon = MiuixIcons.Symbol.Hide,
                labelRes = R.string.floating_bubble_action_hide,
                tint = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                textColor = MiuixTheme.colorScheme.onSurface,
                onClick = { hideTemporarily() },
            )
            PanelAction(
                icon = MiuixIcons.Symbol.Close1,
                labelRes = R.string.floating_bubble_action_disable,
                tint = MiuixTheme.colorScheme.error,
                textColor = MiuixTheme.colorScheme.error,
                onClick = { disableAndStop() },
            )
        }
    }

    @Composable
    private fun PanelAction(
        icon: VariableSymbol,
        labelRes: Int,
        tint: Color,
        textColor: Color,
        onClick: () -> Unit,
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(12.dp))
                .clickable { onClick() }
                .padding(horizontal = 10.dp, vertical = 11.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Icon(
                painter = rememberSymbolPainter(icon),
                contentDescription = null,
                modifier = Modifier.size(20.dp),
                tint = tint,
            )
            Spacer(Modifier.width(12.dp))
            Text(
                text = stringResource(labelRes),
                color = textColor,
                fontSize = 14.sp,
            )
        }
    }

    @Composable
    private fun DismissZoneContent() {
        Column(
            modifier = Modifier
                .width(DISMISS_ZONE_WIDTH_DP.dp)
                .height(DISMISS_ZONE_HEIGHT_DP.dp)
                .clip(RoundedCornerShape(20.dp))
                .background(MiuixTheme.colorScheme.surfaceContainer.copy(alpha = 0.95f))
                .border(
                    width = 1.dp,
                    color = if (dragOverDismiss) {
                        MiuixTheme.colorScheme.error
                    } else {
                        MiuixTheme.colorScheme.onSurface.copy(alpha = 0.10f)
                    },
                    shape = RoundedCornerShape(20.dp),
                )
                .padding(10.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.Center,
        ) {
            Box(
                modifier = Modifier
                    .size(52.dp)
                    .clip(CircleShape)
                    .background(
                        if (dragOverDismiss) {
                            MiuixTheme.colorScheme.error
                        } else {
                            MiuixTheme.colorScheme.surfaceContainer
                        },
                    )
                    .border(
                        width = 1.dp,
                        color = MiuixTheme.colorScheme.error.copy(alpha = 0.6f),
                        shape = CircleShape,
                    ),
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    painter = rememberSymbolPainter(MiuixIcons.Symbol.Close1),
                    contentDescription = null,
                    modifier = Modifier.size(24.dp),
                    tint = if (dragOverDismiss) {
                        MiuixTheme.colorScheme.surfaceContainer
                    } else {
                        MiuixTheme.colorScheme.error
                    },
                )
            }
            Spacer(Modifier.height(6.dp))
            Text(
                text = stringResource(R.string.floating_bubble_drag_to_close),
                color = MiuixTheme.colorScheme.onSurface,
                fontSize = 12.sp,
            )
        }
    }

    private enum class BubbleSide { LEFT, RIGHT }

    companion object {
        const val ACTION_STOP = "io.github.mangi.eta.agent.overlay.action.STOP_FLOATING_BUBBLE"
        private const val ACTION_START = "io.github.mangi.eta.agent.overlay.action.START_FLOATING_BUBBLE"
        private const val ACTION_MARK_AREA =
            "io.github.mangi.eta.agent.overlay.action.MARK_AREA_FLOATING_BUBBLE"

        private const val CHANNEL_ID = "eta_floating_bubble"
        private const val NOTIFICATION_ID = 21_990
        private const val PREFS_NAME = "eta_floating_bubble"
        private const val KEY_X = "x"
        private const val KEY_Y = "y"
        private const val KEY_SIDE = "side"
        private const val KEY_ENABLED = "enabled"
        private const val KEY_ALWAYS_ACTIVE = "always_active"
        private const val SIDE_LEFT = "left"
        private const val SIDE_RIGHT = "right"

        private const val BUBBLE_SIZE_DP = 56
        private const val PANEL_WIDTH_DP = 260
        private const val EDGE_MARGIN_DP = 4
        private const val TUCK_DP = 24
        private const val DISMISS_ZONE_WIDTH_DP = 180
        private const val DISMISS_ZONE_HEIGHT_DP = 110
        private const val DISMISS_ZONE_BOTTOM_MARGIN_DP = 28
        private const val DISMISS_RADIUS_DP = 110
        private const val IDLE_ALPHA = 0.55f
        private const val IDLE_DELAY_MS = 4_000L
        private const val TEMP_HIDE_MS = 20_000L
        private const val VISIBILITY_POLL_MS = 500L
        private const val STARTUP_GRACE_MS = 5_000L
        private const val PERSIST_TIMEOUT_MS = 3_000L

        // Gestos extras (só com bubbleGesturesEnabled): janela do toque duplo
        // e limiares do fling horizontal curto. O toque simples espera esta
        // janela antes de alternar o painel.
        private const val DOUBLE_TAP_WINDOW_MS = 300L
        private const val FLING_MAX_DURATION_MS = 300L
        private const val FLING_MIN_DX_DP = 28
        private const val FLING_MAX_DX_DP = 80
        private const val FLING_MAX_DY_DP = 28
        private const val FLING_MIN_VELOCITY_DP_PER_MS = 0.20f

        @Volatile
        private var instance: EtaFloatingBubbleService? = null

        fun start(context: Context): Boolean = try {
            context.applicationContext.startForegroundService(
                Intent(context.applicationContext, EtaFloatingBubbleService::class.java)
                    .setAction(ACTION_START),
            )
            true
        } catch (failure: RuntimeException) {
            AndroidAgentLogger.warn(
                "Eta floating bubble start rejected: type=${failure.safeLogType()}",
            )
            false
        }

        /**
         * Entrada externa para a marcação de área (tile/widget): abre direto
         * a marcação, mesmo se a bolha estiver oculta, sem tarefa em segundo
         * plano ou com o toggle da bolha desligado. Sobe o serviço em
         * primeiro plano só para isso; ao concluir ou cancelar a marcação, o
         * serviço encerra se não devia estar vivo pelas regras normais dos
         * modos (bolha ligada e sempre ativa ou tarefa ativa), sem deixar
         * bolha nem notificação residual. Se a marcação já estiver aberta,
         * o pedido é ignorado.
         *
         * Sem a permissão de sobreposição não inicia o serviço: abre a tela
         * do sistema para concedê-la ao Eta, pois o pedido parte de uma ação
         * explícita do usuário (tile/widget).
         */
        fun requestScreenMark(context: Context) {
            val appContext = context.applicationContext
            if (!Settings.canDrawOverlays(appContext)) {
                runCatching {
                    appContext.startActivity(
                        Intent(
                            Settings.ACTION_MANAGE_OVERLAY_PERMISSION,
                            Uri.parse("package:${appContext.packageName}"),
                        ).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
                    )
                }.onFailure { failure ->
                    AndroidAgentLogger.warn(
                        "Eta floating bubble overlay settings open failed: " +
                            "type=${failure.safeLogType()}",
                    )
                }
                return
            }
            try {
                appContext.startForegroundService(
                    Intent(appContext, EtaFloatingBubbleService::class.java)
                        .setAction(ACTION_MARK_AREA),
                )
            } catch (failure: RuntimeException) {
                AndroidAgentLogger.warn(
                    "Eta floating bubble mark area start rejected: " +
                        "type=${failure.safeLogType()}",
                )
            }
        }

        /**
         * Espelho síncrono das configurações em SharedPreferences, para o
         * início de uma tarefa decidir na hora se deve subir o serviço sem
         * esperar o DataStore (e sem subir serviço/notificação à toa quando
         * a bolha está desligada). A fonte da verdade continua sendo o
         * DataStore; o serviço e a tela de configurações atualizam o espelho.
         */
        fun cacheSettings(context: Context, enabled: Boolean, alwaysActive: Boolean) {
            context.applicationContext
                .getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
                .edit()
                .putBoolean(KEY_ENABLED, enabled)
                .putBoolean(KEY_ALWAYS_ACTIVE, alwaysActive)
                .apply()
        }

        /**
         * Chamado por [AgentExecutionService] quando a contagem de tarefas
         * ativas sai de zero. Só sobe o serviço se a bolha estiver ligada e
         * com permissão de sobreposição; no modo sempre ativa ele já deveria
         * estar rodando, e o start apenas reavalia a visibilidade.
         */
        fun onAgentRunStarted(context: Context) {
            val appContext = context.applicationContext
            if (!Settings.canDrawOverlays(appContext)) return
            val prefs = appContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            if (prefs.contains(KEY_ENABLED)) {
                if (prefs.getBoolean(KEY_ENABLED, false)) start(appContext)
                return
            }
            // Espelho ainda não gravado (ex.: bolha ligada antes desta
            // versão): confirma no DataStore antes de subir o serviço.
            CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate).launch {
                val settings = runCatching {
                    RuntimeConfigRepository.assistantOverlaySettingsFlow().first()
                }.getOrNull() ?: return@launch
                cacheSettings(appContext, settings.floatingBubbleEnabled, settings.floatingBubbleAlwaysActive)
                if (settings.floatingBubbleEnabled && Settings.canDrawOverlays(appContext)) {
                    start(appContext)
                }
            }
        }

        /** Última tarefa terminou: reavalia já; o polling é a rede de segurança. */
        fun onAgentRunEnded() {
            instance?.evaluateVisibility()
        }

        /**
         * Toggle ou modo mudou nas configurações: aplica na hora. Se o
         * serviço está rodando, ele reavalia (mostra, esconde ou encerra,
         * respeitando interação em curso); se não está e o novo estado pede
         * bolha (sempre ativa ou tarefa em andamento), sobe o serviço.
         */
        fun refresh(context: Context) {
            val current = instance
            if (current != null) {
                current.evaluateVisibility()
                return
            }
            val prefs = context.applicationContext
                .getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            val enabled = prefs.getBoolean(KEY_ENABLED, false)
            val always = prefs.getBoolean(KEY_ALWAYS_ACTIVE, false)
            if (enabled && (always || AgentExecutionService.hasActiveRun()) &&
                Settings.canDrawOverlays(context)
            ) {
                start(context)
            }
        }

        /** Para o serviço sem mexer na configuração (quem chama gerencia o toggle). */
        fun stop(context: Context) {
            runCatching {
                context.applicationContext.stopService(
                    Intent(context.applicationContext, EtaFloatingBubbleService::class.java),
                )
            }
        }

        fun isRunning(): Boolean = instance != null
    }
}
