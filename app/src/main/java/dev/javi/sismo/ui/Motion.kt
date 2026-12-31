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
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.graphics.drawscope.inset
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.liveRegion
import kotlin.math.ceil
import kotlin.math.floor
import kotlin.math.pow
import kotlinx.coroutines.flow.first
import kotlin.coroutines.coroutineContext
import kotlin.math.abs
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

/**
 * Un latido de electro entre 0 y 1: P, QRS y T. Hacia arriba es positivo.
 * La punta es más ancha que la de verdad para que la aguja tarde varios fotogramas en subirla: más fina, salta.
 */
fun ecg(u: Float): Float {
    fun hill(c: Float, w: Float, h: Float) = h * exp(-((u - c) / w).let { it * it })
    return hill(.16f, .05f, .12f) + hill(.31f, .04f, -.13f) + hill(PEAK, .055f, 1f) + hill(.575f, .045f, -.3f) + hill(.79f, .065f, .2f)
}

/** Dónde está la punta del latido. */
const val PEAK = .44f
/** Latidos por segundo que escribe la aguja al actualizar. */
const val PACE = 1.15f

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
val SLACK = 72.dp
/** Latidos de papel que salen al tirar hasta el tope. */
private const val REEL = .8f
/** Puntos por latido con los que se dibuja la línea. */
private const val FINE = 100

/**
 * Actualizar. Al tirar sale papel de la máquina; al soltar, la aguja escribe un latido tras otro y el papel corre
 * por debajo hasta que llegan los datos. Un último latido, [said] escrito al lado y el papel se recoge.
 * Cuando se actualiza sola no mueve nada: basta un latido pequeño arriba.
 */
@Composable
fun Refreshing(pulled: Boolean, busy: Boolean, failed: Boolean, said: String, pull: () -> Float, modifier: Modifier, onDone: () -> Unit) {
    val ink = LocalInk.current
    val haptic = LocalHapticFeedback.current
    val measure = rememberTextMeasurer()
    val done by rememberUpdatedState(onDone); val working by rememberUpdatedState(busy); val lost by rememberUpdatedState(failed)
    // El papel se mide en latidos: los enteros entre [first] y [last] están escritos.
    val run = remember { mutableFloatStateOf(0f) }
    var first by remember { mutableIntStateOf(0) }; var last by remember { mutableIntStateOf(0) }; var over by remember { mutableStateOf(false) }
    // Con [held] el papel lo mueve la máquina; sin él, el dedo. No se suelta hasta que está recogido del todo.
    var held by remember { mutableStateOf(false) }
    LaunchedEffect(pulled) {
        if (!pulled) { if (held) { snapshotFlow { pull() }.first { it <= .01f }; held = false }; return@LaunchedEffect }
        if (!held) run.floatValue += pull().coerceAtLeast(0f) * REEL
        held = true; over = false; first = ceil(run.floatValue).toInt(); last = Int.MAX_VALUE
        haptic.performHapticFeedback(HapticFeedbackType.Confirm)
        var before = 0L; var beat = first; var speed = 0f
        while (!over) withInfiniteAnimationFrameNanos { now ->
            if (before != 0L) ((now - before).coerceAtMost(50_000_000) / 1e9f).let { speed = (speed + PACE * it / .2f).coerceAtMost(PACE); run.floatValue += speed * it }
            before = now
            if (!working && last == Int.MAX_VALUE) last = maxOf(first + 1, ceil(run.floatValue).toInt() + 1)
            if (floor(run.floatValue - PEAK).toInt() >= beat && beat < last) { beat++; haptic.performHapticFeedback(HapticFeedbackType.SegmentFrequentTick) }
            if (last != Int.MAX_VALUE && run.floatValue >= last) over = true
        }
        val from = run.floatValue
        // Frena desde la velocidad que llevaba, sin tirón.
        animate(0f, 1f, animationSpec = tween(1000, easing = LinearEasing)) { t, _ -> run.floatValue = from + .5f * (1 - (1 - t).pow(PACE / .5f)) }
        done()
    }
    val ready by remember { derivedStateOf { pull() >= 1f } }
    LaunchedEffect(ready) { if (ready && !pulled) haptic.performHapticFeedback(HapticFeedbackType.GestureThresholdActivate) }
    val ripe by animateFloatAsState(if (ready || pulled) 1f else 0f, tween(180), label = "listo")
    val head by sweeping(busy && !pulled, 1800)
    val alone by animateFloatAsState(if (busy && !pulled) 1f else 0f, tween(350), label = "sola")
    Canvas(modifier.fillMaxWidth().height(SLACK).clearAndSetSemantics { if (pulled) { liveRegion = LiveRegionMode.Polite; contentDescription = if (over) said else "Actualizando" } }) {
        val force = pull().coerceAtLeast(0f)
        if (force <= .01f) {
            if (alone > 0f) inset((size.width - 54.dp.toPx()) / 2, 0f) { sweep(ink.pen, head, 14.dp.toPx(), 9.dp.toPx(), 2, 1.5.dp, alone * .85f) }
            return@Canvas
        }
        val open = SLACK.toPx() * force.coerceAtMost(1.15f)
        val beat = 112.dp.toPx(); val x = size.width / 2; val at = run.floatValue + if (held) 0f else force * REEL
        clipRect(bottom = open) {
            // El papel cuelga de la ranura: sale por arriba y su borde baja con el dedo.
            translate(top = open - SLACK.toPx()) {
                val top = 4.dp.toPx(); val bottom = SLACK.toPx() - 10.dp.toPx(); val y = top + (bottom - top) * .66f; val tall = (bottom - top) * .5f
                drawRect(ink.paper, size = Size(size.width, bottom)); grid(ink, at * beat, top = 0f, bottom = bottom)
                val gap = 7.dp.toPx(); drawLine(ink.soft, Offset(0f, bottom), Offset(size.width, bottom), 1.2.dp.toPx(), pathEffect = PathEffect.dashPathEffect(floatArrayOf(gap, gap * .7f)), alpha = .7f)
                fun high(p: Float): Float {
                    val n = floor(p).toInt(); if (n < first || n >= last || !held) return 0f
                    return ecg(p - n) * if (lost && n == last - 1) 0f else if (n == last - 1) 1.18f else 1f
                }
                val here = Offset(x, y - tall * high(at))
                // Los puntos van pegados al latido y no a la pantalla: así la punta mide lo mismo en todo el recorrido.
                val line = Path().apply {
                    var i = floor((at - x / beat) * FINE).toInt(); val start = i.toFloat() / FINE
                    moveTo(x - (at - start) * beat, y - tall * high(start)); i++
                    while (i.toFloat() / FINE < at) { val p = i.toFloat() / FINE; lineTo(x - (at - p) * beat, y - tall * high(p)); i++ }
                    lineTo(here.x, here.y)
                }
                val color = lerp(ink.soft, ink.pen, ripe)
                drawLine(color, Offset(x, 0f), Offset(x, bottom), 1.4.dp.toPx(), alpha = .55f)
                drawCircle(ink.paper, 7.dp.toPx(), here)
                drawPath(line, Brush.horizontalGradient(listOf(color.copy(alpha = .1f), color), 0f, x), style = trace(2.2.dp.toPx()))
                drawCircle(color, (3.4f + 1.2f * ripe).dp.toPx(), here)
                val word = when { !held -> if (ready) "Suelta" else "Tira para actualizar"; over -> said; else -> "Leyendo" }
                val t = measure.measure(word, Type.printBold.copy(color = if (over && !lost) ink.ink else color))
                drawText(t, topLeft = Offset(x + 16.dp.toPx(), y - t.size.height / 2f))
            }
        }
        // La ranura por la que sale.
        drawLine(ink.ink, Offset(0f, 0f), Offset(size.width, 0f), 2.dp.toPx(), alpha = force.coerceAtMost(1f) * .85f)
    }
}

/** Papel en blanco con la aguja escribiendo: aún no hay nada, pero está llegando. */
@Composable
fun Writing(modifier: Modifier, beats: Int = 3) {
    val ink = LocalInk.current
    val head by sweeping(true, 2600)
    Canvas(modifier.fillMaxWidth().clearAndSetSemantics {}) { grid(ink); sweep(ink.pen, head, size.height * .62f, size.height * .34f, beats, 2.4.dp) }
}
