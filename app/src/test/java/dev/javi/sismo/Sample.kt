package dev.javi.sismo

import dev.javi.sismo.data.*
import java.time.LocalDate
import kotlin.math.PI
import kotlin.math.exp
import kotlin.math.roundToInt
import kotlin.math.sin
import kotlin.random.Random

/** Una persona inventada: datos con forma creíble y siempre iguales. */
object Sample {
    val today: LocalDate = LocalDate.of(2026, 12, 29)
    const val NOW = 17 * 60 + 40

    fun night(date: LocalDate, r: Random): Night {
        val start = -50 + r.nextInt(-45, 60); val segments = mutableListOf<Segment>()
        var t = start; var cycle = 0
        val end = 435 + r.nextInt(-40, 55)
        while (t < end) {
            val deep = (46 - cycle * 11).coerceAtLeast(0); val rem = 8 + cycle * 8
            for ((s, m) in listOf("LIGHT" to 24, "DEEP" to deep, "LIGHT" to 18, "REM" to rem, "AWAKE" to r.nextInt(2, 7))) {
                val to = minOf(end, t + m + if (m > 8) r.nextInt(-5, 6) else 0)
                if (to > t) segments += Segment(s, t, to)
                t = maxOf(t, to)
            }
            cycle++
        }
        val stages = segments.groupBy { it.stage }.mapValues { e -> e.value.sumOf { it.to - it.from } }
        val awake = stages["AWAKE"] ?: 0
        return Night(date.toString(), start, end, "${date}T07:20:00+01:00", end - start - awake, awake, r.nextInt(4, 18), stages, segments)
    }

    val book: Book by lazy {
        val r = Random(7)
        val dates = (89L downTo 0).map { today.minusDays(it) }
        val days = dates.mapIndexed { i, d ->
            val fit = i / 90.0; val steps = if (d == today) 6842 else (7200 + 3800 * sin(i * 2 * PI / 7) + r.nextInt(-1800, 2600) + fit * 900).roundToInt()
            Day(
                d.toString(), steps, (steps * .74).roundToInt(), steps / 21, listOf(r.nextInt(4, 26), r.nextInt(0, 22), r.nextInt(0, 5)),
                (57 - fit * 3 + r.nextInt(-2, 3)) - if (d == today) 3 else 0, 46 + fit * 7 + r.nextInt(-7, 8), 96.0 + r.nextInt(0, 2),
                14.2 + r.nextDouble(-.5, .5), r.nextDouble(-.4, .4), 44.0 + fit * 1.6,
            )
        }
        val workouts = dates.filterIndexed { i, _ -> i % 4 == 1 }.mapIndexed { i, d ->
            if (i % 2 == 0) Workout(d.toString(), 1110, 1152, "RUNNING", "", 42, 418, 151, 7300, listOf(4, 14, 20, 4)) else Workout(d.toString(), 1125, 1180, "WEIGHTS", "", 55, 260, 118)
        }
        Book(days, dates.filterIndexed { i, _ -> i % 23 != 5 }.map { night(it, r) }, workouts, Device("Fitbit Air", 71, "2026-12-29T16:31:00Z"), Google("2027-01-04T10:00:00+00:00", true), System.currentTimeMillis() - 180_000, 1)
    }

    fun inside(date: LocalDate, until: Int = 1440): Inside {
        val r = Random(date.dayOfYear); val n = book.night(date.toString()); val w = book.workouts.filter { it.date == date.toString() }
        val steps = mutableListOf<List<Int>>(); val pulse = mutableListOf<List<Int>>(); var v = 60.0
        fun busy(m: Int) = listOf(480 to 1.0, 845 to .8, 1090 to .9).sumOf { (c, a) -> a * exp(-((m - c) / 28.0).let { it * it }) }
        for (m in -360 until until step 15) if (n == null || m > n.end) (busy(m) * 1500 + r.nextInt(-60, 160)).roundToInt().takeIf { it > 15 }?.let { steps += listOf(m, it) }
        for (m in -360 until until step 5) {
            if (m in 700..735) continue // la pulsera, cargando
            val asleep = n != null && m in n.start..n.end
            val goal = when { w.any { m in it.start..it.end } -> 146.0; asleep -> 50 + 4 * sin(m / 45.0); else -> 66 + busy(m) * 38 + 5 * sin(m / 60.0) }
            v += (goal - v) * .3 + r.nextDouble(-2.4, 2.4)
            pulse += listOf(m, v.roundToInt(), (v - r.nextInt(3, 7)).roundToInt(), (v + r.nextInt(4, 13)).roundToInt())
        }
        return Inside(date.toString(), pulse, steps, 1)
    }

    val notes: List<Note> = listOf(
        Note(today.toString(), 16 * 60 + 20, NoteKind.COFFEE), Note(today.minusDays(1).toString(), 22 * 60, NoteKind.DINNER), Note(today.minusDays(3).toString(), 21 * 60, NoteKind.ALCOHOL),
    )
    /** Con notas y las dos últimas semanas por dentro. */
    fun full() = state().copy(notes = notes, inside = (0L..13).map { today.minusDays(it) }.associate { it.toString() to inside(it, if (it == today) NOW else 1440) })

    fun state(date: LocalDate = today) = State(
        connected = true, book = book, today = today, date = date, look = Look.PAPER,
        inside = listOf(today, date).distinct().associate { it.toString() to inside(it, if (it == today) NOW else 1440) },
    )
}
