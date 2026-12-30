package com.hireswatch.companion.ui

import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

object PhonePalette {
    val Background = Color(0xFF000000)
    val Cyan = Color(0xFF22D3EE)
    val Amber = Color(0xFFF59E0B)
    val Green = Color(0xFF22C55E)
    val Red = Color(0xFFEF4444)
    val TextPrimary = Color(0xFFFFFFFF)
    val TextSecondary = Color(0xFFA1A1AA)
    val Spotify = Color(0xFF1DB954)
    val YouTube = Color(0xFFFF0033)
    val SoundCloud = Color(0xFFFF5500)
}

private val PhoneDarkColors = darkColorScheme(
    primary = PhonePalette.Cyan,
    secondary = PhonePalette.Amber,
    background = PhonePalette.Background,
    surface = Color(0xFF0A0A0D),
    onPrimary = Color.Black,
    onSecondary = Color.Black,
    onBackground = PhonePalette.TextPrimary,
    onSurface = PhonePalette.TextPrimary
)

@Composable
fun PhoneCompanionTheme(content: @Composable () -> Unit) {
    MaterialTheme(colorScheme = PhoneDarkColors, content = content)
}

@Composable
fun PhoneGlassCard(
    modifier: Modifier = Modifier,
    shape: Shape = RoundedCornerShape(22.dp),
    accentColor: Color = PhonePalette.Cyan,
    highlighted: Boolean = false,
    padding: PaddingValues = PaddingValues(16.dp),
    onClick: (() -> Unit)? = null,
    content: @Composable BoxScope.() -> Unit
) {
    val interaction = remember { MutableInteractionSource() }
    val pressed by interaction.collectIsPressedAsState()
    val scale by animateFloatAsState(
        targetValue = if (pressed && onClick != null) 0.97f else 1f,
        animationSpec = spring(dampingRatio = Spring.DampingRatioMediumBouncy),
        label = "phone_glass_scale"
    )

    val bg = if (highlighted) {
        Brush.verticalGradient(
            listOf(accentColor.copy(0.24f), accentColor.copy(0.08f), Color(0x0EFFFFFF))
        )
    } else {
        Brush.verticalGradient(
            listOf(Color(0x1EFFFFFF), Color(0x0DFFFFFF), Color(0x06FFFFFF))
        )
    }

    val border = Brush.linearGradient(
        listOf(
            if (highlighted) accentColor.copy(0.70f) else Color(0x45FFFFFF),
            accentColor.copy(if (highlighted) 0.35f else 0.16f),
            Color(0x10FFFFFF)
        )
    )

    val clickMod = if (onClick != null) {
        Modifier.clickable(interactionSource = interaction, indication = null, onClick = onClick)
    } else Modifier

    Box(
        modifier = modifier
            .graphicsLayer {
                scaleX = scale
                scaleY = scale
            }
            .clip(shape)
            .background(bg)
            .border(1.dp, border, shape)
            .then(clickMod)
            .padding(padding),
        content = content
    )
}

@Composable
fun PhoneGlassPill(
    text: String,
    accentColor: Color = PhonePalette.Cyan,
    active: Boolean = false,
    onClick: (() -> Unit)? = null
) {
    PhoneGlassCard(
        shape = CircleShape,
        accentColor = accentColor,
        highlighted = active,
        padding = PaddingValues(horizontal = 12.dp, vertical = 6.dp),
        onClick = onClick
    ) {
        Text(
            text = text,
            color = if (active) accentColor else PhonePalette.TextPrimary,
            fontSize = 12.sp,
            fontWeight = FontWeight.SemiBold,
            maxLines = 1
        )
    }
}
