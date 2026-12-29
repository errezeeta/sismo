package dev.javi.sismo.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.awaitHorizontalTouchSlopOrCancellation
import androidx.compose.foundation.gestures.horizontalDrag
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowLeft
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.dp
import dev.javi.sismo.*
import dev.javi.sismo.State
import dev.javi.sismo.data.*
import java.time.LocalDate
import java.time.LocalTime
import kotlin.math.roundToInt

@Composable
fun Page(content: @Composable ColumnScope.() -> Unit) =
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(bottom = 110.dp), content = content)

/** Fecha con flechas: el mismo día manda en Día y en Noche. */
@Composable
fun DayBar(state: State, actions: Actions, onSettings: (() -> Unit)? = null) {
    val ink = LocalInk.current
    Row(Modifier.fillMaxWidth().padding(start = EDGE, end = 8.dp, top = 10.dp), verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
            Say(dayTitle(state.date, state.today), Type.title, modifier = Modifier.semantics { heading() }, lines = 1)
            Say(daySubtitle(state.date, state.today), Type.print, ink.soft)
        }
        IconButton({ actions.show(state.date.minusDays(1)) }) { Icon(Icons.AutoMirrored.Filled.KeyboardArrowLeft, "Día anterior", tint = ink.ink) }
        val last = state.date >= state.today
        IconButton({ actions.show(state.date.plusDays(1)) }, enabled = !last) { Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, "Día siguiente", tint = if (last) ink.coarse else ink.ink) }
        if (onSettings != null) IconButton(onSettings) { Icon(Icons.Filled.Settings, "Ajustes", tint = ink.ink) }
    }
}

@Composable
fun DayScreen(state: State, actions: Actions, now: LocalTime, onSettings: () -> Unit, onMetric: (Metric) -> Unit) = Page {
    val ink = LocalInk.current
    val key = state.date.toString()
    val today = state.date == state.today
    DayBar(state, actions, onSettings)
    Say(if (state.first) "Trayendo tus datos de Google…" else headline(state.book, state.date, state.today), Type.lead, modifier = Modifier.padding(horizontal = EDGE, vertical = 14.dp))
    val inside = state.inside[key]
    val night = state.book.night(key)
    val workouts = remember(state.book, key) { state.book.workouts.filter { it.date == key } }
    val minute = if (today) now.hour * 60 + now.minute else null
    val trace = remember(inside, night, workouts, minute) { Trace(inside ?: Inside(key), night, workouts, minute) }
    Strip(trace, key)
    if (trace.pulse.isEmpty()) Say(
        if (inside == null && state.trouble == null) "Trayendo la tira de este día…" else "La pulsera no ha enviado pulso de este día.",
        Type.body, ink.soft, Modifier.padding(horizontal = EDGE, vertical = 8.dp),
    )
    workouts.forEach { WorkoutRow(it, null) }

    Heading("Movimiento", note = if (today) "hasta ahora" else null)
    Kind.MOVE.rows(state, onMetric, today)
    Heading("Cuerpo", note = "al dormir")
    Kind.BODY.rows(state, onMetric, today)
    Legend()
}

@Composable
private fun Kind.rows(state: State, onMetric: (Metric) -> Unit, today: Boolean) {
    val shown = Metric.entries.filter { it.kind == this && (it.value(state.book, state.date.toString()) != null || usual(state.book, it, state.date) != null) }
    if (shown.isEmpty()) Say(if (state.first) "Llegando…" else "Todavía no hay medidas.", color = LocalInk.current.soft, modifier = Modifier.padding(horizontal = EDGE))
    shown.forEachIndexed { i, m -> if (i > 0) Rule(); Row(state, m, today) { onMetric(m) } }
}

@Composable
private fun Row(state: State, metric: Metric, today: Boolean, onClick: () -> Unit) {
    val ink = LocalInk.current
    val value = metric.value(state.book, state.date.toString())
    val usual = remember(state.book, metric, state.date) { usual(state.book, metric, state.date) }
    Row(
        Modifier.fillMaxWidth().clickable(onClickLabel = "Ver evolución", onClick = onClick).padding(horizontal = EDGE, vertical = 11.dp).semantics(mergeDescendants = true) {},
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f)) {
            Say(metric.label, Type.body)
            val place = if (value == null || usual == null) null else usual.place(value)
            Say(
                when {
                    value == null -> "sin dato"
                    metric == Metric.STEPS && value >= state.goal -> "objetivo cumplido"
                    metric == Metric.STEPS && today -> "faltan ${number(state.goal - value)}"
                    metric.accumulates && today -> "lo tuyo: ${usual?.let { metric.text(it.low) + "–" + metric.text(it.high) } ?: "aún por saber"}"
                    place == Place.BELOW -> "por debajo"
                    place == Place.ABOVE -> "por encima"
                    place == Place.USUAL -> "lo habitual"
                    else -> "aprendiendo lo tuyo"
                },
                Type.print, ink.soft,
            )
        }
        if (usual != null) Gauge(usual, value, ink.of(metric.kind), Modifier.width(84.dp).clearAndSetSemantics {})
        Say(value?.let(metric::text) ?: "––", Type.value, if (value == null) ink.soft else ink.ink, Modifier.width(100.dp), 1, androidx.compose.ui.text.style.TextAlign.End)
        Say(metric.unit, Type.print, ink.soft, Modifier.width(34.dp).padding(start = 5.dp, top = 6.dp))
    }
}

@Composable
private fun Legend() {
    val ink = LocalInk.current
    Column(Modifier.padding(horizontal = EDGE).padding(top = 24.dp)) {
        Gauge(Usual(3.0, 7.0, 0.0, 10.0), 8.6, ink.ink, Modifier.width(120.dp).clearAndSetSemantics {})
        Say("La franja es lo tuyo: donde caen 6 de cada 10 de tus últimos 30 días. La marca es este día.", Type.body, ink.soft, Modifier.padding(top = 4.dp))
    }
}

@Composable
fun WorkoutRow(w: Workout, date: String?) {
    val ink = LocalInk.current
    Row(Modifier.fillMaxWidth().padding(horizontal = EDGE, vertical = 10.dp).semantics(mergeDescendants = true) {}, verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
            Say(w.title(), Type.strong)
            Say(listOfNotNull(date, "${clock(w.start)}–${clock(w.end)}").joinToString(" · "), Type.print, ink.soft)
        }
        Column(horizontalAlignment = Alignment.End) {
            Say(duration(w.minutes), Type.strong, ink.move)
            Say(
                listOfNotNull(w.meters.takeIf { it > 0 }?.let { number(it / 1000.0, 1) + " km" }, w.pulse.takeIf { it > 0 }?.let { "$it lpm" }, w.kcal.takeIf { it > 0 }?.let { "$it kcal" }).joinToString(" · "),
                Type.print, ink.soft,
            )
        }
    }
}

// --- Noche ---------------------------------------------------------------------

@Composable
fun NightScreen(state: State, actions: Actions, onMetric: (Metric) -> Unit) = Page {
    val ink = LocalInk.current
    val key = state.date.toString()
    val night = state.book.night(key)
    DayBar(state, actions)
    if (night == null || night.asleep == 0) {
        Say("No hay noche registrada.", Type.lead, modifier = Modifier.padding(horizontal = EDGE).padding(top = 18.dp))
        Say(
            if (state.date == state.today) "Si has dormido con la pulsera, abre la app de Fitbit para que sincronice y vuelve aquí." else "Ese día la pulsera no detectó sueño.",
            color = ink.soft, modifier = Modifier.padding(horizontal = EDGE, vertical = 6.dp),
        )
    } else {
        Say(duration(night.asleep), Type.hero, modifier = Modifier.padding(horizontal = EDGE).padding(top = 14.dp))
        Say(
            "De ${clock(night.start)} a ${clock(night.end)}" + (if (night.latency > 0) ". Tardaste ${duration(night.latency)} en dormirte" else "") +
                (if (night.awake > 0) " y pasaste ${duration(night.awake)} despierto." else "."),
            Type.lead, modifier = Modifier.padding(horizontal = EDGE).padding(top = 6.dp, bottom = 16.dp),
        )
        Hypnogram(night, state.inside[key])
        Stage.entries.reversed().forEach { stage ->
            val minutes = night.minutes(stage)
            if (minutes > 0) StageRow(stage, minutes, night.stages.values.sum())
        }
        night.naps.forEach { Say("Siesta de ${clock(it.start)} a ${clock(it.end)}: ${duration(it.asleep)}.", color = ink.soft, modifier = Modifier.padding(horizontal = EDGE).padding(top = 10.dp)) }
        Heading("Mientras dormías")
        Kind.BODY.rows(state, onMetric, false)
    }
    val nights = remember(state.book, state.date) { (13L downTo 0).map { state.date.minusDays(it) }.map { it to state.book.night(it.toString()) } }
    if (nights.count { it.second != null } >= 3) {
        Heading("Dos semanas", note = "toca una noche")
        Rhythm(nights, state.date, actions::show)
    }
}

/** Fases a lo largo de la noche y, debajo, el pulso. */
@Composable
private fun Hypnogram(night: Night, inside: Inside?) {
    val ink = LocalInk.current
    val measure = rememberTextMeasurer()
    val span = (night.end - night.start).coerceAtLeast(1).toFloat()
    val pulse = remember(night, inside) { inside?.pulse.orEmpty().filter { it.size == 4 && it[0] in night.start..night.end } }
    val said = Stage.entries.filter { night.minutes(it) > 0 }.joinToString { "${it.label} ${duration(night.minutes(it))}" }
    Canvas(Modifier.fillMaxWidth().height(if (pulse.size > 3) 270.dp else 190.dp).semantics { contentDescription = "Fases del sueño: $said" }) {
        val top = 0f; val bottom = size.height - 20.dp.toPx()
        grid(ink, top = top, bottom = bottom)
        val left = EDGE.toPx(); val w = size.width - 2 * left
        fun x(m: Int) = left + (m - night.start) / span * w
        val deck = if (pulse.size > 3) bottom * .64f else bottom // debajo, el pulso
        val lane = (deck - top) / 4
        fun y(s: Stage) = top + lane * (s.ordinal + .5f)
        var before: Segment? = null
        night.segments.forEach { s ->
            val stage = stageOf(s.stage)
            before?.let { b -> if (s.from - b.to <= 1) drawLine(ink.soft, Offset(x(s.from), y(stageOf(b.stage))), Offset(x(s.from), y(stage)), 1.dp.toPx()) }
            drawRect(ink.of(stage), Offset(x(s.from), y(stage) - lane * .27f), Size((x(s.to) - x(s.from)).coerceAtLeast(2f), lane * .54f))
            before = s
        }
        if (pulse.size > 3) {
            val lo = pulse.minOf { it[1] }; val hi = maxOf(pulse.maxOf { it[1] }, lo + 10)
            drawPath(Path().apply { pulse.forEachIndexed { i, p -> (bottom - 10.dp.toPx() - (p[1] - lo).toFloat() / (hi - lo) * (bottom - deck - 20.dp.toPx())).let { if (i == 0 || p[0] - pulse[i - 1][0] > 15) moveTo(x(p[0]), it) else lineTo(x(p[0]), it) } } }, ink.ink, style = trace(2.dp.toPx()))
        }
        var h = Math.floorDiv(night.start + 59, 60)
        val every = if (span > 420) 2 else 1
        while (h * 60 < night.end) {
            if (Math.floorMod(h, every) == 0) measure.measure(clock(h * 60), Type.print.copy(color = ink.soft)).let { t ->
                val tx = x(h * 60) - t.size.width / 2f
                if (tx > 0 && tx + t.size.width < size.width) drawText(t, topLeft = Offset(tx, bottom + 3.dp.toPx()))
            }
            h++
        }
    }
    val lowest = pulse.minByOrNull { it[1] }
    if (lowest != null) Say("La línea es tu pulso. El más bajo, ${lowest[1]} lpm a las ${clock(lowest[0])}.", Type.body, ink.soft, Modifier.padding(horizontal = EDGE).padding(top = 6.dp, bottom = 10.dp))
}

@Composable
private fun StageRow(stage: Stage, minutes: Int, total: Int) {
    val ink = LocalInk.current
    Row(Modifier.fillMaxWidth().padding(horizontal = EDGE, vertical = 7.dp).semantics(mergeDescendants = true) {}, verticalAlignment = Alignment.CenterVertically) {
        Say(stage.label, modifier = Modifier.width(96.dp))
        Box(Modifier.weight(1f).height(12.dp)) { Box(Modifier.fillMaxHeight().fillMaxWidth((minutes / total.toFloat()).coerceIn(.01f, 1f)).background(ink.of(stage))) }
        Say(duration(minutes), Type.strong, modifier = Modifier.width(96.dp), align = androidx.compose.ui.text.style.TextAlign.End)
        Say("${(minutes * 100f / total).roundToInt()} %", Type.print, ink.soft, Modifier.width(44.dp), align = androidx.compose.ui.text.style.TextAlign.End)
    }
}

/** A qué hora te acuestas y te levantas: cada barra es una noche. */
@Composable
private fun Rhythm(nights: List<Pair<LocalDate, Night?>>, chosen: LocalDate, onDay: (LocalDate) -> Unit) {
    val ink = LocalInk.current
    val measure = rememberTextMeasurer()
    val some = nights.mapNotNull { it.second }
    val from = Math.floorDiv(some.minOf { it.start }, 60) * 60; val to = Math.floorDiv(some.maxOf { it.end } + 59, 60) * 60
    val left = 48.dp
    Canvas(
        Modifier.fillMaxWidth().height(230.dp)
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
            .semantics { contentDescription = "Horas de sueño de las últimas dos semanas. De media te acuestas a las ${clock(some.map { it.start }.average().roundToInt())} y te despiertas a las ${clock(some.map { it.end }.average().roundToInt())}" },
    ) {
        val bottom = size.height - 22.dp.toPx()
        fun y(m: Int) = 6.dp.toPx() + (m - from).toFloat() / (to - from) * (bottom - 6.dp.toPx())
        for (m in from..to step 120) {
            drawLine(ink.coarse, Offset(left.toPx(), y(m)), Offset(size.width - EDGE.toPx(), y(m)), 1f)
            put(measure, clock(m), Offset(EDGE.toPx() * .4f, y(m) - 8.dp.toPx()), Type.print.copy(color = ink.soft))
        }
        val step = (size.width - left.toPx() - EDGE.toPx()) / nights.size
        nights.forEachIndexed { i, (date, n) ->
            val x = left.toPx() + step * i
            val on = date == chosen
            if (n != null) drawRect(if (on) ink.pen else ink.sleep.copy(alpha = .75f), Offset(x + step * .2f, y(n.start)), Size(step * .6f, y(n.end) - y(n.start)))
            val t = measure.measure("${date.dayOfMonth}", (if (on) Type.printBold else Type.print).copy(color = if (on) ink.pen else ink.soft))
            if (on || (nights.lastIndex - i) % 2 == 0) drawText(t, topLeft = Offset(x + step / 2 - t.size.width / 2f, bottom + 4.dp.toPx()))
        }
    }
    Say("Te acuestas hacia las ${clock(some.map { it.start }.average().roundToInt())} y te despiertas hacia las ${clock(some.map { it.end }.average().roundToInt())}.", modifier = Modifier.padding(horizontal = EDGE).padding(top = 6.dp))
}

// --- Evolución -----------------------------------------------------------------

@Composable
fun TrendScreen(state: State, metric: Metric, onMetric: (Metric) -> Unit, days: Int, onDays: (Int) -> Unit, onDay: (LocalDate) -> Unit) = Page {
    val ink = LocalInk.current
    val points = remember(state.book, metric, days, state.today) { series(state.book, metric, state.today, days) }
    // Lo que se acumula durante el día no cuenta hoy para la media: aún no ha terminado.
    val counted = remember(points) { points.filter { it.value != null && !(metric.accumulates && it.date == state.today) } }
    val band = remember(state.book, metric, state.today) { usual(state.book, metric, state.today) }
    var picked by remember(metric, days) { mutableStateOf<Int?>(null) }

    Say("Evolución", Type.title, modifier = Modifier.padding(horizontal = EDGE).padding(top = 10.dp).semantics { heading() })
    val scroll = rememberScrollState()
    val measured = Metric.entries.filter { m -> state.book.days.isEmpty() || m == metric || series(state.book, m, state.today, 90).any { it.value != null } }
    Row(Modifier.fillMaxWidth().horizontalScroll(scroll).padding(horizontal = 10.dp, vertical = 6.dp)) { Choices(measured.map { it to it.label }, metric, onMetric) }

    val at = picked?.let(points::get)
    Column(Modifier.padding(horizontal = EDGE).padding(top = 6.dp)) {
        Row(verticalAlignment = Alignment.Bottom) {
            val shown = at?.value ?: if (at == null) counted.map { it.value!! }.takeIf { it.isNotEmpty() }?.average() else null
            Say(shown?.let(metric::text) ?: "––", Type.hero, lines = 1)
            Say(metric.unit, Type.print, ink.soft, Modifier.padding(start = 6.dp, bottom = 11.dp))
        }
        Say(if (at == null) "media de $days días" else longDate(at.date), Type.print, if (at == null) ink.soft else ink.pen)
    }
    Plot(points, metric, band, picked, { picked = it }, Modifier.padding(top = 12.dp))
    Row(Modifier.fillMaxWidth().padding(horizontal = 10.dp), Arrangement.SpaceBetween, Alignment.CenterVertically) {
        Choices(listOf(7 to "7 días", 30 to "30 días", 90 to "90 días"), days, onDays)
        if (at != null) Say("Ver el día", Type.strong, ink.pen, Modifier.clickable { onDay(at.date) }.padding(horizontal = 10.dp, vertical = 14.dp))
    }
    Column(Modifier.padding(horizontal = EDGE).padding(top = 8.dp), Arrangement.spacedBy(8.dp)) {
        val end = if (metric.accumulates) state.today.minusDays(1) else state.today
        remember(state.book, metric, days, end) { change(state.book, metric, end, days) }?.let { Say(it, Type.lead) }
        if (counted.size > 1) {
            val lo = counted.minBy { it.value!! }; val hi = counted.maxBy { it.value!! }
            Say("El más alto, ${metric.withUnit(hi.value!!)} el ${shortDate(hi.date)}. El más bajo, ${metric.withUnit(lo.value!!)} el ${shortDate(lo.date)}.")
        }
        Say(metric.about, color = ink.soft)
    }
    val since = state.today.minusDays(days - 1L).toString()
    val workouts = remember(state.book, since) { state.book.workouts.filter { it.date >= since }.asReversed() }
    if (metric.kind == Kind.MOVE && workouts.isNotEmpty()) {
        Heading("Entrenamientos", note = "${workouts.size} · ${duration(workouts.sumOf { it.minutes })}")
        workouts.take(30).forEachIndexed { i, w -> if (i > 0) Rule(); WorkoutRow(w, shortDate(LocalDate.parse(w.date))) }
    }
}

@Composable
private fun Plot(points: List<Point>, metric: Metric, band: Usual?, picked: Int?, onPick: (Int?) -> Unit, modifier: Modifier) {
    val ink = LocalInk.current
    val measure = rememberTextMeasurer()
    val color = ink.of(metric.kind)
    val pick by rememberUpdatedState(onPick)
    val values = points.mapNotNull { it.value }
    if (values.isEmpty()) { Say("Todavía no hay medidas en este periodo.", color = ink.soft, modifier = modifier.padding(horizontal = EDGE, vertical = 40.dp)); return }
    val bars = metric.accumulates || metric == Metric.SLEEP
    val top0 = maxOf(values.max(), band?.high ?: values.max()); val low0 = minOf(values.min(), band?.low ?: values.min())
    val pad = ((top0 - low0) * .15).coerceAtLeast(if (metric.decimals > 0) .3 else 1.0)
    val lo = if (bars) 0.0 else low0 - pad; val hi = top0 + pad
    Canvas(
        modifier.fillMaxWidth().height(230.dp)
            .pointerInput(points) {
                fun index(x: Float) = ((x - EDGE.toPx()) / ((size.width - 2 * EDGE.toPx()) / points.size)).toInt().coerceIn(points.indices)
                awaitEachGesture {
                    val down = awaitFirstDown()
                    val slop = awaitHorizontalTouchSlopOrCancellation(down.id) { change, _ -> change.consume() }
                    if (slop != null) { pick(index(slop.position.x)); horizontalDrag(slop.id) { it.consume(); pick(index(it.position.x)) } }
                    else if (currentEvent.changes.none { it.pressed || it.isConsumed }) pick(index(down.position.x))
                }
            }
            .semantics { contentDescription = "${metric.label}, ${points.size} días. Entre ${metric.withUnit(values.min())} y ${metric.withUnit(values.max())}" },
    ) {
        val bottom = size.height - 22.dp.toPx(); val left = EDGE.toPx(); val step = (size.width - 2 * left) / points.size
        grid(ink, bottom = bottom)
        fun x(i: Int) = left + step * (i + .5f)
        fun y(v: Double) = (bottom - (v - lo) / (hi - lo) * bottom).toFloat()
        if (band != null) drawRect(color.copy(alpha = if (ink.night) .22f else .13f), Offset(0f, y(band.high)), Size(size.width, y(band.low) - y(band.high)))
        if (bars) points.forEachIndexed { i, p ->
            p.value?.let { v -> drawRect(if (i == picked) ink.pen else color, Offset(x(i) - step * .36f, y(v)), Size(step * .72f, (bottom - y(v)).coerceAtLeast(1.5f))) }
        } else {
            val line = Path(); var last = -9
            points.forEachIndexed { i, p -> p.value?.let { v -> if (i - last > 3) line.moveTo(x(i), y(v)) else line.lineTo(x(i), y(v)); last = i } }
            drawPath(line, color, style = trace(2.2.dp.toPx()))
            points.forEachIndexed { i, p -> p.value?.let { v -> if (points.size <= 31 || i == picked) drawCircle(if (i == picked) ink.pen else color, (if (i == picked) 6 else 3).dp.toPx(), Offset(x(i), y(v))) } }
        }
        if (picked != null) drawLine(ink.pen, Offset(x(picked), 0f), Offset(x(picked), bottom), 1.dp.toPx())
        val every = when { points.size <= 7 -> 1; points.size <= 31 -> 7; else -> 21 }
        points.forEachIndexed { i, p ->
            if ((points.lastIndex - i) % every == 0) {
                val t = measure.measure(if (points.size <= 7) p.date.format(java.time.format.DateTimeFormatter.ofPattern("EEE d", ES)) else shortDate(p.date), Type.print.copy(color = ink.soft))
                drawText(t, topLeft = Offset((x(i) - t.size.width / 2f).coerceIn(2f, size.width - t.size.width - 2f), bottom + 4.dp.toPx()))
            }
        }
        if (band != null) measure.measure("lo tuyo", Type.print.copy(color = ink.soft)).let { t ->
            val o = Offset(0f, y(band.high) - t.size.height / 2f)
            drawRect(ink.paper, o, Size(t.size.width + 10.dp.toPx(), t.size.height.toFloat())); drawText(t, topLeft = o + Offset(5.dp.toPx(), 0f))
        }
    }
}
