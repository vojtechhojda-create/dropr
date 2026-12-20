package com.example.ui.components

import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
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
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.unit.dp
import com.example.core.storage.DeviceKind
import com.example.ui.theme.StatusConnected
import com.example.ui.theme.StatusMuted

/**
 * Device type badge with distinct shape silhouette per Dropr spec:
 * circle = phone, rounded rectangle = tablet, square = desktop/PC.
 */
@Composable
fun DeviceShapeIcon(
    kind: DeviceKind,
    contentDescription: String?,
    modifier: Modifier = Modifier,
) {
    val (shape: Shape, icon) = when (kind) {
        DeviceKind.PHONE -> CircleShape to Icons.Outlined.Smartphone
        DeviceKind.TABLET -> RoundedCornerShape(14.dp) to Icons.Outlined.TabletAndroid
        DeviceKind.DESKTOP -> RoundedCornerShape(6.dp) to Icons.Outlined.Computer
    }
    Box(
        modifier = modifier
            .size(44.dp)
            .clip(shape)
            .background(MaterialTheme.colorScheme.surfaceContainerHigh),
        contentAlignment = Alignment.Center,
    ) {
        Icon(
            imageVector = icon,
            contentDescription = contentDescription,
            tint = MaterialTheme.colorScheme.onSurface,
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

/** Subtle radar pulse dot shown only as live feedback during Nearby NSD scanning. */
@Composable
fun RadarPulseDot(modifier: Modifier = Modifier) {
    val transition = rememberInfiniteTransition(label = "radar")
    val progress by transition.animateFloat(
        initialValue = 0f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 1200),
            repeatMode = RepeatMode.Restart,
        ),
        label = "radarPulse",
    )
    Canvas(modifier = modifier.size(20.dp)) {
        val center = this.center
        val maxR = size.minDimension / 2f
        drawCircle(
            color = StatusConnected.copy(alpha = (1f - progress) * 0.45f),
            radius = maxR * progress,
            center = center,
        )
        drawCircle(
            color = StatusConnected,
            radius = 4.dp.toPx(),
            center = center,
        )
    }
}
