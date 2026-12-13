package io.github.mangi.eta.agent.overlay

import android.app.PendingIntent
import android.graphics.drawable.Icon
import android.provider.Settings
import android.service.quicksettings.Tile
import android.service.quicksettings.TileService
import io.github.mangi.eta.R
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch

/**
 * Tile das configurações rápidas que liga/desliga a bolha flutuante do Eta.
 *
 * O estado reflete `floatingBubbleEnabled` (lido em [onStartListening] e
 * após cada toque): ACTIVE quando a bolha está ligada e com permissão de
 * sobreposição; INACTIVE quando desligada ou sem a permissão (o subtítulo
 * explica). Tocar sem a permissão de sobreposição não liga nada: abre o
 * Eta para o usuário conceder a permissão nas configurações do assistente
 * flutuante (a MainActivity não tem destino direto para essa tela, então
 * abre o app). Com a permissão, alterna e persiste via
 * [EtaFeatureComponents.toggleFloatingBubble], o mesmo padrão da tela de
 * configurações.
 *
 * O tile só aparece na cortina depois que o usuário o adiciona manualmente
 * na edição dos tiles; desabilitar o componente em
 * [EtaFeatureComponents.setTileEnabled] o remove de lá.
 */
internal class EtaQuickSettingsTileService : TileService() {

    override fun onTileAdded() {
        super.onTileAdded()
        refreshTileState()
    }

    override fun onStartListening() {
        super.onStartListening()
        refreshTileState()
    }

    override fun onClick() {
        super.onClick()
        if (isLocked) {
            unlockAndRun { handleClick() }
        } else {
            handleClick()
        }
    }

    private fun handleClick() {
        CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate).launch {
            when (EtaFeatureComponents.toggleFloatingBubble(this@EtaQuickSettingsTileService)) {
                EtaBubbleToggleResult.NEEDS_OVERLAY_PERMISSION -> {
                    updateTile(enabled = false)
                    openEtaAppAndCollapse()
                }
                EtaBubbleToggleResult.TURNED_ON -> updateTile(enabled = true)
                EtaBubbleToggleResult.TURNED_OFF -> updateTile(enabled = false)
                EtaBubbleToggleResult.FAILED -> refreshTileState()
            }
        }
    }

    private fun refreshTileState() {
        CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate).launch {
            EtaFeatureComponents.floatingBubbleEnabled()?.let { enabled ->
                updateTile(enabled)
            }
        }
    }

    private fun updateTile(enabled: Boolean) {
        val tile = qsTile ?: return
        val canDrawOverlays = Settings.canDrawOverlays(this)
        tile.label = getString(R.string.quick_settings_tile_label)
        tile.subtitle = getString(
            when {
                !canDrawOverlays -> R.string.quick_settings_tile_subtitle_permission_needed
                enabled -> R.string.quick_settings_tile_subtitle_on
                else -> R.string.quick_settings_tile_subtitle_off
            },
        )
        tile.icon = Icon.createWithResource(this, R.drawable.ic_atom)
        tile.state = if (enabled && canDrawOverlays) Tile.STATE_ACTIVE else Tile.STATE_INACTIVE
        tile.contentDescription = getString(R.string.quick_settings_tile_label)
        tile.updateTile()
    }

    private fun openEtaAppAndCollapse() {
        val pendingIntent = PendingIntent.getActivity(
            this,
            0,
            EtaFeatureComponents.mainActivityIntent(this),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
        // Sobrecarga com PendingIntent (API 34+, o minSdk do app); a de
        // Intent está depreciada.
        startActivityAndCollapse(pendingIntent)
    }
}
