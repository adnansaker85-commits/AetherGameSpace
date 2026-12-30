package com.aether.gamespace.ui.components

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.RoundRect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathMeasure
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.aether.gamespace.ui.theme.AetherColors

/**
 * Draws a precision glowing tracer dot that smoothly orbits around the rounded perimeter
 * of the container when [active] is true.
 */
@Composable
fun Modifier.orbitingPerimeterDot(
    active: Boolean,
    cornerRadius: Dp = 20.dp,
    dotColor: Color = AetherColors.SignalOrange,
    durationMs: Int = 6500
): Modifier {
    if (!active) return this

    val transition = rememberInfiniteTransition(label = "orbit")
    val progress by transition.animateFloat(
        initialValue = 0f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = durationMs, easing = LinearEasing)
        ),
        label = "orbitProgress"
    )

    return this.drawWithContent {
        drawContent()
        val r = cornerRadius.toPx()
        val path = Path().apply {
            addRoundRect(
                RoundRect(
                    left = 1f,
                    top = 1f,
                    right = size.width - 1f,
                    bottom = size.height - 1f,
                    cornerRadius = CornerRadius(r, r)
                )
            )
        }
        val measure = PathMeasure().apply { setPath(path, true) }
        val pos = measure.getPosition(measure.length * progress)

        // Subtle outer glow + sharp core dot
        drawCircle(color = dotColor.copy(alpha = 0.25f), radius = 10f, center = pos)
        drawCircle(color = dotColor, radius = 4.5f, center = pos)
    }
}

@Composable
fun TactileSwitchTile(
    label: String,
    checked: Boolean,
    onToggle: () -> Unit,
    modifier: Modifier = Modifier
) {
    val haptic = LocalHapticFeedback.current
    val thumbOffset by animateDpAsState(
        targetValue = if (checked) 14.dp else 2.dp,
        animationSpec = spring(stiffness = Spring.StiffnessMediumLow, dampingRatio = 0.7f),
        label = "thumb"
    )
    val trackColor by animateColorAsState(
        targetValue = if (checked) AetherColors.InkPrimary else Color(0xFFD2DAE5),
        label = "track"
    )

    Row(
        modifier = modifier
            .clip(RoundedCornerShape(12.dp))
            .background(AetherColors.SurfaceWhite)
            .border(
                width = 1.dp,
                color = if (checked) AetherColors.InkPrimary else AetherColors.BorderHairline,
                shape = RoundedCornerShape(12.dp)
            )
            .clickable {
                haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                onToggle()
            }
            .padding(horizontal = 10.dp, vertical = 9.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(
            text = label,
            fontSize = 11.5.sp,
            fontWeight = FontWeight.SemiBold,
            color = AetherColors.InkPrimary
        )

        Box(
            modifier = Modifier
                .width(30.dp)
                .height(17.dp)
                .clip(CircleShape)
                .background(trackColor),
            contentAlignment = Alignment.CenterStart
        ) {
            Box(
                modifier = Modifier
                    .offset(x = thumbOffset)
                    .size(13.dp)
                    .clip(CircleShape)
                    .background(if (checked) AetherColors.SignalOrange else Color.White)
            )
        }
    }
}

@Composable
fun LiveOscilloscopeGraph(
    samples: List<Float>,
    lineColor: Color = AetherColors.PrecisionBlue,
    modifier: Modifier = Modifier
) {
    Canvas(
        modifier = modifier
            .clip(RoundedCornerShape(12.dp))
            .background(AetherColors.SurfaceSoft)
            .border(1.dp, AetherColors.BorderHairline, RoundedCornerShape(12.dp))
            .padding(8.dp)
    ) {
        drawLine(
            color = Color(0xFFDCE2EB),
            start = Offset(0f, size.height * 0.5f),
            end = Offset(size.width, size.height * 0.5f),
            strokeWidth = 1.5f
        )

        if (samples.size < 2) return@Canvas
        val stepX = size.width / (samples.size - 1).coerceAtLeast(1)
        val path = Path()
        samples.forEachIndexed { idx, fps ->
            val norm = ((fps - 20f) / 110f).coerceIn(0f, 1f)
            val x = idx * stepX
            val y = size.height - (norm * (size.height - 12f)) - 6f
            if (idx == 0) path.moveTo(x, y) else path.lineTo(x, y)
        }
        drawPath(
            path = path,
            color = lineColor,
            style = androidx.compose.ui.graphics.drawscope.Stroke(width = 4f, cap = StrokeCap.Round)
        )
    }
}
