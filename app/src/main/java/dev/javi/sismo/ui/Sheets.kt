package dev.javi.sismo.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowLeft
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.Share
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.graphics.drawscope.inset
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import dev.javi.sismo.*
import dev.javi.sismo.State
import dev.javi.sismo.data.*
import java.time.LocalDate
import java.time.LocalTime
import java.time.format.DateTimeFormatter

@Composable
fun SheetBar(title: String, sub: String?, onBack: () -> Unit, extra: @Composable RowScope.() -> Unit = {}) {
    val ink = LocalInk.current
    Row(Modifier.fillMaxWidth().padding(top = 6.dp, start = 6.dp, end = 8.dp), verticalAlignment = Alignment.CenterVertically) {
        IconButton(onBack) { Icon(Icons.AutoMirrored.Filled.ArrowBack, "Volver", tint = ink.ink) }
        Column(Modifier.weight(1f)) {
            Say(title, Type.title, modifier = Modifier.semantics { heading() }, lines = 1)
            if (sub != null) Say(sub, Type.print, ink.soft)
        }
        extra()
    }
}

/** Renglón que abre otra hoja. */
@Composable
fun Door(title: String, about: String, onClick: () -> Unit) {
    val ink = LocalInk.current
    Row(Modifier.fillMaxWidth().clickable(role = Role.Button, onClick = onClick).padding(horizontal = EDGE, vertical = 12.dp), verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) { Say(title, Type.value); Say(about, color = ink.soft) }
        Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, null, tint = ink.pen)
    }
}

// --- Notas y calco, bajo la tira ------------------------------------------------------

@Composable
fun NoteBar(minute: Int, date: LocalDate, notes: List<Pair<Int, Note>>, actions: Actions, onGhost: (() -> Unit)?) {
    val ink = LocalInk.current
    var open by remember(date) { mutableStateOf(false) }
    val near = notes.minByOrNull { kotlin.math.abs(it.first - minute) }?.takeIf { kotlin.math.abs(it.first - minute) <= 6 }
    Column(Modifier.fillMaxWidth().padding(top = 4.dp)) {
        Row(Modifier.padding(horizontal = EDGE - 10.dp), verticalAlignment = Alignment.CenterVertically) {
            if (near != null && !open) {
                Say("${near.second.kind.label} a las ${clock(near.first)}", Type.strong, ink.pen, Modifier.padding(horizontal = 10.dp))
                Word("Borrar nota") { actions.unnote(near.second) }
            }
            Word(if (open) "Cancelar" else "Anotar a las ${clock(minute)}") { open = !open }
            if (onGhost != null && near == null && !open) Word("Calcar otro día", onClick = onGhost)
        }
        if (open) Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(horizontal = EDGE), Arrangement.spacedBy(8.dp)) {
            NoteKind.entries.forEach { k -> Action(k.label, { actions.note(noteAt(date, minute, k)); open = false }, filled = false) }
        }
    }
}

/** Una palabra que se toca, subrayada a boli. */
@Composable
fun Word(text: String, color: Color = LocalInk.current.ink, onClick: () -> Unit) {
    val ink = LocalInk.current
    Column(Modifier.heightIn(min = 48.dp).clickable(role = Role.Button, onClick = onClick).padding(horizontal = 10.dp).width(IntrinsicSize.Max), Arrangement.Center) {
        Say(text, Type.body, color); Box(Modifier.fillMaxWidth().height(1.5.dp).background(ink.coarse))
    }
}

/** Otro día calcado debajo del que miras. */
@Composable
fun GhostBar(ghost: LocalDate, date: LocalDate, onGhost: (LocalDate?) -> Unit) {
    val ink = LocalInk.current
    Row(Modifier.fillMaxWidth().padding(horizontal = EDGE - 10.dp), verticalAlignment = Alignment.CenterVertically) {
        run {
            Box(Modifier.padding(start = 10.dp, end = 4.dp).size(16.dp, 3.dp).background(ink.sleep))
            IconButton({ onGhost(ghost.minusDays(1)) }) { Icon(Icons.AutoMirrored.Filled.KeyboardArrowLeft, "Calcar el día anterior", tint = ink.ink) }
            Say(ghostName(ghost), Type.strong, ink.sleep)
            val next = ghost.plusDays(1).let { if (it == date) it.plusDays(1) else it }
            IconButton({ onGhost(next) }, enabled = next < date) { Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, "Calcar el día siguiente", tint = if (next < date) ink.ink else ink.coarse) }
            Word("Quitar") { onGhost(null) }
        }
    }
}
fun ghostName(d: LocalDate): String = d.format(DateTimeFormatter.ofPattern("EEE d MMM", ES)).replace(".", "")

// --- Un entreno -------------------------------------------------------------------------

@Composable
fun WorkoutScreen(state: State, w: Workout, actions: Actions, top: Dp, onBack: () -> Unit, onOpen: (Workout) -> Unit) = Page(w.title(), top = top) {
    val ink = LocalInk.current
    LaunchedEffect(w.date) { actions.peek(listOf(LocalDate.parse(w.date))) }
    val inside = state.inside[w.date]
    SheetBar(w.title(), "${longDate(LocalDate.parse(w.date))} · ${clock(w.start)}–${clock(w.end)}", onBack) { IconButton({ actions.share(Card.Effort(w)) }) { Icon(Icons.Filled.Share, "Compartir", tint = ink.ink) } }
    Say(duration(w.minutes), Type.hero, modifier = Modifier.padding(horizontal = EDGE).padding(top = 14.dp))
    Say(
        listOfNotNull(w.meters.takeIf { it > 0 }?.let { number(it / 1000.0, 1) + " km" }, w.pace(), w.pulse.takeIf { it > 0 }?.let { "$it lpm de media" }, w.kcal.takeIf { it > 0 }?.let { "$it kcal" }).joinToString(" · "),
        Type.lead, modifier = Modifier.padding(horizontal = EDGE).padding(top = 4.dp, bottom = 14.dp),
    )
    val measure = rememberTextMeasurer()
    val drawn by drawnOnce(inside != null, 1000)
    Canvas(Modifier.fillMaxWidth().height(240.dp).semantics { contentDescription = "Pulso durante el entreno y la media hora siguiente" }) { effort(measure, ink, w, inside?.pulse.orEmpty(), drawn) }
    val drop = inside?.let { recovery(w, it.pulse) }
    if (drop != null) Say("A los 10 minutos de acabar, tu pulso había bajado unos $drop lpm. Cuanto más baja, mejor te recuperas.", modifier = Modifier.padding(horizontal = EDGE).padding(top = 10.dp))
    if (w.zones.sum() > 0) {
        Heading("Zonas de pulso")
        val names = listOf("Suave", "Moderada", "Vigorosa", "Máxima"); val most = w.zones.max().coerceAtLeast(1)
        w.zones.take(4).forEachIndexed { i, minutes ->
            Row(Modifier.fillMaxWidth().padding(horizontal = EDGE, vertical = 7.dp).semantics(mergeDescendants = true) {}, verticalAlignment = Alignment.CenterVertically) {
                Say(names[i], modifier = Modifier.width(96.dp))
                Box(Modifier.weight(1f).height(12.dp)) { Box(Modifier.fillMaxHeight().fillMaxWidth((drawn * minutes / most).coerceIn(.01f, 1f)).background(if (i == 3) ink.pen else ink.move.copy(alpha = .4f + .3f * i))) }
                Say(duration(minutes), Type.strong, modifier = Modifier.width(72.dp), align = androidx.compose.ui.text.style.TextAlign.End)
            }
        }
    }
    val others = remember(state.book, w) { alike(state.book, w) }
    if (others.size > 1) {
        Heading("Frente a los anteriores")
        val before = others[others.lastIndex - 1]
        val less = before.pulse - w.pulse
        Say(
            when {
                w.pulse == 0 || before.pulse == 0 -> "Toca uno para verlo por dentro."
                less == 0 -> "Con el mismo pulso medio que el anterior."
                less > 0 -> "Con $less lpm menos de media que el anterior."
                else -> "Con ${-less} lpm más de media que el anterior."
            },
            color = ink.soft, modifier = Modifier.padding(horizontal = EDGE).padding(bottom = 6.dp),
        )
        others.asReversed().forEachIndexed { i, o -> if (i > 0) Rule(); WorkoutRow(o, shortDate(LocalDate.parse(o.date)), if (o == w) null else ({ onOpen(o) })) }
    }
}

// --- La semana ----------------------------------------------------------------------------

@Composable
fun WeekScreen(state: State, actions: Actions, now: LocalTime, top: Dp, onBack: () -> Unit, onDay: (LocalDate) -> Unit) = Page("Tu semana", top = top) {
    val ink = LocalInk.current
    // Hasta el jueves hay poca semana que contar: se abre en la anterior.
    var from by remember { mutableStateOf(monday(state.today).let { if (it.plusDays(3) > state.today) it.minusDays(7) else it }) }
    val w = remember(state.book, state.goal, from, state.today) { week(state.book, from, state.today, state.goal) }
    LaunchedEffect(from) { actions.peek(w.days.asReversed()) }
    val last = from.plusDays(7) > state.today
    SheetBar("Tu semana", "${shortDate(from)} – ${shortDate(from.plusDays(6))}", onBack) {
        IconButton({ from = from.minusDays(7) }) { Icon(Icons.AutoMirrored.Filled.KeyboardArrowLeft, "Semana anterior", tint = ink.ink) }
        IconButton({ from = from.plusDays(7) }, enabled = !last) { Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, "Semana siguiente", tint = if (last) ink.coarse else ink.ink) }
    }
    w.focus?.let { (what, why) ->
        Column(Modifier.padding(horizontal = EDGE).padding(top = 18.dp, bottom = 4.dp)) {
            Say("Para fijarte", Type.print, ink.pen); Say(what, Type.title); Say(why, Type.body, modifier = Modifier.padding(top = 4.dp))
        }
    }
    Heading("El sismograma", note = "toca un día")
    // Como en un observatorio: un renglón por día, uno debajo de otro.
    val drawn by drawnOnce(from, 1200)
    w.days.forEachIndexed { i, d ->
        val key = d.toString()
        val minute = if (d == state.today) now.hour * 60 + now.minute else null
        val trace = remember(state.inside[key], state.book, minute) { Trace(state.inside[key] ?: Inside(key), state.book.night(key), state.book.workouts.filter { it.date == key }, minute) }
        Row(Modifier.fillMaxWidth().clickable(onClickLabel = "Ver el día") { onDay(d) }.padding(horizontal = EDGE).height(50.dp).semantics(mergeDescendants = true) {}, verticalAlignment = Alignment.CenterVertically) {
            Say(d.format(DateTimeFormatter.ofPattern("EEE d", ES)).replace(".", ""), Type.print, if (d == state.today) ink.pen else ink.soft, Modifier.width(52.dp))
            Canvas(Modifier.weight(1f).fillMaxHeight().clearAndSetSemantics {}) {
                clipRect(right = size.width * turn(drawn, i, 7), top = -12.dp.toPx(), bottom = size.height + 4.dp.toPx()) { inset(0f, 3.dp.toPx(), 0f, 3.dp.toPx()) { wholeDay(trace, ink) } }
            }
        }
    }
    Heading("En cifras")
    if (w.facts.isEmpty()) Say("De esta semana no hay medidas.", color = ink.soft, modifier = Modifier.padding(horizontal = EDGE))
    w.facts.forEachIndexed { i, f ->
        if (i > 0) Rule()
        Row(Modifier.fillMaxWidth().padding(horizontal = EDGE, vertical = 11.dp).semantics(mergeDescendants = true) {}, verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) { Say(f.label); Say(f.note, Type.print, ink.soft) }
            Say(f.value, Type.value)
        }
    }
    if (w.best.isNotEmpty()) {
        Heading("Lo mejor")
        w.best.forEachIndexed { i, (d, text) ->
            if (i > 0) Rule()
            Row(Modifier.fillMaxWidth().clickable(onClickLabel = "Ver el día") { onDay(d) }.padding(horizontal = EDGE, vertical = 12.dp), verticalAlignment = Alignment.CenterVertically) {
                Say(text, Type.strong, modifier = Modifier.weight(1f)); Say(ghostName(d), Type.print, ink.soft)
            }
        }
    }
}

// --- Qué te sienta bien -----------------------------------------------------------------------

@Composable
fun FindingsScreen(state: State, top: Dp, onBack: () -> Unit) = Page("Qué te sienta bien", top = top) {
    val ink = LocalInk.current
    val all = remember(state.book, state.notes, state.goal, state.today) { findings(state.book, state.notes, state.goal, state.today) }
    val soon = remember(state.notes) { learning(state.notes) }
    SheetBar("Qué te sienta bien", null, onBack)
    Say("Sismo compara tus noches con y sin cada cosa, en los últimos 90 días, y enseña solo las diferencias claras.", Type.lead, modifier = Modifier.padding(horizontal = EDGE, vertical = 10.dp))
    @Composable fun list(title: String, some: List<Finding>, color: Color) {
        if (some.isEmpty()) return
        Heading(title)
        some.forEachIndexed { i, f ->
            if (i > 0) Rule()
            Row(Modifier.fillMaxWidth().padding(horizontal = EDGE, vertical = 12.dp).height(IntrinsicSize.Min).semantics(mergeDescendants = true) {}) {
                Box(Modifier.padding(end = 12.dp, top = 3.dp, bottom = 3.dp).width(4.dp).fillMaxHeight().background(color))
                Column { Say(f.text, Type.strong); Say(f.detail, Type.print, ink.soft, Modifier.padding(top = 3.dp)) }
            }
        }
    }
    list("En tus mejores noches", all.filter { it.good }, ink.move)
    list("En tus peores noches", all.filter { !it.good }, ink.pen)
    if (all.isEmpty()) Say("Todavía no hay ninguna diferencia clara. Harán falta más noches.", color = ink.soft, modifier = Modifier.padding(horizontal = EDGE, vertical = 8.dp))
    if (soon.isNotEmpty()) {
        Heading("Aprendiendo")
        soon.forEach { Say("${it.kind.label}: ${it.nights} de $ENOUGH noches para poder comparar.", modifier = Modifier.padding(horizontal = EDGE, vertical = 5.dp)) }
    }
    if (state.notes.isEmpty()) Say("Apunta en la tira el café, el alcohol, las cenas tarde o el estrés y también aparecerán aquí.", modifier = Modifier.padding(horizontal = EDGE).padding(top = 18.dp))
    Say("Son coincidencias, no causas: a menudo varias cosas pasan el mismo día.", color = ink.soft, modifier = Modifier.padding(horizontal = EDGE).padding(top = 18.dp))
}
