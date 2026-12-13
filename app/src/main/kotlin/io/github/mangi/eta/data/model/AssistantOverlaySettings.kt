package io.github.mangi.eta.data.model

import kotlinx.serialization.Serializable

/**
 * 全局对话浮窗助手（电源键 / 系统助手唤起）的模型与思考等级配置。
 *
 * [modelId] 为空表示跟随当前主模型；指定具体 [Model.id] 且对应服务商与模型仍启用时，
 * 浮窗助手优先使用该模型运行。[reasoningEffort] 为空表示跟随默认思考配置。
 *
 * [floatingBubbleEnabled] liga a bolha flutuante do Eta sobre outros apps;
 * desligado por padrão e ausente no JSON antigo. Por padrão a bolha só
 * aparece enquanto uma tarefa do agente está ativa e o Eta está em segundo
 * plano; [floatingBubbleAlwaysActive] (também desligado por padrão) mantém
 * a bolha sempre presente enquanto o toggle principal estiver ligado.
 *
 * Recursos novos (todos ligados por padrão e ausentes no JSON antigo):
 * [ocrEnabled] OCR offline da área marcada; [screenTranslateEnabled]
 * traduzir a tela/área marcada; [bubbleGesturesEnabled] gestos da bolha
 * (toque duplo marca área, deslizar rápido abre/fecha o painel);
 * [quickSettingsTileEnabled] tile nas configurações rápidas;
 * [homeWidgetEnabled] widget na tela inicial; [batterySaverEnabled]
 * adia tarefas agendadas quando a bateria está em ou abaixo de
 * [batterySaverThresholdPercent] (percentual) e o aparelho não está
 * carregando.
 */
@Serializable
internal data class AssistantOverlaySettings(
    val modelId: String? = null,
    val reasoningEffort: String? = null,
    val floatingBubbleEnabled: Boolean = false,
    val floatingBubbleAlwaysActive: Boolean = false,
    val ocrEnabled: Boolean = true,
    val screenTranslateEnabled: Boolean = true,
    val bubbleGesturesEnabled: Boolean = true,
    val quickSettingsTileEnabled: Boolean = true,
    val homeWidgetEnabled: Boolean = true,
    val batterySaverEnabled: Boolean = true,
    val batterySaverThresholdPercent: Int = 20,
) {
    val resolvedReasoningEffort: ReasoningEffort?
        get() = ReasoningEffort.fromWireValue(reasoningEffort)
}
