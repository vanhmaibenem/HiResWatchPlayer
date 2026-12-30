package com.hireswatch.player.ui.screens

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.BluetoothAudio
import androidx.compose.material.icons.rounded.FolderOpen
import androidx.compose.material.icons.rounded.PhoneAndroid
import androidx.compose.material.icons.rounded.Wifi
import androidx.compose.material.icons.rounded.WifiOff
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.wear.compose.material.Text
import com.hireswatch.player.ui.PlayerUiState
import com.hireswatch.player.ui.components.GlassCard
import com.hireswatch.player.ui.components.GlassChip
import com.hireswatch.player.ui.components.GlassWatchListScaffold
import com.hireswatch.player.ui.theme.WatchPalette

@Composable
fun TransferAndOutputScreen(
    state: PlayerUiState,
    onRequestPhoneSync: () -> Unit,
    onToggleWifiServer: () -> Unit,
    onScanLocal: () -> Unit,
    onRefreshOutput: () -> Unit
) {
    GlassWatchListScaffold {
        item {
            Text(
                text = "Đồng bộ & Đầu ra",
                color = WatchPalette.Cyan,
                fontSize = 13.sp,
                fontWeight = FontWeight.Bold
            )
        }

        item {
            GlassChip(
                title = "Đồng bộ từ Phone Companion",
                subtitle = if (state.companionConnected) "Đã kết nối ĐT • Nhấn để kéo TK & nhạc"
                else "Cài app Companion trên ĐT cùng tài khoản",
                icon = Icons.Rounded.PhoneAndroid,
                accentColor = WatchPalette.Green,
                highlighted = state.companionConnected,
                onClick = onRequestPhoneSync
            )
        }

        item {
            GlassChip(
                title = if (state.wifiServerRunning) "Tắt Wi-Fi Transfer" else "Bật Wi-Fi Transfer",
                subtitle = if (state.wifiServerRunning) state.wifiServerUrl else "Gửi FLAC & cấu hình từ trình duyệt",
                icon = if (state.wifiServerRunning) Icons.Rounded.Wifi else Icons.Rounded.WifiOff,
                accentColor = if (state.wifiServerRunning) WatchPalette.Green else WatchPalette.Cyan,
                highlighted = state.wifiServerRunning,
                onClick = onToggleWifiServer
            )
        }

        if (state.wifiServerRunning && state.wifiServerUrl.isNotBlank()) {
            item {
                GlassCard(
                    modifier = Modifier.fillMaxWidth(),
                    accentColor = WatchPalette.Cyan,
                    highlighted = true
                ) {
                    Text(
                        text = "Mở trình duyệt ĐT/PC:\n${state.wifiServerUrl}",
                        color = WatchPalette.Cyan,
                        fontSize = 9.sp,
                        fontWeight = FontWeight.Bold,
                        textAlign = TextAlign.Center,
                        modifier = Modifier.fillMaxWidth()
                    )
                }
            }
        }

        item {
            GlassChip(
                title = "Quét file trên đồng hồ",
                subtitle = "FLAC, WAV, ALAC, M4A, MP3, OGG",
                icon = Icons.Rounded.FolderOpen,
                accentColor = WatchPalette.Amber,
                onClick = onScanLocal
            )
        }

        item {
            val out = state.outputInfo
            GlassCard(modifier = Modifier.fillMaxWidth(), accentColor = WatchPalette.Amber) {
                Column(verticalArrangement = Arrangement.spacedBy(3.dp)) {
                    Text(
                        text = "Đầu ra âm thanh",
                        color = WatchPalette.Amber,
                        fontSize = 10.sp,
                        fontWeight = FontWeight.Bold
                    )
                    Text(
                        text = "${out?.outputName ?: "Loa đồng hồ"} • ${out?.codecLabel ?: "PCM"}",
                        color = WatchPalette.TextPrimary,
                        fontSize = 9.sp
                    )
                    Text(
                        text = "Sample Rate: ${(out?.sampleRateHz ?: 48000) / 1000.0} kHz (${out?.outputType ?: ""})",
                        color = WatchPalette.Cyan,
                        fontSize = 8.sp
                    )
                    Text(
                        text = out?.supportsLdacNotice ?: "",
                        color = WatchPalette.TextSecondary,
                        fontSize = 8.sp
                    )
                }
            }
        }

        item {
            GlassChip(
                title = "Kiểm tra lại tai nghe",
                icon = Icons.Rounded.BluetoothAudio,
                accentColor = WatchPalette.Cyan,
                onClick = onRefreshOutput
            )
        }
    }
}
