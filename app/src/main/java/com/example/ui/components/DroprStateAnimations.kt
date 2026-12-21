package com.example.ui.components

import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Bedtime
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.ripple
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.scale
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.R
import com.example.ui.theme.DroprAmberBright
import com.example.ui.theme.DroprCyan
import com.example.ui.theme.DroprEmeraldBright
import com.example.ui.theme.DroprIndigo
import com.example.ui.theme.DroprSky
import com.example.ui.theme.DroprSleepGlow
import com.example.ui.theme.DroprSleepNight
import kotlin.math.PI
import kotlin.math.sin

/**
 * Calm, eye-friendly rotating loading indicator with a single soft arc,
 * subtle Dropr mark, and quiet pulsing dots (no harsh neon or rainbow sweep).
 */
@Composable
fun SearchingLoadingAnimation(
    modifier: Modifier = Modifier,
    diameter: Dp = 140.dp,
    showDots: Boolean = true,
) {
    val accent = DroprCyan
    val trackColor = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.28f)
    val transition = rememberInfiniteTransition(label = "searching_loading")
    val outerAngle by transition.animateFloat(
        initialValue = 0f,
        targetValue = 360f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 2200, easing = LinearEasing),
            repeatMode = RepeatMode.Restart,
        ),
        label = "loading_outer_angle",
    )
    val dotPhase by transition.animateFloat(
        initialValue = 0f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 1600, easing = LinearEasing),
            repeatMode = RepeatMode.Restart,
        ),
        label = "loading_dot_phase",
    )

    Column(
        modifier = modifier,
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Box(
            modifier = Modifier.size(diameter),
            contentAlignment = Alignment.Center,
        ) {
            Canvas(modifier = Modifier.fillMaxSize()) {
                val center = Offset(size.width / 2f, size.height / 2f)
                val strokeWidth = (diameter * 0.03f).toPx().coerceIn(2.8.dp.toPx(), 4.dp.toPx())
                val radius = size.minDimension / 2f - strokeWidth * 2f

                // Quiet neutral track ring
                drawCircle(
                    color = trackColor,
                    radius = radius,
                    center = center,
                    style = Stroke(width = strokeWidth),
                )

                // Soft single-tone rotating arc with faded tail
                rotate(degrees = outerAngle, pivot = center) {
                    val arcBrush = Brush.sweepGradient(
                        0.0f to Color.Transparent,
                        0.45f to accent.copy(alpha = 0.14f),
                        0.85f to accent.copy(alpha = 0.72f),
                        1.0f to accent.copy(alpha = 0.10f),
                        center = center,
                    )
                    drawArc(
                        brush = arcBrush,
                        startAngle = -90f,
                        sweepAngle = 140f,
                        useCenter = false,
                        topLeft = Offset(center.x - radius, center.y - radius),
                        size = Size(radius * 2f, radius * 2f),
                        style = Stroke(width = strokeWidth, cap = StrokeCap.Round),
                    )
                }
            }

            DroprBrandMark(
                badgeSize = diameter * 0.34f,
                mode = DroprMarkMode.IDLE,
                emeraldColor = DroprEmeraldBright.copy(alpha = 0.88f),
                mintColor = DroprSky.copy(alpha = 0.82f),
            )
        }

        if (showDots) {
            Spacer(Modifier.height(10.dp))
            ColorfulLoadingDots(dotSize = 6.dp)
        }
    }
}

/**
 * Quiet, soft single-tone inline loading dots for pairing sheet and headers.
 */
@Composable
fun ColorfulLoadingDots(
    modifier: Modifier = Modifier,
    dotSize: Dp = 6.dp,
    tint: Color = DroprCyan,
) {
    val transition = rememberInfiniteTransition(label = "inline_loading_dots")
    val dotPhase by transition.animateFloat(
        initialValue = 0f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 1500, easing = LinearEasing),
            repeatMode = RepeatMode.Restart,
        ),
        label = "inline_dot_phase",
    )
    Row(
        modifier = modifier,
        horizontalArrangement = Arrangement.spacedBy(6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        repeat(3) { idx ->
            val phase = (dotPhase + idx * 0.24f) % 1f
            val wave = sin(phase * PI * 2.0).toFloat().coerceAtLeast(0f)
            Box(
                modifier = Modifier
                    .scale(0.85f + wave * 0.2f)
                    .alpha(0.24f + wave * 0.46f)
                    .size(dotSize)
                    .clip(CircleShape)
                    .background(tint),
            )
        }
    }
}

/**
 * Calm, cozy, tappable breathing sleep animation with soft slate-indigo aura,
 * muted warm moon, subtle twinkling dots, and floating "z" letters.
 * Tapping wakes Dropr up.
 */
@Composable
fun SleepingBadgeAnimation(
    modifier: Modifier = Modifier,
    size: Dp = 180.dp,
    onClick: (() -> Unit)? = null,
) {
    val wakeLabel = stringResource(R.string.devices_sleep_wake_hint)
    val transition = rememberInfiniteTransition(label = "sleeping_animation")
    val breathScale by transition.animateFloat(
        initialValue = 0.96f,
        targetValue = 1.04f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 3200, easing = FastOutSlowInEasing),
            repeatMode = RepeatMode.Reverse,
        ),
        label = "sleep_breath_scale",
    )
    val haloAlpha by transition.animateFloat(
        initialValue = 0.14f,
        targetValue = 0.28f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 3200, easing = FastOutSlowInEasing),
            repeatMode = RepeatMode.Reverse,
        ),
        label = "sleep_halo_alpha",
    )
    val zProgress1 by transition.animateFloat(
        initialValue = 0f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 3200, easing = LinearEasing),
            repeatMode = RepeatMode.Restart,
        ),
        label = "sleep_z_1",
    )
    val twinkle by transition.animateFloat(
        initialValue = 0.2f,
        targetValue = 0.65f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 2400, easing = FastOutSlowInEasing),
            repeatMode = RepeatMode.Reverse,
        ),
        label = "sleep_star_twinkle",
    )
    val zProgress2 = (zProgress1 + 0.33f) % 1f
    val zProgress3 = (zProgress1 + 0.66f) % 1f

    val interactionSource = remember { MutableInteractionSource() }
    val isPressed by interactionSource.collectIsPressedAsState()
    val pressScale by animateFloatAsState(
        targetValue = if (isPressed) 0.92f else 1f,
        animationSpec = spring(
            dampingRatio = Spring.DampingRatioMediumBouncy,
            stiffness = Spring.StiffnessMedium,
        ),
        label = "sleep_press_scale",
    )

    val clickModifier = if (onClick != null) {
        Modifier
            .graphicsLayer {
                scaleX = pressScale
                scaleY = pressScale
            }
            .clip(CircleShape)
            .clickable(
                interactionSource = interactionSource,
                indication = ripple(bounded = true, color = DroprIndigo),
                role = Role.Button,
                onClick = onClick,
            )
            .semantics { contentDescription = wakeLabel }
            .testTag("wake_dropr_animation_button")
    } else {
        Modifier
    }

    Box(
        modifier = modifier
            .size(size)
            .then(clickModifier),
        contentAlignment = Alignment.Center,
    ) {
        // Gentle quiet night aura
        Box(
            modifier = Modifier
                .size(size * 0.9f)
                .scale(breathScale)
                .clip(CircleShape)
                .background(
                    brush = Brush.radialGradient(
                        colors = listOf(
                            DroprIndigo.copy(alpha = haloAlpha),
                            DroprSleepGlow.copy(alpha = haloAlpha * 0.4f),
                            Color.Transparent,
                        ),
                    ),
                ),
        )

        // Quiet subtle night stars
        TwinkleStar(
            offsetX = -(size.value * 0.29f),
            offsetY = -(size.value * 0.19f),
            dotSize = 4.5.dp,
            color = DroprSky,
            alpha = twinkle,
        )
        TwinkleStar(
            offsetX = -(size.value * 0.22f),
            offsetY = size.value * 0.26f,
            dotSize = 4.dp,
            color = DroprIndigo,
            alpha = 0.8f - twinkle * 0.5f,
        )
        TwinkleStar(
            offsetX = size.value * 0.27f,
            offsetY = size.value * 0.21f,
            dotSize = 5.dp,
            color = DroprAmberBright,
            alpha = twinkle * 0.85f,
        )

        // Core interactive moon badge
        Surface(
            shape = CircleShape,
            color = DroprSleepNight,
            border = BorderStroke(
                width = 1.5.dp,
                color = DroprIndigo.copy(alpha = 0.48f),
            ),
            shadowElevation = 4.dp,
            modifier = Modifier
                .size(size * 0.54f)
                .scale(0.98f + (breathScale - 0.96f) * 0.35f),
        ) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(
                        brush = Brush.radialGradient(
                            colors = listOf(
                                DroprSleepGlow.copy(alpha = 0.55f),
                                DroprSleepNight,
                            ),
                        ),
                    ),
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    imageVector = Icons.Outlined.Bedtime,
                    contentDescription = if (onClick != null) wakeLabel else null,
                    tint = DroprAmberBright.copy(alpha = 0.92f),
                    modifier = Modifier.size(size * 0.25f),
                )
            }
        }

        // Three soft staggered floating "z" letters
        FloatingZ(progress = zProgress1, fontSizeSp = 14, baseX = 28f, baseY = -20f, color = DroprSky.copy(alpha = 0.78f))
        FloatingZ(progress = zProgress2, fontSizeSp = 17, baseX = 39f, baseY = -32f, color = DroprIndigo.copy(alpha = 0.72f))
        FloatingZ(progress = zProgress3, fontSizeSp = 21, baseX = 50f, baseY = -44f, color = DroprSky.copy(alpha = 0.65f))
    }
}

@Composable
private fun TwinkleStar(
    offsetX: Float,
    offsetY: Float,
    dotSize: Dp,
    color: Color,
    alpha: Float,
) {
    Box(
        modifier = Modifier
            .offset(x = offsetX.dp, y = offsetY.dp)
            .alpha(alpha.coerceIn(0.15f, 0.75f))
            .scale(0.85f + alpha.coerceIn(0f, 1f) * 0.2f)
            .size(dotSize)
            .clip(CircleShape)
            .background(color),
    )
}

@Composable
private fun FloatingZ(
    progress: Float,
    fontSizeSp: Int,
    baseX: Float,
    baseY: Float,
    color: Color,
) {
    val alpha = when {
        progress < 0.2f -> progress / 0.2f
        progress > 0.72f -> (1f - progress) / 0.28f
        else -> 1f
    }.coerceIn(0f, 1f) * 0.75f
    val driftY = baseY - progress * 24f
    val driftX = baseX + sin(progress * PI * 2.0).toFloat() * 4f
    val scale = 0.85f + progress * 0.25f

    Text(
        text = "z",
        color = color,
        fontSize = fontSizeSp.sp,
        fontWeight = FontWeight.Medium,
        modifier = Modifier
            .offset(x = driftX.dp, y = driftY.dp)
            .scale(scale)
            .alpha(alpha),
    )
}
