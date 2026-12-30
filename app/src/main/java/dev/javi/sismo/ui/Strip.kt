package dev.javi.sismo.ui

import androidx.compose.animation.core.*
import androidx.compose.animation.splineBasedDecay
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.calculateZoom
import androidx.compose.foundation.gestures.Orientation
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.draggable
import androidx.compose.foundation.gestures.rememberDraggableState
import androidx.compose.foundation.layout.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.graphics.drawscope.withTransform
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.TextMeasurer
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.javi.sismo.*
import dev.javi.sismo.data.*
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlin.math.abs
import kotlin.math.roundToInt

/** Lo que sale en la tira de un día, ya preparado para dibujar. */
@Immutable
class Trace(
    val inside: Inside, val night: Night?, val workouts: List<Workout>, val now: Int?,
    val notes: List<Pair<Int, Note>> = emptyList(), ghost: Inside? = null,
    /** Cuándo llegaste al objetivo y con cuántos pasos. */
    val goal: Pair<Int, Int>? = null,
) {
    val from = minOf(0, night?.start ?: 0)
    val until = now ?: 1440
    val pulse = inside.pulse.filter { it.size == 4 && it[0] in from - 30..until }
    val steps = inside.steps.filter { it.size == 2 && it[0] in from - 30..until }
    /** El pulso de otro día, calcado debajo. */
    val ghost = ghost?.pulse.orEmpty().filter { it.size == 4 && it[0] >= from - 30 }
    private val all = pulse + this.ghost
    /** Decenas redondas que dejan aire por arriba y por abajo. */
    val low = ((all.minOfOrNull { it[2] } ?: 50) / 10 * 10 - 10).coerceAtLeast(30)
    val high = maxOf(low + 60, (all.maxOfOrNull { it[3] } ?: 110) / 10 * 10 + 10)
    /** Hoy se abre en ahora; un día pasado, en su momento más movido. */
    val opening = (if (now != null) pulse.lastOrNull() else pulse.maxByOrNull { it[1] })?.get(0) ?: until
    val mostSteps = maxOf(400, steps.maxOfOrNull { it[1] } ?: 0)
    fun pulseAt(minute: Int) = pulse.minByOrNull { abs(it[0] + 2 - minute) }?.takeIf { abs(it[0] + 2 - minute) <= 8 }
    fun ghostAt(minute: Int) = ghost.minByOrNull { abs(it[0] + 2 - minute) }?.takeIf { abs(it[0] + 2 - minute) <= 8 }?.get(1)
    fun stepsAt(minute: Int) = steps.lastOrNull { minute >= it[0] && minute < it[0] + 15 }?.get(1) ?: 0
}

/** Tramos seguidos: donde la pulsera no midió, la tinta se corta. */
private fun runs(pulse: List<List<Int>>): List<List<List<Int>>> {
    val out = mutableListOf<MutableList<List<Int>>>()
    pulse.forEach { p -> if (out.isEmpty() || p[0] - out.last().last()[0] > 15) out += mutableListOf(p) else out.last() += p }
    return out
}

/**
 * El día en una tira de papel. La aguja no se mueve: se mueve el papel, con el dedo o
 * con inercia, y arriba se lee lo que hay debajo de la aguja.
 */
@Composable
fun Strip(trace: Trace, key: Any, modifier: Modifier = Modifier, loading: Boolean = false, cheer: Boolean = false, onCheer: () -> Unit = {}, below: @Composable (Int) -> Unit = {}) {
    val ink = LocalInk.current
    val density = LocalDensity.current
    val haptic = LocalHapticFeedback.current
    val scope = rememberCoroutineScope()
    val measure = rememberTextMeasurer()
    var zoom by rememberSaveable { mutableFloatStateOf(1f) }
    val scale = with(density) { 1.25.dp.toPx() } * zoom // por minuto
    val start = trace.opening
    val at = remember(key) { Animatable(maxOf(trace.from, start - 300).toFloat()) }
    // Los límites van aparte: si llega más día, el papel crece y la aguja sigue donde estaba.
    LaunchedEffect(key, trace.from, trace.until) { at.updateBounds(trace.from.toFloat(), trace.until.toFloat()) }
    LaunchedEffect(key, trace.pulse.isEmpty()) { if (trace.pulse.isNotEmpty()) at.animateTo(start.toFloat(), tween(1100, easing = CubicBezierEasing(.2f, .7f, .2f, 1f))) }
    var held by remember { mutableStateOf(false) }
    val hour = Math.floorDiv(at.value.roundToInt(), 60)
    LaunchedEffect(hour) { if (held) haptic.performHapticFeedback(HapticFeedbackType.SegmentFrequentTick) }
    val decay = remember(density) { splineBasedDecay<Float>(density) }

    fun go(minute: Float) = scope.launch {
        at.animateTo(minute.coerceIn(trace.from.toFloat(), trace.until.toFloat()), tween(650, easing = CubicBezierEasing(.3f, 0f, .15f, 1f)))
        haptic.performHapticFeedback(HapticFeedbackType.SegmentTick)
    }
    // El sello se estampa una sola vez; después ya está en el papel.
    val seen = LocalSeen.current
    val stamp = remember(key) { Animatable(if (cheer) 0f else 1f) }
    val cheered by rememberUpdatedState(onCheer)
    var width by remember { mutableIntStateOf(0) }
    LaunchedEffect(key, trace.goal != null, seen, width > 0) {
        val goal = trace.goal ?: return@LaunchedEffect
        if (!seen || width == 0 || stamp.value == 1f) return@LaunchedEffect
        try {
            delay(1300) // que el papel llegue antes a su sitio
            val was = at.value; val away = (was - goal.first) * scale > width / 2 - with(density) { 120.dp.toPx() }
            if (away) at.animateTo(goal.first.toFloat(), tween(700, easing = CubicBezierEasing(.3f, 0f, .15f, 1f)))
            stamp.animateTo(1f, tween(210, easing = CubicBezierEasing(.6f, 0f, 1f, .7f)))
            haptic.performHapticFeedback(HapticFeedbackType.Confirm)
            if (away) { delay(1100); at.animateTo(was, tween(800, easing = CubicBezierEasing(.3f, 0f, .15f, 1f))) }
        } finally { if (stamp.value > 0f || !seen) withContext(NonCancellable) { stamp.snapTo(1f) }; if (stamp.value == 1f) cheered() }
    }
    val head by sweeping(loading, 2100)
    val under = trace.pulseAt(at.value.roundToInt())
    val beat = heartbeat(under?.get(1), key)

    Column(modifier) {
        Readout(trace, at.value.roundToInt())
        Box {
        Canvas(
            Modifier.fillMaxWidth().height(286.dp).onSizeChanged { width = it.width }
                // Dos dedos: del día entero a un rato concreto.
                .pointerInput(Unit) {
                    awaitEachGesture {
                        awaitFirstDown(false, PointerEventPass.Initial)
                        do {
                            val event = awaitPointerEvent(PointerEventPass.Initial)
                            if (event.changes.count { it.pressed } >= 2) {
                                zoom = (zoom * event.calculateZoom()).coerceIn(.24f, 3f)
                                event.changes.forEach { it.consume() }
                            }
                        } while (event.changes.any { it.pressed })
                    }
                }
                .draggable(
                    rememberDraggableState { dx -> scope.launch { at.snapTo(at.value - dx / scale) } }, Orientation.Horizontal,
                    onDragStarted = { held = true },
                    onDragStopped = { v ->
                        // La inercia se calcula en píxeles, que es como la siente el dedo.
                        val target = decay.calculateTargetValue(0f, -v) / scale
                        at.animateTo((at.value + target).coerceIn(trace.from.toFloat(), trace.until.toFloat()), spring(stiffness = 60f, dampingRatio = 1f), -v / scale)
                        held = false
                    },
                )
                .semantics {
                    contentDescription = "Tira del día: pulso, pasos y sueño"
                    stateDescription = spoken(trace, at.value.roundToInt())
                    progressBarRangeInfo = ProgressBarRangeInfo(at.value, trace.from.toFloat()..trace.until.toFloat())
                    setProgress { v -> scope.launch { at.animateTo(v) }; true }
                },
        ) {
            val shift = at.value * scale - size.width / 2
            val top = 22.dp.toPx(); val bottom = size.height - 22.dp.toPx()
            grid(ink, shift, top = top, bottom = bottom)
            holes(ink, shift, 11.dp.toPx()); holes(ink, shift, size.height - 11.dp.toPx())
            if (trace.goal != null && stamp.value > 0f) goalStamp(measure, ink, trace.goal.second, Offset(trace.goal.first * scale - shift, top + 66.dp.toPx()), stamp.value)
            paint(trace, ink, scale, shift, top, bottom)
            if (loading) sweep(ink.pen, head, top + (bottom - top) * .56f, 60.dp.toPx(), 3, 2.4.dp)
            // Lo apuntado, escrito a boli sobre el papel.
            trace.notes.forEachIndexed { i, (m, note) ->
                val x = m * scale - shift; val y = top + (46 + 16 * (i % 2)).dp.toPx()
                if (x > -90.dp.toPx() && x < size.width) {
                    drawLine(ink.pen.copy(alpha = .7f), Offset(x, y), Offset(x, bottom), 1.2.dp.toPx(), pathEffect = PathEffect.dashPathEffect(floatArrayOf(4.dp.toPx(), 4.dp.toPx())))
                    put(measure, note.kind.label, Offset(x + 4.dp.toPx(), y - 4.dp.toPx()), Type.strong.copy(color = ink.pen, fontSize = 13.sp))
                }
            }
            val first = Math.floorDiv(((shift / scale).toInt()), 60) - 1
            val every = when { zoom > .62f -> 1; zoom > .32f -> 2; else -> 4 }
            for (h in first..first + (size.width / scale / 60).toInt() + 3) {
                if (h * 60 < trace.from - 60 || h > 24 || Math.floorMod(h, every) != 0) continue
                val x = h * 60 * scale - shift
                put(measure, clock(h * 60), Offset(x + 4.dp.toPx(), top + 3.dp.toPx()), Type.print.copy(color = ink.soft))
            }
            scaleMarks(trace, top, bottom) { bpm, y ->
                val t = measure.measure("$bpm", Type.print.copy(color = ink.soft))
                drawRect(ink.paper.copy(alpha = .8f), Offset(0f, y - t.size.height / 2f), Size(t.size.width + 10.dp.toPx(), t.size.height.toFloat()))
                drawText(t, topLeft = Offset(6.dp.toPx(), y - t.size.height / 2f))
            }
            // La aguja
            val x = size.width / 2
            if (!loading) drawLine(ink.pen, Offset(x, top), Offset(x, bottom), 1.5.dp.toPx())
        }
        // Aparte, para que latir no obligue a repintar la tira.
        if (under != null) Canvas(Modifier.matchParentSize().graphicsLayer().clearAndSetSemantics {}) {
            val c = Offset(size.width / 2, yOf(under[1].toFloat(), trace, 22.dp.toPx(), size.height - 22.dp.toPx()))
            val swell = thump(beat.value)
            // Cada latido manda una onda, como un temblor visto desde arriba.
            if (beat.value > .06f) (beat.value - .06f).let { p -> drawCircle(ink.pen, (8 + 30 * (1 - (1 - p) * (1 - p))).dp.toPx(), c, alpha = .5f * (1 - p) * (1 - p), style = trace((2.4f * (1 - p)).coerceAtLeast(.4f).dp.toPx())) }
            drawCircle(ink.pen, (7 + 8 * swell).dp.toPx(), c, alpha = .22f * swell)
            drawCircle(ink.paper, 8.dp.toPx(), c); drawCircle(ink.pen, (5.5f + 1.8f * swell).dp.toPx(), c)
        }
        }
        Whole(trace, at.value) { go(it) }
        val places = remember(trace) { moments(trace.pulse.filter { it[0] >= trace.from }, trace.steps, trace.night, trace.workouts, trace.now) + trace.notes.map { (m, n) -> Moment(n.kind.label, m, "nota") } + listOfNotNull(trace.goal?.let { Moment("Objetivo", it.first.coerceAtMost(trace.until), "${number(it.second.toDouble())} pasos") }) }
        if (places.size > 1) Moments(places, at.value.roundToInt()) { go(it.toFloat()) }
        below(at.value.roundToInt())
    }
}

/** Atajos: tocas uno y el papel viaja hasta allí. */
@Composable
private fun Moments(places: List<Moment>, at: Int, go: (Int) -> Unit) {
    val ink = LocalInk.current
    Row(Modifier.fillMaxWidth().padding(top = 8.dp).horizontalScroll(rememberScrollState()).padding(horizontal = EDGE - 10.dp)) {
        places.forEach { m ->
            val here = abs(m.minute - at) <= 3
            Column(Modifier.heightIn(min = 48.dp).clickable(onClickLabel = "Ir a esa hora", role = Role.Button) { go(m.minute) }.padding(horizontal = 10.dp, vertical = 6.dp).semantics(mergeDescendants = true) {}) {
                Say(m.label, Type.strong, if (here) ink.pen else ink.ink)
                Say(listOf(clock(m.minute), m.value).filter { it.isNotEmpty() }.joinToString(" · "), Type.print, ink.soft)
            }
        }
    }
}

@Composable
private fun Readout(trace: Trace, minute: Int) {
    val ink = LocalInk.current
    val pulse = trace.pulseAt(minute)
    Row(Modifier.fillMaxWidth().padding(horizontal = EDGE).clearAndSetSemantics {}, verticalAlignment = Alignment.Bottom) {
        Say(pulse?.get(1)?.toString() ?: "––", Type.hero)
        Say("lpm", Type.print, ink.soft, Modifier.padding(start = 6.dp, bottom = 11.dp))
        Spacer(Modifier.weight(1f))
        Column(Modifier.padding(bottom = 8.dp), horizontalAlignment = Alignment.End) {
            Say(clock(minute), Type.printBold.copy(fontSize = Type.body.fontSize), ink.pen)
            Say(doing(trace, minute), Type.print, ink.soft)
            if (trace.ghost.isNotEmpty()) Say("calco: ${trace.ghostAt(minute)?.let { "$it lpm" } ?: "sin lectura"}", Type.print, ink.sleep)
        }
    }
}

private fun doing(trace: Trace, minute: Int): String {
    trace.workouts.firstOrNull { minute in it.start..it.end }?.let { return it.title() }
    trace.night?.stageAt(minute)?.let { return if (it == Stage.AWAKE) "despierto en la cama" else "sueño ${it.label.let { l -> if (l == "REM") l else l.lowercase() }}" }
    val steps = trace.stepsAt(minute)
    return when { steps > 0 -> "${number(steps.toDouble())} pasos en 15 min"; trace.pulseAt(minute) == null -> "sin lectura"; else -> "en calma" }
}
private fun spoken(trace: Trace, minute: Int) = "${clock(minute)}, ${trace.pulseAt(minute)?.let { "${it[1]} latidos por minuto, " } ?: ""}${doing(trace, minute)}"

internal fun DrawScope.holes(ink: Ink, shift: Float, y: Float) {
    val gap = 30.dp.toPx()
    var x = -Math.floorMod(shift.toInt(), gap.toInt()).toFloat() + gap / 2
    while (x < size.width + gap) { drawCircle(ink.coarse, 3.2.dp.toPx(), Offset(x, y)); x += gap }
}

private const val BAND = .68f // el pulso ocupa la parte alta; pasos y sueño, la baja
private fun yOf(bpm: Float, t: Trace, top: Float, bottom: Float): Float {
    val a = top + (bottom - top) * .1f; val b = top + (bottom - top) * BAND
    return b - (bpm - t.low) / (t.high - t.low) * (b - a)
}
private inline fun scaleMarks(t: Trace, top: Float, bottom: Float, mark: (Int, Float) -> Unit) {
    val step = if (t.high - t.low > 90) 40 else 20
    var v = (t.low + step - 1) / step * step
    while (v < t.high) { if (v > t.low) mark(v, yOf(v.toFloat(), t, top, bottom)); v += step }
}

/** La tinta se calienta al subir de pulsaciones: normal hasta 95 y roja desde 145. */
internal inline fun heat(ink: Ink, y: (Float) -> Float): Brush { val hot = y(145f); val calm = y(95f); return Brush.verticalGradient(listOf(ink.pen, ink.ink), hot, calm) }

/** El sello del objetivo, con la tinta un poco gastada. Su borde derecho cae a la hora en que llegaste. */
private fun DrawScope.goalStamp(m: TextMeasurer, ink: Ink, goal: Int, at: Offset, down: Float) {
    val w = 116.dp.toPx(); val h = 46.dp.toPx(); val c = Offset(at.x - w * .56f, at.y)
    if (c.x < -w || c.x > size.width + w) return
    withTransform({ rotate(-7f, c); scale(1 + 1.3f * (1 - down), 1 + 1.3f * (1 - down), c) }) {
        val color = ink.move.copy(alpha = .85f * down); val o = c - Offset(w / 2, h / 2); val gap = 3.5.dp.toPx()
        drawRoundRect(color, o, Size(w, h), CornerRadius(5.dp.toPx()), trace(2.2.dp.toPx()))
        drawRoundRect(color, o + Offset(gap, gap), Size(w - 2 * gap, h - 2 * gap), CornerRadius(3.dp.toPx()), trace(.8.dp.toPx()))
        val a = m.measure("OBJETIVO", Type.printBold.copy(color = color, fontSize = 9.sp, letterSpacing = 2.sp)); val b = m.measure(number(goal.toDouble()), Type.value.copy(color = color, fontSize = 21.sp, lineHeight = 22.sp))
        val y = c.y - (a.size.height + b.size.height) / 2f
        drawText(a, topLeft = Offset(c.x - a.size.width / 2f, y + 1.dp.toPx())); drawText(b, topLeft = Offset(c.x - b.size.width / 2f, y + a.size.height - 1.dp.toPx()))
        // Donde el tampón no apoyó bien.
        val r = kotlin.random.Random(4)
        repeat(46) { drawCircle(ink.paper, (.4f + r.nextFloat() * 1.1f).dp.toPx(), o + Offset(r.nextFloat() * w, r.nextFloat() * h), alpha = .8f * down) }
    }
}

internal fun DrawScope.paint(t: Trace, ink: Ink, scale: Float, shift: Float, top: Float, bottom: Float, line: Float = 2f) {
    fun x(m: Int) = m * scale - shift
    fun seen(a: Int, b: Int) = x(b) >= 0 && x(a) <= size.width
    val floor = bottom - 1.dp.toPx(); val room = (bottom - top) * (1 - BAND) - 10.dp.toPx()
    // Dormido: una franja por fase, más baja cuanto más profundo.
    t.night?.segments?.forEach { s ->
        if (seen(s.from, s.to)) {
            val stage = stageOf(s.stage)
            val h = room * (1f - .24f * stage.ordinal)
            drawRect(ink.of(stage).copy(alpha = .85f), Offset(x(s.from), floor - h), Size((s.to - s.from) * scale, h))
        }
    }
    t.steps.forEach { (m, n) ->
        if (seen(m, m + 15)) {
            val h = (room * n / t.mostSteps).coerceAtLeast(2f)
            drawRect(ink.move, Offset(x(m) + 1.5.dp.toPx(), floor - h), Size((15 * scale - 3.dp.toPx()).coerceAtLeast(12 * scale), h))
        }
    }
    t.workouts.forEach { w ->
        if (seen(w.start, w.end)) {
            val y = top + 24.dp.toPx(); val leg = 7.dp.toPx()
            drawPath(Path().apply { moveTo(x(w.start), y + leg); lineTo(x(w.start), y); lineTo(x(w.end), y); lineTo(x(w.end), y + leg) }, ink.move, style = trace(2.dp.toPx()))
        }
    }
    runs(t.ghost).forEach { run ->
        val part = run.filter { seen(it[0] - 30, it[0] + 30) }
        if (part.size > 1) drawPath(Path().apply { part.forEachIndexed { i, p -> yOf(p[1].toFloat(), t, top, bottom).let { if (i == 0) moveTo(x(p[0] + 2), it) else lineTo(x(p[0] + 2), it) } } }, ink.sleep, style = trace(1.6.dp.toPx()))
    }
    runs(t.pulse).forEach { run ->
        val part = run.filter { seen(it[0] - 30, it[0] + 30) }
        if (part.isEmpty()) return@forEach
        val range = Path().apply {
            part.forEachIndexed { i, p -> yOf(p[3].toFloat(), t, top, bottom).let { if (i == 0) moveTo(x(p[0] + 2), it) else lineTo(x(p[0] + 2), it) } }
            part.asReversed().forEach { lineTo(x(it[0] + 2), yOf(it[2].toFloat(), t, top, bottom)) }
            close()
        }
        drawPath(range, ink.ink.copy(alpha = .13f))
        val path = Path().apply { part.forEachIndexed { i, p -> yOf(p[1].toFloat(), t, top, bottom).let { if (i == 0) moveTo(x(p[0] + 2), it) else lineTo(x(p[0] + 2), it) } } }
        drawPath(path, heat(ink) { yOf(it, t, top, bottom) }, style = trace(line.dp.toPx()))
    }
}

/** El día entero en pequeño; se toca o se arrastra para ir a una hora. */
@Composable
private fun Whole(trace: Trace, at: Float, go: (Float) -> Unit) {
    val ink = LocalInk.current
    val span = (1440 - trace.from).toFloat()
    val jump by rememberUpdatedState(go)
    Canvas(
        Modifier.padding(horizontal = EDGE).padding(top = 6.dp).fillMaxWidth().height(48.dp)
            .pointerInput(trace.from) { detectTapGestures { jump(trace.from + it.x / size.width * span) } }
            .clearAndSetSemantics {},
    ) {
        val h = size.height
        wholeDay(trace, ink)
        val c = (at - trace.from) / span * size.width
        clipRect { drawLine(ink.pen, Offset(c, 0f), Offset(c, h), 2.dp.toPx()) }
    }
}

internal fun DrawScope.wholeY(t: Trace, bpm: Int) = size.height * .8f * (1 - (bpm - t.low).toFloat() / (t.high - t.low))
/** El día entero en el hueco que haya: también en el widget y en el sismograma de la semana. */
internal fun DrawScope.wholeDay(trace: Trace, ink: Ink) {
    val span = (1440 - trace.from).toFloat(); val h = size.height
    fun x(m: Int) = (m - trace.from) / span * size.width
    drawLine(ink.coarse, Offset(0f, h - 1), Offset(size.width, h - 1), 1.dp.toPx())
    trace.night?.let { drawRect(ink.sleep.copy(alpha = .28f), Offset(x(it.start), h * .72f), Size(x(it.end) - x(it.start), h * .28f)) }
    trace.steps.filter { it[0] >= trace.from }.forEach { (m, n) -> (h * .5f * n / trace.mostSteps).let { drawRect(ink.move.copy(alpha = .75f), Offset(x(m), h - it), Size(15 / span * size.width, it)) } }
    runs(trace.pulse.filter { it[0] >= trace.from }).forEach { run ->
        drawPath(Path().apply { run.forEachIndexed { i, p -> wholeY(trace, p[1]).let { if (i == 0) moveTo(x(p[0]), it) else lineTo(x(p[0]), it) } } }, heat(ink) { h * .8f * (1 - (it - trace.low) / (trace.high - trace.low)) }, alpha = .75f, style = trace(1.2.dp.toPx()))
    }
}
