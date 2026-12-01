package com.viluong.trolyai

import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.composed
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

enum class LiquidThemeColor(
    val id: String,
    val label: String,
    val primary: Color,
    val secondary: Color,
    val glow: Color,
    val bgTop: Color,
    val bgBottom: Color
) {
    SKY_BLUE(
        id = "sky_blue",
        label = "Xanh da trời",
        primary = Color(0xFF38BDF8),
        secondary = Color(0xFF0284C7),
        glow = Color(0xFF7DD3FC),
        bgTop = Color(0xFF082F49),
        bgBottom = Color(0xFF030712)
    ),
    ROYAL_BLUE(
        id = "royal_blue",
        label = "Xanh dương",
        primary = Color(0xFF3B82F6),
        secondary = Color(0xFF1D4ED8),
        glow = Color(0xFF93C5FD),
        bgTop = Color(0xFF172554),
        bgBottom = Color(0xFF030712)
    ),
    LIQUID_PURPLE(
        id = "liquid_purple",
        label = "Tím kính lỏng",
        primary = Color(0xFFA855F7),
        secondary = Color(0xFF7E22CE),
        glow = Color(0xFFD8B4FE),
        bgTop = Color(0xFF2E1065),
        bgBottom = Color(0xFF090514)
    ),
    CYAN_GLASS(
        id = "cyan_glass",
        label = "Xanh ngọc",
        primary = Color(0xFF06B6D4),
        secondary = Color(0xFF0E7490),
        glow = Color(0xFF67E8F9),
        bgTop = Color(0xFF083344),
        bgBottom = Color(0xFF040A10)
    ),
    AMBER_GOLD(
        id = "amber_gold",
        label = "Hổ phách",
        primary = Color(0xFFF59E0B),
        secondary = Color(0xFFB45309),
        glow = Color(0xFFFCD34D),
        bgTop = Color(0xFF451A03),
        bgBottom = Color(0xFF0A0603)
    ),
    GRAPHITE_DARK(
        id = "graphite_dark",
        label = "Than chì",
        primary = Color(0xFF94A3B8),
        secondary = Color(0xFF475569),
        glow = Color(0xFFE2E8F0),
        bgTop = Color(0xFF1E293B),
        bgBottom = Color(0xFF06080D)
    );

    companion object {
        fun fromId(id: String?): LiquidThemeColor {
            return entries.firstOrNull { it.id == id } ?: LIQUID_PURPLE
        }
    }
}

fun Modifier.liquidGlass3D(
    accent: Color,
    shape: Shape = RoundedCornerShape(22.dp),
    elevation: Dp = 10.dp,
    glassAlpha: Float = 0.22f
): Modifier = composed {
    val fillBrush = Brush.linearGradient(
        colors = listOf(
            Color.White.copy(alpha = glassAlpha + 0.10f),
            accent.copy(alpha = glassAlpha + 0.08f),
            Color.White.copy(alpha = glassAlpha * 0.45f)
        ),
        start = Offset(0f, 0f),
        end = Offset(420f, 420f)
    )
    val rimBrush = Brush.linearGradient(
        colors = listOf(
            Color.White.copy(alpha = 0.65f),
            accent.copy(alpha = 0.55f),
            Color.White.copy(alpha = 0.14f)
        )
    )
    this
        .shadow(
            elevation = elevation,
            shape = shape,
            ambientColor = accent.copy(alpha = 0.35f),
            spotColor = accent.copy(alpha = 0.45f)
        )
        .clip(shape)
        .background(fillBrush, shape)
        .border(BorderStroke(1.2.dp, rimBrush), shape)
}

@Composable
fun LiquidGlassCard(
    theme: LiquidThemeColor,
    modifier: Modifier = Modifier,
    shape: Shape = RoundedCornerShape(22.dp),
    contentPadding: PaddingValues = PaddingValues(14.dp),
    onClick: (() -> Unit)? = null,
    content: @Composable BoxScope.() -> Unit
) {
    val clickMod = if (onClick != null) {
        Modifier.clickable(
            interactionSource = remember { MutableInteractionSource() },
            indication = null,
            onClick = onClick
        )
    } else {
        Modifier
    }
    Box(
        modifier = modifier
            .liquidGlass3D(accent = theme.primary, shape = shape)
            .then(clickMod)
            .padding(contentPadding),
        content = content
    )
}

@Composable
fun Liquid3DButton(
    text: String,
    theme: LiquidThemeColor,
    modifier: Modifier = Modifier,
    onClick: () -> Unit
) {
    val brush = Brush.horizontalGradient(
        colors = listOf(
            theme.primary.copy(alpha = 0.90f),
            theme.secondary.copy(alpha = 0.88f),
            theme.glow.copy(alpha = 0.55f)
        )
    )
    Box(
        modifier = modifier
            .shadow(8.dp, RoundedCornerShape(18.dp), spotColor = theme.primary)
            .clip(RoundedCornerShape(18.dp))
            .background(brush)
            .border(1.2.dp, Color.White.copy(alpha = 0.55f), RoundedCornerShape(18.dp))
            .clickable(onClick = onClick)
            .padding(horizontal = 16.dp, vertical = 11.dp),
        contentAlignment = Alignment.Center
    ) {
        Text(
            text = text,
            color = Color.White,
            fontWeight = FontWeight.SemiBold,
            fontSize = 14.sp
        )
    }
}

@Composable
fun Liquid3DCheckBox(
    checked: Boolean,
    theme: LiquidThemeColor,
    onToggle: () -> Unit,
    modifier: Modifier = Modifier
) {
    val boxShape = RoundedCornerShape(10.dp)
    val bg = if (checked) {
        Brush.linearGradient(listOf(theme.glow.copy(alpha = 0.9f), theme.secondary))
    } else {
        Brush.linearGradient(listOf(Color.White.copy(alpha = 0.16f), Color.White.copy(alpha = 0.05f)))
    }
    Box(
        modifier = modifier
            .size(26.dp)
            .shadow(if (checked) 6.dp else 2.dp, boxShape, spotColor = theme.primary)
            .clip(boxShape)
            .background(bg)
            .border(
                width = 1.2.dp,
                color = if (checked) Color.White.copy(alpha = 0.85f) else Color.White.copy(alpha = 0.35f),
                shape = boxShape
            )
            .clickable(onClick = onToggle),
        contentAlignment = Alignment.Center
    ) {
        if (checked) {
            Text(
                text = "✓",
                color = Color.White,
                fontWeight = FontWeight.Bold,
                fontSize = 15.sp
            )
        }
    }
}

@Composable
fun LiquidVolumeBar(
    value: Float,
    theme: LiquidThemeColor,
    onValueChange: (Float) -> Unit,
    modifier: Modifier = Modifier
) {
    val clamped = value.coerceIn(0f, 1f)
    val barShape = RoundedCornerShape(999.dp)
    Row(
        modifier = modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        Box(
            modifier = Modifier
                .weight(1f)
                .height(16.dp)
                .clip(barShape)
                .background(Color.White.copy(alpha = 0.16f))
                .border(1.dp, Color.White.copy(alpha = 0.35f), barShape)
        ) {
            Box(
                modifier = Modifier
                    .fillMaxWidth(clamped)
                    .fillMaxHeight()
                    .clip(barShape)
                    .background(
                        Brush.horizontalGradient(
                            listOf(
                                Color.White.copy(alpha = 0.92f),
                                theme.glow.copy(alpha = 0.88f),
                                theme.primary
                            )
                        )
                    )
                    .border(1.dp, Color.White.copy(alpha = 0.75f), barShape)
            )
        }
        Liquid3DButton(
            text = "-",
            theme = theme,
            onClick = { onValueChange((clamped - 0.1f).coerceIn(0f, 1f)) }
        )
        Liquid3DButton(
            text = "+",
            theme = theme,
            onClick = { onValueChange((clamped + 0.1f).coerceIn(0f, 1f)) }
        )
    }
}

@Composable
fun LiquidPulseDot(
    active: Boolean,
    isError: Boolean,
    theme: LiquidThemeColor,
    modifier: Modifier = Modifier
) {
    val transition = rememberInfiniteTransition(label = "api_pulse")
    val scale by transition.animateFloat(
        initialValue = 0.85f,
        targetValue = 1.25f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 1100, easing = FastOutSlowInEasing),
            repeatMode = RepeatMode.Reverse
        ),
        label = "pulse_scale"
    )
    val dotColor = when {
        isError -> Color(0xFFEF4444)
        active -> Color(0xFF22D3EE)
        else -> Color(0xFF94A3B8).copy(alpha = 0.55f)
    }
    val effectiveSize = if (active && !isError) (14f * scale).dp else 12.dp
    Box(
        modifier = modifier
            .size(18.dp),
        contentAlignment = Alignment.Center
    ) {
        Box(
            modifier = Modifier
                .size(effectiveSize)
                .shadow(if (active) 8.dp else 2.dp, CircleShape, spotColor = dotColor)
                .clip(CircleShape)
                .background(dotColor)
                .border(1.2.dp, Color.White.copy(alpha = 0.75f), CircleShape)
        )
    }
}
