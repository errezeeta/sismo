package dev.javi.sismo.ui

import androidx.compose.animation.core.*
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.MotionDurationScale
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import kotlin.coroutines.coroutineContext
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.sin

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
 * Late al ritmo que se está leyendo. Da en qué punto del latido va, de 0 a 1, o -1 en reposo.
 * Unos cuantos latidos y descansa: una pantalla quieta no tiene por qué gastar batería.
 */
@Composable
fun heartbeat(bpm: Int?, key: Any): State<Float> {
    val beat = remember { mutableFloatStateOf(-1f) }
    val seen = LocalSeen.current
    LaunchedEffect(bpm, key, seen) {
        beat.floatValue = -1f
        if (bpm == null || bpm <= 0 || !seen || coroutineContext[MotionDurationScale]?.scaleFactor == 0f) return@LaunchedEffect
        var first = 0L
        while (true) {
            val beats = withInfiniteAnimationFrameNanos { now -> if (first == 0L) first = now; (now - first) / 60e9f * bpm }
            if (beats >= 24) break
            beat.floatValue = beats % 1f
        }
        beat.floatValue = -1f
    }
    return beat
}
/** Lo hinchado que está el punto en ese momento del latido. */
fun thump(phase: Float) = when { phase < 0 -> 0f; phase < .12f -> phase / .12f; else -> exp(-(phase - .12f) * 6f) }

/** Un latido de electro entre 0 y 1: P, QRS y T. Hacia arriba es positivo. */
fun ecg(u: Float): Float {
    fun hill(c: Float, w: Float, h: Float) = h * exp(-((u - c) / w).let { it * it })
    return hill(.26f, .035f, .13f) + hill(.385f, .012f, -.16f) + hill(.42f, .016f, 1f) + hill(.455f, .014f, -.34f) + hill(.64f, .05f, .22f)
}

/** Una aguja que escribe latidos de lado a lado; lo escrito se va borrando por detrás. */
fun DrawScope.sweep(color: Color, head: Float, y: Float, tall: Float, beats: Int, width: Dp = 2.2.dp, alpha: Float = 1f) {
    fun ink(u: Float) = (1 - (head - u).let { if (it < 0) it + 1.25f else it } / .72f).coerceIn(0f, 1f).let { it * it * alpha }
    // Una sola línea con la tinta en degradado; el corte limpio va justo en la aguja.
    val stops = (0..48).map { it / 48f }.filter { abs(it - head) > .002f }.map { it to color.copy(alpha = ink(it)) } +
        if (head in .002f..0.998f) listOf(head - .0005f to color.copy(alpha = alpha), head + .0005f to color.copy(alpha = ink(head + .0005f))) else emptyList()
    val n = 420
    val line = Path().apply { for (i in 0..n) (i.toFloat() / n).let { u -> val y1 = y - tall * ecg((u * beats) % 1f); if (i == 0) moveTo(0f, y1) else lineTo(u * size.width, y1) } }
    drawPath(line, Brush.horizontalGradient(*stops.sortedBy { it.first }.toTypedArray(), startX = 0f, endX = size.width), style = trace(width.toPx()))
    if (head in 0f..1f) drawCircle(color, width.toPx() * 1.7f, Offset(head * size.width, y - tall * ecg((head * beats) % 1f)), alpha = alpha)
}
@Composable
fun sweeping(on: Boolean, millis: Int = 1500): State<Float> =
    if (on && LocalSeen.current) rememberInfiniteTransition(label = "aguja").animateFloat(0f, 1.25f, infiniteRepeatable(tween(millis, easing = LinearEasing)), label = "aguja")
    else remember { mutableFloatStateOf(0f) }

/** El hueco que se abre arriba al tirar. */
val SLACK = 58.dp

/**
 * Actualizar. Tiras y la línea se tensa como una cuerda; al soltar vibra y la aguja escribe
 * latidos mientras llegan los datos. Al acabar da el último y se calma; si falla, se queda plana.
 * [quiet] es cuando se actualiza sola: un hilo en el borde, sin mover nada.
 */
@Composable
fun Refreshing(pulled: Boolean, busy: Boolean, failed: Boolean, pull: () -> Float, modifier: Modifier, onDone: () -> Unit) {
    val ink = LocalInk.current
    val haptic = LocalHapticFeedback.current
    val done by rememberUpdatedState(onDone)
    val head by sweeping(busy)
    val since = remember { Animatable(1f) } // desde que se suelta la cuerda
    val end = remember { Animatable(0f) }
    LaunchedEffect(pulled) { if (pulled) { since.snapTo(0f); since.animateTo(1f, tween(900, easing = LinearEasing)) } }
    LaunchedEffect(pulled, busy) {
        end.snapTo(0f)
        if (pulled && !busy) { end.animateTo(1f, tween(850, easing = LinearEasing)); done() }
    }
    val ready by remember { derivedStateOf { pull() >= 1f } }
    LaunchedEffect(ready) { if (ready && !pulled) haptic.performHapticFeedback(HapticFeedbackType.GestureThresholdActivate) }
    Canvas(modifier.fillMaxWidth().height(SLACK).clearAndSetSemantics {}) {
        val force = pull().coerceAtLeast(0f)
        if (!pulled && busy) { sweep(ink.pen, head, 6.dp.toPx(), 4.dp.toPx(), 5, 1.4.dp, .7f); return@Canvas }
        if (force <= .01f) return@Canvas
        val open = SLACK.toPx() * force.coerceAtMost(1f)
        val y = open * .6f; val tall = 27.dp.toPx() * force.coerceAtMost(1f)
        if (!pulled) {
            // La cuerda: más tensa y más roja cuanto más tiras.
            val sag = (15.dp.toPx() * force).coerceAtMost(22.dp.toPx()); val c = size.width / 2
            val color = lerp(ink.coarse, ink.pen, (force * force).coerceIn(0f, 1f))
            drawPath(Path().apply { moveTo(0f, y - sag * .4f); cubicTo(c * .75f, y - sag * .4f, c * .8f, y + sag, c, y + sag); cubicTo(c * 1.2f, y + sag, c * 1.25f, y - sag * .4f, size.width, y - sag * .4f) }, color, style = trace((1.4f + .9f * force.coerceAtMost(1f)).dp.toPx()))
            drawCircle(color, (2.5f + 2.5f * force.coerceAtMost(1f)).dp.toPx(), Offset(c, y + sag))
            return@Canvas
        }
        val t = since.value
        // Al soltarla, la cuerda aún vibra un momento.
        val shake = 13.dp.toPx() * exp(-7f * t) * cos(38f * t)
        if (t < .75f) drawPath(Path().apply { moveTo(0f, y); quadraticTo(size.width / 2, y + 2 * shake, size.width, y) }, ink.pen, alpha = (1 - t / .75f) * (1 - end.value), style = trace(2.dp.toPx()))
        if (busy) sweep(ink.pen, head, y, tall, 3, alpha = (t * 5).coerceAtMost(1f))
        else if (end.value > 0f) {
            val e = end.value; val fade = ((1 - e) / .3f).coerceIn(0f, 1f)
            if (failed) drawLine(ink.soft, Offset(0f, y), Offset(size.width, y), 2.dp.toPx(), alpha = fade)
            else {
                // El último latido, en el centro, y la línea se calma.
                val high = tall * 1.15f * sin((e / .7f).coerceAtMost(1f) * PI.toFloat())
                val w = 150.dp.toPx(); val x0 = size.width / 2 - w * .42f
                drawPath(Path().apply { moveTo(0f, y); for (i in 0..70) lineTo(x0 + w * i / 70, y - high * ecg(i / 70f)); lineTo(size.width, y) }, ink.pen, alpha = fade, style = trace(2.2.dp.toPx()))
            }
        }
    }
}

/** Papel en blanco con la aguja escribiendo: aún no hay nada, pero está llegando. */
@Composable
fun Writing(modifier: Modifier, beats: Int = 3) {
    val ink = LocalInk.current
    val head by sweeping(true, 2100)
    Canvas(modifier.fillMaxWidth().clearAndSetSemantics {}) { grid(ink); sweep(ink.pen, head, size.height * .62f, size.height * .34f, beats, 2.4.dp) }
}
