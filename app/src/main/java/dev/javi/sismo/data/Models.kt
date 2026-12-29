package dev.javi.sismo.data

import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

val JSON = Json { ignoreUnknownKeys = true; coerceInputValues = true }

/** Lo que la pulsera deja escrito de un día. Null es «no hay dato», nunca un cero. */
@Serializable
data class Day(
    val date: String,
    val steps: Int? = null,
    val meters: Int? = null,
    val kcal: Int? = null,
    /** Minutos en zona quemagrasas, cardio y máxima, ya ponderados por Fitbit. */
    val zone: List<Int>? = null,
    val rest: Double? = null,
    val hrv: Double? = null,
    val oxygen: Double? = null,
    val breathing: Double? = null,
    val skin: Double? = null,
    val vo2: Double? = null,
)

@Serializable data class Nap(val start: Int, val end: Int, val asleep: Int)

/** Las horas son minutos desde las 00:00 del día en que te despiertas; negativas, la víspera. */
@Serializable
data class Night(
    val date: String,
    val start: Int,
    val end: Int,
    val endedAt: String = "",
    val asleep: Int = 0,
    val awake: Int = 0,
    val latency: Int = 0,
    val stages: Map<String, Int> = emptyMap(),
    val segments: List<Segment> = emptyList(),
    val naps: List<Nap> = emptyList(),
)

@Serializable(SegmentSerializer::class) data class Segment(val stage: String, val from: Int, val to: Int)

@Serializable
data class Workout(
    val date: String, val start: Int, val end: Int, val type: String = "OTHER", val name: String = "",
    val minutes: Int = 0, val kcal: Int = 0, val pulse: Int = 0, val meters: Int = 0, val zones: List<Int> = emptyList(),
)

@Serializable data class Device(val name: String = "", val battery: Int? = null, val syncedAt: String? = null)
@Serializable data class Google(val expiresAt: String? = null, val battery: Boolean = false)

/** Respuesta de /v2/sync. */
@Serializable
data class Sync(
    val today: String, val from: String, val updatedAt: String,
    val days: List<Day> = emptyList(), val nights: List<Night> = emptyList(), val workouts: List<Workout> = emptyList(),
    val device: Device? = null, val missing: List<String> = emptyList(), val google: Google = Google(),
)

/** El día por dentro: [minuto, media, mínimo, máximo] y [minuto, pasos]. */
@Serializable
data class Inside(val date: String, val pulse: List<List<Int>> = emptyList(), val steps: List<List<Int>> = emptyList(), val savedAt: Long = 0)

private const val KEEP = 800 // días

/** Todo lo guardado en el móvil. */
@Serializable
data class Book(
    val days: List<Day> = emptyList(), val nights: List<Night> = emptyList(), val workouts: List<Workout> = emptyList(),
    val device: Device? = null, val google: Google = Google(), val syncedAt: Long = 0, val fullAt: Long = 0,
) {
    private val byDay by lazy { days.associateBy { it.date } }
    private val byNight by lazy { nights.associateBy { it.date } }
    fun day(date: String) = byDay[date]
    fun night(date: String) = byNight[date]

    /** Lo nuevo sustituye a lo viejo desde [Sync.from], salvo lo que Google no ha podido dar. */
    fun merge(s: Sync, now: Long, full: Boolean): Book {
        fun <T> join(old: List<T>, new: List<T>, date: (T) -> String, keep: Boolean = false) =
            if (keep) (old + new).distinctBy(date).sortedBy(date) else (old.filter { date(it) < s.from } + new).sortedBy(date)
        val fresh = s.days.associateBy { it.date }
        val dates = (days.map { it.date } + fresh.keys).distinct().sorted()
        val merged = dates.mapNotNull { date ->
            val old = day(date)
            if (date < s.from) return@mapNotNull old
            val new = fresh[date] ?: if (s.missing.isEmpty()) null else Day(date)
            if (old == null || s.missing.isEmpty()) return@mapNotNull new
            fun <V> pick(key: String, o: V, n: V) = if (key in s.missing) o else n
            Day(
                date, pick("steps", old.steps, new!!.steps), pick("meters", old.meters, new.meters), pick("kcal", old.kcal, new.kcal),
                pick("zone", old.zone, new.zone), pick("rest", old.rest, new.rest), pick("hrv", old.hrv, new.hrv),
                pick("oxygen", old.oxygen, new.oxygen), pick("breathing", old.breathing, new.breathing),
                pick("skin", old.skin, new.skin), pick("vo2", old.vo2, new.vo2),
            )
        }
        return Book(
            merged.takeLast(KEEP), join(nights, s.nights, { it.date }, "sleep" in s.missing).takeLast(KEEP),
            if ("workouts" in s.missing) workouts
            else (workouts.filter { it.date < s.from } + s.workouts).sortedWith(compareBy({ it.date }, { it.start })),
            s.device ?: device, s.google, now, if (full) now else fullAt,
        )
    }
}
