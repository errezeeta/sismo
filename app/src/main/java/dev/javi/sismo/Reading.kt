package dev.javi.sismo

import dev.javi.sismo.data.*
import java.text.NumberFormat
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.time.temporal.ChronoUnit
import java.util.Locale
import kotlin.math.abs
import kotlin.math.floor
import kotlin.math.roundToInt

val ES: Locale = Locale.forLanguageTag("es-ES")
enum class Kind { SLEEP, MOVE, BODY }

/** Cada medida, con qué es y qué no es. Se describe; no se diagnostica. */
enum class Metric(val key: String, val label: String, val unit: String, val kind: Kind, val decimals: Int, val about: String) {
    SLEEP("sleep", "Sueño", "", Kind.SLEEP, 0, "Tiempo dormido en la noche, sin contar los ratos despierto ni las siestas."),
    STEPS("steps", "Pasos", "", Kind.MOVE, 0, "Pasos de todo el día."),
    ZONE("zone", "Zona activa", "min", Kind.MOVE, 0, "Minutos con el pulso alto. Los de cardio y máxima cuentan doble."),
    METERS("meters", "Distancia", "km", Kind.MOVE, 1, "Distancia de todo el día, calculada con tus pasos."),
    KCAL("kcal", "Calorías activas", "kcal", Kind.MOVE, 0, "Lo que gastas al moverte, aparte de lo que el cuerpo gasta en reposo."),
    REST("rest", "Pulso en reposo", "lpm", Kind.BODY, 0, "Latidos por minuto cuando estás en calma. Suele subir con el cansancio, el alcohol o una infección."),
    HRV("hrv", "Variabilidad", "ms", Kind.BODY, 0, "Cuánto varía el tiempo entre latidos mientras duermes. Compárala solo contigo: cada persona tiene la suya."),
    BREATHING("breathing", "Respiración", "rpm", Kind.BODY, 1, "Respiraciones por minuto durante el sueño."),
    OXYGEN("oxygen", "Oxígeno", "%", Kind.BODY, 0, "Saturación media mientras duermes. La pulsera la estima; no sustituye a un pulsioxímetro."),
    SKIN("skin", "Temperatura", "°C", Kind.BODY, 1, "Diferencia de la piel esta noche con tu temperatura habitual."),
    VO2("vo2", "VO₂ máx.", "", Kind.BODY, 1, "Estimación de tu forma física: cuánto oxígeno aprovechas al esforzarte."),
    ;

    fun value(book: Book, date: String): Double? = when (this) {
        SLEEP -> book.night(date)?.asleep?.takeIf { it > 0 }?.toDouble()
        STEPS -> book.day(date)?.steps?.toDouble()
        ZONE -> book.day(date)?.zone?.sum()?.toDouble()
        METERS -> book.day(date)?.meters?.let { it / 1000.0 }
        KCAL -> book.day(date)?.kcal?.toDouble()
        REST -> book.day(date)?.rest
        HRV -> book.day(date)?.hrv
        BREATHING -> book.day(date)?.breathing
        OXYGEN -> book.day(date)?.oxygen
        SKIN -> book.day(date)?.skin
        VO2 -> book.day(date)?.vo2
    }

    /** Solo la cifra; [withUnit] añade la unidad. */
    fun text(v: Double): String = when {
        this == SLEEP -> duration(v.roundToInt())
        this == SKIN -> (if (v >= 0.05) "+" else if (v <= -0.05) "−" else "") + number(abs(v), 1)
        else -> number(v, decimals)
    }
    fun withUnit(v: Double) = text(v) + if (unit.isEmpty()) "" else " $unit"
    /** Se acumula a lo largo del día: a media mañana todavía no se puede comparar. */
    val accumulates get() = kind == Kind.MOVE
}

fun number(v: Double, decimals: Int = 0): String =
    NumberFormat.getNumberInstance(ES).apply { minimumFractionDigits = decimals; maximumFractionDigits = decimals }.format(v)

fun duration(minutes: Int) = when {
    minutes < 60 -> "$minutes min"
    minutes % 60 == 0 -> "${minutes / 60} h"
    else -> "${minutes / 60} h ${minutes % 60} min"
}

/** Minuto del día (puede ser negativo: la víspera) como hora de reloj. */
fun clock(minute: Int): String = Math.floorMod(minute, 1440).let { "%02d:%02d".format(it / 60, it % 60) }

fun dayTitle(date: LocalDate, today: LocalDate): String = when (ChronoUnit.DAYS.between(date, today)) {
    0L -> "Hoy"
    1L -> "Ayer"
    else -> date.format(DateTimeFormatter.ofPattern("EEEE d", ES)).replaceFirstChar { it.uppercase(ES) }
}
fun longDate(date: LocalDate): String = date.format(DateTimeFormatter.ofPattern("EEEE, d 'de' MMMM", ES)).replaceFirstChar { it.uppercase(ES) }
/** Bajo el título: la fecha entera hoy y ayer; si ya sale el día, lo que falta. */
fun daySubtitle(date: LocalDate, today: LocalDate): String {
    val days = ChronoUnit.DAYS.between(date, today)
    return if (days < 2) longDate(date) else date.format(DateTimeFormatter.ofPattern("'de' MMMM", ES)) + ", hace $days días"
}
fun shortDate(date: LocalDate): String = date.format(DateTimeFormatter.ofPattern("d MMM", ES)).removeSuffix(".")

enum class Place { BELOW, USUAL, ABOVE }

/** Lo tuyo: la franja en la que caen 6 de cada 10 de tus días. */
data class Usual(val low: Double, val high: Double, val min: Double, val max: Double) {
    fun place(v: Double) = when { v < low -> Place.BELOW; v > high -> Place.ABOVE; else -> Place.USUAL }
}

/** Con los 30 días anteriores a [date]; null si hay menos de siete con dato. */
fun usual(book: Book, metric: Metric, date: LocalDate): Usual? {
    val values = (1L..30).mapNotNull { metric.value(book, date.minusDays(it).toString()) }.sorted()
    if (values.size < 7) return null
    fun at(p: Double): Double {
        val i = p * (values.size - 1)
        val a = floor(i).toInt()
        val b = minOf(a + 1, values.lastIndex)
        return values[a] + (values[b] - values[a]) * (i - a)
    }
    return Usual(at(.2), at(.8), values.first(), values.last())
}

/** El día en una o dos frases. Es también el texto del aviso de la mañana. */
fun headline(book: Book, date: LocalDate, today: LocalDate): String {
    val now = date == today
    val key = date.toString()
    val parts = mutableListOf<String>()
    val slept = Metric.SLEEP.value(book, key)
    if (slept != null) {
        val place = usual(book, Metric.SLEEP, date)?.place(slept)
        parts += (if (now) "Has dormido " else "Dormiste ") + duration(slept.roundToInt()) + when (place) {
            Place.BELOW -> ", menos de lo que sueles."
            Place.ABOVE -> ", más de lo que sueles."
            Place.USUAL -> ", lo habitual en ti."
            null -> "."
        }
    }
    val odd = listOf(Metric.REST to "El pulso en reposo", Metric.HRV to "La variabilidad", Metric.BREATHING to "La respiración").firstNotNullOfOrNull { (m, name) ->
        val v = m.value(book, key) ?: return@firstNotNullOfOrNull null
        when (usual(book, m, date)?.place(v)) {
            Place.BELOW -> "$name, en ${m.withUnit(v)}, está por debajo de lo tuyo."
            Place.ABOVE -> "$name, en ${m.withUnit(v)}, está por encima de lo tuyo."
            else -> null
        }
    }
    if (odd != null) parts += if (now) odd else odd.replace(", está por", ", estuvo por")
    else if (slept == null || !now) Metric.STEPS.value(book, key)?.let {
        parts += if (now) "Llevas ${number(it)} pasos." else "Caminaste ${number(it)} pasos."
    }
    if (parts.isEmpty()) return if (now) "Aún no ha llegado nada de hoy. La pulsera sincroniza cuando abres la app de Fitbit." else "De este día no hay datos."
    return parts.joinToString(" ")
}

data class Point(val date: LocalDate, val value: Double?)
fun series(book: Book, metric: Metric, end: LocalDate, days: Int): List<Point> =
    (days - 1 downTo 0).map { end.minusDays(it.toLong()).let { d -> Point(d, metric.value(book, d.toString())) } }

/** Compara la media de este periodo con la del anterior, si los dos tienen bastantes días. */
fun change(book: Book, metric: Metric, end: LocalDate, days: Int): String? {
    val now = series(book, metric, end, days).mapNotNull { it.value }
    val before = series(book, metric, end.minusDays(days.toLong()), days).mapNotNull { it.value }
    if (now.size < days / 2 || before.size < days / 2) return null
    val diff = now.average() - before.average()
    if (metric.text(abs(diff)).none { it in '1'..'9' }) return "Igual que en los $days días anteriores."
    val amount = if (metric == Metric.SKIN) number(abs(diff), 1) + " °C" else metric.withUnit(abs(diff))
    return "$amount ${if (diff > 0) "más" else "menos"} de media que en los $days días anteriores."
}

/** Un punto del día al que merece la pena ir. */
data class Moment(val label: String, val minute: Int, val value: String = "")

fun moments(pulse: List<List<Int>>, steps: List<List<Int>>, night: Night?, workouts: List<Workout>, now: Int?): List<Moment> = buildList {
    val until = now ?: 1440
    night?.takeIf { it.end in 0..until }?.let { add(Moment("Despertar", it.end)) }
    pulse.minByOrNull { it[1] }?.let { add(Moment("Pulso mínimo", it[0] + 2, "${it[1]} lpm")) }
    workouts.filter { it.start in 0..until }.forEach { add(Moment(it.title(), (it.start + it.end) / 2, duration(it.minutes))) }
    pulse.maxByOrNull { it[1] }?.let { add(Moment("Pulso máximo", it[0] + 2, "${it[1]} lpm")) }
    steps.maxByOrNull { it[1] }?.takeIf { it[1] >= 300 }?.let { add(Moment("Más pasos", it[0] + 7, number(it[1].toDouble()))) }
}.filter { it.minute <= (now ?: 1440) }.sortedBy { it.minute } + listOfNotNull(now?.let { Moment("Ahora", it) })

/** A qué minuto llegaste a los pasos del día, o null si no has llegado. */
fun reached(steps: List<List<Int>>, total: Int?, goal: Int): Int? {
    if (total == null || total < goal) return null
    var sum = 0
    val day = steps.filter { it.size == 2 && it[0] >= 0 }
    // Los tramos y el total del día no siempre cuadran del todo: entonces, el último con pasos.
    return (day.firstOrNull { sum += it[1]; sum >= goal } ?: day.lastOrNull())?.let { it[0] + 15 }
}

/** La tendencia: cada día, la media de los de alrededor. Null donde hay pocos. */
fun trend(values: List<Double?>, reach: Int): List<Double?> = values.indices.map { i ->
    val near = (i - reach..i + reach).mapNotNull { values.getOrNull(it) }
    near.takeIf { it.size > reach }?.average()
}

const val WEEKS = 13
val WEEKDAYS = listOf("lunes", "martes", "miércoles", "jueves", "viernes", "sábados", "domingos")

/** Las últimas [WEEKS] semanas, de lunes a domingo. [cells] va por semanas; [means], la media de cada día de la semana. */
class Weeks(val from: LocalDate, val cells: List<Double?>, val means: List<Double?>) {
    /** Qué día de la semana destaca, si de verdad destaca. */
    fun saying(metric: Metric): String? {
        if (metric.kind == Kind.BODY || means.any { it == null }) return null
        val hi = means.maxOf { it!! }; val lo = means.minOf { it!! }
        if (hi < lo * 1.08) return "Tus días se parecen mucho entre sí."
        return "Los ${WEEKDAYS[means.indexOf(hi)]} son tus días más altos, con ${metric.withUnit(hi)} de media. Los ${WEEKDAYS[means.indexOf(lo)]}, los más bajos, con ${metric.withUnit(lo)}."
    }
}

/** Null si hay menos de tres semanas de datos o si no varía. */
fun weeks(book: Book, metric: Metric, today: LocalDate): Weeks? {
    val from = monday(today).minusWeeks(WEEKS - 1L)
    val cells = (0 until WEEKS * 7L).map { from.plusDays(it) }.map { if (it > today) null else metric.value(book, it.toString()) }
    val known = cells.filterNotNull()
    if (known.size < 21 || known.min() == known.max()) return null
    // Hoy aún no ha terminado: no cuenta en la media.
    val now = java.time.temporal.ChronoUnit.DAYS.between(from, today).toInt()
    return Weeks(from, cells, (0..6).map { r -> (0 until WEEKS).mapNotNull { c -> (c * 7 + r).let { i -> if (metric.accumulates && i == now) null else cells[i] } }.takeIf { it.size >= 2 }?.average() })
}

enum class Stage(val key: String, val label: String) { AWAKE("AWAKE", "Despierto"), REM("REM", "REM"), LIGHT("LIGHT", "Ligero"), DEEP("DEEP", "Profundo") }
fun stageOf(key: String): Stage = when (key) {
    "DEEP" -> Stage.DEEP
    "REM" -> Stage.REM
    "AWAKE", "RESTLESS" -> Stage.AWAKE
    else -> Stage.LIGHT
}
fun Night.minutes(stage: Stage) = stages.entries.filter { stageOf(it.key) == stage }.sumOf { it.value }
fun Night.stageAt(minute: Int): Stage? = segments.lastOrNull { minute >= it.from && minute < it.to }?.let { stageOf(it.stage) }

private val WORKOUTS = mapOf(
    "WALKING" to "Paseo", "RUNNING" to "Carrera", "BIKING" to "Bici", "CYCLING" to "Bici", "WEIGHTS" to "Pesas", "SWIMMING" to "Natación",
    "HIKING" to "Senderismo", "YOGA" to "Yoga", "PILATES" to "Pilates", "ELLIPTICAL" to "Elíptica", "TREADMILL" to "Cinta", "SPINNING" to "Spinning",
    "TENNIS" to "Tenis", "PADEL" to "Pádel", "SOCCER" to "Fútbol", "FOOTBALL" to "Fútbol", "BASKETBALL" to "Baloncesto", "STRENGTH_TRAINING" to "Fuerza",
    "WORKOUT" to "Entrenamiento", "SPORT" to "Deporte", "HIIT" to "HIIT", "ROWING_MACHINE" to "Remo", "DANCING" to "Baile",
)
fun Workout.title() = WORKOUTS[type] ?: name.ifBlank { "Entrenamiento" }
