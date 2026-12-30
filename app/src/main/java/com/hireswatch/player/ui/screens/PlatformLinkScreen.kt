package com.hireswatch.player.ui.screens

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Link
import androidx.compose.material.icons.rounded.PhoneAndroid
import androidx.compose.material.icons.rounded.Sync
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.wear.compose.foundation.lazy.items
import androidx.wear.compose.material.Text
import com.hireswatch.player.data.model.PlatformType
import com.hireswatch.player.ui.PlayerUiState
import com.hireswatch.player.ui.components.GlassChip
import com.hireswatch.player.ui.components.GlassPill
import com.hireswatch.player.ui.components.GlassWatchListScaffold
import com.hireswatch.player.ui.theme.WatchPalette

@Composable
fun PlatformLinkScreen(
    state: PlayerUiState,
    onRequestPhoneAuthSync: () -> Unit,
    onLinkPlatform: (PlatformType) -> Unit,
    onSyncPlatform: (PlatformType) -> Unit,
    onDisconnectPlatform: (PlatformType) -> Unit,
    onOpenWifiTransfer: () -> Unit
) {
    GlassWatchListScaffold {
        item {
            Text(
                text = "Liên kết tài khoản",
                color = WatchPalette.Cyan,
                fontSize = 13.sp,
                fontWeight = FontWeight.Bold
            )
        }
        item {
            GlassChip(
                title = if (state.companionSyncing) "Đang kéo từ điện thoại..." else "Lấy TK từ app Điện thoại",
                subtitle = if (state.companionConnected) {
                    "Đã nối Galaxy Phone • Chạm để tự động xác thực"
                } else {
                    "Mở HiRes Companion trên ĐT để tự kết nối"
                },
                icon = Icons.Rounded.PhoneAndroid,
                accentColor = WatchPalette.Green,
                highlighted = state.companionConnected,
                onClick = onRequestPhoneAuthSync
            )
        }
        item {
            Text(
                text = "Khi đăng nhập trên điện thoại, đồng hồ sẽ tự nhận token & playlist.",
                color = WatchPalette.TextSecondary,
                fontSize = 8.sp,
                textAlign = TextAlign.Center
            )
        }

        items(PlatformType.entries) { platform ->
            val acc = state.accounts[platform]
            val brandColor = Color(platform.colorHex)
            val statusText = when {
                acc?.isLinked == true -> "${acc.displayName.ifBlank { "Đã kết nối" }} • ${acc.importedCount} bài"
                acc?.isConfigured == true -> "Sẵn sàng đăng nhập hoặc nhận từ ĐT"
                else -> "Hãy kết nối trên ĐT hoặc dán ID qua Wi-Fi"
            }

            GlassChip(
                title = platform.label,
                subtitle = statusText,
                icon = if (acc?.isLinked == true) Icons.Rounded.Sync else Icons.Rounded.Link,
                accentColor = brandColor,
                highlighted = acc?.isLinked == true,
                onClick = {
                    when {
                        acc?.isLinked == true -> onSyncPlatform(platform)
                        acc?.isConfigured == true -> onLinkPlatform(platform)
                        else -> onRequestPhoneAuthSync()
                    }
                }
            )

            if (acc?.isLinked == true) {
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    GlassPill("Đồng bộ", accentColor = brandColor, active = true) {
                        onSyncPlatform(platform)
                    }
                    GlassPill("Ngắt", accentColor = WatchPalette.Red, active = false) {
                        onDisconnectPlatform(platform)
                    }
                    GlassPill("Wi-Fi", accentColor = WatchPalette.Cyan, active = false) {
                        onOpenWifiTransfer()
                    }
                }
            }
        }
    }
}
