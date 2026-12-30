package dev.javi.sismo.ui

import androidx.compose.animation.*
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.animateIntAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.ScrollState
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
import androidx.compose.material.icons.filled.Share
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.TextMeasurer
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import dev.javi.sismo.*
import dev.javi.sismo.State
import dev.javi.sismo.data.*
import java.time.LocalDate
import java.time.LocalTime
import kotlin.math.roundToInt

/** Una hoja: llega hasta arriba del todo y, al bajar, el título se queda en pequeño. */
@Composable
fun Page(title: String, scroll: ScrollState = rememberScrollState(), top: Dp = 0.dp, light: Color = Color.Unspecified, content: @Composable ColumnScope.() -> Unit) {
    val ink = LocalInk.current
    val sky = if (light == Color.Unspecified) ink.paper else light
    Box(Modifier.fillMaxSize().background(ink.paper)) {
        Column(Modifier.fillMaxSize().verticalScroll(scroll).drawBehind { if (sky != ink.paper) drawRect(Brush.verticalGradient(listOf(sky, ink.paper), top.toPx(), top.toPx() + 215.dp.toPx()), size = Size(size.width, top.toPx() + 215.dp.toPx())) }.padding(top = top, bottom = 130.dp), content = content)
        val past = with(LocalDensity.current) { 58.dp.roundToPx() }
        val small by remember(scroll, past) { derivedStateOf { scroll.value > past } }
        // Bajo la hora y la batería siempre hay papel, para que se lean.
        Box(Modifier.fillMaxWidth().height(top).drawBehind { drawRect(lerp(sky, ink.paper, (scroll.value / 215.dp.toPx()).coerceIn(0f, 1f))) })
        AnimatedVisibility(small, enter = fadeIn(tween(160)) + slideInVertically(tween(220)) { -it / 3 }, exit = fadeOut(tween(120))) {
            Column(Modifier.fillMaxWidth().background(ink.paper).padding(top = top).clearAndSetSemantics {}) {
                Say(title, Type.value.copy(fontSize = 19.sp, lineHeight = 24.sp), modifier = Modifier.padding(horizontal = EDGE, vertical = 7.dp), lines = 1)
                Box(Modifier.fillMaxWidth().height(1.dp).background(ink.coarse))
            }
        }
    }
}

/** Fecha con flechas: el mismo día manda en Día y en Noche. */
@Composable
fun DayBar(state: State, actions: Actions, card: Card?, onSettings: (() -> Unit)? = null) {
    val ink = LocalInk.current
    val haptic = LocalHapticFeedback.current
    fun step(days: Long) { haptic.performHapticFeedback(HapticFeedbackType.SegmentTick); actions.show(state.date.plusDays(days)) }
    Row(Modifier.fillMaxWidth().padding(start = EDGE, end = 8.dp, top = 10.dp), verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
            Turning(state.date, state.today)
        }
        IconButton({ step(-1) }) { Icon(Icons.AutoMirrored.Filled.KeyboardArrowLeft, "Día anterior", tint = ink.ink) }
        val last = state.date >= state.today
        IconButton({ step(1) }, enabled = !last) { Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, "Día siguiente", tint = if (last) ink.coarse else ink.ink) }
        if (card != null) IconButton({ actions.share(card) }) { Icon(Icons.Filled.Share, "Compartir", tint = ink.ink) }
        if (onSettings != null) IconButton(onSettings) { Icon(Icons.Filled.Settings, "Ajustes", tint = ink.ink) }
    }
}

/** El día, como en un panel de estación: cada letra gira hacia donde vas en el tiempo. */
@Composable
private fun Turning(date: LocalDate, today: LocalDate) {
    val ink = LocalInk.current
    var last by remember { mutableStateOf(date) }; var way by remember { mutableIntStateOf(1) }
    if (date != last) { way = if (date > last) 1 else -1; last = date }
    val title = dayTitle(date, today)
    Row(Modifier.clearAndSetSemantics { heading(); text = androidx.compose.ui.text.AnnotatedString(title) }) {
        // De más si el nombre es corto: así las letras que sobran también se van girando.
        for (i in 0 until 14) AnimatedContent(
            title.getOrNull(i)?.toString().orEmpty(),
            transitionSpec = {
                val d = i * 22; val turn = way
                (slideInVertically(spring(dampingRatio = .68f, stiffness = 420f)) { it * turn } + fadeIn(tween(130, d))) togetherWith (slideOutVertically(tween(170, d / 2)) { -it * turn } + fadeOut(tween(110, d / 2))) using SizeTransform(clip = true) { _, _ -> tween(190) }
            }, label = "letra",
        ) { Say(it, Type.title, lines = 1) }
    }
    AnimatedContent(daySubtitle(date, today), Modifier.clip(androidx.compose.ui.graphics.RectangleShape), transitionSpec = { (slideInVertically(tween(260, 90)) { it * way } + fadeIn(tween(200, 90))) togetherWith (slideOutVertically(tween(160)) { -it * way } + fadeOut(tween(120))) using SizeTransform(clip = true) }, label = "fecha") { Say(it, Type.print, ink.soft, lines = 1) }
}

/** La pulsera va con retraso: hasta cuándo ha enviado y cómo adelantarlo. */
@Composable
private fun Late(heard: Int, onBand: () -> Unit) {
    val ink = LocalInk.current
    Row(Modifier.fillMaxWidth().padding(start = EDGE, end = EDGE - 10.dp, top = 8.dp), verticalAlignment = Alignment.CenterVertically) {
        Say("La pulsera ha enviado hasta las ${clock(heard)}", color = ink.soft, modifier = Modifier.weight(1f))
        Word("Sincronizar", ink.pen, onBand)
    }
}

@Composable
fun DayScreen(state: State, actions: Actions, now: LocalTime, scroll: ScrollState, top: Dp, onSettings: () -> Unit, onWorkout: (Workout) -> Unit, onMetric: (Metric) -> Unit) = Page(dayTitle(state.date, state.today), scroll, top, if (state.date == state.today) LocalInk.current.light(now.hour * 60 + now.minute) else Color.Unspecified) {
    val ink = LocalInk.current
    val key = state.date.toString()
    val today = state.date == state.today
    DayBar(state, actions, Card.Today(state.date), onSettings)
    if (state.book.days.isNotEmpty()) WeekStrip(state, actions::show)
    // Con sitio para tres renglones siempre: al pasar de un día a otro, la tira no se mueve bajo el dedo.
    AnimatedContent(
        if (state.first) "Trayendo tus datos de Google…" else headline(state.book, state.date, state.today), Modifier.padding(horizontal = EDGE, vertical = 14.dp),
        transitionSpec = { fadeIn(tween(260, 60)) togetherWith fadeOut(tween(120)) }, label = "titular",
    ) { Say(it, Type.lead, modifier = Modifier.fillMaxWidth().heightIn(min = with(LocalDensity.current) { 78.sp.toDp() })) }
    val workouts = remember(state.book, key) { state.book.workouts.filter { it.date == key } }
    val minute = now.hour * 60 + now.minute
    val notes = remember(state.notes, state.date) { marks(state.notes, state.date) }
    // A cuántos días está el calco: al cambiar de día, sigue a la misma distancia.
    var back by rememberSaveable { mutableStateOf<Long?>(null) }
    val ghost = back?.let { state.date.minusDays(it) }
    LaunchedEffect(ghost) { ghost?.let { actions.peek(listOf(it)) } }
    val under = ghost?.let { state.inside[it.toString()] }
    val steps = state.book.day(key)?.steps
    // Los días de al lado, listos antes de que el papel llegue a ellos.
    LaunchedEffect(state.date) { actions.peek(listOf(-1L, 1L, -2L).map(state.date::plusDays).filter { it <= state.today }) }
    val traces = remember(state.inside, state.book, state.notes, state.goal, state.today, minute, under, state.date) {
        val made = HashMap<LocalDate, Trace>()
        return@remember { d: LocalDate ->
            made.getOrPut(d) {
                val k = d.toString(); val inside = state.inside[k]
                Trace(
                    inside ?: Inside(k), state.book.night(k), state.book.workouts.filter { it.date == k }, if (d == state.today) minute else null, marks(state.notes, d),
                    if (d == state.date) under else null, reached(inside?.steps.orEmpty(), state.book.day(k)?.steps, state.goal)?.let { it to state.goal },
                )
            }
        }
    }
    val trace = traces(state.date)
    val oldest = remember(state.book) { state.book.days.firstOrNull()?.let { LocalDate.parse(it.date) } ?: state.today }
    val late = if (today) trace.heard?.takeIf { minute - it >= 10 } else null
    Strip(
        state.date, state.today, oldest, traces, loading = { it.toString() !in state.inside && state.trouble == null },
        cheer = state.cheered != state.today.toString(), onCheer = { actions.cheered(state.today) }, onDate = actions::show,
    ) { if (late != null) Late(late, actions::band); NoteBar(it, state.date, notes, actions, if (ghost == null) ({ back = 7 }) else null) }
    remember(state.book, state.today, today) { if (today) strain(state.book, state.today) else null }?.let { Say(it, Type.strong, ink.pen, Modifier.padding(horizontal = EDGE, vertical = 10.dp)) }
    if (ghost != null) GhostBar(ghost, state.date) { g -> back = g?.let { java.time.temporal.ChronoUnit.DAYS.between(it, state.date) } }
    if (trace.pulse.isEmpty()) Say(
        if (key !in state.inside && state.trouble == null) "Trayendo la tira de este día…" else "La pulsera no ha enviado pulso de este día.",
        Type.body, ink.soft, Modifier.padding(horizontal = EDGE, vertical = 8.dp),
    )
    workouts.forEach { w -> WorkoutRow(w, null) { onWorkout(w) } }

    Heading("Movimiento", note = if (today) "hasta ahora" else null)
    if (steps != null) { StepRuler(state, steps.toDouble(), today) { onMetric(Metric.STEPS) }; Rule() }
    Kind.MOVE.rows(state, onMetric, today, if (steps != null) Metric.STEPS else null)
    Heading("Cuerpo", note = "al dormir")
    Kind.BODY.rows(state, onMetric, today)
    Legend()
}

@Composable
private fun Kind.rows(state: State, onMetric: (Metric) -> Unit, today: Boolean, told: Metric? = null) {
    val shown = Metric.entries.filter { it.kind == this && it != told && (it.value(state.book, state.date.toString()) != null || usual(state.book, it, state.date) != null) }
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
            Standing(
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
                place.takeUnless { metric.accumulates && today || metric == Metric.STEPS }, metric.kind,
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
fun WorkoutRow(w: Workout, date: String?, onOpen: (() -> Unit)? = null) {
    val ink = LocalInk.current
    Row(Modifier.fillMaxWidth().then(if (onOpen == null) Modifier else Modifier.clickable(onClickLabel = "Ver el entreno", onClick = onOpen)).padding(horizontal = EDGE, vertical = 10.dp).semantics(mergeDescendants = true) {}, verticalAlignment = Alignment.CenterVertically) {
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
fun NightScreen(state: State, actions: Actions, scroll: ScrollState, top: Dp, onMetric: (Metric) -> Unit) = Page(dayTitle(state.date, state.today), scroll, top) {
    val ink = LocalInk.current
    val key = state.date.toString()
    val night = state.book.night(key)
    DayBar(state, actions, if (night != null && night.asleep > 0) Card.Sleep(state.date) else null)
    if (state.first) {
        Say("Trayendo tus noches…", Type.lead, modifier = Modifier.padding(horizontal = EDGE, vertical = 16.dp))
        Writing(Modifier.height(270.dp), 2)
    } else if (night == null || night.asleep == 0) {
        Say("No hay noche registrada.", Type.lead, modifier = Modifier.padding(horizontal = EDGE).padding(top = 18.dp))
        Say(
            if (state.date == state.today) "Si has dormido con la pulsera, abre la app de Fitbit para que sincronice y vuelve aquí." else "Ese día la pulsera no detectó sueño.",
            color = ink.soft, modifier = Modifier.padding(horizontal = EDGE, vertical = 6.dp),
        )
    } else {
        val slept by animateIntAsState(night.asleep, tween(500), label = "dormido")
        Say(duration(slept), Type.hero, modifier = Modifier.padding(horizontal = EDGE).padding(top = 14.dp))
        Say(
            "De ${clock(night.start)} a ${clock(night.end)}" + (if (night.latency > 0) ". Tardaste ${duration(night.latency)} en dormirte" else "") +
                (if (night.awake > 0) " y pasaste ${duration(night.awake)} despierto." else "."),
            Type.lead, modifier = Modifier.padding(horizontal = EDGE).padding(top = 6.dp, bottom = 16.dp),
        )
        var lit by remember(key) { mutableStateOf<Stage?>(null) }
        Relief(night, state.inside[key], lit)
        Stage.entries.reversed().forEach { stage ->
            val minutes = night.minutes(stage)
            if (minutes > 0) StageRow(stage, minutes, night.stages.values.sum(), lit) { lit = if (lit == stage) null else stage }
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

// --- Evolución -----------------------------------------------------------------

@Composable
fun TrendScreen(state: State, metric: Metric?, onMetric: (Metric?) -> Unit, days: Int, onDays: (Int) -> Unit, scroll: ScrollState, top: Dp, onSheet: (String) -> Unit, onDay: (LocalDate) -> Unit) = Page(metric?.label ?: "Evolución", scroll, top) {
    Say("Evolución", Type.title, modifier = Modifier.padding(horizontal = EDGE).padding(top = 10.dp).semantics { heading() })
    val measured = remember(state.book, state.today) { Metric.entries.filter { m -> state.book.days.isEmpty() || series(state.book, m, state.today, 90).any { it.value != null } } }
    val options = listOf<Pair<Metric?, String>>(null to "Todo") + Metric.entries.filter { it in measured || it == metric }.map { it to it.label }
    Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(horizontal = 10.dp, vertical = 6.dp)) { Choices(options, metric, onMetric) }
    AnimatedContent(metric, transitionSpec = { fadeIn(tween(200, 50)) togetherWith fadeOut(tween(80)) }, label = "medida") { m ->
        Column { if (m == null) Everything(state, measured, onSheet, onMetric) else Detail(state, m, days, onDays, { onSheet(sheetOf(it)) }, onDay) }
    }
}

/** Todas las medidas de un vistazo: un mes en cada línea y, a la derecha, la última semana. */
@Composable
private fun Everything(state: State, measured: List<Metric>, onSheet: (String) -> Unit, onMetric: (Metric) -> Unit) {
    val ink = LocalInk.current
    if (state.book.days.isNotEmpty()) {
        Door("Tu semana", "Cómo va y en qué fijarte") { onSheet(WEEK) }
        Rule()
        Door("Qué te sienta bien", "Lo que tienen en común tus mejores noches") { onSheet(FINDINGS) }
        Heading("Medidas")
    }
    Say("Los últimos 30 días. La cifra es la media de los 7 últimos.", color = ink.soft, modifier = Modifier.padding(horizontal = EDGE, vertical = 8.dp))
    Kind.entries.forEach { kind ->
        val some = measured.filter { it.kind == kind }
        if (some.isEmpty()) return@forEach
        if (kind != Kind.SLEEP) Heading(if (kind == Kind.MOVE) "Movimiento" else "Cuerpo")
        some.forEachIndexed { i, m ->
            if (i > 0) Rule()
            val points = remember(state.book, m, state.today) { series(state.book, m, state.today, 30) }
            val band = remember(state.book, m, state.today) { usual(state.book, m, state.today) }
            val week = remember(points) { points.dropLast(if (m.accumulates) 1 else 0).takeLast(7).mapNotNull { it.value }.takeIf { it.isNotEmpty() }?.average() }
            Row(
                Modifier.fillMaxWidth().clickable(onClickLabel = "Ver evolución") { onMetric(m) }.padding(horizontal = EDGE, vertical = 12.dp).semantics(mergeDescendants = true) {},
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(Modifier.width(116.dp)) {
                    Say(m.label)
                    val place = if (week == null) null else band?.place(week)
                    Standing(when (place) { null -> "aprendiendo"; Place.BELOW -> "por debajo"; Place.ABOVE -> "por encima"; Place.USUAL -> "lo habitual" }, place, m.kind)
                }
                Spark(points, band, m, Modifier.weight(1f).padding(horizontal = 8.dp))
                Say(week?.let(m::text) ?: "––", Type.value.copy(fontSize = 22.sp), modifier = Modifier.width(80.dp), lines = 1, align = androidx.compose.ui.text.style.TextAlign.End)
                Say(m.unit, Type.print, ink.soft, Modifier.width(34.dp).padding(start = 5.dp, top = 4.dp))
            }
        }
    }
}

/** Une los días con dato. Con pocos huecos sigue; con más de tres días, se corta. [soft] redondea sin inventar picos. */
private fun curve(values: List<Double?>, soft: Boolean, at: (Int, Double) -> Offset): Path {
    val path = Path(); val run = mutableListOf<Offset>(); var last = -9
    fun flush() {
        if (run.isEmpty()) return
        path.moveTo(run[0].x, run[0].y)
        if (!soft || run.size < 3) run.drop(1).forEach { path.lineTo(it.x, it.y) }
        else {
            for (i in 1 until run.lastIndex) { val m = (run[i] + run[i + 1]) / 2f; path.quadraticTo(run[i].x, run[i].y, m.x, m.y) }
            path.lineTo(run.last().x, run.last().y)
        }
        run.clear()
    }
    values.forEachIndexed { i, v -> if (v != null) { if (i - last > 3) flush(); run += at(i, v); last = i } }
    flush()
    return path
}

@Composable
private fun Spark(points: List<Point>, band: Usual?, metric: Metric, modifier: Modifier) {
    val ink = LocalInk.current
    val color = ink.of(metric.kind)
    val drawn by drawnOnce(metric, 900)
    Canvas(modifier.height(38.dp).clearAndSetSemantics {}) {
        val values = points.mapNotNull { it.value }
        if (values.isEmpty()) { drawLine(ink.coarse, Offset(0f, size.height / 2), Offset(size.width, size.height / 2), 1.5.dp.toPx()); return@Canvas }
        val hi = maxOf(values.max(), band?.high ?: values.max()); val lo = minOf(values.min(), band?.low ?: values.min()); val span = (hi - lo).takeIf { it > 0 } ?: 1.0
        val r = 3.dp.toPx(); val step = (size.width - 2 * r) / (points.size - 1)
        fun y(v: Double) = (r + (1 - (v - lo) / span) * (size.height - 2 * r)).toFloat()
        if (band != null) drawRect(color.copy(alpha = if (ink.night) .24f else .14f), Offset(0f, y(band.high)), Size(size.width, (y(band.low) - y(band.high)).coerceAtLeast(2f)))
        val all = points.map { it.value }; val last = all.indexOfLast { it != null }
        clipRect(right = size.width * drawn) {
            drawPath(curve(all, false) { i, v -> Offset(r + i * step, y(v)) }, color, alpha = .28f, style = trace(1.1.dp.toPx()))
            drawPath(curve(trend(if (metric.accumulates) all.dropLast(1) else all, 3), true) { i, v -> Offset(r + i * step, y(v)) }, color, style = trace(2.6.dp.toPx()))
        }
        if (drawn == 1f) all[last]?.let { drawCircle(ink.paper, r + 1.5.dp.toPx(), Offset(r + last * step, y(it))); drawCircle(ink.pen, r, Offset(r + last * step, y(it))) }
    }
}

@Composable
private fun ColumnScope.Detail(state: State, metric: Metric, days: Int, onDays: (Int) -> Unit, onWorkout: (Workout) -> Unit, onDay: (LocalDate) -> Unit) {
    val ink = LocalInk.current
    val points = remember(state.book, metric, days, state.today) { series(state.book, metric, state.today, days) }
    // Lo que se acumula durante el día no cuenta hoy para la media: aún no ha terminado.
    val counted = remember(points) { points.filter { it.value != null && !(metric.accumulates && it.date == state.today) } }
    val band = remember(state.book, metric, state.today) { usual(state.book, metric, state.today) }
    var picked by remember(metric, days) { mutableStateOf<Int?>(null) }

    val at = picked?.let(points::get)
    Column(Modifier.padding(horizontal = EDGE).padding(top = 6.dp)) {
        Row(verticalAlignment = Alignment.Bottom) {
            val shown = at?.value ?: if (at == null) counted.map { it.value!! }.takeIf { it.isNotEmpty() }?.average() else null
            // La cifra corre hasta la nueva, como la aguja.
            val rolling by animateFloatAsState((shown ?: 0.0).toFloat(), tween(if (at == null) 450 else 120), label = "cifra")
            Say(if (shown == null) "––" else metric.text(rolling.toDouble()), Type.hero, lines = 1)
            Say(metric.unit, Type.print, ink.soft, Modifier.padding(start = 6.dp, bottom = 11.dp))
        }
        Say(if (at == null) "media de $days días" else longDate(at.date), Type.print, if (at == null) ink.soft else ink.pen)
    }
    Plot(state.today, points, metric, band, picked, { picked = it }, Modifier.padding(top = 12.dp))
    if (days > 7) Say("La línea gruesa es la tendencia; detrás, cada día.", Type.print, ink.soft, Modifier.padding(horizontal = EDGE).padding(top = 4.dp))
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
    DayMap(state, metric, onDay)
    val since = state.today.minusDays(days - 1L).toString()
    val workouts = remember(state.book, since) { state.book.workouts.filter { it.date >= since }.asReversed() }
    if (metric.kind == Kind.MOVE && workouts.isNotEmpty()) {
        Heading("Entrenamientos", note = "${workouts.size} · ${duration(workouts.sumOf { it.minutes })}")
        workouts.take(30).forEachIndexed { i, w -> if (i > 0) Rule(); WorkoutRow(w, shortDate(LocalDate.parse(w.date))) { onWorkout(w) } }
    }
}

@Composable
private fun Plot(today: LocalDate, points: List<Point>, metric: Metric, band: Usual?, picked: Int?, onPick: (Int?) -> Unit, modifier: Modifier) {
    val ink = LocalInk.current
    val measure = rememberTextMeasurer()
    val color = ink.of(metric.kind)
    val haptic = LocalHapticFeedback.current
    val current by rememberUpdatedState(picked)
    val pick by rememberUpdatedState { i: Int -> if (i != current) haptic.performHapticFeedback(HapticFeedbackType.SegmentFrequentTick); onPick(i) }
    val drawn by drawnOnce(metric to points.size)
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
        // Los días, flojos y al fondo; delante, hacia dónde vas.
        val all = points.map { it.value }; val counts = if (points.last().date == today && metric.accumulates) all.dropLast(1) else all
        val reach = when { points.size <= 7 -> 0; points.size <= 31 -> 3; else -> 7 }
        val faint = if (reach == 0) 1f else if (ink.night) .42f else .3f
        if (bars) points.forEachIndexed { i, p ->
            p.value?.let { v -> val bar = ((bottom - y(v)) * turn(drawn, i, points.size)).coerceAtLeast(1.5f); drawRect(if (i == picked) ink.pen else color, Offset(x(i) - step * .36f, bottom - bar), Size(step * .72f, bar), alpha = if (i == picked) 1f else faint) }
        }
        clipRect(right = size.width * drawn) {
            if (!bars) drawPath(curve(all, false) { i, v -> Offset(x(i), y(v)) }, color, alpha = faint, style = trace((if (reach == 0) 2.4f else 1.3f).dp.toPx()))
            if (reach > 0) {
                val way = curve(trend(counts, reach), true) { i, v -> Offset(x(i), y(v)) }
                drawPath(way, ink.paper, alpha = .75f, style = trace(7.dp.toPx())); drawPath(way, color, style = trace(3.6.dp.toPx()))
            }
        }
        fun dot(i: Int, tint: Color, r: Float) { val c = Offset(x(i), y(all[i]!!)); drawCircle(ink.paper, (r + 2).dp.toPx(), c); drawCircle(tint, r.dp.toPx(), c) }
        val known = counts.indices.filter { counts[it] != null }
        if (drawn == 1f && known.size > 2) {
            val hiAt = known.maxBy { counts[it]!! }; val loAt = known.minBy { counts[it]!! }
            for ((i, up) in listOf(hiAt to true, loAt to false)) {
                dot(i, color, 3.6f)
                val t = measure.measure(metric.text(all[i]!!), Type.printBold.copy(color = ink.ink)); val gap = 7.dp.toPx()
                val o = Offset((x(i) - t.size.width / 2f).coerceIn(4f, size.width - t.size.width - 4f), (if (up || bars) y(all[i]!!) - t.size.height - gap else y(all[i]!!) + gap).coerceIn(0f, bottom - t.size.height))
                drawRect(ink.paper, o - Offset(3.dp.toPx(), 0f), Size(t.size.width + 6.dp.toPx(), t.size.height.toFloat()), alpha = .85f); drawText(t, topLeft = o)
            }
        }
        if (drawn == 1f && points.last().date == today && all.last() != null) dot(points.lastIndex, ink.pen, 4.6f)
        if (picked != null && all[picked] != null) dot(picked, ink.pen, 6f)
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
