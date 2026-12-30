package dev.javi.sismo

import dev.javi.sismo.data.*
import org.junit.Assert.*
import org.junit.Test
import java.time.LocalDate
import java.time.OffsetDateTime

class ReadingTest {
    private val today = LocalDate.of(2026, 12, 29)
    private fun book(rest: Double?, asleep: Int?, steps: Int? = null) = Book(
        (1L..20).map { Day(today.minusDays(it).toString(), 8000, rest = 55.0 + it % 3) } + Day(today.toString(), steps, rest = rest),
        (1L..20).map { Night(today.minusDays(it).toString(), 0, 440, asleep = 410 + (it % 3).toInt() * 10) } + listOfNotNull(asleep?.let { Night(today.toString(), 0, 440, asleep = it) }),
    )

    @Test fun saysWhatIsUnusual() {
        assertEquals("Has dormido 5 h, menos de lo que sueles. El pulso en reposo, en 62 lpm, está por encima de lo tuyo.", headline(book(62.0, 300), today, today))
        assertEquals("Has dormido 7 h, lo habitual en ti.", headline(book(56.0, 420), today, today))
        assertEquals("Llevas 1.200 pasos.", headline(book(null, null, 1200), today, today))
    }
    @Test fun saysWhenThereIsNothing() {
        assertTrue(headline(Book(), today, today).startsWith("Aún no ha llegado nada"))
        assertEquals("De este día no hay datos.", headline(Book(), today.minusDays(3), today))
    }
    @Test fun usualNeedsAWeekAndIgnoresTheDayItself() {
        val few = Book((1L..6).map { Day(today.minusDays(it).toString(), 100) })
        assertNull(usual(few, Metric.STEPS, today))
        val u = usual(book(200.0, null), Metric.REST, today)!!
        assertEquals(57.0, u.max, 0.0)
        assertEquals(Place.ABOVE, u.place(200.0)); assertEquals(Place.USUAL, u.place(56.0))
    }
    @Test fun changeComparesPeriods() {
        val b = Book((0L..13).map { Day(today.minusDays(it).toString(), if (it < 7) 9000 else 8000) })
        assertEquals("1.000 más de media que en los 7 días anteriores.", change(b, Metric.STEPS, today, 7))
        assertEquals("Igual que en los 7 días anteriores.", change(Book((0L..13).map { Day(today.minusDays(it).toString(), 8000) }), Metric.STEPS, today, 7))
        assertNull(change(b, Metric.STEPS, today, 30))
    }
    @Test fun formats() {
        assertEquals("23:30", clock(-30)); assertEquals("00:00", clock(1440)); assertEquals("7 h 5 min", duration(425)); assertEquals("−0,4 °C", Metric.SKIN.withUnit(-.4))
        assertEquals("0,0", Metric.SKIN.text(0.01)); assertEquals("8.120", number(8120.0))
    }
    @Test fun morningWaitsForYouToBeUp() {
        val up = "2026-12-29T07:00:00+01:00"
        fun at(t: String) = Morning.ready(up, OffsetDateTime.parse("2026-12-29T$t:00+01:00"))
        assertFalse(at("07:05")); assertTrue(at("07:20")); assertFalse(at("13:00")); assertFalse(Morning.ready("", OffsetDateTime.now()))
    }
    @Test fun mergeKeepsHistoryAndWhatGoogleCouldNotGive() {
        val old = Book(listOf(Day("2026-12-01", 1), Day("2026-12-28", 5, rest = 50.0), Day("2026-12-29", 6)), listOf(Night("2026-12-28", 0, 400, asleep = 380)), fullAt = 9)
        val sync = Sync("2026-12-29", "2026-12-23", "", listOf(Day("2026-12-28", 7), Day("2026-12-29", 8)), missing = listOf("rest", "sleep"))
        val new = old.merge(sync, 100, false)
        assertEquals(listOf(Day("2026-12-01", 1), Day("2026-12-28", 7, rest = 50.0), Day("2026-12-29", 8)), new.days)
        assertEquals(1, new.nights.size); assertEquals(9, new.fullAt); assertEquals(100, new.syncedAt)
        assertTrue(old.merge(sync.copy(missing = emptyList()), 1, true).nights.isEmpty())
    }
    @Test fun versions() {
        assertTrue(Updater.isNewer("1.10.0", "1.9.3")); assertFalse(Updater.isNewer("1.0.0", "1.0.0")); assertFalse(Updater.isNewer("raro", "1.0.0"))
    }

    @Test fun theGoalHasItsMinute() {
        val steps = listOf(listOf(-60, 5000), listOf(480, 3000), listOf(495, 3000), listOf(1200, 1000))
        assertEquals(510, reached(steps, 7000, 6000)) // la víspera no cuenta
        assertNull(reached(steps, 5999, 6000)); assertNull(reached(steps, null, 6000)); assertNull(reached(emptyList(), 9000, 6000))
        assertEquals(1215, reached(steps, 9000, 8000)) // el total manda aunque los tramos se queden cortos
    }
    @Test fun theMapKnowsYourWeekdays() {
        // 29 de diciembre de 2026: martes. Los sábados, el doble; hoy a medias.
        val b = Book((0L..60).map { today.minusDays(it) }.map { Day(it.toString(), if (it == today) 10 else if (it.dayOfWeek.value == 6) 12000 else 6000) })
        val w = weeks(b, Metric.STEPS, today)!!
        assertEquals(1, w.from.dayOfWeek.value); assertEquals(WEEKS * 7, w.cells.size); assertEquals(10.0, w.cells[(WEEKS - 1) * 7 + 1]!!, 0.0); assertNull(w.cells.last())
        assertEquals("hoy no baja la media", 6000.0, w.means[1]!!, 0.0); assertEquals(12000.0, w.means[5]!!, 0.0)
        assertTrue(w.saying(Metric.STEPS)!!.startsWith("Los sábados son tus días más altos, con 12.000 de media"))
        assertNull(weeks(Book(b.days.take(10)), Metric.STEPS, today)); assertNull("sin variación no hay mapa", weeks(Book((0L..60).map { Day(today.minusDays(it).toString(), 5) }), Metric.STEPS, today))
    }
    @Test fun trendSmoothsAndSkipsWhereThereIsLittle() {
        assertEquals(listOf(2.0, 4.0, 4.0), trend(listOf(1.0, 3.0, 2.0, 7.0, 3.0), 1).subList(1, 4))
        assertEquals(listOf(null, null, null), trend(listOf(null, 5.0, null), 1))
    }
}
