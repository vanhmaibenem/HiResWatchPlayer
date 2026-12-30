package com.hireswatch.player.ui.screens

import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AutoGraph
import androidx.compose.material.icons.rounded.Balance
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.GraphicEq
import androidx.compose.runtime.Composable
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.sp
import androidx.wear.compose.foundation.lazy.items
import androidx.wear.compose.material.Text
import com.hireswatch.player.data.model.LoudnessTarget
import com.hireswatch.player.data.model.NormalizationMode
import com.hireswatch.player.ui.PlayerUiState
import com.hireswatch.player.ui.components.GlassChip
import com.hireswatch.player.ui.components.GlassWatchListScaffold
import com.hireswatch.player.ui.theme.WatchPalette

@Composable
fun NormalizationScreen(
    state: PlayerUiState,
    onSelectMode: (NormalizationMode) -> Unit,
    onSelectTarget: (LoudnessTarget) -> Unit,
    onAnalyzeAll: () -> Unit
) {
    GlassWatchListScaffold {
        item {
            Text(
                text = "Tự cân bằng âm lượng",
                color = WatchPalette.Amber,
                fontSize = 13.sp,
                fontWeight = FontWeight.Bold
            )
        }
        item {
            val cur = state.currentTrack
            val lufsLabel = cur?.loudnessLufs?.let { "${"%.1f".format(it)} LUFS" } ?: "Chưa đo"
            val sign = if (state.appliedGainDb >= 0f) "+" else ""
            Text(
                text = "Bài hiện tại: $lufsLabel | Bù: $sign${"%.1f".format(state.appliedGainDb)} dB",
                color = WatchPalette.TextSecondary,
                fontSize = 9.sp,
                textAlign = TextAlign.Center
            )
        }
        item {
            GlassChip(
                title = if (state.isAnalyzingLoudness) "Đang đo LUFS..." else "Phân tích tất cả bài",
                subtitle = state.analyzeProgressText.ifBlank { "Đo chuẩn EBU R128 + Tag ReplayGain" },
                icon = Icons.Rounded.AutoGraph,
                accentColor = WatchPalette.Amber,
                highlighted = true,
                enabled = !state.isAnalyzingLoudness,
                onClick = onAnalyzeAll
            )
        }

        item {
            Text("Chế độ cân bằng", color = WatchPalette.Cyan, fontSize = 10.sp)
        }
        items(NormalizationMode.entries) { mode ->
            val active = state.normalizationMode == mode
            GlassChip(
                title = mode.label,
                subtitle = mode.description,
                icon = if (active) Icons.Rounded.CheckCircle else Icons.Rounded.Balance,
                accentColor = WatchPalette.Cyan,
                highlighted = active,
                onClick = { onSelectMode(mode) }
            )
        }

        item {
            Text("Mức độ lớn mục tiêu", color = WatchPalette.Cyan, fontSize = 10.sp)
        }
        items(LoudnessTarget.entries) { target ->
            val active = state.loudnessTarget == target
            GlassChip(
                title = target.label,
                icon = if (active) Icons.Rounded.CheckCircle else Icons.Rounded.GraphicEq,
                accentColor = WatchPalette.Amber,
                highlighted = active,
                onClick = { onSelectTarget(target) }
            )
        }
    }
}
