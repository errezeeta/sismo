package dev.javi.sismo.ui

import androidx.compose.animation.core.*
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.MotionDurationScale
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.unit.dp
import kotlin.coroutines.coroutineContext
import kotlin.math.exp

/** Si la hoja está delante: las gráficas esperan a que las mires para dibujarse. */
val LocalSeen = compositionLocalOf { true }

private val PEN = CubicBezierEasing(.25f, .6f, .2f, 1f)

/** De 0 a 1 la primera vez que se ve, y otra vez cuando cambia [key]. */
@Composable
fun drawnOnce(key: Any?, millis: Int = 750): State<Float> {
    val seen = LocalSeen.current
    val at = remember(key) { Animatable(0f) }
    LaunchedEffect(at, seen) { if (seen && at.value < 1f) at.animateTo(1f, tween(millis, easing = PEN)) }
    return at.asState()
}

/** La parte que le toca al elemento [i] de [n] cuando se dibujan uno detrás de otro. */
fun turn(progress: Float, i: Int, n: Int): Float = (progress * 1.6f - .6f * i / n.coerceAtLeast(1)).coerceIn(0f, 1f)

/**
 * Late al ritmo que se está leyendo. Unos cuantos latidos y descansa: una pantalla quieta
 * no tiene por qué gastar batería.
 */
@Composable
fun heartbeat(bpm: Int?, key: Any): State<Float> {
    val beat = remember { mutableFloatStateOf(0f) }
    val seen = LocalSeen.current
    LaunchedEffect(bpm, key, seen) {
        beat.floatValue = 0f
        if (bpm == null || bpm <= 0 || !seen || coroutineContext[MotionDurationScale]?.scaleFactor == 0f) return@LaunchedEffect
        var first = 0L
        while (true) {
            val beats = withInfiniteAnimationFrameNanos { now -> if (first == 0L) first = now; (now - first) / 60e9f * bpm }
            if (beats >= 20) break
            val phase = beats % 1f
            beat.floatValue = if (phase < .12f) phase / .12f else exp(-(phase - .12f) * 6f)
        }
        beat.floatValue = 0f
    }
    return beat
}

/** Actualizar es un electro: al tirar crece el latido y, mientras llegan los datos, corre por el papel. */
@Composable
fun Refreshing(busy: Boolean, pull: () -> Float, modifier: Modifier) {
    val ink = LocalInk.current
    val run = if (busy) rememberInfiniteTransition(label = "electro").animateFloat(-.1f, 1.1f, infiniteRepeatable(tween(1100, easing = LinearEasing)), label = "electro") else null
    Canvas(modifier.fillMaxWidth().height(36.dp).clearAndSetSemantics {}) {
        val force = if (busy) 1f else pull().coerceIn(0f, 1f)
        if (force <= .02f) return@Canvas
        val c = size.width * (run?.value ?: .5f); val y = size.height * .62f; val u = 7.dp.toPx(); val up = 20.dp.toPx() * force
        val tail = if (busy) size.width * .32f else size.width / 2 * force
        drawPath(
            Path().apply {
                moveTo(c - tail, y); lineTo(c - 2 * u, y); lineTo(c - u, y - up * .25f); lineTo(c - .4f * u, y); lineTo(c, y - up); lineTo(c + .7f * u, y + up * .4f); lineTo(c + 1.2f * u, y)
                if (!busy) lineTo(c + tail, y)
            },
            ink.pen, alpha = force, style = trace(2.2.dp.toPx()),
        )
        if (busy) drawCircle(ink.pen, 3.5.dp.toPx(), Offset(c + 1.2f * u, y))
    }
}
