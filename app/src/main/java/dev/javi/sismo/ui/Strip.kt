package dev.javi.sismo.ui

import androidx.compose.animation.*
import androidx.compose.animation.core.*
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
import java.time.LocalDate
import java.time.temporal.ChronoUnit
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
    /** Hasta qué minuto ha mandado datos la pulsera: cada lectura vale por los cinco siguientes. */
    val heard get() = pulse.lastOrNull()?.let { (it[0] + 5).coerceAtMost(until) }
    /** Decenas redondas que dejan aire por arriba y por abajo. */
    val low = ((all.minOfOrNull { it[2] } ?: 50) / 10 * 10 - 10).coerceAtLeast(30)
    val high = maxOf(low + 60, (all.maxOfOrNull { it[3] } ?: 110) / 10 * 10 + 10)
    /** Hoy se abre en ahora; un día pasado, en su momento más movido. */
    val opening = (if (now != null) heard else pulse.maxByOrNull { it[1] }?.get(0)) ?: until
    val mostSteps = maxOf(400, steps.maxOfOrNull { it[1] } ?: 0)
    val scale = Scale(low.toFloat(), high.toFloat(), mostSteps.toFloat())
    /** El pulso justo donde está la aguja, entre una lectura y la siguiente. Null donde no se midió. */
    fun glide(minute: Float): Float? {
        // La misma curva con la que se dibuja, para que el punto no se separe del trazo.
        val n = pulse.indices.minByOrNull { abs(pulse[it][0] + 2 - minute) }
        if (n != null && n in 1 until pulse.lastIndex) {
            val p = pulse[n - 1]; val c = pulse[n]; val q = pulse[n + 1]; val u = (minute - c[0] - 2) / 5f
            if (c[0] - p[0] == 5 && q[0] - c[0] == 5 && abs(u) <= .5f) return p[1] * (.5f - u) * (.5f - u) / 2 + c[1] * (.75f - u * u) + q[1] * (.5f + u) * (.5f + u) / 2
        }
        val i = pulse.indexOfLast { it[0] + 2 <= minute }
        val a = pulse.getOrNull(i); val b = pulse.getOrNull(i + 1)
        return when {
            a == null -> b?.takeIf { it[0] + 2 - minute <= 8 }?.get(1)?.toFloat()
            b == null || b[0] - a[0] > 15 -> if (minute - a[0] - 2 <= 8) a[1].toFloat() else b?.takeIf { it[0] + 2 - minute <= 4 }?.get(1)?.toFloat()
            else -> a[1] + (b[1] - a[1]) * (minute - a[0] - 2) / (b[0] - a[0])
        }
    }
    fun pulseAt(minute: Int) = pulse.minByOrNull { abs(it[0] + 2 - minute) }?.takeIf { abs(it[0] + 2 - minute) <= 8 }
    fun ghostAt(minute: Int) = ghost.minByOrNull { abs(it[0] + 2 - minute) }?.takeIf { abs(it[0] + 2 - minute) <= 8 }?.get(1)
    fun stepsAt(minute: Int) = steps.lastOrNull { minute >= it[0] && minute < it[0] + 15 }?.get(1) ?: 0
}

/** Dónde cae la aguja a lo ancho: algo a la derecha, que lo escrito queda siempre a su izquierda. */
private const val NEEDLE = .64f

/** La escala con la que se dibuja: entre un día y otro pasa poco a poco. */
@Immutable
class Scale(val low: Float, val high: Float, val steps: Float)

/** Tramos seguidos: donde la pulsera no midió, la tinta se corta. */
private fun runs(pulse: List<List<Int>>): List<List<List<Int>>> {
    val out = mutableListOf<MutableList<List<Int>>>()
    pulse.forEach { p -> if (out.isEmpty() || p[0] - out.last().last()[0] > 15) out += mutableListOf(p) else out.last() += p }
    return out
}

/**
 * Los días en una sola tira de papel, uno detrás de otro. La aguja no se mueve: se mueve el papel, con el
 * dedo o con inercia, y arriba se lee lo que hay debajo. Al pasar de medianoche avisa con [onDate].
 * [trace] da cada día ya preparado; [first] es el más antiguo al que se puede llegar.
 */
@Composable
fun Strip(
    date: LocalDate, today: LocalDate, first: LocalDate, trace: (LocalDate) -> Trace, modifier: Modifier = Modifier, loading: (LocalDate) -> Boolean = { false },
    cheer: Boolean = false, onCheer: () -> Unit = {}, onDate: (LocalDate) -> Unit = {}, below: @Composable (Int) -> Unit = {},
) {
    val ink = LocalInk.current
    val density = LocalDensity.current
    val haptic = LocalHapticFeedback.current
    val scope = rememberCoroutineScope()
    val measure = rememberTextMeasurer()
    var zoom by rememberSaveable { mutableFloatStateOf(1f) }
    val scale = with(density) { 1.25.dp.toPx() } * zoom // por minuto
    // El papel se mide en minutos seguidos desde un día fijo: así la medianoche no es ningún borde.
    val zero = remember { today }
    fun spot(d: LocalDate, minute: Number) = ChronoUnit.DAYS.between(zero, d) * 1440f + minute.toFloat()
    val oldest = minOf(first, date)
    val lower = spot(oldest, 0); val upper = spot(today, trace(today).until)
    val at = remember { Animatable(maxOf(lower, spot(date, trace(date).opening - 300))) }
    LaunchedEffect(lower, upper) { at.updateBounds(lower, upper) }
    val day by remember { derivedStateOf { zero.plusDays(Math.floorDiv(at.value.roundToInt(), 1440).toLong()) } }
    val shown = trace(day)
    fun minute() = at.value - spot(day, 0)

    // Quién manda: si el día cambia desde fuera, viaja el papel; si lo cambia el papel, avisa.
    var aim by remember { mutableStateOf<LocalDate?>(date) }
    val told = remember { ArrayDeque<LocalDate>() }
    LaunchedEffect(date) { if (date in told) { while (told.removeFirst() != date) Unit } else { told.clear(); aim = date } }
    val tell by rememberUpdatedState(onDate)
    LaunchedEffect(day, aim == null) { if (aim == null && day != date && day != told.lastOrNull()) { told += day; haptic.performHapticFeedback(HapticFeedbackType.GestureThresholdActivate); tell(day) } }
    val target = aim
    LaunchedEffect(target, target != null && trace(target).pulse.isEmpty()) {
        if (target == null) return@LaunchedEffect
        val to = spot(target, trace(target).opening).coerceIn(lower, upper)
        // Al día de al lado se llega por el papel; a uno lejano, solo se ve el final del viaje.
        if (abs(to - at.value) > 2200) at.snapTo((to + if (at.value > to) 420 else -420).coerceIn(lower, upper))
        at.animateTo(to, tween(1100, easing = CubicBezierEasing(.2f, .7f, .2f, 1f)))
        if (trace(target).pulse.isNotEmpty()) aim = null
    }

    var held by remember { mutableStateOf(false) }
    val moving = held || at.isRunning
    val hour = Math.floorDiv(at.value.roundToInt(), 60)
    LaunchedEffect(hour) { if (moving && aim == null) haptic.performHapticFeedback(HapticFeedbackType.SegmentFrequentTick) }
    val decay = remember(density) { splineBasedDecay<Float>(density) }

    fun go(minute: Float) = scope.launch {
        at.animateTo(spot(day, minute.coerceIn(0f, trace(day).until - if (day == today) 0f else 1f)), tween(650, easing = CubicBezierEasing(.3f, 0f, .15f, 1f)))
        haptic.performHapticFeedback(HapticFeedbackType.SegmentTick)
    }
    // El sello se estampa una sola vez; después ya está en el papel.
    val seen = LocalSeen.current
    val stamp = remember(today) { Animatable(if (cheer) 0f else 1f) }
    val cheered by rememberUpdatedState(onCheer)
    var width by remember { mutableIntStateOf(0) }
    val won = trace(today).goal
    LaunchedEffect(day == today, won != null, seen, width > 0) {
        if (won == null || day != today || !seen || width == 0 || stamp.value == 1f) return@LaunchedEffect
        val there = spot(today, won.first)
        try {
            delay(1300) // que el papel llegue antes a su sitio
            val was = at.value; val away = (was - there) * scale > width * NEEDLE - with(density) { 120.dp.toPx() }
            if (away) at.animateTo(there, tween(700, easing = CubicBezierEasing(.3f, 0f, .15f, 1f)))
            stamp.animateTo(1f, tween(210, easing = CubicBezierEasing(.6f, 0f, 1f, .7f)))
            haptic.performHapticFeedback(HapticFeedbackType.Confirm)
            if (away) { delay(1100); at.animateTo(was, tween(800, easing = CubicBezierEasing(.3f, 0f, .15f, 1f))) }
        } finally { if (stamp.value > 0f || !seen) withContext(NonCancellable) { stamp.snapTo(1f) }; if (stamp.value == 1f) cheered() }
    }
    val waiting = loading(day) && !moving
    val head by sweeping(waiting, 2100)
    val beat = heartbeat(if (moving) null else shown.pulseAt(minute().roundToInt())?.get(1), day)
    // En marcha, la aguja se recoge en un punto fino; al parar, vuelve a abrirse y a latir.
    val calm by animateFloatAsState(if (moving) 0f else 1f, if (moving) tween(110) else spring(dampingRatio = .5f, stiffness = 320f), label = "calma")
    val low by animateFloatAsState(shown.scale.low, tween(420), label = "bajo"); val high by animateFloatAsState(shown.scale.high, tween(420), label = "alto"); val tall by animateFloatAsState(shown.scale.steps, tween(420), label = "pasos")

    Column(modifier) {
        Readout(shown, minute().roundToInt())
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
                    onDragStarted = { held = true; aim = null },
                    onDragStopped = { v ->
                        held = false
                        // La inercia se calcula en píxeles, que es como la siente el dedo.
                        val rest = decay.calculateTargetValue(0f, -v) / scale
                        at.animateTo((at.value + rest).coerceIn(lower, upper), spring(stiffness = 60f, dampingRatio = 1f), -v / scale)
                    },
                )
                .semantics {
                    val m = minute()
                    contentDescription = "Tira del día: pulso, pasos y sueño"
                    stateDescription = spoken(shown, m.roundToInt())
                    progressBarRangeInfo = ProgressBarRangeInfo(m.coerceIn(0f, shown.until.toFloat()), 0f..shown.until.toFloat())
                    setProgress { v -> scope.launch { at.animateTo(spot(day, v).coerceIn(lower, upper)) }; true }
                },
        ) {
            val shift = at.value * scale - size.width * NEEDLE
            val top = 22.dp.toPx(); val bottom = size.height - 22.dp.toPx()
            val size1 = Scale(low, high, tall)
            grid(ink, shift, top = top, bottom = bottom)
            holes(ink, shift, 11.dp.toPx()); holes(ink, shift, size.height - 11.dp.toPx())
            val from = Math.floorDiv((shift / scale).toInt(), 1440); val to = Math.floorDiv(((shift + size.width) / scale).toInt(), 1440)
            for (n in from..to + 1) {
                val d = zero.plusDays(n.toLong()); if (d < oldest || d > today) continue
                val t = trace(d); val mine = shift - spot(d, 0) * scale
                // Lo de antes de medianoche ya lo cuenta el día anterior, si está.
                val since = if (d > oldest && trace(d.minusDays(1)).pulse.isNotEmpty()) -5 else t.from - 30
                if (t.goal != null && (d != today || stamp.value > 0f)) goalStamp(measure, ink, t.goal.second, Offset(t.goal.first * scale - mine, top + 66.dp.toPx()), if (d == today) stamp.value else 1f)
                clipRect(top = top, bottom = bottom) { paint(t, ink, scale, mine, top, bottom, on = size1, since = since) }
                if (d > oldest) midnight(measure, ink, d, -mine, top, bottom)
                if (d == today) silence(measure, ink, t, scale, mine, top, bottom, size1)
                // Lo apuntado, escrito a boli sobre el papel. La víspera ya sale en su día.
                t.notes.filter { it.first >= 0 || d == oldest }.forEachIndexed { i, (m, note) ->
                    val x = m * scale - mine; val y = top + (46 + 16 * (i % 2)).dp.toPx()
                    if (x > -90.dp.toPx() && x < size.width) {
                        drawLine(ink.pen.copy(alpha = .7f), Offset(x, y), Offset(x, bottom), 1.2.dp.toPx(), pathEffect = PathEffect.dashPathEffect(floatArrayOf(4.dp.toPx(), 4.dp.toPx())))
                        put(measure, note.kind.label, Offset(x + 4.dp.toPx(), y - 4.dp.toPx()), Type.strong.copy(color = ink.pen, fontSize = 13.sp))
                    }
                }
            }
            if (waiting) sweep(ink.pen, head, top + (bottom - top) * .56f, 60.dp.toPx(), 3, 2.4.dp)
            val early = Math.floorDiv(((shift / scale).toInt()), 60) - 1
            val every = when { zoom > .62f -> 1; zoom > .32f -> 2; else -> 4 }
            for (h in early..early + (size.width / scale / 60).toInt() + 3) {
                if (Math.floorMod(h, every) != 0 || h * 60 > spot(today, 1440) || h * 60 < lower) continue
                put(measure, clock(h * 60), Offset(h * 60 * scale - shift + 4.dp.toPx(), top + 3.dp.toPx()), Type.print.copy(color = ink.soft))
            }
            scaleMarks(size1, top, bottom) { bpm, y ->
                val t = measure.measure("$bpm", Type.print.copy(color = ink.soft))
                drawRect(ink.paper.copy(alpha = .8f), Offset(0f, y - t.size.height / 2f), Size(t.size.width + 10.dp.toPx(), t.size.height.toFloat()))
                drawText(t, topLeft = Offset(6.dp.toPx(), y - t.size.height / 2f))
            }
            // La aguja: en marcha se afina y se abre alrededor del trazo, para no taparlo.
            val x = size.width * NEEDLE; val y = shown.glide(minute())?.let { yOf(it, size1, top, bottom) }
            val thick = (1.1f + .4f * calm).dp.toPx(); val gap = 13.dp.toPx() * (1 - calm).coerceIn(0f, 1f)
            if (y == null || gap < 1f) drawLine(ink.pen, Offset(x, top), Offset(x, bottom), thick)
            else { drawLine(ink.pen, Offset(x, top), Offset(x, (y - gap).coerceAtLeast(top)), thick); drawLine(ink.pen, Offset(x, (y + gap).coerceAtMost(bottom)), Offset(x, bottom), thick) }
        }
        // Aparte, para que latir no obligue a repintar la tira.
        Canvas(Modifier.matchParentSize().graphicsLayer().clearAndSetSemantics {}) {
            val bpm = shown.glide(minute()) ?: return@Canvas
            val c = Offset(size.width * NEEDLE, yOf(bpm, Scale(low, high, tall), 22.dp.toPx(), size.height - 22.dp.toPx()))
            val swell = thump(beat.value)
            // Cada latido manda una onda, como un temblor visto desde arriba.
            if (beat.value > .06f) (beat.value - .06f).let { p -> drawCircle(ink.pen, (8 + 30 * (1 - (1 - p) * (1 - p))).dp.toPx(), c, alpha = .5f * (1 - p) * (1 - p), style = trace((2.4f * (1 - p)).coerceAtLeast(.4f).dp.toPx())) }
            drawCircle(ink.pen, (7 + 8 * swell).dp.toPx(), c, alpha = .22f * swell)
            drawCircle(ink.paper, (8f * calm).coerceAtLeast(0f).dp.toPx(), c); drawCircle(ink.pen, (2.6f + 2.9f * calm + 1.8f * swell).dp.toPx(), c)
        }
        }
        AnimatedContent(day, transitionSpec = { val way = if (targetState > initialState) 1 else -1; (slideInHorizontally(tween(360)) { it * way } + fadeIn(tween(240))) togetherWith (slideOutHorizontally(tween(360)) { -it * way } + fadeOut(tween(200))) }, label = "día entero") { d ->
            Whole(trace(d), if (d == day) minute() else null) { go(it) }
        }
        val places = remember(shown) { moments(shown.pulse.filter { it[0] >= 0 }, shown.steps, shown.night, shown.workouts, shown.now) + shown.notes.filter { it.first >= 0 }.map { (m, n) -> Moment(n.kind.label, m, "nota") } + listOfNotNull(shown.goal?.let { Moment("Objetivo", it.first.coerceAtMost(shown.until), "${number(it.second.toDouble())} pasos") }) }
        if (places.size > 1) Moments(places, minute().roundToInt()) { go(it.toFloat()) }
        below(minute().roundToInt())
    }
}

/** Donde se corta un día y empieza el otro, impreso en el papel. */
private fun DrawScope.midnight(measure: TextMeasurer, ink: Ink, d: LocalDate, x: Float, top: Float, bottom: Float) {
    if (x < -120.dp.toPx() || x > size.width + 120.dp.toPx()) return
    drawLine(ink.ink, Offset(x, top), Offset(x, bottom), 1.2.dp.toPx(), pathEffect = PathEffect.dashPathEffect(floatArrayOf(2.dp.toPx(), 5.dp.toPx())), alpha = .8f)
    val style = Type.printBold.copy(color = ink.ink); val y = top + 20.dp.toPx(); val gap = 6.dp.toPx()
    val before = measure.measure(ghostName(d.minusDays(1)), style.copy(color = ink.soft)); val after = measure.measure(ghostName(d), style)
    drawText(before, topLeft = Offset(x - gap - before.size.width, y)); drawText(after, topLeft = Offset(x + gap, y))
}

/** Lo que va del último dato a ahora: la pulsera aún no lo ha mandado. */
private fun DrawScope.silence(measure: TextMeasurer, ink: Ink, t: Trace, scale: Float, shift: Float, top: Float, bottom: Float, on: Scale) {
    val heard = t.heard ?: return; val now = t.now ?: return
    if (now - heard < 3) return
    val a = heard * scale - shift; val b = now * scale - shift; val y = yOf(t.pulse.last()[1].toFloat(), on, top, bottom)
    drawLine(ink.soft, Offset(a, y), Offset(b, y), 1.6.dp.toPx(), cap = androidx.compose.ui.graphics.StrokeCap.Round, pathEffect = PathEffect.dashPathEffect(floatArrayOf(1f, 6.dp.toPx())))
    drawLine(ink.soft, Offset(b, top), Offset(b, bottom), 1.dp.toPx(), alpha = .6f)
    put(measure, "ahora", Offset(b + 5.dp.toPx(), bottom - 18.dp.toPx()), Type.print.copy(color = ink.soft))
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
        Say(pulse?.get(1)?.toString() ?: "–", Type.hero, if (pulse == null) ink.coarse else ink.ink)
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
private fun yOf(bpm: Float, t: Scale, top: Float, bottom: Float): Float {
    val a = top + (bottom - top) * .1f; val b = top + (bottom - top) * BAND
    return b - (bpm - t.low) / (t.high - t.low) * (b - a)
}
private inline fun scaleMarks(t: Scale, top: Float, bottom: Float, mark: (Int, Float) -> Unit) {
    val step = if (t.high - t.low > 90) 40 else 20
    var v = (t.low.toInt() + step - 1) / step * step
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

internal fun DrawScope.paint(t: Trace, ink: Ink, scale: Float, shift: Float, top: Float, bottom: Float, line: Float = 2f, on: Scale = t.scale, since: Int = t.from - 30) {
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
    clipRect(bottom = bottom) { t.steps.forEach { (m, n) ->
        if (m >= since && seen(m, m + 15)) {
            val h = (room * n / on.steps).coerceAtLeast(2f)
            val r = NIB.toPx() // por abajo se mete en el borde: solo se redondea la punta
            block(ink.move, Offset(x(m) + 1.5.dp.toPx(), floor - h), Size((15 * scale - 3.dp.toPx()).coerceAtLeast(12 * scale), h + r))
        }
    } }
    t.workouts.forEach { w ->
        if (seen(w.start, w.end)) {
            val y = top + 24.dp.toPx(); val leg = 7.dp.toPx()
            drawPath(Path().apply { moveTo(x(w.start), y + leg); lineTo(x(w.start), y); lineTo(x(w.end), y); lineTo(x(w.end), y + leg) }, ink.move, style = trace(2.dp.toPx()))
        }
    }
    runs(t.ghost.filter { it[0] >= since }).forEach { run ->
        val part = run.filter { seen(it[0] - 30, it[0] + 30) }
        if (part.size > 1) drawPath(Path().apply { flow(part.map { Offset(x(it[0] + 2), yOf(it[1].toFloat(), on, top, bottom)) }) }, ink.sleep, style = trace(1.6.dp.toPx()))
    }
    runs(t.pulse.filter { it[0] >= since }).forEach { run ->
        val part = run.filter { seen(it[0] - 30, it[0] + 30) }
        if (part.isEmpty()) return@forEach
        val range = Path().apply {
            flow(part.map { Offset(x(it[0] + 2), yOf(it[3].toFloat(), on, top, bottom)) })
            flow(part.asReversed().map { Offset(x(it[0] + 2), yOf(it[2].toFloat(), on, top, bottom)) }, true)
            close()
        }
        drawPath(range, ink.ink.copy(alpha = .13f))
        val path = Path().apply { flow(part.map { Offset(x(it[0] + 2), yOf(it[1].toFloat(), on, top, bottom)) }) }
        drawPath(path, heat(ink) { yOf(it, on, top, bottom) }, style = trace(line.dp.toPx()))
    }
}

/** El día entero en pequeño; se toca o se arrastra para ir a una hora. */
@Composable
private fun Whole(trace: Trace, at: Float?, go: (Float) -> Unit) {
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
        if (at != null) ((at - trace.from) / span * size.width).let { c -> clipRect { drawLine(ink.pen, Offset(c, 0f), Offset(c, h), 2.dp.toPx()) } }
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
        drawPath(Path().apply { flow(run.map { Offset(x(it[0]), wholeY(trace, it[1])) }) }, heat(ink) { h * .8f * (1 - (it - trace.low) / (trace.high - trace.low)) }, alpha = .75f, style = trace(1.2.dp.toPx()))
    }
}
