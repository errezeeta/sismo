package dev.javi.sismo

import dev.javi.sismo.data.*
import kotlinx.serialization.Serializable
import java.time.DayOfWeek
import java.time.LocalDate
import java.time.temporal.TemporalAdjusters
import kotlin.math.abs
import kotlin.math.roundToInt
import kotlin.math.sqrt

/** Lo que apuntas tú: la pulsera no puede saberlo. */
enum class NoteKind(val label: String, val phrase: String) {
    COFFEE("Café", "Con café por la tarde"),
    ALCOHOL("Alcohol", "Tras beber alcohol"),
    DINNER("Cena tarde", "Si cenas tarde"),
    STRESS("Estrés", "Tras un día con estrés"),
    UNWELL("Malestar", "Con malestar"),
    CALM("Calma", "Tras un rato de calma"),
}

@Serializable data class Note(val date: String, val minute: Int, val kind: NoteKind)

/** En la tira del día [date] caben también las notas de la víspera: ahí son minutos negativos. */
fun marks(notes: List<Note>, date: LocalDate): List<Pair<Int, Note>> {
    val day = date.toString(); val eve = date.minusDays(1).toString()
    return notes.mapNotNull { when (it.date) { day -> it.minute to it; eve -> it.minute - 1440 to it; else -> null } }.sortedBy { it.first }
}
fun noteAt(date: LocalDate, minute: Int, kind: NoteKind) =
    if (minute < 0) Note(date.minusDays(1).toString(), minute + 1440, kind) else Note(date.toString(), minute, kind)

// --- Qué te sienta bien ----------------------------------------------------------

private enum class Outcome(val up: Boolean, val least: Double) {
    SLEEP(true, 10.0), DEEP(true, 8.0), REST(false, 1.0), HRV(true, 3.0);

    fun of(book: Book, date: LocalDate): Double? = date.toString().let { d ->
        when (this) {
            SLEEP -> Metric.SLEEP.value(book, d)
            DEEP -> book.night(d)?.minutes(Stage.DEEP)?.takeIf { it > 0 }?.toDouble()
            REST -> Metric.REST.value(book, d)
            HRV -> Metric.HRV.value(book, d)
        }
    }
    fun say(diff: Double): String {
        val size = abs(diff).roundToInt(); val more = diff > 0
        return when (this) {
            SLEEP -> "duermes ${duration(size)} ${if (more) "más" else "menos"}"
            DEEP -> "tienes ${duration(size)} ${if (more) "más" else "menos"} de sueño profundo"
            REST -> "tu pulso en reposo es $size lpm más ${if (more) "alto" else "bajo"}"
            HRV -> "tu variabilidad es $size ms más ${if (more) "alta" else "baja"}"
        }
    }
}

data class Finding(val text: String, val detail: String, val good: Boolean, val strength: Double)
/** Lo que se está apuntando y todavía no da para comparar. */
data class Learning(val kind: NoteKind, val nights: Int)
const val ENOUGH = 5

private class Factor(val phrase: String, val on: Set<LocalDate>, val off: Set<LocalDate>)

/** Cada factor, con las noches (por el día en que despiertas) que lo llevan y las que no. */
private fun factors(book: Book, notes: List<Note>, goal: Int, today: LocalDate): List<Factor> {
    val nights = (0L until 90).map { today.minusDays(it) }.filter { book.night(it.toString()) != null }
    fun split(phrase: String, among: List<LocalDate> = nights, on: (LocalDate) -> Boolean): Factor = among.partition(on).let { Factor(phrase, it.first.toSet(), it.second.toSet()) }
    val trained = book.workouts.groupBy { it.date }
    fun eve(d: LocalDate) = d.minusDays(1).toString()
    val walked = nights.filter { Metric.STEPS.value(book, eve(it)) != null }
    // Antes de tu primera nota no se sabe si no hubo café o si no lo apuntaste.
    val since = notes.minOfOrNull { it.date }
    val noted = nights.filter { since != null && eve(it) >= since }
    return NoteKind.entries.map { kind ->
        val on = notes.filter { it.kind == kind && (kind != NoteKind.COFFEE || it.minute >= 15 * 60) }.map { nightOf(it) }.toSet()
        split(kind.phrase, noted) { it in on }
    } + listOf(
        split("Tras un día con entreno") { eve(it) in trained },
        split("Si entrenas después de las 20:00", nights.filter { eve(it) in trained }) { d -> trained.getValue(eve(d)).any { it.start >= 20 * 60 } },
        split("Tras llegar a tus pasos", walked) { Metric.STEPS.value(book, eve(it))!! >= goal },
        split("Si te acuestas antes de medianoche") { book.night(it.toString())!!.start < 0 },
    )
}
/** La noche a la que puede afectar: la siguiente, o la misma si se apunta de madrugada. */
fun nightOf(note: Note): LocalDate = LocalDate.parse(note.date).let { if (note.minute < 5 * 60) it else it.plusDays(1) }

/**
 * Diferencias entre las noches con y sin cada cosa. Solo salen las que son grandes frente a lo
 * que varías de una noche a otra; aun así son coincidencias, no causas.
 */
fun findings(book: Book, notes: List<Note>, goal: Int, today: LocalDate): List<Finding> {
    val factors = factors(book, notes, goal, today)
    return Outcome.entries.flatMap { o ->
        val kept = mutableListOf<Pair<Factor, Finding>>()
        factors.mapNotNull { f -> compare(book, f, o)?.let { f to it } }.sortedByDescending { it.second.strength }.forEach { (f, finding) ->
            // Si quitando las noches de algo más claro la diferencia desaparece, era de lo otro.
            val still = kept.all { (g, _) -> compare(book, Factor(f.phrase, f.on - g.on, f.off - g.on), o)?.good == finding.good }
            if (still) kept += f to finding
        }
        kept.map { it.second }
    }.sortedByDescending { it.strength }
}

private fun compare(book: Book, f: Factor, o: Outcome): Finding? {
    val a = f.on.mapNotNull { o.of(book, it) }; val b = f.off.mapNotNull { o.of(book, it) }
    if (a.size < ENOUGH || b.size < 8) return null
    val diff = a.average() - b.average()
    val error = sqrt(variance(a) / a.size + variance(b) / b.size)
    val strength = if (error > 0) abs(diff) / error else 99.0
    // Con pocas noches se exige más: se miran muchas parejas y alguna coincidiría por azar.
    if (abs(diff) < o.least || strength < 2.8 + 6.0 / (minOf(a.size, b.size) - 1)) return null
    return Finding("${f.phrase}, ${o.say(diff)}.", "De media, en ${a.size} noches frente a ${b.size}.", diff > 0 == o.up, strength)
}

fun learning(notes: List<Note>): List<Learning> = NoteKind.entries.mapNotNull { k ->
    notes.filter { it.kind == k && (k != NoteKind.COFFEE || it.minute >= 15 * 60) }.map(::nightOf).distinct().size.takeIf { it in 1 until ENOUGH }?.let { Learning(k, it) }
}
private fun variance(v: List<Double>): Double = v.average().let { m -> v.sumOf { (it - m) * (it - m) } / (v.size - 1) }

// --- Fuera de lo tuyo ------------------------------------------------------------

/** Señales que se han ido a la vez de tu margen, dos días seguidos. Null si no pasa nada raro. */
fun strain(book: Book, today: LocalDate): String? {
    fun odd(date: LocalDate): Set<Metric> = listOf(Metric.REST to true, Metric.SKIN to true, Metric.BREATHING to true, Metric.HRV to false).filter { (m, up) ->
        val v = m.value(book, date.toString()) ?: return@filter false
        // Más estricto que la franja de siempre: solo 1 de cada 10 días queda más allá.
        val past = (2L..31).mapNotNull { m.value(book, today.minusDays(it).toString()) }.sorted()
        if (past.size < 14) return@filter false
        if (up) v > past[(past.lastIndex * .9).roundToInt()] else v < past[(past.lastIndex * .1).roundToInt()]
    }.map { it.first }.toSet()
    val both = odd(today) intersect odd(today.minusDays(1))
    if (both.size < 2) return null
    val names = both.map { when (it) { Metric.REST -> "el pulso en reposo"; Metric.SKIN -> "la temperatura"; Metric.BREATHING -> "la respiración"; else -> "la variabilidad" } }
    val list = names.dropLast(1).joinToString(", ") + " y " + names.last()
    return "${list.replaceFirstChar { it.uppercase() }} llevan dos días fuera de lo tuyo. Suele pasar con cansancio, alcohol o al ponerte malo. Hoy, mejor con calma."
}

// --- La semana -------------------------------------------------------------------

class Week(val from: LocalDate, val days: List<LocalDate>, val facts: List<Fact>, val best: List<Pair<LocalDate, String>>, val focus: Pair<String, String>?)
data class Fact(val label: String, val value: String, val note: String)

fun monday(date: LocalDate): LocalDate = date.with(TemporalAdjusters.previousOrSame(DayOfWeek.MONDAY))

fun week(book: Book, from: LocalDate, today: LocalDate, goal: Int): Week {
    val days = (0L..6).map { from.plusDays(it) }.filter { it <= today }
    // Hoy no ha terminado: en lo que se acumula no cuenta para las medias.
    fun values(m: Metric, among: List<LocalDate>) = among.filter { !m.accumulates || it < today }.mapNotNull { d -> m.value(book, d.toString())?.let { d to it } }
    val before = (1L..7).map { from.minusDays(it) }
    fun mean(m: Metric, label: String): Fact? {
        val now = values(m, days).map { it.second }.takeIf { it.isNotEmpty() }?.average() ?: return null
        val then = values(m, before).map { it.second }.takeIf { it.size >= 3 }?.average()
        val diff = then?.let { now - it }
        val note = when {
            diff == null -> "de media"
            m.text(abs(diff)).none { it in '1'..'9' } -> "igual que la anterior"
            else -> "${m.withUnit(abs(diff))} ${if (diff > 0) "más" else "menos"} que la anterior"
        }
        return Fact(label, m.withUnit(now), note)
    }
    val steps = values(Metric.STEPS, days); val sleep = values(Metric.SLEEP, days)
    val hits = days.count { (Metric.STEPS.value(book, it.toString()) ?: 0.0) >= goal }
    val zone = days.mapNotNull { Metric.ZONE.value(book, it.toString()) }
    val facts = listOfNotNull(
        mean(Metric.SLEEP, "Sueño"), mean(Metric.STEPS, "Pasos"),
        if (zone.isEmpty()) null else Fact("Zona activa", "${zone.sum().roundToInt()} min", if (zone.sum() >= 150) "cumples los 150 de la OMS" else "de los 150 que pide la OMS"),
        mean(Metric.REST, "Pulso en reposo"),
    )
    val best = listOfNotNull(
        sleep.maxByOrNull { it.second }?.let { it.first to "Tu mejor noche: ${Metric.SLEEP.text(it.second)}" },
        steps.maxByOrNull { it.second }?.let { it.first to "Tu día más movido: ${number(it.second)} pasos" },
    )
    return Week(from, days, facts, best, focus(book, days, sleep.map { it.second }, zone, hits, goal))
}

/** Una sola cosa en la que fijarse; la que más margen tiene. */
private fun focus(book: Book, days: List<LocalDate>, sleep: List<Double>, zone: List<Double>, hits: Int, goal: Int): Pair<String, String>? {
    if (days.size < 4 || sleep.size < 3 && zone.size < 3) return null
    val slept = sleep.takeIf { it.size >= 3 }?.average()
    val starts = days.mapNotNull { book.night(it.toString())?.start }
    val whole = zone.sum() * 7 / zone.size.coerceAtLeast(1)
    return when {
        slept != null && slept < 7 * 60 -> {
            val sooner = (((7 * 60 - slept) / 15).roundToInt() * 15).coerceIn(15, 45)
            "Dormir un poco más" to "Tu media es de ${duration(slept.roundToInt())} y a un adulto se le recomiendan 7 horas o más. Prueba a acostarte $sooner min antes."
        }
        starts.size >= 4 && starts.max() - starts.min() > 120 ->
            "Acostarte a una hora parecida" to "Has variado entre las ${clock(starts.min())} y las ${clock(starts.max())}. Un horario estable suele ayudar a dormir mejor."
        zone.size >= 3 && whole < 150 ->
            "Subir pulsaciones" to "Vas a ${whole.roundToInt()} min de zona activa por semana y la OMS recomienda 150. Un paseo rápido de 20 min ya cuenta."
        hits < days.size / 2 ->
            "Caminar más días" to "Has llegado a ${number(goal.toDouble())} pasos $hits de ${days.size} días. Si se te resiste, baja el objetivo en Ajustes y ve subiendo."
        else -> "Seguir igual" to "Duermes lo suficiente, te mueves y llevas un horario estable."
    }
}

// --- Un entreno por dentro ---------------------------------------------------------

/** Cuánto bajan las pulsaciones en los diez minutos siguientes a terminar. */
fun recovery(w: Workout, pulse: List<List<Int>>): Int? {
    val last = pulse.filter { it[0] in w.end - 10..w.end }.maxOfOrNull { it[1] } ?: return null
    val after = pulse.firstOrNull { it[0] in w.end + 8..w.end + 15 }?.get(1) ?: return null
    return (last - after).takeIf { it > 0 }
}
/** Minutos por kilómetro, para lo que se hace a pie. */
fun Workout.pace(): String? = if (meters < 500 || type !in setOf("RUNNING", "WALKING", "HIKING", "TREADMILL")) null else
    (minutes * 60_000.0 / meters).roundToInt().let { "%d:%02d min/km".format(it / 60, it % 60) }
fun alike(book: Book, w: Workout, count: Int = 8): List<Workout> =
    book.workouts.filter { it.type == w.type && it.title() == w.title() && (it.date < w.date || it.date == w.date && it.start <= w.start) }.sortedWith(compareBy({ it.date }, { it.start })).takeLast(count)
