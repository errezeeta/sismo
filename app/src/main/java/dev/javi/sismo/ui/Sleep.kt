package dev.javi.sismo.ui

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.awaitHorizontalTouchSlopOrCancellation
import androidx.compose.foundation.gestures.horizontalDrag
import androidx.compose.foundation.layout.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.RoundRect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.TextMeasurer
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import dev.javi.sismo.*
import dev.javi.sismo.data.*
import java.time.LocalDate
import kotlin.math.abs
import kotlin.math.roundToInt

internal fun pulseOf(night: Night, inside: Inside?) = inside?.pulse.orEmpty().filter { it.size == 4 && it[0] in night.start..night.end }

/** La noche por fases, con el pulso debajo. Con el dedo se lee cada rato. */
@Composable
internal fun Relief(night: Night, inside: Inside?, lit: Stage?) {
    val ink = LocalInk.current
    val measure = rememberTextMeasurer()
    val haptic = LocalHapticFeedback.current
    val pulse = remember(night, inside) { pulseOf(night, inside) }
    val said = Stage.entries.filter { night.minutes(it) > 0 }.joinToString { "${it.label} ${duration(night.minutes(it))}" }
    val drawn by drawnOnce(night.date, 1300)
    var at by remember(night.date) { mutableStateOf<Int?>(null) }
    val stage = at?.let(night::stageAt)
    LaunchedEffect(stage) { if (stage != null) haptic.performHapticFeedback(HapticFeedbackType.SegmentFrequentTick) }
    LaunchedEffect(lit) { if (lit != null) at = null } // o el dedo, o la fase
    val glow by animateFloatAsState(if (lit == null) 0f else 1f, tween(260), label = "encendida")
    // Al apagarse, sigue siendo la misma fase hasta que se funde.
    var last by remember { mutableStateOf(lit) }
    if (lit != null) last = lit
    val touch by animateFloatAsState(if (at == null) 0f else 1f, tween(180), label = "dedo")
    Canvas(
        Modifier.fillMaxWidth().height(if (pulse.size > 3 || inside == null) 340.dp else 230.dp)
            .pointerInput(night.date, night.start, night.end) {
                fun minute(x: Float) = (night.start + (x - EDGE.toPx()) / (size.width - 2 * EDGE.toPx()) * (night.end - night.start)).roundToInt().coerceIn(night.start, night.end - 1)
                awaitEachGesture {
                    val down = awaitFirstDown()
                    val slop = awaitHorizontalTouchSlopOrCancellation(down.id) { change, _ -> change.consume() }
                    if (slop != null) { at = minute(slop.position.x); horizontalDrag(slop.id) { it.consume(); at = minute(it.position.x) } }
                    else if (currentEvent.changes.none { it.pressed || it.isConsumed }) minute(down.position.x).let { m -> at = if (at?.let { abs(it - m) < 12 } == true) null else m }
                }
            }
            .semantics { contentDescription = "Fases del sueño: $said"; at?.let { stateDescription = reading(night, pulse, it) } },
    ) { hypnogram(measure, ink, night, pulse, drawn, last, glow, at, touch, pulse.size > 3 || inside == null) }
    val lowest = pulse.minByOrNull { it[1] }
    if (lowest != null) Say("La línea es tu pulso. El más bajo, ${lowest[1]} lpm a las ${clock(lowest[0])}.", Type.body, ink.soft, Modifier.padding(horizontal = EDGE).padding(top = 6.dp, bottom = 10.dp))
}
private fun pulseAt(pulse: List<List<Int>>, minute: Int) = pulse.minByOrNull { abs(it[0] + 2 - minute) }?.takeIf { abs(it[0] + 2 - minute) <= 8 }
private fun reading(night: Night, pulse: List<List<Int>>, m: Int) = listOfNotNull(clock(m), night.segments.firstOrNull { m in it.from until it.to }?.let { "${stageOf(it.stage).label}, ${duration(it.to - it.from)}" }, pulseAt(pulse, m)?.let { "${it[1]} lpm" }).joinToString(" · ")

/**
 * Cuatro calles, una por fase, de despierto a profundo. Cada rato es una pieza de su color y un hilo la une con la
 * siguiente; debajo, el pulso. [touch] va de 0 a 1 cuando hay un dedo encima: el rato que señala crece y el resto se aparta.
 */
internal fun DrawScope.hypnogram(measure: TextMeasurer, ink: Ink, night: Night, pulse: List<List<Int>>, drawn: Float, lit: Stage? = null, glow: Float = 0f, at: Int? = null, touch: Float = 0f, roomy: Boolean = pulse.size > 3) {
    val span = (night.end - night.start).coerceAtLeast(1).toFloat()
    val bottom = size.height - 20.dp.toPx(); val head = 26.dp.toPx() // aire para la lectura del dedo
    val left = EDGE.toPx(); val w = size.width - 2 * left
    fun x(m: Int) = left + (m - night.start) / span * w
    val deck = if (roomy) head + (bottom - head) * .7f else bottom - 4.dp.toPx()
    val lane = (deck - head) / 4; val tall = minOf(lane - 24.dp.toPx(), 22.dp.toPx()).coerceAtLeast(lane * .3f)
    fun y(s: Stage) = head + lane * (s.ordinal + 1) - tall / 2 - 4.dp.toPx()
    val every = if (span > 420) 2 else 1
    val hours = (Math.floorDiv(night.start + 59, 60)..Math.floorDiv(night.end, 60)).filter { Math.floorMod(it, every) == 0 }
    hours.forEach { drawLine(ink.fine, Offset(x(it * 60), head), Offset(x(it * 60), bottom), 1.dp.toPx()) }
    Stage.entries.forEach { s ->
        val base = head + lane * (s.ordinal + 1)
        drawLine(ink.coarse, Offset(left, base), Offset(size.width - left, base), 1f)
        put(measure, s.label, Offset(left, base - lane + 2.dp.toPx()), Type.print.copy(color = if (lit == s && glow > .5f) ink.ink else ink.soft))
    }
    /** Cuánto se ve cada rato: lo que no miras se aparta. */
    fun shade(s: Segment): Float {
        val here = at != null && at in s.from until s.to
        val byPhase = if (lit == null || stageOf(s.stage) == lit) 1f else 1 - .8f * glow
        return minOf(byPhase, if (here) 1f else 1 - .6f * touch)
    }
    clipRect(right = left + (w + left) * drawn) {
        night.segments.zipWithNext { p, n ->
            if (n.from - p.to > 5 || p.stage == n.stage) return@zipWithNext
            val from = stageOf(p.stage); val to = stageOf(n.stage); val c = x(n.from); val y0 = y(from); val y1 = y(to)
            val brush = Brush.verticalGradient(listOf(ink.of(if (y0 < y1) from else to), ink.of(if (y0 < y1) to else from)), minOf(y0, y1), maxOf(y0, y1))
            drawLine(brush, Offset(c, y0), Offset(c, y1), 1.6.dp.toPx(), alpha = .55f * minOf(shade(p), shade(n)))
        }
        night.segments.forEach { s ->
            val stage = stageOf(s.stage); val here = at != null && at in s.from until s.to
            val h = tall * (1 + if (here) .34f * touch else 0f); val x0 = x(s.from); val wide = (x(s.to) - x0).coerceAtLeast(3.dp.toPx()); val c = y(stage)
            val r = CornerRadius(minOf(wide / 2, 5.dp.toPx())); val o = Offset(x0, c - h / 2); val area = Size(wide, h)
            // El papel debajo, para que el hilo no se vea a través.
            drawRoundRect(ink.paper, o, area, r); drawRoundRect(ink.of(stage), o, area, r, alpha = shade(s))
        }
        if (pulse.size > 3) {
            val lo = pulse.minOf { it[1] }; val hi = maxOf(pulse.maxOf { it[1] }, lo + 10)
            val up = deck + 16.dp.toPx(); val down = bottom - 20.dp.toPx()
            fun py(v: Int) = down - (v - lo).toFloat() / (hi - lo) * (down - up)
            val runs = mutableListOf<MutableList<Offset>>()
            pulse.forEachIndexed { i, p -> if (i == 0 || p[0] - pulse[i - 1][0] > 15) runs += mutableListOf(Offset(x(p[0]), py(p[1]))) else runs.last() += Offset(x(p[0]), py(p[1])) }
            runs.forEach { run ->
                // De punto medio a punto medio: la línea respira en vez de ir a saltos.
                val line = Path().apply { moveTo(run[0].x, run[0].y); run.zipWithNext { p, n -> quadraticTo(p.x, p.y, (p.x + n.x) / 2, (p.y + n.y) / 2) }; lineTo(run.last().x, run.last().y) }
                drawPath(Path().apply { addPath(line); lineTo(run.last().x, bottom); lineTo(run[0].x, bottom); close() }, Brush.verticalGradient(listOf(ink.pen.copy(alpha = .26f), ink.pen.copy(alpha = 0f)), up, bottom))
                drawPath(line, ink.pen, style = trace(2.dp.toPx()))
            }
            val low = pulse.minBy { it[1] }
            if (at == null) {
                val c = Offset(x(low[0]), py(low[1])); drawCircle(ink.paper, 5.5.dp.toPx(), c); drawCircle(ink.pen, 3.5.dp.toPx(), c)
                val t = measure.measure("${low[1]} lpm", Type.printBold.copy(color = ink.ink))
                drawText(t, topLeft = Offset((c.x - t.size.width / 2f).coerceIn(left, size.width - left - t.size.width), c.y + 5.dp.toPx()))
            } else pulseAt(pulse, at)?.let { drawCircle(ink.paper, 7.dp.toPx(), Offset(x(at), py(it[1]))); drawCircle(ink.pen, 5.dp.toPx(), Offset(x(at), py(it[1]))) }
        }
    }
    if (at != null) {
        val c = x(at)
        drawLine(ink.pen, Offset(c, 20.dp.toPx()), Offset(c, bottom), 1.5.dp.toPx())
        val t = measure.measure(reading(night, pulse, at), Type.printBold.copy(color = ink.onPen)); val pad = 7.dp.toPx()
        val o = Offset((c - t.size.width / 2f - pad).coerceIn(4f, (size.width - t.size.width - 2 * pad - 4f).coerceAtLeast(4f)), 0f)
        drawRect(ink.pen, o, Size(t.size.width + 2 * pad, t.size.height + 4.dp.toPx())); drawText(t, topLeft = o + Offset(pad, 2.dp.toPx()))
    }
    hours.forEach { h ->
        val t = measure.measure(clock(h * 60), Type.print.copy(color = ink.soft)); val tx = x(h * 60) - t.size.width / 2f
        if (tx > 0 && tx + t.size.width < size.width) drawText(t, topLeft = Offset(tx, bottom + 3.dp.toPx()))
    }
}

/** Se toca para encender solo esa fase en el relieve. */
@Composable
internal fun StageRow(stage: Stage, minutes: Int, total: Int, lit: Stage?, onLight: () -> Unit) {
    val ink = LocalInk.current
    val drawn by drawnOnce(minutes)
    val on = lit == stage
    val text by animateColorAsState(if (lit == null || on) ink.ink else ink.soft, label = "fase")
    val bar by animateFloatAsState(if (lit == null || on) 1f else .3f, label = "fase")
    Row(Modifier.fillMaxWidth().clickable(onClickLabel = if (on) "Ver todas las fases" else "Ver solo esta fase", onClick = onLight).heightIn(min = 40.dp).padding(horizontal = EDGE).semantics(mergeDescendants = true) { selected = on }, verticalAlignment = Alignment.CenterVertically) {
        Say(stage.label, if (on) Type.strong else Type.body, text, Modifier.width(96.dp))
        Box(Modifier.weight(1f).height(12.dp)) { Box(Modifier.fillMaxHeight().fillMaxWidth((drawn * minutes / total).coerceIn(.01f, 1f)).background(ink.of(stage).copy(alpha = bar))) }
        Say(duration(minutes), Type.strong, text, Modifier.width(96.dp), align = TextAlign.End)
        Say("${(minutes * 100f / total).roundToInt()} %", Type.print, ink.soft, Modifier.width(44.dp), align = TextAlign.End)
    }
}

/** Dos semanas de noches con sus fases dentro; detrás, tu horario de siempre. */
@Composable
internal fun Rhythm(nights: List<Pair<LocalDate, Night?>>, chosen: LocalDate, onDay: (LocalDate) -> Unit) {
    val ink = LocalInk.current
    val measure = rememberTextMeasurer()
    val some = nights.mapNotNull { it.second }
    val from = Math.floorDiv(some.minOf { it.start }, 60) * 60; val to = Math.floorDiv(some.maxOf { it.end } + 59, 60) * 60
    fun middle(all: List<Int>) = all.sorted().let { (it[(it.size - 1) / 2] + it[it.size / 2]) / 2 }
    val bed = middle(some.map { it.start }); val wake = middle(some.map { it.end })
    val odd = some.count { abs(it.start - bed) > 60 || abs(it.end - wake) > 60 }
    val left = 48.dp
    val drawn by drawnOnce(Unit, 1000)
    Canvas(
        Modifier.fillMaxWidth().height(260.dp)
            .pointerInput(nights) {
                awaitEachGesture {
                    val down = awaitFirstDown()
                    val up = awaitHorizontalTouchSlopOrCancellation(down.id) { _, _ -> }
                    if (up == null && currentEvent.changes.none { it.pressed || it.isConsumed }) {
                        val i = ((down.position.x - left.toPx()) / ((size.width - left.toPx() - EDGE.toPx()) / nights.size)).toInt()
                        nights.getOrNull(i)?.let { if (down.position.x >= left.toPx()) onDay(it.first) }
                    }
                }
            }
            .semantics { contentDescription = "Horas de sueño de las últimas dos semanas. Sueles acostarte a las ${clock(bed)} y despertarte a las ${clock(wake)}" },
    ) {
        val bottom = size.height - 22.dp.toPx(); val l = left.toPx(); val right = size.width - EDGE.toPx()
        fun y(m: Int) = 6.dp.toPx() + (m - from).toFloat() / (to - from) * (bottom - 6.dp.toPx())
        for (m in from..to step 120) {
            drawLine(ink.coarse, Offset(l, y(m)), Offset(right, y(m)), 1f)
            put(measure, clock(m), Offset(EDGE.toPx() * .4f, y(m) - 8.dp.toPx()), Type.print.copy(color = ink.soft))
        }
        drawRect(ink.sleep.copy(alpha = if (ink.night) .14f else .12f), Offset(l, y(bed)), Size(right - l, y(wake) - y(bed)))
        val step = (right - l) / nights.size
        nights.forEachIndexed { i, (date, n) ->
            val x = l + step * i; val on = date == chosen
            if (n != null) {
                val box = Rect(x + step * .16f, y(n.start), x + step * .84f, y(n.end)); val r = CornerRadius(4.dp.toPx())
                clipRect(bottom = box.top + box.height * turn(drawn, i, nights.size)) {
                    clipPath(Path().apply { addRoundRect(RoundRect(box, r)) }) {
                        drawRect(ink.of(Stage.LIGHT), box.topLeft, box.size, alpha = if (on) 1f else .72f)
                        n.segments.forEach { s -> if (stageOf(s.stage) != Stage.LIGHT) drawRect(ink.paper, Offset(box.left, y(s.from)), Size(box.width, y(s.to) - y(s.from))).also { drawRect(ink.of(stageOf(s.stage)), Offset(box.left, y(s.from)), Size(box.width, y(s.to) - y(s.from)), alpha = if (on) 1f else .72f) } }
                    }
                }
                if (on && drawn == 1f) (3.dp.toPx()).let { g -> drawRoundRect(ink.pen, box.topLeft - Offset(g, g), Size(box.width + 2 * g, box.height + 2 * g), CornerRadius(6.dp.toPx()), trace(2.dp.toPx())) }
            }
            val t = measure.measure("${date.dayOfMonth}", (if (on) Type.printBold else Type.print).copy(color = if (on) ink.pen else ink.soft))
            if (on || (nights.lastIndex - i) % 2 == 0) drawText(t, topLeft = Offset(x + step / 2 - t.size.width / 2f, bottom + 4.dp.toPx()))
        }
        val dash = PathEffect.dashPathEffect(floatArrayOf(5.dp.toPx(), 4.dp.toPx()))
        for (m in listOf(bed, wake)) drawLine(ink.ink, Offset(l, y(m)), Offset(right, y(m)), 1.2.dp.toPx(), pathEffect = dash, alpha = .7f)
    }
    Say(
        "Sueles acostarte hacia las ${clock(bed)} y despertarte hacia las ${clock(wake)}. " + when (odd) { 0 -> "Ninguna noche se sale más de una hora."; 1 -> "Una noche se sale más de una hora."; else -> "$odd noches se salen más de una hora." },
        modifier = Modifier.padding(horizontal = EDGE).padding(top = 6.dp),
    )
}
