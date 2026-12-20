package com.example.ui.components

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.example.ui.theme.StatusConnected
import com.example.ui.theme.StatusError

val DroprBrandEmerald = Color(0xFF22E07A)
val DroprBrandMint = Color(0xFFE4FFF0)
val DroprBrandObsidian = Color(0xFF060A08)

enum class DroprMarkMode {
    IDLE,
    BREATHE,
    BEACON,
    SCANNING,
    TRANSFERRING,
}

/**
 * Flagship Dropr "Orbital Handshake" brand mark — two counter-balanced interlocking portal arcs
 * symbolizing direct encrypted peer-to-peer transfer between two devices.
 */
@Composable
fun DroprBrandMark(
    modifier: Modifier = Modifier,
    badgeSize: Dp = 36.dp,
    mode: DroprMarkMode = DroprMarkMode.IDLE,
    progress: Float = 0f,
    emeraldColor: Color = DroprBrandEmerald,
    mintColor: Color = DroprBrandMint,
    backgroundColor: Color = DroprBrandObsidian,
) {
    val infinite = rememberInfiniteTransition(label = "dropr_mark")

    val slowOuterRotation by infinite.animateFloat(
        initialValue = 0f,
        targetValue = 360f,
        animationSpec = infiniteRepeatable(tween(4200, easing = LinearEasing), RepeatMode.Restart),
        label = "outer_scan",
    )
    val fastOuterRotation by infinite.animateFloat(
        initialValue = 0f,
        targetValue = 360f,
        animationSpec = infiniteRepeatable(tween(1800, easing = LinearEasing), RepeatMode.Restart),
        label = "outer_xfer",
    )
    val outerRotation = when (mode) {
        DroprMarkMode.SCANNING -> slowOuterRotation
        DroprMarkMode.TRANSFERRING -> fastOuterRotation
        else -> 0f
    }

    val slowInnerRotation by infinite.animateFloat(
        initialValue = 360f,
        targetValue = 0f,
        animationSpec = infiniteRepeatable(tween(3000, easing = LinearEasing), RepeatMode.Restart),
        label = "inner_scan",
    )
    val fastInnerRotation by infinite.animateFloat(
        initialValue = 360f,
        targetValue = 0f,
        animationSpec = infiniteRepeatable(tween(1400, easing = LinearEasing), RepeatMode.Restart),
        label = "inner_xfer",
    )
    val innerRotation = when (mode) {
        DroprMarkMode.SCANNING -> slowInnerRotation
        DroprMarkMode.TRANSFERRING -> fastInnerRotation
        else -> 0f
    }

    val activeBreatheScale by infinite.animateFloat(
        initialValue = 0.96f,
        targetValue = 1.04f,
        animationSpec = infiniteRepeatable(
            animation = tween(1900, easing = FastOutSlowInEasing),
            repeatMode = RepeatMode.Reverse,
        ),
        label = "breathe",
    )
    val breatheScale = if (mode == DroprMarkMode.BREATHE || mode == DroprMarkMode.BEACON) {
        activeBreatheScale
    } else {
        1f
    }

    val activeBeaconPulse1 by infinite.animateFloat(
        initialValue = 0f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(
            animation = tween(2600, easing = FastOutSlowInEasing),
            repeatMode = RepeatMode.Restart,
        ),
        label = "beacon_1",
    )
    val activeBeaconPulse2 by infinite.animateFloat(
        initialValue = 0f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(
            animation = tween(2600, delayMillis = 1300, easing = FastOutSlowInEasing),
            repeatMode = RepeatMode.Restart,
        ),
        label = "beacon_2",
    )
    val beaconPulse1 = if (mode == DroprMarkMode.BEACON) activeBeaconPulse1 else 0f
    val beaconPulse2 = if (mode == DroprMarkMode.BEACON) activeBeaconPulse2 else 0f

    val outerContainerSize = if (mode == DroprMarkMode.BEACON) badgeSize * 1.9f else badgeSize

    Box(
        modifier = modifier.size(outerContainerSize),
        contentAlignment = Alignment.Center,
    ) {
        if (mode == DroprMarkMode.BEACON) {
            Canvas(modifier = Modifier.size(outerContainerSize)) {
                val baseR = (badgeSize.toPx() / 2f) * 0.92f
                val maxExtra = (size.minDimension / 2f) - baseR
                listOf(beaconPulse1, beaconPulse2).forEach { p ->
                    drawCircle(
                        color = emeraldColor.copy(alpha = (1f - p) * 0.28f),
                        radius = baseR + maxExtra * p,
                        style = Stroke(width = 2.dp.toPx()),
                    )
                }
            }
        }

        Box(
            modifier = Modifier
                .size(badgeSize)
                .graphicsLayer {
                    scaleX = breatheScale
                    scaleY = breatheScale
                }
                .clip(RoundedCornerShape(badgeSize * 0.28f))
                .background(backgroundColor),
            contentAlignment = Alignment.Center,
        ) {
            Canvas(modifier = Modifier.size(badgeSize)) {
                val s = size.minDimension
                val cx = size.width / 2f
                val cy = size.height / 2f

                // Match exact 108dp vector proportions inside 74dp visual crop
                val unit = s / 74f
                val rOut = 24.5f * unit
                val rIn = 13.0f * unit
                val wOut = 7.0f * unit
                val wIn = 6.0f * unit

                rotate(degrees = outerRotation, pivot = Offset(cx, cy)) {
                    val outStroke = Stroke(width = wOut, cap = StrokeCap.Round)
                    drawArc(
                        color = emeraldColor,
                        startAngle = 145f,
                        sweepAngle = 150f,
                        useCenter = false,
                        topLeft = Offset(cx - rOut, cy - rOut),
                        size = Size(rOut * 2f, rOut * 2f),
                        style = outStroke,
                    )
                    drawArc(
                        color = mintColor,
                        startAngle = -35f,
                        sweepAngle = 150f,
                        useCenter = false,
                        topLeft = Offset(cx - rOut, cy - rOut),
                        size = Size(rOut * 2f, rOut * 2f),
                        style = outStroke,
                    )
                }

                rotate(degrees = innerRotation, pivot = Offset(cx, cy)) {
                    val inStroke = Stroke(width = wIn, cap = StrokeCap.Round)
                    drawArc(
                        color = mintColor,
                        startAngle = 145f,
                        sweepAngle = 150f,
                        useCenter = false,
                        topLeft = Offset(cx - rIn, cy - rIn),
                        size = Size(rIn * 2f, rIn * 2f),
                        style = inStroke,
                    )
                    drawArc(
                        color = emeraldColor,
                        startAngle = -35f,
                        sweepAngle = 150f,
                        useCenter = false,
                        topLeft = Offset(cx - rIn, cy - rIn),
                        size = Size(rIn * 2f, rIn * 2f),
                        style = inStroke,
                    )
                }

                if (mode == DroprMarkMode.TRANSFERRING && progress > 0f) {
                    val ringR = s * 0.44f
                    drawArc(
                        color = emeraldColor.copy(alpha = 0.25f),
                        startAngle = 0f,
                        sweepAngle = 360f,
                        useCenter = false,
                        topLeft = Offset(cx - ringR, cy - ringR),
                        size = Size(ringR * 2f, ringR * 2f),
                        style = Stroke(width = 2.5f * unit),
                    )
                    drawArc(
                        color = emeraldColor,
                        startAngle = -90f,
                        sweepAngle = (progress.coerceIn(0f, 1f)) * 360f,
                        useCenter = false,
                        topLeft = Offset(cx - ringR, cy - ringR),
                        size = Size(ringR * 2f, ringR * 2f),
                        style = Stroke(width = 2.5f * unit, cap = StrokeCap.Round),
                    )
                }
            }
        }
    }
}

/**
 * Spring-pop circular badge with animated stroke drawing for transfer outcomes.
 */
@Composable
fun AnimatedOutcomeBadge(
    isPositive: Boolean,
    modifier: Modifier = Modifier,
    badgeSize: Dp = 56.dp,
) {
    val scale = remember { Animatable(0.4f) }
    val drawProgress = remember { Animatable(0f) }
    val tint = if (isPositive) StatusConnected else StatusError

    LaunchedEffect(isPositive) {
        scale.snapTo(0.4f)
        drawProgress.snapTo(0f)
        scale.animateTo(
            targetValue = 1f,
            animationSpec = spring(
                dampingRatio = Spring.DampingRatioMediumBouncy,
                stiffness = Spring.StiffnessMediumLow,
            ),
        )
        drawProgress.animateTo(
            targetValue = 1f,
            animationSpec = tween(durationMillis = 360, easing = FastOutSlowInEasing),
        )
    }

    Box(
        modifier = modifier
            .size(badgeSize)
            .graphicsLayer {
                scaleX = scale.value
                scaleY = scale.value
            }
            .clip(CircleShape)
            .background(tint.copy(alpha = 0.16f)),
        contentAlignment = Alignment.Center,
    ) {
        Canvas(modifier = Modifier.size(badgeSize * 0.48f)) {
            val w = size.width
            val h = size.height
            val p = drawProgress.value
            val stroke = Stroke(
                width = 3.2.dp.toPx(),
                cap = StrokeCap.Round,
                join = StrokeJoin.Round,
            )

            if (isPositive) {
                val p1 = Offset(w * 0.15f, h * 0.54f)
                val p2 = Offset(w * 0.40f, h * 0.78f)
                val p3 = Offset(w * 0.86f, h * 0.24f)
                val path = Path().apply {
                    moveTo(p1.x, p1.y)
                    if (p <= 0.42f) {
                        val t = (p / 0.42f).coerceIn(0f, 1f)
                        lineTo(p1.x + (p2.x - p1.x) * t, p1.y + (p2.y - p1.y) * t)
                    } else {
                        lineTo(p2.x, p2.y)
                        val t = ((p - 0.42f) / 0.58f).coerceIn(0f, 1f)
                        lineTo(p2.x + (p3.x - p2.x) * t, p2.y + (p3.y - p2.y) * t)
                    }
                }
                drawPath(path = path, color = tint, style = stroke)
            } else {
                val s1 = (p * 2f).coerceIn(0f, 1f)
                val s2 = ((p - 0.5f) * 2f).coerceIn(0f, 1f)
                if (s1 > 0f) {
                    drawLine(
                        color = tint,
                        start = Offset(w * 0.22f, h * 0.22f),
                        end = Offset(w * (0.22f + 0.56f * s1), h * (0.22f + 0.56f * s1)),
                        strokeWidth = stroke.width,
                        cap = StrokeCap.Round,
                    )
                }
                if (s2 > 0f) {
                    drawLine(
                        color = tint,
                        start = Offset(w * 0.78f, h * 0.22f),
                        end = Offset(w * (0.78f - 0.56f * s2), h * (0.22f + 0.56f * s2)),
                        strokeWidth = stroke.width,
                        cap = StrokeCap.Round,
                    )
                }
            }
        }
    }
}
