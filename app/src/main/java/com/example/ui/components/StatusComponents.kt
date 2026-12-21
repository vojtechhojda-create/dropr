package com.example.ui.components

import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Computer
import androidx.compose.material.icons.outlined.Smartphone
import androidx.compose.material.icons.outlined.TabletAndroid
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.scale
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.unit.dp
import com.example.core.storage.DeviceKind
import com.example.ui.theme.DroprCyan
import com.example.ui.theme.DroprEmerald
import com.example.ui.theme.DroprEmeraldBright
import com.example.ui.theme.DroprViolet
import com.example.ui.theme.StatusConnected
import com.example.ui.theme.StatusMuted

/**
 * Device type badge with distinct shape silhouette and fixed brand accent per device kind:
 * circle = phone (cyan), rounded rectangle = tablet (violet), square = desktop/PC (emerald).
 */
@Composable
fun DeviceShapeIcon(
    kind: DeviceKind,
    contentDescription: String?,
    modifier: Modifier = Modifier,
) {
    val (shape: Shape, icon, accent) = when (kind) {
        DeviceKind.PHONE -> Triple(CircleShape, Icons.Outlined.Smartphone, DroprCyan)
        DeviceKind.TABLET -> Triple(RoundedCornerShape(14.dp), Icons.Outlined.TabletAndroid, DroprViolet)
        DeviceKind.DESKTOP -> Triple(RoundedCornerShape(8.dp), Icons.Outlined.Computer, DroprEmerald)
    }
    Box(
        modifier = modifier
            .size(44.dp)
            .clip(shape)
            .background(accent.copy(alpha = 0.13f)),
        contentAlignment = Alignment.Center,
    ) {
        Icon(
            imageVector = icon,
            contentDescription = contentDescription,
            tint = accent,
            modifier = Modifier.size(22.dp),
        )
    }
}

/** Accessible status indicator pairing a fixed color dot with explicit text. */
@Composable
fun StatusDotLabel(
    isOnline: Boolean,
    label: String,
    modifier: Modifier = Modifier,
    dotColor: Color = if (isOnline) StatusConnected else StatusMuted,
) {
    Row(
        modifier = modifier,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(
            modifier = Modifier
                .size(8.dp)
                .clip(CircleShape)
                .background(dotColor),
        )
        Spacer(Modifier.width(6.dp))
        Text(
            text = label,
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

/** Soft calm breathing live status dot. */
@Composable
fun RadarPulseDot(modifier: Modifier = Modifier) {
    val transition = rememberInfiniteTransition(label = "live_status_dot")
    val scale by transition.animateFloat(
        initialValue = 0.85f,
        targetValue = 1.15f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 1800, easing = FastOutSlowInEasing),
            repeatMode = RepeatMode.Reverse,
        ),
        label = "dot_scale",
    )
    val glowAlpha by transition.animateFloat(
        initialValue = 0.16f,
        targetValue = 0.34f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 1800, easing = FastOutSlowInEasing),
            repeatMode = RepeatMode.Reverse,
        ),
        label = "dot_glow",
    )
    Box(
        modifier = modifier.size(16.dp),
        contentAlignment = Alignment.Center,
    ) {
        Box(
            modifier = Modifier
                .size(14.dp)
                .scale(scale)
                .alpha(glowAlpha)
                .clip(CircleShape)
                .background(
                    Brush.radialGradient(
                        colors = listOf(DroprEmeraldBright, Color.Transparent),
                    ),
                ),
        )
        Box(
            modifier = Modifier
                .size(7.dp)
                .clip(CircleShape)
                .background(DroprEmeraldBright),
        )
    }
}
