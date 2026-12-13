package io.github.mangi.eta.ui.screens.settings

import android.content.Intent
import android.net.Uri
import android.provider.Settings
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.dp
import io.github.mangi.eta.EtaApp
import io.github.mangi.eta.R
import io.github.mangi.eta.agent.overlay.EtaFeatureComponents
import io.github.mangi.eta.agent.overlay.EtaFloatingBubbleService
import io.github.mangi.eta.data.model.AssistantOverlaySettings
import io.github.mangi.eta.data.model.ReasoningEffort
import io.github.mangi.eta.data.model.enabledModel
import io.github.mangi.eta.data.repository.ProviderRepository
import io.github.mangi.eta.data.repository.RuntimeConfigRepository
import io.github.mangi.eta.ui.components.FooterHint
import io.github.mangi.eta.ui.components.OptionalModelPickerContent
import io.github.mangi.eta.ui.components.ScaffoldPage
import io.github.mangi.eta.ui.components.currentGlassOverlayBackdrop
import io.github.mangi.eta.ui.model.AgentModelPickerProjector
import kotlinx.coroutines.launch
import top.yukonga.miuix.kmp.basic.BasicComponent
import top.yukonga.miuix.kmp.basic.Card
import top.yukonga.miuix.kmp.basic.SmallTitle
import top.yukonga.miuix.kmp.glass.GlassBottomSheet
import top.yukonga.miuix.kmp.glass.GlassDropdownPreference
import top.yukonga.miuix.kmp.preference.ArrowPreference
import top.yukonga.miuix.kmp.preference.SwitchPreference

@Composable
internal fun AssistantOverlaySettingsScreen(
    onBack: () -> Unit,
) {
    val scope = rememberCoroutineScope()
    val providers by ProviderRepository.providersFlow().collectAsStateWithLifecycle(initialValue = emptyList())
    val primaryProviderId by RuntimeConfigRepository.selectedProviderIdFlow().collectAsStateWithLifecycle(initialValue = null)
    val primaryModelId by RuntimeConfigRepository.selectedModelIdFlow().collectAsStateWithLifecycle(initialValue = null)
    val overlaySettings by RuntimeConfigRepository.assistantOverlaySettingsFlow()
        .collectAsStateWithLifecycle(initialValue = AssistantOverlaySettings())

    LaunchedEffect(Unit) {
        RuntimeConfigRepository.ensureDefaults(EtaApp.serviceInstance)
    }

    val context = LocalContext.current
    var canDrawOverlays by remember { mutableStateOf(Settings.canDrawOverlays(context)) }
    val openOverlayPermissionSettings: () -> Unit = {
        runCatching {
            context.startActivity(
                Intent(
                    Settings.ACTION_MANAGE_OVERLAY_PERMISSION,
                    Uri.parse("package:${context.packageName}"),
                ),
            )
        }
    }

    // Ao voltar da tela de permissão (ou de qualquer pausa), reavalia a
    // permissão de sobreposição.
    val lifecycleOwner = LocalLifecycleOwner.current
    DisposableEffect(lifecycleOwner, context) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) {
                canDrawOverlays = Settings.canDrawOverlays(context)
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    // Mantém o espelho síncrono das configurações da bolha atualizado e, se
    // o serviço deveria estar rodando (modo sempre ativa, ou tarefa ativa no
    // modo padrão) mas não está, sobe ele. Abrir esta tela NÃO mostra a
    // bolha no modo padrão sem tarefa: ela só aparece na próxima tarefa em
    // segundo plano.
    LaunchedEffect(
        overlaySettings.floatingBubbleEnabled,
        overlaySettings.floatingBubbleAlwaysActive,
        canDrawOverlays,
    ) {
        EtaFloatingBubbleService.cacheSettings(
            context,
            enabled = overlaySettings.floatingBubbleEnabled,
            alwaysActive = overlaySettings.floatingBubbleAlwaysActive,
        )
        if (canDrawOverlays && !EtaFloatingBubbleService.isRunning()) {
            EtaFloatingBubbleService.refresh(context)
        }
    }

    val onFloatingBubbleChange: (Boolean) -> Unit = { enabled ->
        if (enabled) {
            if (!Settings.canDrawOverlays(context)) {
                // Sem permissão de sobreposição não liga ainda: abre a tela do
                // sistema e o usuário liga de novo ao voltar.
                canDrawOverlays = false
                openOverlayPermissionSettings()
            } else {
                canDrawOverlays = true
                scope.launch {
                    RuntimeConfigRepository.setAssistantOverlaySettings(
                        overlaySettings.copy(floatingBubbleEnabled = true),
                    )
                }
                EtaFloatingBubbleService.cacheSettings(
                    context,
                    enabled = true,
                    alwaysActive = overlaySettings.floatingBubbleAlwaysActive,
                )
                // Só sobe o serviço agora se o modo for sempre ativa ou já
                // houver tarefa ativa; no modo padrão sem tarefa, a bolha
                // aparece sozinha quando a próxima tarefa rodar em segundo
                // plano.
                EtaFloatingBubbleService.refresh(context)
            }
        } else {
            scope.launch {
                RuntimeConfigRepository.setAssistantOverlaySettings(
                    overlaySettings.copy(floatingBubbleEnabled = false),
                )
            }
            EtaFloatingBubbleService.cacheSettings(
                context,
                enabled = false,
                alwaysActive = overlaySettings.floatingBubbleAlwaysActive,
            )
            EtaFloatingBubbleService.stop(context)
        }
    }

    val onFloatingBubbleAlwaysActiveChange: (Boolean) -> Unit = { alwaysActive ->
        if (alwaysActive && !Settings.canDrawOverlays(context)) {
            canDrawOverlays = false
            openOverlayPermissionSettings()
        } else {
            if (alwaysActive) canDrawOverlays = true
            scope.launch {
                RuntimeConfigRepository.setAssistantOverlaySettings(
                    overlaySettings.copy(floatingBubbleAlwaysActive = alwaysActive),
                )
            }
            EtaFloatingBubbleService.cacheSettings(
                context,
                enabled = overlaySettings.floatingBubbleEnabled,
                alwaysActive = alwaysActive,
            )
            // Aplica na hora: ligar mostra a bolha imediatamente; desligar
            // volta à regra só-durante-tarefa (some/encerra se não houver
            // tarefa ativa em segundo plano).
            EtaFloatingBubbleService.refresh(context)
        }
    }

    // Recursos novos: cada toggle persiste na hora. Tile e widget também
    // ligam/desligam o componente do sistema imediatamente, para o efeito
    // não depender de reabrir o app.
    val onOcrChange: (Boolean) -> Unit = { enabled ->
        scope.launch {
            RuntimeConfigRepository.setAssistantOverlaySettings(
                overlaySettings.copy(ocrEnabled = enabled),
            )
        }
    }
    val onScreenTranslateChange: (Boolean) -> Unit = { enabled ->
        scope.launch {
            RuntimeConfigRepository.setAssistantOverlaySettings(
                overlaySettings.copy(screenTranslateEnabled = enabled),
            )
        }
    }
    val onBubbleGesturesChange: (Boolean) -> Unit = { enabled ->
        scope.launch {
            RuntimeConfigRepository.setAssistantOverlaySettings(
                overlaySettings.copy(bubbleGesturesEnabled = enabled),
            )
        }
    }
    val onQuickSettingsTileChange: (Boolean) -> Unit = { enabled ->
        scope.launch {
            RuntimeConfigRepository.setAssistantOverlaySettings(
                overlaySettings.copy(quickSettingsTileEnabled = enabled),
            )
        }
        EtaFeatureComponents.setTileEnabled(context, enabled)
    }
    val onHomeWidgetChange: (Boolean) -> Unit = { enabled ->
        scope.launch {
            RuntimeConfigRepository.setAssistantOverlaySettings(
                overlaySettings.copy(homeWidgetEnabled = enabled),
            )
        }
        EtaFeatureComponents.setWidgetEnabled(context, enabled)
    }
    val onBatterySaverChange: (Boolean) -> Unit = { enabled ->
        scope.launch {
            RuntimeConfigRepository.setAssistantOverlaySettings(
                overlaySettings.copy(batterySaverEnabled = enabled),
            )
        }
    }
    val batteryThresholdOptions = listOf(15, 20, 30)
    val batteryThresholdLabels = batteryThresholdOptions.map { percent ->
        stringResource(R.string.features_settings_battery_threshold_option, percent)
    }
    val selectedBatteryThresholdIndex = batteryThresholdOptions
        .indexOf(overlaySettings.batterySaverThresholdPercent)
        .takeIf { it >= 0 } ?: batteryThresholdOptions.indexOf(20)
    val onBatteryThresholdChange: (Int) -> Unit = { index ->
        batteryThresholdOptions.getOrNull(index)?.let { percent ->
            scope.launch {
                RuntimeConfigRepository.setAssistantOverlaySettings(
                    overlaySettings.copy(batterySaverThresholdPercent = percent),
                )
            }
        }
    }

    val pickerState = remember(providers, primaryProviderId, primaryModelId) {
        AgentModelPickerProjector.project(providers, primaryProviderId, primaryModelId)
    }
    val resolvedCustom = remember(providers, overlaySettings.modelId) {
        overlaySettings.modelId?.takeIf { it.isNotBlank() }?.let { id ->
            providers.enabledModel(id)
        }
    }
    val primaryModelName = pickerState.selectedModel?.displayName
    val followTitle = stringResource(R.string.assistant_overlay_settings_follow_primary)
    val followSubtitle = primaryModelName?.let {
        stringResource(R.string.assistant_overlay_settings_follow_primary_with_name, it)
    } ?: stringResource(R.string.assistant_overlay_settings_follow_primary_hint)
    val modelSummary = when {
        resolvedCustom != null -> "${resolvedCustom.provider.name} / ${resolvedCustom.model.displayName}"
        !primaryModelName.isNullOrBlank() ->
            stringResource(R.string.assistant_overlay_settings_follow_primary_with_name, primaryModelName)
        else -> followTitle
    }

    val effectiveCapabilities = remember(providers, resolvedCustom, primaryModelId) {
        val target = resolvedCustom ?: providers.enabledModel(primaryModelId)
        target?.let { (provider, model) ->
            RuntimeConfigRepository.reasoningCapabilities(provider, model)
        }
    }
    val effortOptions = remember(effectiveCapabilities) {
        val efforts = effectiveCapabilities?.selectableEfforts.orEmpty()
        listOf<ReasoningEffort?>(null) + efforts
    }
    val followDefaultLabel = stringResource(R.string.assistant_overlay_settings_reasoning_follow_default)
    val providerDefaultLabel = stringResource(R.string.conversation_title_settings_reasoning_provider_default)
    val effortLabels = remember(effortOptions, followDefaultLabel, providerDefaultLabel) {
        effortOptions.map { effort ->
            when (effort) {
                null -> followDefaultLabel
                ReasoningEffort.DEFAULT -> providerDefaultLabel
                else -> effort.displayName
            }
        }
    }
    val selectedEffortIndex = remember(effortOptions, overlaySettings.reasoningEffort) {
        val current = overlaySettings.resolvedReasoningEffort
        effortOptions.indexOf(current).takeIf { it >= 0 } ?: 0
    }

    var showModelSheet by remember { mutableStateOf(false) }

    val onSelectModel: (String?) -> Unit = { modelId ->
        showModelSheet = false
        val nextTarget = modelId?.let { providers.enabledModel(it) } ?: providers.enabledModel(primaryModelId)
        val nextCapabilities = nextTarget?.let { (provider, model) ->
            RuntimeConfigRepository.reasoningCapabilities(provider, model)
        }
        val currentEffort = overlaySettings.resolvedReasoningEffort
        val keepEffort = currentEffort != null &&
            nextCapabilities?.selectableEfforts?.contains(currentEffort) == true
        scope.launch {
            RuntimeConfigRepository.setAssistantOverlaySettings(
                overlaySettings.copy(
                    modelId = modelId,
                    reasoningEffort = if (keepEffort) currentEffort.wireValue else null,
                ),
            )
        }
    }
    val onEffortChange: (Int) -> Unit = { index ->
        val chosen = effortOptions.getOrNull(index)
        scope.launch {
            RuntimeConfigRepository.setAssistantOverlaySettings(
                overlaySettings.copy(reasoningEffort = chosen?.wireValue),
            )
        }
    }

    val pageTitle = stringResource(R.string.assistant_overlay_settings_title)
    val groupTitle = stringResource(R.string.assistant_overlay_settings_group)
    val modelTitle = stringResource(R.string.assistant_overlay_settings_model)
    val effortTitle = stringResource(R.string.conversation_title_settings_reasoning_effort)
    val unsupportedSummary = stringResource(R.string.conversation_title_settings_reasoning_unsupported)
    val noteText = stringResource(R.string.assistant_overlay_settings_note)
    val bubbleTitle = stringResource(R.string.floating_bubble_settings_title)
    val bubbleSummary = stringResource(R.string.floating_bubble_settings_summary)
    val bubblePermissionText = stringResource(R.string.floating_bubble_settings_overlay_permission)
    val bubbleNoteText = stringResource(R.string.floating_bubble_settings_note)
    val bubbleAlwaysTitle = stringResource(R.string.floating_bubble_settings_always_title)
    val bubbleAlwaysSummary = stringResource(R.string.floating_bubble_settings_always_summary)
    val featuresTitle = stringResource(R.string.features_settings_title)
    val ocrTitle = stringResource(R.string.features_settings_ocr_title)
    val ocrSummary = stringResource(R.string.features_settings_ocr_summary)
    val translateTitle = stringResource(R.string.features_settings_translate_title)
    val translateSummary = stringResource(R.string.features_settings_translate_summary)
    val gesturesTitle = stringResource(R.string.features_settings_gestures_title)
    val gesturesSummary = stringResource(R.string.features_settings_gestures_summary)
    val tileTitle = stringResource(R.string.features_settings_tile_title)
    val tileSummary = stringResource(R.string.features_settings_tile_summary)
    val widgetTitle = stringResource(R.string.features_settings_widget_title)
    val widgetSummary = stringResource(R.string.features_settings_widget_summary)
    val batteryTitle = stringResource(R.string.features_settings_battery_title)
    val batterySummary = stringResource(R.string.features_settings_battery_summary)
    val batteryThresholdTitle = stringResource(R.string.features_settings_battery_threshold_title)
    val batteryThresholdSummary = stringResource(R.string.features_settings_battery_threshold_summary)
    val featuresNoteText = stringResource(R.string.features_settings_note)

    ScaffoldPage(
        title = pageTitle,
        onBack = onBack,
        overlay = {
            GlassBottomSheet(
                show = showModelSheet,
                backdrop = currentGlassOverlayBackdrop(),
                progressiveBlur = false,
                title = modelTitle,
                onDismissRequest = { showModelSheet = false },
                insideMargin = DpSize(0.dp, 0.dp),
            ) { _ ->
                OptionalModelPickerContent(
                    pickerState = pickerState,
                    selectedSecondaryModelId = resolvedCustom?.model?.id,
                    followTitle = followTitle,
                    followSubtitle = followSubtitle,
                    onSelectModel = onSelectModel,
                )
            }
        },
    ) {
        item(key = "assistant_overlay_settings_group") {
            SmallTitle(groupTitle)
            Card(
                modifier = Modifier
                    .padding(horizontal = 12.dp)
                    .padding(bottom = 12.dp),
            ) {
                ArrowPreference(
                    title = modelTitle,
                    summary = modelSummary,
                    onClick = { showModelSheet = true },
                )
                if (effortOptions.size > 1) {
                    GlassDropdownPreference(
                        title = effortTitle,
                        items = effortLabels,
                        selectedIndex = selectedEffortIndex,
                        backdrop = currentGlassOverlayBackdrop(),
                        onSelectedIndexChange = onEffortChange,
                    )
                } else {
                    BasicComponent(
                        title = effortTitle,
                        summary = unsupportedSummary,
                        enabled = false,
                    )
                }
            }
            FooterHint(text = noteText)
        }
        item(key = "floating_bubble_settings_group") {
            SmallTitle(bubbleTitle)
            Card(
                modifier = Modifier
                    .padding(horizontal = 12.dp)
                    .padding(bottom = 12.dp),
            ) {
                SwitchPreference(
                    title = bubbleTitle,
                    summary = bubbleSummary,
                    checked = overlaySettings.floatingBubbleEnabled,
                    onCheckedChange = onFloatingBubbleChange,
                )
                SwitchPreference(
                    title = bubbleAlwaysTitle,
                    summary = bubbleAlwaysSummary,
                    checked = overlaySettings.floatingBubbleAlwaysActive,
                    enabled = overlaySettings.floatingBubbleEnabled,
                    onCheckedChange = onFloatingBubbleAlwaysActiveChange,
                )
                if (!canDrawOverlays) {
                    ArrowPreference(
                        title = bubblePermissionText,
                        onClick = openOverlayPermissionSettings,
                    )
                }
            }
            FooterHint(text = bubbleNoteText)
        }
        item(key = "features_settings_group") {
            SmallTitle(featuresTitle)
            Card(
                modifier = Modifier
                    .padding(horizontal = 12.dp)
                    .padding(bottom = 12.dp),
            ) {
                SwitchPreference(
                    title = ocrTitle,
                    summary = ocrSummary,
                    checked = overlaySettings.ocrEnabled,
                    onCheckedChange = onOcrChange,
                )
                SwitchPreference(
                    title = translateTitle,
                    summary = translateSummary,
                    checked = overlaySettings.screenTranslateEnabled,
                    onCheckedChange = onScreenTranslateChange,
                )
                SwitchPreference(
                    title = gesturesTitle,
                    summary = gesturesSummary,
                    checked = overlaySettings.bubbleGesturesEnabled,
                    enabled = overlaySettings.floatingBubbleEnabled,
                    onCheckedChange = onBubbleGesturesChange,
                )
                SwitchPreference(
                    title = tileTitle,
                    summary = tileSummary,
                    checked = overlaySettings.quickSettingsTileEnabled,
                    onCheckedChange = onQuickSettingsTileChange,
                )
                SwitchPreference(
                    title = widgetTitle,
                    summary = widgetSummary,
                    checked = overlaySettings.homeWidgetEnabled,
                    onCheckedChange = onHomeWidgetChange,
                )
                SwitchPreference(
                    title = batteryTitle,
                    summary = batterySummary,
                    checked = overlaySettings.batterySaverEnabled,
                    onCheckedChange = onBatterySaverChange,
                )
                if (overlaySettings.batterySaverEnabled) {
                    GlassDropdownPreference(
                        title = batteryThresholdTitle,
                        summary = batteryThresholdSummary,
                        items = batteryThresholdLabels,
                        selectedIndex = selectedBatteryThresholdIndex,
                        backdrop = currentGlassOverlayBackdrop(),
                        onSelectedIndexChange = onBatteryThresholdChange,
                    )
                }
            }
            FooterHint(text = featuresNoteText)
        }
    }
}
