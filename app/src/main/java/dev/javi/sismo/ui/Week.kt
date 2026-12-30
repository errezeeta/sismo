package dev.javi.sismo.ui

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.dp
import dev.javi.sismo.*
import dev.javi.sismo.State
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.time.temporal.ChronoUnit

private val LETTERS = listOf("L", "M", "X", "J", "V", "S", "D")

/** Los últimos siete días, o los siete de la tanda en la que cae el que miras: hacia arriba, los pasos; hacia abajo, lo dormido. Tocas un día y vas a él. */
@Composable
fun WeekStrip(state: State, onDay: (LocalDate) -> Unit) {
    val ink = LocalInk.current
    val haptic = LocalHapticFeedback.current
    // De siete en siete desde hoy: así no quedan huecos y la tira no se mueve al cambiar de día.
    val from = state.today.minusDays(ChronoUnit.DAYS.between(state.date, state.today) / 7 * 7 + 6)
    val drawn by drawnOnce(from, 700)
    Row(Modifier.fillMaxWidth().padding(horizontal = EDGE - 6.dp).padding(top = 10.dp)) {
        repeat(7) { i ->
            val d = from.plusDays(i.toLong()); val on = d == state.date
            val steps = Metric.STEPS.value(state.book, d.toString()); val slept = Metric.SLEEP.value(state.book, d.toString())
            val box by animateFloatAsState(if (on) 1f else 0f, spring(stiffness = 500f), label = "elegido")
            Column(
                Modifier.weight(1f).clickable(onClickLabel = "Ver el día", role = Role.Button) { if (!on) haptic.performHapticFeedback(HapticFeedbackType.SegmentTick); onDay(d) }
                    .clearAndSetSemantics {
                        contentDescription = "${longDate(d)}${steps?.let { ", ${number(it)} pasos" }.orEmpty()}${slept?.let { ", ${Metric.SLEEP.text(it)} de sueño" }.orEmpty()}"
                        selected = on
                        onClick("Ver el día") { onDay(d); true }
                    }.padding(vertical = 4.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                Say(LETTERS[d.dayOfWeek.value - 1], Type.print, ink.soft)
                Canvas(Modifier.fillMaxWidth().height(46.dp)) {
                    val w = 12.dp.toPx(); val x = (size.width - w) / 2; val mid = size.height * .56f; val gap = 1.5.dp.toPx(); val t = turn(drawn, i, 7)
                    drawLine(ink.coarse, Offset(0f, mid), Offset(size.width, mid), 1.dp.toPx())
                    val up = steps?.let { (it / state.goal / 1.25).coerceIn(.04, 1.0).toFloat() * (mid - 2.dp.toPx()) * t } ?: 0f
                    val down = slept?.let { (it / 540).coerceIn(.06, 1.0).toFloat() * (size.height - mid - 2.dp.toPx()) * t } ?: 0f
                    // Con el objetivo cumplido, la barra va entera; si no, más floja.
                    if (up > 0) block(ink.move, Offset(x, mid - gap - up), Size(w, up), alpha = if (steps!! >= state.goal) 1f else .45f)
                    if (down > 0) block(ink.sleep, Offset(x, mid + gap), Size(w, down), alpha = .7f)
                }
                Say("${d.dayOfMonth}", if (on) Type.printBold else Type.print, if (on) ink.pen else ink.ink)
                Canvas(Modifier.padding(top = 2.dp).size(22.dp, 3.dp)) { if (box > 0f) drawLine(ink.pen, Offset(size.width / 2 * (1 - box), size.height / 2), Offset(size.width / 2 * (1 + box), size.height / 2), size.height) }
            }
        }
    }
}

/** Los pasos en una regla: hasta dónde has llegado, dónde está la meta y, detrás, lo tuyo. */
@Composable
fun StepRuler(state: State, steps: Double, today: Boolean, onClick: () -> Unit) {
    val ink = LocalInk.current
    val measure = rememberTextMeasurer()
    val usual = remember(state.book, state.date) { usual(state.book, Metric.STEPS, state.date) }
    val goal = state.goal.toDouble()
    val drawn by drawnOnce(state.date, 900)
    val left = goal - steps
    Column(Modifier.fillMaxWidth().clickable(onClickLabel = "Ver evolución", onClick = onClick).padding(horizontal = EDGE, vertical = 8.dp).semantics(mergeDescendants = true) {}) {
        Row(verticalAlignment = Alignment.Bottom) {
            Say(number(steps), Type.title)
            Say("pasos", Type.print, ink.soft, Modifier.weight(1f).padding(start = 6.dp, bottom = 6.dp))
            Say(if (left <= 0) "objetivo cumplido" else if (today) "faltan ${number(left)}" else "faltaron ${number(left)}", if (left <= 0) Type.printBold else Type.print, if (left <= 0) ink.move else ink.soft, Modifier.padding(bottom = 6.dp))
        }
        Canvas(Modifier.padding(top = 4.dp).fillMaxWidth().height(50.dp).clearAndSetSemantics {}) {
            val end = maxOf(goal * 1.25, steps * 1.06); val floor = 28.dp.toPx(); val tall = 14.dp.toPx()
            fun x(v: Double) = (v / end).coerceIn(0.0, 1.0).toFloat() * size.width
            if (usual != null) drawRect(ink.move.copy(alpha = if (ink.night) .24f else .14f), Offset(x(usual.low), floor - tall - 5.dp.toPx()), Size(x(usual.high) - x(usual.low), tall + 5.dp.toPx()))
            block(ink.move, Offset(0f, floor - tall), Size(x(steps) * drawn, tall))
            drawLine(ink.ink, Offset(0f, floor), Offset(size.width, floor), 1.5.dp.toPx())
            val unit = if (end > 24_000) 5000 else 1000; val every = if (end > 24_000) 2 else if (end > 12_000) 4 else 2
            for (i in 0..(end / unit).toInt()) {
                val at = x(i * unit.toDouble()); val long = i % every == 0
                drawLine(if (long) ink.ink else ink.soft, Offset(at, floor), Offset(at, floor + (if (long) 6 else 3).dp.toPx()), 1.dp.toPx())
                if (long) measure.measure(number(i * unit.toDouble()), Type.print.copy(color = ink.soft)).let { t -> drawText(t, topLeft = Offset((at - t.size.width / 2f).coerceIn(0f, size.width - t.size.width), floor + 7.dp.toPx())) }
            }
            // La meta, un banderín clavado en la regla.
            val g = x(goal); val flag = 9.dp.toPx()
            drawLine(ink.pen, Offset(g, 0f), Offset(g, floor), 2.dp.toPx(), StrokeCap.Round)
            drawPath(Path().apply { moveTo(g, 0f); lineTo(g + flag, flag * .45f); lineTo(g, flag * .9f); close() }, ink.pen)
        }
    }
}

/** Tres meses en casillas, cada fila un día de la semana. Cuanta más tinta, más alto. */
@Composable
fun DayMap(state: State, metric: Metric, onDay: (LocalDate) -> Unit) {
    val ink = LocalInk.current
    val map = remember(state.book, metric, state.today) { weeks(state.book, metric, state.today) } ?: return
    val measure = rememberTextMeasurer(); val haptic = LocalHapticFeedback.current
    var picked by remember(metric) { mutableStateOf<LocalDate?>(null) }
    val drawn by drawnOnce(metric, 900)
    val color = ink.of(metric.kind)
    val known = map.cells.filterNotNull().sorted()
    val lo = known[(known.size * .05).toInt()]; val hi = known[(known.size * .95).toInt().coerceAtMost(known.lastIndex)]; val span = (hi - lo).takeIf { it > 0 } ?: 1.0
    Heading("Por días", note = "toca una casilla")
    Canvas(
        Modifier.padding(horizontal = EDGE).fillMaxWidth().height(178.dp)
            .pointerInput(map) {
                detectTapGestures { p ->
                    val left = 20.dp.toPx(); val cell = (size.width - left - 62.dp.toPx()) / WEEKS; val row = 160.dp.toPx() / 7
                    val c = ((p.x - left) / cell).toInt(); val r = (p.y / row).toInt()
                    if (p.x >= left && c in 0 until WEEKS && r in 0..6) map.from.plusDays(c * 7L + r).takeIf { it <= state.today }?.let { picked = it; haptic.performHapticFeedback(HapticFeedbackType.SegmentTick) }
                }
            }
            .semantics { contentDescription = "${metric.label} de $WEEKS semanas. " + map.means.withIndex().filter { it.value != null }.joinToString { (i, v) -> "${WEEKDAYS[i]}, ${metric.withUnit(v!!)}" } },
    ) {
        val left = 20.dp.toPx(); val cell = (size.width - left - 62.dp.toPx()) / WEEKS; val row = 160.dp.toPx() / 7; val gap = 1.5.dp.toPx()
        val top = map.means.filterNotNull().maxOrNull()
        for (r in 0..6) {
            val y = r * row
            measure.measure(LETTERS[r], Type.print.copy(color = ink.soft)).let { drawText(it, topLeft = Offset(0f, y + (row - it.size.height) / 2)) }
            for (c in 0 until WEEKS) {
                val d = map.from.plusDays(c * 7L + r); if (d > state.today) continue
                val o = Offset(left + c * cell + gap, y + gap); val s = Size(cell - 2 * gap, row - 2 * gap); val v = map.cells[c * 7 + r]
                if (v == null) drawRoundRect(ink.coarse, o, s, CornerRadius(NIB.toPx()), trace(1.dp.toPx()), .8f)
                else block(color, o, s, alpha = (.12f + .88f * ((v - lo) / span).coerceIn(0.0, 1.0).toFloat()) * turn(drawn, c, WEEKS))
                if (d == picked || picked == null && d == state.today) drawRoundRect(ink.pen, o, s, CornerRadius(NIB.toPx()), trace(2.dp.toPx()))
            }
            map.means[r]?.let { m -> measure.measure(metric.text(m), (if (m == top) Type.printBold else Type.print).copy(color = if (m == top) ink.ink else ink.soft), maxLines = 1).let { drawText(it, topLeft = Offset(size.width - it.size.width, y + (row - it.size.height) / 2)) } }
        }
        // El mes, donde empieza.
        var free = 0f
        for (c in 0 until WEEKS) map.from.plusWeeks(c.toLong()).let { d ->
            if (d.dayOfMonth > 7) return@let
            val t = measure.measure(d.format(DateTimeFormatter.ofPattern("MMM", ES)).removeSuffix("."), Type.print.copy(color = ink.soft)); val x = left + c * cell + gap
            if (x >= free) { drawText(t, topLeft = Offset(x, 162.dp.toPx())); free = x + t.size.width + 8.dp.toPx() }
        }
    }
    val at = picked
    if (at != null) Row(Modifier.fillMaxWidth().padding(start = EDGE, end = EDGE - 10.dp), verticalAlignment = Alignment.CenterVertically) {
        val v = metric.value(state.book, at.toString())
        Say("${longDate(at)}: ${v?.let(metric::withUnit) ?: "sin dato"}", Type.strong, modifier = Modifier.weight(1f))
        Word("Abrir", ink.pen) { onDay(at) }
    } else Say(map.saying(metric) ?: "A la derecha, la media de cada día de la semana.", color = ink.soft, modifier = Modifier.padding(horizontal = EDGE).padding(top = 6.dp))
}

/** Cómo cae frente a lo tuyo. Lo que se sale lleva una flecha, para verlo sin leer. */
@Composable
fun Standing(text: String, place: Place?, kind: Kind) {
    val ink = LocalInk.current
    val out = place == Place.ABOVE || place == Place.BELOW
    Row(verticalAlignment = Alignment.CenterVertically) {
        if (out) Canvas(Modifier.padding(end = 5.dp).size(7.dp, 6.dp)) {
            val a = if (place == Place.ABOVE) size.height else 0f; val b = size.height - a
            drawPath(Path().apply { moveTo(0f, a); lineTo(size.width, a); lineTo(size.width / 2, b); close() }, ink.of(kind))
        }
        Say(text, if (out) Type.printBold else Type.print, if (out) ink.ink else ink.soft)
    }
}
