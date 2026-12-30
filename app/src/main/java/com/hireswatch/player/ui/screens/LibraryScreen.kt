package com.hireswatch.player.ui.screens

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.height
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.OpenInNew
import androidx.compose.material.icons.rounded.Audiotrack
import androidx.compose.material.icons.rounded.HighQuality
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.wear.compose.foundation.lazy.items
import androidx.wear.compose.material.Text
import com.hireswatch.player.data.model.Track
import com.hireswatch.player.data.model.TrackSource
import com.hireswatch.player.ui.components.GlassChip
import com.hireswatch.player.ui.components.GlassPill
import com.hireswatch.player.ui.components.GlassWatchListScaffold
import com.hireswatch.player.ui.theme.WatchPalette

@Composable
fun LibraryScreen(
    tracks: List<Track>,
    selectedFilter: TrackSource?,
    onSelectFilter: (TrackSource?) -> Unit,
    onPlayTrack: (Track) -> Unit,
    onScanLocal: () -> Unit
) {
    val filtered = if (selectedFilter == null) tracks else tracks.filter { it.source == selectedFilter }

    GlassWatchListScaffold {
        item {
            Text(
                text = "Thư viện (${filtered.size})",
                color = WatchPalette.Cyan,
                fontSize = 13.sp,
                fontWeight = FontWeight.Bold
            )
        }
        item {
            Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                GlassPill("Tất cả", active = selectedFilter == null) { onSelectFilter(null) }
                GlassPill("FLAC", active = selectedFilter == TrackSource.LOCAL) { onSelectFilter(TrackSource.LOCAL) }
                GlassPill("SP", accentColor = WatchPalette.Spotify, active = selectedFilter == TrackSource.SPOTIFY) {
                    onSelectFilter(TrackSource.SPOTIFY)
                }
                GlassPill("YT", accentColor = WatchPalette.YouTube, active = selectedFilter == TrackSource.YOUTUBE) {
                    onSelectFilter(TrackSource.YOUTUBE)
                }
                GlassPill("SC", accentColor = WatchPalette.SoundCloud, active = selectedFilter == TrackSource.SOUNDCLOUD) {
                    onSelectFilter(TrackSource.SOUNDCLOUD)
                }
            }
        }
        item {
            GlassChip(
                title = "Quét nhạc bộ nhớ đồng hồ",
                icon = Icons.Rounded.Refresh,
                accentColor = WatchPalette.Cyan,
                onClick = onScanLocal
            )
        }

        if (filtered.isEmpty()) {
            item {
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    Spacer(modifier = Modifier.height(6.dp))
                    Text(
                        text = "Chưa có bài hát nào",
                        color = WatchPalette.TextSecondary,
                        fontSize = 11.sp
                    )
                    Text(
                        text = "Đồng bộ từ app điện thoại hoặc Wi-Fi",
                        color = WatchPalette.TextSecondary,
                        fontSize = 9.sp
                    )
                }
            }
        } else {
            items(filtered, key = { it.id }) { track ->
                val lufsText = track.loudnessLufs?.let { " • ${"%.1f".format(it)} LUFS" } ?: ""
                val accent = when {
                    track.isLossless -> WatchPalette.Cyan
                    track.source == TrackSource.SPOTIFY -> WatchPalette.Spotify
                    track.source == TrackSource.YOUTUBE -> WatchPalette.YouTube
                    track.source == TrackSource.SOUNDCLOUD -> WatchPalette.SoundCloud
                    else -> WatchPalette.Amber
                }
                GlassChip(
                    title = track.title,
                    subtitle = "${track.artist} • ${track.qualityBadge}$lufsText",
                    icon = when {
                        track.isLossless -> Icons.Rounded.HighQuality
                        !track.canPlayDirectly -> Icons.AutoMirrored.Rounded.OpenInNew
                        else -> Icons.Rounded.Audiotrack
                    },
                    accentColor = accent,
                    highlighted = track.isLossless,
                    onClick = { onPlayTrack(track) }
                )
            }
        }
    }
}
