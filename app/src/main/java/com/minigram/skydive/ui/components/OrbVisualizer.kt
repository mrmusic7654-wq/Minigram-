package com.minigram.skydive.ui.components

import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.unit.dp
import com.minigram.skydive.ui.theme.LocalExtra
import com.minigram.skydive.core.agent.AgentEngine
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.sin

/**
 * The orb — the single glanceable status surface (Skydive/OpenDive-style):
 * grey = idle, teal = listening (pulses with your actual voice level), amber = thinking/acting,
 * red = waiting for approval, violet = speaking (waveform bars).
 */
@Composable
fun OrbVisualizer(
    phase: AgentEngine.Phase,
    amplitude: Float,
    modifier: Modifier = Modifier,
) {
    val transition = rememberInfiniteTransition(label = "orb")
    val breathe by transition.animateFloat(
        initialValue = 0.94f,
        targetValue = 1.06f,
        animationSpec = infiniteRepeatable(tween(2400), RepeatMode.Reverse),
        label = "breathe",
    )
    val spin by transition.animateFloat(
        initialValue = 0f,
        targetValue = 360f,
        animationSpec = infiniteRepeatable(tween(1600, easing = LinearEasing)),
        label = "spin",
    )
    val wave by transition.animateFloat(
        initialValue = 0f,
        targetValue = (2 * PI).toFloat(),
        animationSpec = infiniteRepeatable(tween(700, easing = LinearEasing)),
        label = "wave",
    )
    val pulse by animateFloatAsState(
        targetValue = amplitude.coerceIn(0f, 1f),
        animationSpec = spring(dampingRatio = 0.7f, stiffness = 180f),
        label = "pulse",
    )

    val color: Color = when (phase) {
        AgentEngine.Phase.IDLE -> MaterialTheme.colorScheme.onSurfaceVariant
        AgentEngine.Phase.LISTENING -> MaterialTheme.colorScheme.primary
        AgentEngine.Phase.THINKING -> MaterialTheme.colorScheme.tertiary
        AgentEngine.Phase.CONFIRMING -> MaterialTheme.colorScheme.error
        AgentEngine.Phase.ACTING -> MaterialTheme.colorScheme.tertiary
        AgentEngine.Phase.SPEAKING -> LocalExtra.current.violet
    }

    val arcColor = MaterialTheme.colorScheme.secondary

    Canvas(modifier = modifier) {
        val center = Offset(size.width / 2f, size.height / 2f)
        val base = size.minDimension / 2f

        val scale = when (phase) {
            AgentEngine.Phase.LISTENING -> 0.88f + pulse * 0.26f
            AgentEngine.Phase.SPEAKING -> 0.96f + abs(sin(wave.toDouble())).toFloat() * 0.16f
            else -> breathe
        }
        val r = base * 0.74f * scale

        // Glow
        drawCircle(
            brush = Brush.radialGradient(
                listOf(color.copy(alpha = 0.32f), color.copy(alpha = 0f))
            ),
            radius = r * 1.7f,
            center = center,
        )
        // Core
        drawCircle(color = color.copy(alpha = 0.92f), radius = r * 0.58f, center = center)
        // Inner highlight
        drawCircle(
            color = Color.White.copy(alpha = 0.10f),
            radius = r * 0.30f,
            center = center.copy(x = center.x - r * 0.14f, y = center.y - r * 0.16f),
        )
        // Ring
        drawCircle(
            color = color.copy(alpha = 0.95f),
            radius = r,
            center = center,
            style = Stroke(width = 3.5.dp.toPx()),
        )

        // Thinking / acting spinner arc
        if (phase == AgentEngine.Phase.THINKING ||
            phase == AgentEngine.Phase.ACTING ||
            phase == AgentEngine.Phase.CONFIRMING
        ) {
            val arcRadius = r * 1.18f
            drawArc(
                color = arcColor,
                startAngle = spin,
                sweepAngle = 110f,
                useCenter = false,
                topLeft = Offset(center.x - arcRadius, center.y - arcRadius),
                size = Size(arcRadius * 2, arcRadius * 2),
                style = Stroke(width = 5.dp.toPx(), cap = StrokeCap.Round),
            )
        }

        // Speaking waveform bars
        if (phase == AgentEngine.Phase.SPEAKING) {
            val bars = 5
            val barW = 4.dp.toPx()
            val gap = 6.dp.toPx()
            val totalW = bars * barW + (bars - 1) * gap
            var x = center.x - totalW / 2f
            repeat(bars) { i ->
                val h = (0.25f + 0.75f * abs(sin(wave.toDouble() + i * 0.9).toFloat())) * r * 0.85f
                drawRoundRect(
                    color = color,
                    topLeft = Offset(x, center.y - h / 2f),
                    size = Size(barW, h),
                    cornerRadius = CornerRadius(barW / 2f, barW / 2f),
                )
                x += barW + gap
            }
        }

        // Listening ripple rings
        if (phase == AgentEngine.Phase.LISTENING && pulse > 0.05f) {
            drawCircle(
                color = color.copy(alpha = 0.25f * pulse),
                radius = r + 10.dp.toPx() * pulse,
                center = center,
                style = Stroke(width = 2.dp.toPx()),
            )
        }
    }
}
