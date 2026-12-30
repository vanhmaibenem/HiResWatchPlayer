package com.hireswatch.player.ui.screens

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.width
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.GraphicEq
import androidx.compose.material.icons.rounded.Remove
import androidx.compose.material.icons.rounded.Shield
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.wear.compose.foundation.lazy.items
import androidx.wear.compose.foundation.lazy.itemsIndexed
import androidx.wear.compose.material.Text
import com.hireswatch.player.data.model.EQ_BAND_LABELS
import com.hireswatch.player.data.model.EqPreset
import com.hireswatch.player.data.model.EqPresets
import com.hireswatch.player.ui.PlayerUiState
import com.hireswatch.player.ui.components.GlassCard
import com.hireswatch.player.ui.components.GlassChip
import com.hireswatch.player.ui.components.GlassCircleButton
import com.hireswatch.player.ui.components.GlassWatchListScaffold
import com.hireswatch.player.ui.theme.WatchPalette

@Composable
fun EqModesScreen(
    state: PlayerUiState,
    onSelectPreset: (EqPreset) -> Unit,
    onAdjustCustomBand: (index: Int, deltaDb: Float) -> Unit,
    onAdjustExtraBass: (Float) -> Unit,
    onToggleLimiter: () -> Unit
) {
    GlassWatchListScaffold {
        item {
            Text(
                text = "Chế độ âm thanh & EQ",
                color = WatchPalette.Cyan,
                fontSize = 13.sp,
                fontWeight = FontWeight.Bold
            )
        }

        item {
            GlassCard(
                modifier = Modifier.fillMaxWidth(),
                accentColor = WatchPalette.Amber,
                padding = PaddingValues(horizontal = 10.dp, vertical = 7.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = "Sub-Bass +${state.extraBassDb.toInt()}dB",
                        color = WatchPalette.Amber,
                        fontSize = 10.sp,
                        fontWeight = FontWeight.Bold
                    )
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        GlassCircleButton(
                            icon = Icons.Rounded.Remove,
                            contentDesc = "Giảm bass",
                            size = 28.dp,
                            iconSize = 16.dp,
                            accentColor = WatchPalette.Amber,
                            onClick = { onAdjustExtraBass(state.extraBassDb - 1f) }
                        )
                        GlassCircleButton(
                            icon = Icons.Rounded.Add,
                            contentDesc = "Tăng bass",
                            size = 28.dp,
                            iconSize = 16.dp,
                            accentColor = WatchPalette.Amber,
                            onClick = { onAdjustExtraBass(state.extraBassDb + 1f) }
                        )
                    }
                }
            }
        }

        item {
            GlassChip(
                title = "True-Peak Limiter: ${if (state.limiterEnabled) "BẬT" else "TẮT"}",
                subtitle = "Chống méo/vỡ tiếng khi tăng Bass & LUFS",
                icon = Icons.Rounded.Shield,
                accentColor = if (state.limiterEnabled) WatchPalette.Green else WatchPalette.TextSecondary,
                highlighted = state.limiterEnabled,
                onClick = onToggleLimiter
            )
        }

        item {
            Text(
                text = "14 Preset Mastering",
                color = WatchPalette.TextSecondary,
                fontSize = 10.sp
            )
        }

        items(EqPresets.ALL, key = { it.id }) { preset ->
            val active = state.activePreset.id == preset.id
            GlassChip(
                title = preset.name,
                subtitle = preset.subtitle,
                icon = if (active) Icons.Rounded.CheckCircle else Icons.Rounded.GraphicEq,
                accentColor = WatchPalette.Cyan,
                highlighted = active,
                onClick = { onSelectPreset(preset) }
            )
        }

        item {
            Text(
                text = "Chỉnh tay 10 dải tần (dB)",
                color = WatchPalette.Amber,
                fontSize = 10.sp,
                fontWeight = FontWeight.Bold
            )
        }

        itemsIndexed(EQ_BAND_LABELS) { index, freqLabel ->
            val gain = state.customBandsDb.getOrElse(index) { 0f }
            val sign = if (gain > 0f) "+" else ""
            GlassCard(
                modifier = Modifier.fillMaxWidth(),
                accentColor = WatchPalette.Cyan,
                highlighted = gain != 0f,
                padding = PaddingValues(horizontal = 10.dp, vertical = 6.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = "${freqLabel}Hz",
                        color = WatchPalette.TextPrimary,
                        fontSize = 10.sp,
                        modifier = Modifier.width(42.dp)
                    )
                    Text(
                        text = "$sign${"%.1f".format(gain)}",
                        color = if (gain != 0f) WatchPalette.Cyan else WatchPalette.TextSecondary,
                        fontSize = 10.sp,
                        fontWeight = FontWeight.Bold
                    )
                    Row(horizontalArrangement = Arrangement.spacedBy(5.dp)) {
                        GlassCircleButton(
                            icon = Icons.Rounded.Remove,
                            contentDesc = "Giảm $freqLabel",
                            size = 26.dp,
                            iconSize = 14.dp,
                            onClick = { onAdjustCustomBand(index, -1.5f) }
                        )
                        GlassCircleButton(
                            icon = Icons.Rounded.Add,
                            contentDesc = "Tăng $freqLabel",
                            size = 26.dp,
                            iconSize = 14.dp,
                            onClick = { onAdjustCustomBand(index, +1.5f) }
                        )
                    }
                }
            }
        }
    }
}
