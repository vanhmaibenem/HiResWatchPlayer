package com.hireswatch.player.standby

import android.content.Intent
import androidx.annotation.OptIn
import androidx.core.content.ContextCompat
import androidx.media3.common.util.UnstableApi
import androidx.wear.protolayout.ActionBuilders
import androidx.wear.protolayout.ColorBuilders.argb
import androidx.wear.protolayout.DimensionBuilders.dp
import androidx.wear.protolayout.DimensionBuilders.expand
import androidx.wear.protolayout.DimensionBuilders.sp
import androidx.wear.protolayout.LayoutElementBuilders
import androidx.wear.protolayout.ModifiersBuilders
import androidx.wear.protolayout.ResourceBuilders
import androidx.wear.protolayout.TimelineBuilders
import androidx.wear.tiles.RequestBuilders
import androidx.wear.tiles.TileBuilders
import androidx.wear.tiles.TileService
import com.google.common.util.concurrent.ListenableFuture
import com.hireswatch.player.HiResWatchApp
import com.hireswatch.player.R
import com.hireswatch.player.audio.PlaybackService
import com.hireswatch.player.ui.MainActivity
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.guava.future

/**
 * Interactive Watch Standby Tile ("Thẻ tiện ích" on Samsung Galaxy Watch carousel).
 * Swipe once from the Watch Face to see track title, quality badge, and 1-tap Prev / Play-Pause / Next!
 */
@OptIn(UnstableApi::class)
class HiResControlTileService : TileService() {

    private val serviceScope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)

    override fun onTileRequest(requestParams: RequestBuilders.TileRequest): ListenableFuture<TileBuilders.Tile> =
        serviceScope.future {
            val clickedId = requestParams.currentState.lastClickableId
            when (clickedId) {
                ID_PREV -> dispatchPlaybackAction(PlaybackService.ACTION_PREV)
                ID_TOGGLE -> dispatchPlaybackAction(PlaybackService.ACTION_TOGGLE)
                ID_NEXT -> dispatchPlaybackAction(PlaybackService.ACTION_NEXT)
            }
            if (clickedId in setOf(ID_PREV, ID_TOGGLE, ID_NEXT)) {
                delay(90L)
            }

            val app = application as HiResWatchApp
            val store = app.settingsStore
            val activeService = PlaybackService.activeInstance
            val title = activeService?.player?.mediaMetadata?.title?.toString()?.takeIf { it.isNotBlank() }
                ?: store.lastPlayingTitle
            val artist = activeService?.player?.mediaMetadata?.artist?.toString()?.takeIf { it.isNotBlank() }
                ?: store.lastPlayingArtist
            val badge = store.lastPlayingBadge
            val isPlaying = activeService?.player?.isPlaying ?: store.lastIsPlaying

            val layout = buildTileLayout(title, artist, badge, isPlaying)

            TileBuilders.Tile.Builder()
                .setResourcesVersion(RESOURCES_VERSION)
                .setTileTimeline(
                    TimelineBuilders.Timeline.Builder()
                        .addTimelineEntry(
                            TimelineBuilders.TimelineEntry.Builder()
                                .setLayout(
                                    LayoutElementBuilders.Layout.Builder()
                                        .setRoot(layout)
                                        .build()
                                )
                                .build()
                        )
                        .build()
                )
                .build()
        }

    override fun onTileResourcesRequest(
        requestParams: RequestBuilders.ResourcesRequest
    ): ListenableFuture<ResourceBuilders.Resources> = serviceScope.future {
        ResourceBuilders.Resources.Builder()
            .setVersion(RESOURCES_VERSION)
            .addIdToImageMapping(
                RES_PREV,
                ResourceBuilders.ImageResource.Builder()
                    .setAndroidResourceByResId(
                        ResourceBuilders.AndroidImageResourceByResId.Builder()
                            .setResourceId(R.drawable.ic_prev)
                            .build()
                    ).build()
            )
            .addIdToImageMapping(
                RES_NEXT,
                ResourceBuilders.ImageResource.Builder()
                    .setAndroidResourceByResId(
                        ResourceBuilders.AndroidImageResourceByResId.Builder()
                            .setResourceId(R.drawable.ic_next)
                            .build()
                    ).build()
            )
            .addIdToImageMapping(
                RES_PLAY,
                ResourceBuilders.ImageResource.Builder()
                    .setAndroidResourceByResId(
                        ResourceBuilders.AndroidImageResourceByResId.Builder()
                            .setResourceId(R.drawable.ic_play)
                            .build()
                    ).build()
            )
            .addIdToImageMapping(
                RES_PAUSE,
                ResourceBuilders.ImageResource.Builder()
                    .setAndroidResourceByResId(
                        ResourceBuilders.AndroidImageResourceByResId.Builder()
                            .setResourceId(R.drawable.ic_pause)
                            .build()
                    ).build()
            )
            .build()
    }

    private fun dispatchPlaybackAction(action: String) {
        val active = PlaybackService.activeInstance
        if (active != null) {
            when (action) {
                PlaybackService.ACTION_TOGGLE -> {
                    if (active.player.isPlaying) active.player.pause() else active.player.play()
                }
                PlaybackService.ACTION_NEXT -> {
                    if (active.player.hasNextMediaItem()) active.player.seekToNextMediaItem()
                }
                PlaybackService.ACTION_PREV -> {
                    if (active.player.hasPreviousMediaItem()) active.player.seekToPreviousMediaItem()
                    else active.player.seekTo(0L)
                }
            }
            active.syncStandbySurfaces()
        } else {
            val intent = Intent(this, PlaybackService::class.java).setAction(action)
            runCatching { ContextCompat.startForegroundService(this, intent) }
        }
    }

    private fun buildTileLayout(
        title: String,
        artist: String,
        badge: String,
        isPlaying: Boolean
    ): LayoutElementBuilders.LayoutElement {
        val openAppAction = ActionBuilders.LaunchAction.Builder()
            .setAndroidActivity(
                ActionBuilders.AndroidActivity.Builder()
                    .setPackageName(packageName)
                    .setClassName(MainActivity::class.java.name)
                    .build()
            )
            .build()

        val root = LayoutElementBuilders.Box.Builder()
            .setWidth(expand())
            .setHeight(expand())
            .setModifiers(
                ModifiersBuilders.Modifiers.Builder()
                    .setBackground(
                        ModifiersBuilders.Background.Builder()
                            .setColor(argb(0xFF000000.toInt()))
                            .build()
                    )
                    .build()
            )

        val column = LayoutElementBuilders.Column.Builder()
            .setHorizontalAlignment(LayoutElementBuilders.HORIZONTAL_ALIGN_CENTER)
            .addContent(
                // Quality pill
                LayoutElementBuilders.Box.Builder()
                    .setModifiers(
                        ModifiersBuilders.Modifiers.Builder()
                            .setBackground(
                                ModifiersBuilders.Background.Builder()
                                    .setColor(argb(0x2822D3EE))
                                    .setCorner(ModifiersBuilders.Corner.Builder().setRadius(dp(12f)).build())
                                    .build()
                            )
                            .setBorder(
                                ModifiersBuilders.Border.Builder()
                                    .setWidth(dp(1f))
                                    .setColor(argb(0x6622D3EE))
                                    .build()
                            )
                            .setPadding(
                                ModifiersBuilders.Padding.Builder()
                                    .setStart(dp(10f)).setEnd(dp(10f))
                                    .setTop(dp(3f)).setBottom(dp(3f))
                                    .build()
                            )
                            .setClickable(
                                ModifiersBuilders.Clickable.Builder()
                                    .setId(ID_OPEN)
                                    .setOnClick(openAppAction)
                                    .build()
                            )
                            .build()
                    )
                    .addContent(
                        LayoutElementBuilders.Text.Builder()
                            .setText(badge)
                            .setFontStyle(
                                LayoutElementBuilders.FontStyle.Builder()
                                    .setSize(sp(10f))
                                    .setColor(argb(0xFF22D3EE.toInt()))
                                    .setWeight(LayoutElementBuilders.FONT_WEIGHT_BOLD)
                                    .build()
                            )
                            .build()
                    )
                    .build()
            )
            .addContent(LayoutElementBuilders.Spacer.Builder().setHeight(dp(8f)).build())
            .addContent(
                LayoutElementBuilders.Text.Builder()
                    .setText(title)
                    .setMaxLines(1)
                    .setOverflow(LayoutElementBuilders.TEXT_OVERFLOW_ELLIPSIZE_END)
                    .setFontStyle(
                        LayoutElementBuilders.FontStyle.Builder()
                            .setSize(sp(15f))
                            .setColor(argb(0xFFFFFFFF.toInt()))
                            .setWeight(LayoutElementBuilders.FONT_WEIGHT_BOLD)
                            .build()
                    )
                    .setModifiers(
                        ModifiersBuilders.Modifiers.Builder()
                            .setPadding(ModifiersBuilders.Padding.Builder().setStart(dp(18f)).setEnd(dp(18f)).build())
                            .setClickable(
                                ModifiersBuilders.Clickable.Builder()
                                    .setId(ID_OPEN_TEXT)
                                    .setOnClick(openAppAction)
                                    .build()
                            )
                            .build()
                    )
                    .build()
            )
            .addContent(
                LayoutElementBuilders.Text.Builder()
                    .setText(artist)
                    .setMaxLines(1)
                    .setOverflow(LayoutElementBuilders.TEXT_OVERFLOW_ELLIPSIZE_END)
                    .setFontStyle(
                        LayoutElementBuilders.FontStyle.Builder()
                            .setSize(sp(11f))
                            .setColor(argb(0xFFA1A1AA.toInt()))
                            .build()
                    )
                    .setModifiers(
                        ModifiersBuilders.Modifiers.Builder()
                            .setPadding(ModifiersBuilders.Padding.Builder().setStart(dp(20f)).setEnd(dp(20f)).build())
                            .build()
                    )
                    .build()
            )
            .addContent(LayoutElementBuilders.Spacer.Builder().setHeight(dp(12f)).build())
            .addContent(
                LayoutElementBuilders.Row.Builder()
                    .setVerticalAlignment(LayoutElementBuilders.VERTICAL_ALIGN_CENTER)
                    .addContent(buildGlassTileButton(ID_PREV, RES_PREV, 42f, 0x22FFFFFF, 0x44FFFFFF))
                    .addContent(LayoutElementBuilders.Spacer.Builder().setWidth(dp(12f)).build())
                    .addContent(
                        buildGlassTileButton(
                            ID_TOGGLE,
                            if (isPlaying) RES_PAUSE else RES_PLAY,
                            52f,
                            0x3822D3EE,
                            0xAA22D3EE.toInt()
                        )
                    )
                    .addContent(LayoutElementBuilders.Spacer.Builder().setWidth(dp(12f)).build())
                    .addContent(buildGlassTileButton(ID_NEXT, RES_NEXT, 42f, 0x22FFFFFF, 0x44FFFFFF))
                    .build()
            )

        return root.addContent(column.build()).build()
    }

    private fun buildGlassTileButton(
        clickId: String,
        resId: String,
        sizeDp: Float,
        bgColor: Int,
        borderColor: Int
    ): LayoutElementBuilders.LayoutElement {
        return LayoutElementBuilders.Box.Builder()
            .setWidth(dp(sizeDp))
            .setHeight(dp(sizeDp))
            .setHorizontalAlignment(LayoutElementBuilders.HORIZONTAL_ALIGN_CENTER)
            .setVerticalAlignment(LayoutElementBuilders.VERTICAL_ALIGN_CENTER)
            .setModifiers(
                ModifiersBuilders.Modifiers.Builder()
                    .setBackground(
                        ModifiersBuilders.Background.Builder()
                            .setColor(argb(bgColor))
                            .setCorner(ModifiersBuilders.Corner.Builder().setRadius(dp(sizeDp / 2f)).build())
                            .build()
                    )
                    .setBorder(
                        ModifiersBuilders.Border.Builder()
                            .setWidth(dp(1f))
                            .setColor(argb(borderColor))
                            .build()
                    )
                    .setClickable(
                        ModifiersBuilders.Clickable.Builder()
                            .setId(clickId)
                            .setOnClick(ActionBuilders.LoadAction.Builder().build())
                            .build()
                    )
                    .build()
            )
            .addContent(
                LayoutElementBuilders.Image.Builder()
                    .setResourceId(resId)
                    .setWidth(dp(sizeDp * 0.48f))
                    .setHeight(dp(sizeDp * 0.48f))
                    .build()
            )
            .build()
    }

    override fun onDestroy() {
        serviceScope.cancel()
        super.onDestroy()
    }

    companion object {
        private const val RESOURCES_VERSION = "1"
        private const val ID_PREV = "btn_prev"
        private const val ID_TOGGLE = "btn_toggle"
        private const val ID_NEXT = "btn_next"
        private const val ID_OPEN = "btn_open"
        private const val ID_OPEN_TEXT = "btn_open_text"
        private const val RES_PREV = "res_prev"
        private const val RES_NEXT = "res_next"
        private const val RES_PLAY = "res_play"
        private const val RES_PAUSE = "res_pause"
    }
}
