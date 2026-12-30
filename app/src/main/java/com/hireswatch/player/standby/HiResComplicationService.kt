package com.hireswatch.player.standby

import android.app.PendingIntent
import android.content.Intent
import androidx.annotation.OptIn
import androidx.media3.common.util.UnstableApi
import androidx.wear.watchface.complications.data.ComplicationData
import androidx.wear.watchface.complications.data.ComplicationType
import androidx.wear.watchface.complications.data.LongTextComplicationData
import androidx.wear.watchface.complications.data.PlainComplicationText
import androidx.wear.watchface.complications.data.ShortTextComplicationData
import androidx.wear.watchface.complications.datasource.ComplicationRequest
import androidx.wear.watchface.complications.datasource.SuspendingComplicationDataSourceService
import com.hireswatch.player.HiResWatchApp
import com.hireswatch.player.audio.PlaybackService
import com.hireswatch.player.ui.MainActivity

/**
 * Watch Face Complication displaying current playing track right on the Samsung Watch Face.
 * Tapping jumps directly to Now Playing controls.
 */
@OptIn(UnstableApi::class)
class HiResComplicationService : SuspendingComplicationDataSourceService() {

    override fun getPreviewData(type: ComplicationType): ComplicationData? {
        return buildData(type, "HiRes FLAC", "Lossless DSP", true)
    }

    override suspend fun onComplicationRequest(request: ComplicationRequest): ComplicationData? {
        val app = application as HiResWatchApp
        val store = app.settingsStore
        val active = PlaybackService.activeInstance
        val title = active?.player?.mediaMetadata?.title?.toString()?.takeIf { it.isNotBlank() }
            ?: store.lastPlayingTitle
        val artist = active?.player?.mediaMetadata?.artist?.toString()?.takeIf { it.isNotBlank() }
            ?: store.lastPlayingArtist
        val playing = active?.player?.isPlaying ?: store.lastIsPlaying
        return buildData(request.complicationType, title, artist, playing)
    }

    private fun buildData(
        type: ComplicationType,
        title: String,
        artist: String,
        playing: Boolean
    ): ComplicationData? {
        val prefix = if (playing) "▶ " else "♪ "
        val tapIntent = PendingIntent.getActivity(
            this,
            510,
            Intent(this, MainActivity::class.java).apply {
                flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
            },
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        return when (type) {
            ComplicationType.SHORT_TEXT -> ShortTextComplicationData.Builder(
                text = PlainComplicationText.Builder("$prefix$title").build(),
                contentDescription = PlainComplicationText.Builder("$title - $artist").build()
            )
                .setTitle(PlainComplicationText.Builder(artist).build())
                .setTapAction(tapIntent)
                .build()

            ComplicationType.LONG_TEXT -> LongTextComplicationData.Builder(
                text = PlainComplicationText.Builder("$prefix$title").build(),
                contentDescription = PlainComplicationText.Builder("$title - $artist").build()
            )
                .setTitle(PlainComplicationText.Builder(artist).build())
                .setTapAction(tapIntent)
                .build()

            else -> null
        }
    }
}
