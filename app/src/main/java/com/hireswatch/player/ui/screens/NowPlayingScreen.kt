package com.hireswatch.player.ui.screens

import android.content.Context
import android.media.AudioManager
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.focusable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AccountCircle
import androidx.compose.material.icons.rounded.Balance
import androidx.compose.material.icons.rounded.GraphicEq
import androidx.compose.material.icons.rounded.LibraryMusic
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PhoneAndroid
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.SkipNext
import androidx.compose.material.icons.rounded.SkipPrevious
import androidx.compose.material.icons.rounded.VolumeUp
import androidx.compose.material.icons.rounded.Wifi
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.rotary.onRotaryScrollEvent
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.wear.compose.foundation.ExperimentalWearFoundationApi
import androidx.wear.compose.foundation.RequestFocusWhenActive
import androidx.wear.compose.foundation.rememberActiveFocusRequester
import androidx.wear.compose.material.Icon
import androidx.wear.compose.material.Text
import com.hireswatch.player.ui.PlayerUiState
import com.hireswatch.player.ui.components.GlassCard
import com.hireswatch.player.ui.components.GlassCircleButton
import com.hireswatch.player.ui.components.GlassPill
import com.hireswatch.player.ui.theme.WatchPalette
import kotlinx.coroutines.delay
import kotlin.math.abs

@OptIn(ExperimentalWearFoundationApi::class)
@Composable
fun NowPlayingScreen(
    state: PlayerUiState,
    onTogglePlay: () -> Unit,
    onPrev: () -> Unit,
    onNext: () -> Unit,
    onOpenLibrary: () -> Unit,
    onOpenEq: () -> Unit,
    onOpenNorm: () -> Unit,
    onOpenPlatforms: () -> Unit,
    onOpenTransfer: () -> Unit
) {
    val context = LocalContext.current
    val haptic = LocalHapticFeedback.current
    val focusRequester = rememberActiveFocusRequester()
    RequestFocusWhenActive(focusRequester)

    val audioManager = remember {
        context.getSystemService(Context.AUDIO_SERVICE) as AudioManager
    }
    var showVolumeHud by remember { mutableStateOf(false) }
    var volumeFraction by remember {
        val maxV = audioManager.getStreamMaxVolume(AudioManager.STREAM_MUSIC).coerceAtLeast(1)
        val curV = audioManager.getStreamVolume(AudioManager.STREAM_MUSIC)
        mutableFloatStateOf(curV.toFloat() / maxV.toFloat())
    }
    var rotaryAccum by remember { mutableFloatStateOf(0f) }
    var volumeHudTick by remember { mutableIntStateOf(0) }

    LaunchedEffect(volumeHudTick) {
        if (showVolumeHud) {
            delay(1600L)
            showVolumeHud = false
        }
    }

    val track = state.currentTrack
    val rawProgress = if (state.durationMs > 0L) {
        (state.positionMs.toFloat() / state.durationMs.toFloat()).coerceIn(0f, 1f)
    } else 0f
    val animatedProgress by animateFloatAsState(
        targetValue = rawProgress,
        animationSpec = tween(durationMillis = 350, easing = FastOutSlowInEasing),
        label = "track_progress"
    )

    // Subtle pulsing aura on pure black OLED while playing
    val infiniteTransition = rememberInfiniteTransition(label = "aura")
    val pulseAlpha by infiniteTransition.animateFloat(
        initialValue = 0.08f,
        targetValue = 0.22f,
        animationSpec = infiniteRepeatable(
            animation = tween(1800, easing = FastOutSlowInEasing),
            repeatMode = RepeatMode.Reverse
        ),
        label = "pulse_alpha"
    )
    val auraAlpha = if (state.isPlaying) pulseAlpha else 0.07f

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(WatchPalette.Background)
            .focusRequester(focusRequester)
            .focusable()
            .onRotaryScrollEvent { ev ->
                // Smooth bezel/crown rotary volume control on Now Playing
                rotaryAccum += ev.verticalScrollPixels
                val threshold = 48f
                if (abs(rotaryAccum) >= threshold) {
                    val dir = if (rotaryAccum > 0f) AudioManager.ADJUST_LOWER else AudioManager.ADJUST_RAISE
                    rotaryAccum = 0f
                    audioManager.adjustStreamVolume(AudioManager.STREAM_MUSIC, dir, 0)
                    val maxV = audioManager.getStreamMaxVolume(AudioManager.STREAM_MUSIC).coerceAtLeast(1)
                    val curV = audioManager.getStreamVolume(AudioManager.STREAM_MUSIC)
                    volumeFraction = curV.toFloat() / maxV.toFloat()
                    showVolumeHud = true
                    volumeHudTick++
                    haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                }
                true
            }
    ) {
        // Subtle OLED ambient radial glow in the center (keeps outer bezel pure #000000)
        Canvas(modifier = Modifier.fillMaxSize()) {
            drawCircle(
                brush = Brush.radialGradient(
                    colors = listOf(
                        (if (track?.isLossless == true) WatchPalette.Cyan else WatchPalette.Amber)
                            .copy(alpha = auraAlpha),
                        Color.Transparent
                    ),
                    radius = size.minDimension * 0.44f
                )
            )
            // Outer progress track & luminous ring
            val stroke = 3.5.dp.toPx()
            val pad = 3.dp.toPx()
            val arcSize = Size(size.width - stroke - pad * 2, size.height - stroke - pad * 2)
            val topLeft = Offset(stroke / 2 + pad, stroke / 2 + pad)

            drawArc(
                color = Color(0x1EFFFFFF),
                startAngle = 140f,
                sweepAngle = 260f,
                useCenter = false,
                topLeft = topLeft,
                size = arcSize,
                style = Stroke(width = stroke, cap = StrokeCap.Round)
            )
            drawArc(
                brush = Brush.sweepGradient(
                    listOf(WatchPalette.Cyan, WatchPalette.Amber, WatchPalette.Cyan)
                ),
                startAngle = 140f,
                sweepAngle = 260f * (if (showVolumeHud) volumeFraction else animatedProgress),
                useCenter = false,
                topLeft = topLeft,
                size = arcSize,
                style = Stroke(width = stroke, cap = StrokeCap.Round)
            )
        }

        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(horizontal = 14.dp, vertical = 12.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.SpaceBetween
        ) {
            // Top glass status pills
            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                Spacer(modifier = Modifier.height(6.dp))
                Row(
                    horizontalArrangement = Arrangement.spacedBy(4.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    GlassPill(
                        text = track?.qualityBadge ?: "LOSSLESS",
                        accentColor = WatchPalette.Cyan,
                        active = track?.isLossless == true
                    )
                    val gainSign = if (state.appliedGainDb >= 0f) "+" else ""
                    val normText = if (abs(state.appliedGainDb) < 0.05f && track?.loudnessLufs == null) {
                        "${state.loudnessTarget.lufs.toInt()} LUFS"
                    } else {
                        "$gainSign${"%.1f".format(state.appliedGainDb)} dB"
                    }
                    GlassPill(
                        text = normText,
                        accentColor = WatchPalette.Amber,
                        active = true,
                        onClick = onOpenNorm
                    )
                }
            }

            // Center Glass Track Banner
            GlassCard(
                modifier = Modifier.fillMaxWidth().padding(horizontal = 4.dp),
                shape = RoundedCornerShape(18.dp),
                accentColor = if (track?.isLossless == true) WatchPalette.Cyan else WatchPalette.Amber,
                highlighted = state.isPlaying,
                padding = PaddingValues(horizontal = 10.dp, vertical = 7.dp),
                onClick = onOpenLibrary
            ) {
                Column(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalAlignment = Alignment.CenterHorizontally
                ) {
                    Text(
                        text = track?.title ?: "HiRes Watch",
                        color = WatchPalette.TextPrimary,
                        fontSize = 13.sp,
                        fontWeight = FontWeight.Bold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        textAlign = TextAlign.Center
                    )
                    Text(
                        text = track?.artist ?: "Mở Companion trên ĐT để đồng bộ",
                        color = WatchPalette.TextSecondary,
                        fontSize = 9.5.sp,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        textAlign = TextAlign.Center
                    )
                    Spacer(modifier = Modifier.height(2.dp))
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.Center
                    ) {
                        Text(
                            text = "EQ: ${state.activePreset.name}",
                            color = WatchPalette.Cyan,
                            fontSize = 8.5.sp,
                            maxLines = 1,
                            modifier = Modifier.clickable { onOpenEq() }
                        )
                        if (state.companionConnected) {
                            Spacer(modifier = Modifier.width(6.dp))
                            Icon(
                                imageVector = Icons.Rounded.PhoneAndroid,
                                contentDescription = "Đã nối điện thoại",
                                tint = WatchPalette.Green,
                                modifier = Modifier.size(10.dp)
                            )
                        }
                    }
                }
            }

            // Glass Transport Controls
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                GlassCircleButton(
                    icon = Icons.Rounded.SkipPrevious,
                    contentDesc = "Lùi bài",
                    size = 36.dp,
                    iconSize = 20.dp,
                    onClick = onPrev
                )
                GlassCircleButton(
                    icon = if (state.isPlaying) Icons.Rounded.Pause else Icons.Rounded.PlayArrow,
                    contentDesc = "Phát / Tạm dừng",
                    size = 48.dp,
                    iconSize = 26.dp,
                    accentColor = WatchPalette.Cyan,
                    highlighted = true,
                    onClick = onTogglePlay
                )
                GlassCircleButton(
                    icon = Icons.Rounded.SkipNext,
                    contentDesc = "Sang bài",
                    size = 36.dp,
                    iconSize = 20.dp,
                    onClick = onNext
                )
            }

            // Bottom Glass Navigation Dock
            GlassCard(
                modifier = Modifier.fillMaxWidth().padding(horizontal = 6.dp),
                shape = CircleShape,
                padding = PaddingValues(horizontal = 6.dp, vertical = 4.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceEvenly,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    QuickDockIcon(Icons.Rounded.LibraryMusic, "Nhạc", WatchPalette.TextPrimary, onOpenLibrary)
                    QuickDockIcon(Icons.Rounded.GraphicEq, "EQ", WatchPalette.Cyan, onOpenEq)
                    QuickDockIcon(Icons.Rounded.Balance, "LUFS", WatchPalette.Amber, onOpenNorm)
                    QuickDockIcon(Icons.Rounded.AccountCircle, "TK", WatchPalette.Spotify, onOpenPlatforms)
                    QuickDockIcon(
                        Icons.Rounded.Wifi,
                        "Sync",
                        if (state.wifiServerRunning || state.companionConnected) WatchPalette.Green
                        else WatchPalette.TextSecondary,
                        onOpenTransfer
                    )
                }
            }
        }

        // Smooth Bezel Rotary Volume HUD overlay
        AnimatedVisibility(
            visible = showVolumeHud,
            enter = fadeIn(tween(120)),
            exit = fadeOut(tween(250)),
            modifier = Modifier.align(Alignment.TopCenter).padding(top = 18.dp)
        ) {
            GlassCard(
                shape = CircleShape,
                accentColor = WatchPalette.Cyan,
                highlighted = true,
                padding = PaddingValues(horizontal = 10.dp, vertical = 4.dp)
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(
                        imageVector = Icons.Rounded.VolumeUp,
                        contentDescription = null,
                        tint = WatchPalette.Cyan,
                        modifier = Modifier.size(13.dp)
                    )
                    Spacer(modifier = Modifier.width(4.dp))
                    Text(
                        text = "${(volumeFraction * 100).toInt()}%",
                        color = Color.White,
                        fontSize = 10.sp,
                        fontWeight = FontWeight.Bold
                    )
                }
            }
        }
    }
}

@Composable
private fun QuickDockIcon(
    icon: ImageVector,
    label: String,
    tint: Color,
    onClick: () -> Unit
) {
    Column(
        horizontalAlignment = Alignment.CenterHorizontally,
        modifier = Modifier
            .clip(RoundedCornerShape(8.dp))
            .clickable { onClick() }
            .padding(horizontal = 4.dp, vertical = 1.dp)
    ) {
        Icon(
            imageVector = icon,
            contentDescription = label,
            tint = tint,
            modifier = Modifier.size(14.dp)
        )
        Text(
            text = label,
            fontSize = 7.sp,
            color = WatchPalette.TextSecondary,
            maxLines = 1
        )
    }
}
