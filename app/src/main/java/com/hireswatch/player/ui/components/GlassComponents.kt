package com.hireswatch.player.ui.components

import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.wear.compose.foundation.ExperimentalWearFoundationApi
import androidx.wear.compose.foundation.RequestFocusWhenActive
import androidx.wear.compose.foundation.lazy.ScalingLazyColumn
import androidx.wear.compose.foundation.lazy.ScalingLazyListScope
import androidx.wear.compose.foundation.lazy.rememberScalingLazyListState
import androidx.wear.compose.foundation.rememberActiveFocusRequester
import androidx.wear.compose.foundation.rotary.RotaryScrollableDefaults
import androidx.wear.compose.foundation.rotary.rotaryScrollable
import androidx.wear.compose.material.Icon
import androidx.wear.compose.material.PositionIndicator
import androidx.wear.compose.material.Scaffold
import androidx.wear.compose.material.Text
import androidx.wear.compose.material.Vignette
import androidx.wear.compose.material.VignettePosition
import com.hireswatch.player.ui.theme.WatchPalette

/**
 * Pure black OLED container with smooth rotary bezel/crown scrolling,
 * Samsung Galaxy Watch haptic detents, and curved position indicator.
 */
@OptIn(ExperimentalWearFoundationApi::class)
@Composable
fun GlassWatchListScaffold(
    contentPadding: PaddingValues = PaddingValues(horizontal = 10.dp, vertical = 24.dp),
    content: ScalingLazyListScope.() -> Unit
) {
    val listState = rememberScalingLazyListState()
    val focusRequester = rememberActiveFocusRequester()
    RequestFocusWhenActive(focusRequester)

    val rotaryBehavior = RotaryScrollableDefaults.behavior(
        scrollableState = listState,
        hapticFeedbackEnabled = true
    )

    Scaffold(
        modifier = Modifier
            .fillMaxSize()
            .background(WatchPalette.Background),
        vignette = { Vignette(vignettePosition = VignettePosition.TopAndBottom) },
        positionIndicator = { PositionIndicator(scalingLazyListState = listState) }
    ) {
        ScalingLazyColumn(
            state = listState,
            rotaryScrollableBehavior = null,
            modifier = Modifier
                .fillMaxSize()
                .background(WatchPalette.Background)
                .rotaryScrollable(
                    behavior = rotaryBehavior,
                    focusRequester = focusRequester
                ),
            contentPadding = contentPadding,
            verticalArrangement = Arrangement.spacedBy(6.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            content = content
        )
    }
}

@Composable
fun GlassCard(
    modifier: Modifier = Modifier,
    shape: Shape = RoundedCornerShape(18.dp),
    accentColor: Color = WatchPalette.Cyan,
    highlighted: Boolean = false,
    padding: PaddingValues = PaddingValues(horizontal = 12.dp, vertical = 9.dp),
    onClick: (() -> Unit)? = null,
    content: @Composable BoxScope.() -> Unit
) {
    val interactionSource = remember { MutableInteractionSource() }
    val pressed by interactionSource.collectIsPressedAsState()
    val scale by animateFloatAsState(
        targetValue = if (pressed && onClick != null) 0.95f else 1f,
        animationSpec = spring(
            dampingRatio = Spring.DampingRatioMediumBouncy,
            stiffness = Spring.StiffnessMedium
        ),
        label = "glass_scale"
    )

    val bgBrush = if (highlighted) {
        Brush.verticalGradient(
            listOf(
                accentColor.copy(alpha = 0.28f),
                accentColor.copy(alpha = 0.10f),
                Color(0x10FFFFFF)
            )
        )
    } else {
        Brush.verticalGradient(
            listOf(
                Color(0x22FFFFFF),
                Color(0x0EFFFFFF),
                Color(0x08FFFFFF)
            )
        )
    }

    val borderBrush = Brush.linearGradient(
        listOf(
            if (highlighted) accentColor.copy(alpha = 0.75f) else WatchPalette.GlassBorderTop,
            accentColor.copy(alpha = if (highlighted) 0.45f else 0.18f),
            WatchPalette.GlassBorderBottom
        )
    )

    val clickMod = if (onClick != null) {
        Modifier.clickable(
            interactionSource = interactionSource,
            indication = null,
            onClick = onClick
        )
    } else {
        Modifier
    }

    Box(
        modifier = modifier
            .graphicsLayer {
                scaleX = scale
                scaleY = scale
            }
            .clip(shape)
            .background(bgBrush)
            .border(width = 0.9.dp, brush = borderBrush, shape = shape)
            .then(clickMod)
            .padding(padding),
        content = content
    )
}

@Composable
fun GlassChip(
    title: String,
    subtitle: String? = null,
    icon: ImageVector? = null,
    accentColor: Color = WatchPalette.Cyan,
    highlighted: Boolean = false,
    enabled: Boolean = true,
    onClick: () -> Unit
) {
    GlassCard(
        modifier = Modifier
            .fillMaxWidth()
            .graphicsLayer { alpha = if (enabled) 1f else 0.5f },
        shape = RoundedCornerShape(22.dp),
        accentColor = accentColor,
        highlighted = highlighted,
        padding = PaddingValues(horizontal = 12.dp, vertical = 9.dp),
        onClick = if (enabled) onClick else null
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically
        ) {
            if (icon != null) {
                Box(
                    modifier = Modifier
                        .size(28.dp)
                        .clip(CircleShape)
                        .background(
                            if (highlighted) accentColor.copy(alpha = 0.28f)
                            else Color(0x16FFFFFF)
                        ),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        imageVector = icon,
                        contentDescription = null,
                        tint = if (highlighted) accentColor else accentColor.copy(alpha = 0.9f),
                        modifier = Modifier.size(16.dp)
                    )
                }
                Spacer(modifier = Modifier.width(8.dp))
            }
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = title,
                    color = WatchPalette.TextPrimary,
                    fontSize = 11.sp,
                    fontWeight = if (highlighted) FontWeight.Bold else FontWeight.SemiBold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                if (!subtitle.isNullOrBlank()) {
                    Text(
                        text = subtitle,
                        color = if (highlighted) accentColor.copy(alpha = 0.92f) else WatchPalette.TextSecondary,
                        fontSize = 8.5.sp,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }
        }
    }
}

@Composable
fun GlassCircleButton(
    icon: ImageVector,
    contentDesc: String,
    size: Dp = 36.dp,
    iconSize: Dp = 19.dp,
    accentColor: Color = WatchPalette.Cyan,
    highlighted: Boolean = false,
    onClick: () -> Unit
) {
    GlassCard(
        modifier = Modifier.size(size),
        shape = CircleShape,
        accentColor = accentColor,
        highlighted = highlighted,
        padding = PaddingValues(0.dp),
        onClick = onClick
    ) {
        Icon(
            imageVector = icon,
            contentDescription = contentDesc,
            tint = if (highlighted) accentColor else WatchPalette.TextPrimary,
            modifier = Modifier
                .size(iconSize)
                .align(Alignment.Center)
        )
    }
}

@Composable
fun GlassPill(
    text: String,
    accentColor: Color = WatchPalette.Cyan,
    active: Boolean = false,
    onClick: (() -> Unit)? = null
) {
    GlassCard(
        shape = CircleShape,
        accentColor = accentColor,
        highlighted = active,
        padding = PaddingValues(horizontal = 8.dp, vertical = 3.dp),
        onClick = onClick
    ) {
        Text(
            text = text,
            color = if (active) accentColor else WatchPalette.TextPrimary,
            fontSize = 8.5.sp,
            fontWeight = FontWeight.Bold,
            maxLines = 1
        )
    }
}
