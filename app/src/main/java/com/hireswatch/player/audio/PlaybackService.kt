package com.hireswatch.player.audio

import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.os.Build
import android.os.Bundle
import androidx.core.app.NotificationCompat
import androidx.core.graphics.drawable.IconCompat
import androidx.media3.common.AudioAttributes
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.DefaultRenderersFactory
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.audio.AudioSink
import androidx.media3.exoplayer.audio.DefaultAudioSink
import androidx.media3.session.CommandButton
import androidx.media3.session.MediaNotification
import androidx.media3.session.MediaSession
import androidx.media3.session.MediaSessionService
import androidx.media3.session.MediaStyleNotificationHelper
import androidx.wear.ongoing.OngoingActivity
import androidx.wear.ongoing.Status
import androidx.wear.tiles.TileService
import androidx.wear.watchface.complications.datasource.ComplicationDataSourceUpdateRequester
import com.google.common.collect.ImmutableList
import com.hireswatch.player.HiResWatchApp
import com.hireswatch.player.R
import com.hireswatch.player.standby.HiResComplicationService
import com.hireswatch.player.standby.HiResControlTileService
import com.hireswatch.player.ui.MainActivity

@UnstableApi
class PlaybackService : MediaSessionService() {

    private var mediaSession: MediaSession? = null
    lateinit var player: ExoPlayer
        private set

    private val standbySyncListener = object : Player.Listener {
        override fun onIsPlayingChanged(isPlaying: Boolean) {
            syncStandbySurfaces()
        }

        override fun onMediaItemTransition(mediaItem: MediaItem?, reason: Int) {
            syncStandbySurfaces()
        }
    }

    override fun onCreate() {
        super.onCreate()
        activeInstance = this
        createNotificationChannel()

        val app = application as HiResWatchApp
        val dspProcessor = app.masteringAudioProcessor

        val renderersFactory = object : DefaultRenderersFactory(this) {
            override fun buildAudioSink(
                context: Context,
                enableFloatOutput: Boolean,
                enableAudioTrackPlaybackParams: Boolean
            ): AudioSink {
                return DefaultAudioSink.Builder(context)
                    .setEnableFloatOutput(true)
                    .setEnableAudioTrackPlaybackParams(enableAudioTrackPlaybackParams)
                    .setAudioProcessors(arrayOf(dspProcessor))
                    .build()
            }
        }

        val audioAttributes = AudioAttributes.Builder()
            .setUsage(C.USAGE_MEDIA)
            .setContentType(C.AUDIO_CONTENT_TYPE_MUSIC)
            .build()

        player = ExoPlayer.Builder(this, renderersFactory)
            .setAudioAttributes(audioAttributes, true)
            .setHandleAudioBecomingNoisy(true)
            .setWakeMode(C.WAKE_MODE_LOCAL)
            .build()

        player.addListener(standbySyncListener)

        val openAppIntent = PendingIntent.getActivity(
            this,
            100,
            Intent(this, MainActivity::class.java).apply {
                flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
            },
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        mediaSession = MediaSession.Builder(this, player)
            .setSessionActivity(openAppIntent)
            .build()

        setMediaNotificationProvider(WearOngoingMediaNotificationProvider(this, openAppIntent))
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            ACTION_TOGGLE -> {
                if (player.isPlaying) player.pause() else player.play()
                syncStandbySurfaces()
            }
            ACTION_NEXT -> {
                if (player.hasNextMediaItem()) player.seekToNextMediaItem()
                syncStandbySurfaces()
            }
            ACTION_PREV -> {
                if (player.hasPreviousMediaItem()) player.seekToPreviousMediaItem()
                else player.seekTo(0L)
                syncStandbySurfaces()
            }
        }
        return super.onStartCommand(intent, flags, startId)
    }

    override fun onGetSession(controllerInfo: MediaSession.ControllerInfo): MediaSession? {
        return mediaSession
    }

    fun syncStandbySurfaces() {
        val app = application as? HiResWatchApp ?: return
        val md = player.mediaMetadata
        val title = md.title?.toString()?.takeIf { it.isNotBlank() } ?: app.settingsStore.lastPlayingTitle
        val artist = md.artist?.toString()?.takeIf { it.isNotBlank() } ?: app.settingsStore.lastPlayingArtist
        val badge = md.extras?.getString("qualityBadge") ?: app.settingsStore.lastPlayingBadge
        app.settingsStore.saveNowPlayingSnapshot(title, artist, badge, player.isPlaying)

        runCatching {
            TileService.getUpdater(this).requestUpdate(HiResControlTileService::class.java)
        }
        runCatching {
            ComplicationDataSourceUpdateRequester
                .create(this, ComponentName(this, HiResComplicationService::class.java))
                .requestUpdateAll()
        }
    }

    override fun onDestroy() {
        activeInstance = null
        player.removeListener(standbySyncListener)
        mediaSession?.run {
            player.release()
            release()
            mediaSession = null
        }
        super.onDestroy()
    }

    private fun createNotificationChannel() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val channel = NotificationChannel(
                CHANNEL_ID,
                getString(R.string.notification_channel_name),
                NotificationManager.IMPORTANCE_LOW
            )
            val nm = getSystemService(NotificationManager::class.java)
            nm.createNotificationChannel(channel)
        }
    }

    /**
     * Custom Media3 Notification Provider that:
     * 1. Exposes Prev / Play-Pause / Next directly on Samsung Watch standby Media Controls
     * 2. Attaches Wear OS OngoingActivity so a live music indicator appears on the Watch Face!
     */
    private class WearOngoingMediaNotificationProvider(
        private val context: Context,
        private val touchIntent: PendingIntent
    ) : MediaNotification.Provider {

        override fun createNotification(
            mediaSession: MediaSession,
            customLayout: ImmutableList<CommandButton>,
            actionFactory: MediaNotification.ActionFactory,
            onNotificationChangedCallback: MediaNotification.Provider.Callback
        ): MediaNotification {
            val player = mediaSession.player
            val md = player.mediaMetadata
            val title = md.title?.toString()?.ifBlank { "HiRes Watch" } ?: "HiRes Watch"
            val artist = md.artist?.toString()?.ifBlank { "Lossless DSP" } ?: "Lossless DSP"

            val builder = NotificationCompat.Builder(context, CHANNEL_ID)
                .setSmallIcon(R.drawable.ic_stat_music)
                .setContentTitle(title)
                .setContentText(artist)
                .setContentIntent(touchIntent)
                .setOngoing(player.isPlaying)
                .setOnlyAlertOnce(true)
                .setCategory(NotificationCompat.CATEGORY_TRANSPORT)
                .setVisibility(NotificationCompat.VISIBILITY_PUBLIC)

            val prevAction = actionFactory.createMediaAction(
                mediaSession,
                IconCompat.createWithResource(context, R.drawable.ic_prev),
                "Trước",
                Player.COMMAND_SEEK_TO_PREVIOUS
            )
            val toggleAction = actionFactory.createMediaAction(
                mediaSession,
                IconCompat.createWithResource(
                    context,
                    if (player.isPlaying) R.drawable.ic_pause else R.drawable.ic_play
                ),
                if (player.isPlaying) "Tạm dừng" else "Phát",
                Player.COMMAND_PLAY_PAUSE
            )
            val nextAction = actionFactory.createMediaAction(
                mediaSession,
                IconCompat.createWithResource(context, R.drawable.ic_next),
                "Sau",
                Player.COMMAND_SEEK_TO_NEXT
            )

            builder.addAction(prevAction)
            builder.addAction(toggleAction)
            builder.addAction(nextAction)

            val mediaStyle = MediaStyleNotificationHelper.MediaStyle(mediaSession)
                .setShowActionsInCompactView(0, 1, 2)
            builder.setStyle(mediaStyle)

            // Attach OngoingActivity for Samsung Watch Face standby indicator
            if (player.isPlaying || player.mediaItemCount > 0) {
                runCatching {
                    val statusText = if (player.isPlaying) "♪ $title" else "⏸ $title"
                    val status = Status.Builder()
                        .addPart("music", Status.TextPart(statusText))
                        .build()
                    val ongoing = OngoingActivity.Builder(context, NOTIFICATION_ID, builder)
                        .setStaticIcon(R.drawable.ic_stat_music)
                        .setTouchIntent(touchIntent)
                        .setStatus(status)
                        .setTitle(title)
                        .build()
                    ongoing.apply(context)
                }
            }

            return MediaNotification(NOTIFICATION_ID, builder.build())
        }

        override fun handleCustomCommand(
            session: MediaSession,
            action: String,
            extras: Bundle
        ): Boolean = false
    }

    companion object {
        const val CHANNEL_ID = "hires_watch_playback"
        const val NOTIFICATION_ID = 4101
        const val ACTION_TOGGLE = "com.hireswatch.player.ACTION_TOGGLE"
        const val ACTION_NEXT = "com.hireswatch.player.ACTION_NEXT"
        const val ACTION_PREV = "com.hireswatch.player.ACTION_PREV"

        @Volatile
        var activeInstance: PlaybackService? = null
            private set
    }
}
