package dev.javi.sismo

import dev.javi.sismo.data.*
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Test
import java.time.LocalDate
import kotlin.random.Random

class HabitsTest {
    private val today = LocalDate.of(2026, 12, 29) // martes
    private fun day(n: Long) = today.minusDays(n)
    private fun night(d: LocalDate, asleep: Int = 440, start: Int = 10) = Night(d.toString(), start, start + asleep + 20, asleep = asleep, stages = mapOf("DEEP" to 80, "LIGHT" to asleep - 80))

    @Test fun findsWhatIsReallyThereAndNothingElse() {
        val r = Random(3)
        // Beber sube el pulso en reposo unos 5 lpm; el café no hace nada.
        val drank = setOf(3L, 9, 15, 22, 30, 41, 50); val coffee = setOf(5L, 8, 12, 19, 27, 33, 44)
        val book = Book(
            (0L..60).map { Day(day(it).toString(), 8000 + r.nextInt(-900, 900), rest = 55.0 + r.nextDouble(-1.5, 1.5) + if (it + 1 in drank) 5 else 0, hrv = 50.0 + r.nextInt(-6, 7)) },
            (0L..60).map { night(day(it), 440 + r.nextInt(-25, 26), r.nextInt(5, 40)) },
        )
        val notes = drank.map { Note(day(it).toString(), 22 * 60, NoteKind.ALCOHOL) } + coffee.map { Note(day(it).toString(), 17 * 60, NoteKind.COFFEE) } + Note(day(60).toString(), 600, NoteKind.CALM)
        val found = findings(book, notes, 20_000, today)
        assertEquals(listOf("Tras beber alcohol, tu pulso en reposo es 5 lpm más alto."), found.map { it.text }); assertFalse(found[0].good)
        assertTrue(found[0].detail.startsWith("De media, en 7 noches"))
    }
    /** Con datos al azar no puede ver patrones: como mucho, uno de cada muchos intentos. */
    @Test fun noiseIsNotAPattern() {
        val lies = (1..60).sumOf { seed ->
            val r = Random(seed)
            val book = Book(
                (0L..89).map { Day(day(it).toString(), r.nextInt(3000, 13000), rest = 55 + r.nextDouble(-4.0, 4.0), hrv = 50 + r.nextDouble(-12.0, 12.0)) },
                (0L..89).map { night(day(it), r.nextInt(360, 500), r.nextInt(-60, 60)) },
            )
            findings(book, (1L..80).filter { r.nextInt(6) == 0 }.map { Note(day(it).toString(), 1300, NoteKind.entries[r.nextInt(6)]) }, 8000, today).size
        }
        assertTrue("$lies en 60 personas", lies <= 9)
    }
    @Test fun fewNotesSayHowManyAreMissing() {
        val notes = listOf(Note(day(1).toString(), 1300, NoteKind.ALCOHOL), Note(day(2).toString(), 1300, NoteKind.ALCOHOL), Note(day(2).toString(), 9 * 60, NoteKind.COFFEE))
        assertEquals(listOf(Learning(NoteKind.ALCOHOL, 2)), learning(notes)) // el café de la mañana no cuenta
    }
    @Test fun aLateNoteBelongsToTheNightItAffects() {
        assertEquals(LocalDate.of(2026, 12, 29), nightOf(Note("2026-12-28", 23 * 60, NoteKind.ALCOHOL))); assertEquals(LocalDate.of(2026, 12, 28), nightOf(Note("2026-12-28", 60, NoteKind.ALCOHOL)))
    }
    @Test fun notesOfTheEveFitInTheStrip() {
        val n = noteAt(today, -90, NoteKind.DINNER)
        assertEquals(Note("2026-12-28", 22 * 60 + 30, NoteKind.DINNER), n); assertEquals(listOf(-90 to n), marks(listOf(n), today)); assertEquals(listOf(1350 to n), marks(listOf(n), day(1)))
    }

    private fun signs(vararg last: Pair<Double, Double>) = Book((2L..31).map { Day(day(it).toString(), rest = 55.0 + it % 4, skin = (it % 5 - 2) / 10.0) } + last.mapIndexed { i, (rest, skin) -> Day(day(i.toLong()).toString(), rest = rest, skin = skin) })
    @Test fun strainNeedsTwoSignsAndTwoDays() {
        assertNotNull(strain(signs(63.0 to .9, 62.0 to .8), today))
        assertNull(strain(signs(63.0 to .9, 56.0 to .0), today)); assertNull(strain(signs(63.0 to .0, 62.0 to .0), today)); assertNull(strain(Book(), today))
    }

    @Test fun theWeekPicksOneThing() {
        val monday = LocalDate.of(2026, 12, 21); val days = (0L..6).map { monday.plusDays(it) }
        fun book(asleep: Int, zone: Int, start: (Int) -> Int = { 10 }) = Book(days.map { Day(it.toString(), 9000, zone = listOf(zone, 0, 0)) }, days.mapIndexed { i, d -> night(d, asleep, start(i)) })
        fun focus(b: Book) = week(b, monday, today, 8000).focus?.first
        assertEquals("Dormir un poco más", focus(book(380, 30))); assertEquals("Acostarte a una hora parecida", focus(book(450, 30) { it * 30 })); assertEquals("Subir pulsaciones", focus(book(450, 5))); assertEquals("Seguir igual", focus(book(450, 30)))
        assertNull(week(Book(), monday, today, 8000).focus); assertNull(Notices.weekText(week(Book(), monday, today, 8000)))
        assertTrue(week(book(380, 30), monday, today, 8000).focus!!.second.contains("45 min antes"))
        assertEquals(LocalDate.of(2026, 12, 28), monday(today))
    }

    @Test fun workoutsAreReadInside() {
        val w = Workout("2026-12-28", 600, 640, "RUNNING", minutes = 40, meters = 8000, pulse = 150)
        assertEquals("5:00 min/km", w.pace()); assertNull(w.copy(type = "WEIGHTS").pace())
        assertEquals(40, recovery(w, listOf(listOf(635, 150, 1, 1), listOf(645, 130, 1, 1), listOf(650, 110, 1, 1)))); assertNull(recovery(w, emptyList()))
    }
    @Test fun notesAreKept() = runBlocking {
        val vault = MemoryVault(); val repo = Repo(Api(httpClient(), vault, "http://localhost/"), vault); val n = Note("2026-12-29", 600, NoteKind.COFFEE)
        assertEquals(listOf(n), repo.note(n, true)); assertEquals(listOf(n), repo.note(n, true)); assertEquals(listOf(n), repo.notes()); assertTrue(repo.note(n, false).isEmpty())
    }
}
