package com.animeshuffle.app

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import kotlin.math.sin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.animeshuffle.app.domain.Reaction
import kotlinx.coroutines.delay

private data class GestureDemo(val action: Reaction, val name: String, val vector: Offset)
private val steps = listOf(
    GestureDemo(Reaction.Good, "left", Offset(-1f, 0f)),
    GestureDemo(Reaction.Bad, "right", Offset(1f, 0f)),
    GestureDemo(Reaction.Watch, "up", Offset(0f, -1f)),
    GestureDemo(Reaction.Nope, "down", Offset(0f, 1f)),
)

@Composable
internal fun SwipeDemo(modifier: Modifier, dismiss: () -> Unit) {
    var step by remember { mutableStateOf(steps.first()) }
    val progress = remember { Animatable(0f) }
    val hand = painterResource(R.drawable.swipe_hand)
    val onFinish by rememberUpdatedState(dismiss)
    LaunchedEffect(Unit) {
        for (item in steps) {
            step = item
            progress.snapTo(0f)
            delay(320)
            progress.animateTo(1f, tween(1250, easing = LinearEasing))
            delay(760)
        }
        onFinish()
    }
    val tone = step.action.tone
    Column(modifier, horizontalAlignment = Alignment.CenterHorizontally) {
        Canvas(Modifier.weight(1f).fillMaxWidth()) {
            if (size.minDimension <= 0f) return@Canvas
            val t = progress.value
            val slide = ((t - .07f) / .86f).coerceIn(0f, 1f)
            val u = slide * slide * (3f - 2f * slide)
            // Keep the hand and path large without overlapping the title on short phones.
            val v = step.vector
            val down = v.y > 0f
            val horizontal = v.x != 0f
            val span = if (horizontal) 118f else 169f
            val scale = minOf(size.height / span, size.width / 275f, 1.6.dp.toPx())
            val travel = if (horizontal) 144f else (size.height / scale - 121f).coerceIn(48f, 85f)
            val short = size.height < 165.dp.toPx()
            val centerX = if (v.x > 0f) (if (short) -29f else -12f) else 0f
            val mid = center + Offset(centerX, when {
                down -> 3f
                v.y < 0 -> -15f
                else -> if (short) -15f else -21f
            }) * scale
            val first = mid - v * (travel * scale / 2f)
            val side = Offset(-v.y, v.x)
            val bend = if (v.x != 0f) Offset(0f, -10f) else Offset(6f, 0f)
            fun point(fraction: Float) = first + v * (travel * scale * fraction) +
                bend * (scale * 4f * fraction * (1f - fraction))
            val tip = point(u)
            val pulse = sin(t * 3.14159f * 3f)
            val target = point(1f) + v * ((40f + pulse * 3f) * scale)
            fun glow(position: Offset, radius: Float, color: Color) {
                drawCircle(Brush.radialGradient(listOf(color, color.copy(alpha = 0f)), position, radius * scale),
                    radius * scale, position)
            }
            glow(center, 146f, Color(0xC4091420))
            // A narrowing ribbon follows the fingertip. Dots show the remaining travel.
            for (i in 1..9) {
                val f = i / 10f
                if (f > u) drawCircle(tone.copy(alpha = .8f), 2.25f * scale, point(f))
            }
            if (u > .01f) {
                fun ribbon(width: Float, color: Color) {
                    val path = Path()
                    path.moveTo(first.x, first.y)
                    for (i in 1..40) {
                        val f = if (i <= 20) i / 20f else (40 - i) / 20f
                        val p = point(f * u) + side * (f * scale * width * if (i <= 20) 1f else -1f)
                        path.lineTo(p.x, p.y)
                    }
                    path.close()
                    drawPath(path, Brush.linearGradient(listOf(tone.copy(alpha = .03f), color), first, tip))
                }
                ribbon(12f, tone.copy(alpha = .25f))
                ribbon(6.5f, tone)
                ribbon(2.2f, Color.White)
            }
            glow(target - v * (12f * scale), 38f, tone.copy(alpha = .45f))
            for (i in 1 downTo 0) {
                val apex = target - v * (i * 13f * scale)
                val tail = apex - v * (11f * scale)
                val start = tail + side * (13f * scale)
                val end = tail - side * (13f * scale)
                val arrow = Path().apply {
                    moveTo(start.x, start.y)
                    lineTo(apex.x, apex.y)
                    lineTo(end.x, end.y)
                }
                fun edge(width: Float, color: Color) = drawPath(arrow, color,
                    style = Stroke(scale * width, cap = StrokeCap.Round, join = StrokeJoin.Round))
                edge(8f, HeaderColor.copy(alpha = .64f))
                edge(5f, if (i == 0) tone else tone.copy(alpha = .68f + .18f * pulse))
                if (i == 0) edge(1.6f, Color.White.copy(alpha = .9f))
            }
            glow(tip, 36f, tone)
            drawCircle(tone, 10f * scale, tip)
            drawCircle(tone.copy(alpha = .85f), (15f + 2f * pulse) * scale, tip, style = Stroke(2f * scale))
            val k = scale * (.90f + .055f * (2f * u - 1f) * (2f * u - 1f))
            rotate(if (down) 127f else -12f - v.x * u * 8f, tip) {
                translate(tip.x - 30f * k, tip.y - 6f * k) {
                    with(hand) { draw(Size(84f * k, 104f * k)) }
                }
            }
        }
        Row(Modifier.background(Color(0xF20C2031), CircleShape)
            .padding(horizontal = 16.dp, vertical = 11.dp)
            .semantics(mergeDescendants = true) { liveRegion = LiveRegionMode.Polite },
            verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            WebsiteIcon(step.action.icon, null, tone, 21)
            Text("Swipe ${step.name}", color = Color.White, fontSize = 16.sp, lineHeight = 21.sp, fontWeight = FontWeight.SemiBold)
            Text("· ${step.action.label}", color = tone, fontSize = 16.sp, lineHeight = 21.sp, fontWeight = FontWeight.Bold)
        }
    }
}
