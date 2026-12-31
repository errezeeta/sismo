package dev.javi.sismo

import androidx.activity.ComponentActivity
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import com.github.takahirom.roborazzi.captureRoboImage
import dev.javi.sismo.data.*
import dev.javi.sismo.ui.*
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.ParameterizedRobolectricTestRunner
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.File
import java.time.LocalDate

private val yesterday = Sample.today.minusDays(4)
private fun clockAt() = Sample.today.atTime(17, 40)

@RunWith(ParameterizedRobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "w393dp-h852dp-xhdpi", application = android.app.Application::class)
class ShotsTest(private val name: String, private val case: Case) {
    class Case(val state: State, val tab: Tab = Tab.DAY, val metric: Metric? = null, val sheet: String? = null, val down: Int = 0)
    @get:Rule val rule = createAndroidComposeRule<ComponentActivity>()

    @Test fun shot() {
        rule.setContent { Root(case.state, object : Actions {}, { _, _ -> }, case.tab, case.metric, case.sheet, ::clockAt) }
        rule.waitForIdle()
        repeat(case.down) { rule.onRoot().performTouchInput { swipeUp(startY = height * .85f, endY = height * .15f, durationMillis = 300) }; rule.waitForIdle() }
        rule.onRoot().captureRoboImage(File(System.getenv("SISMO_SHOTS") ?: "build/shots", "$name.png").path)
    }

    companion object {
        @JvmStatic @ParameterizedRobolectricTestRunner.Parameters(name = "{0}")
        fun cases(): List<Array<Any>> {
            val s = Sample.state(); val all = Sample.full(); val run = Sample.book.workouts.last { it.type == "RUNNING" && it.date < Sample.today.toString() }
            return listOf(
                "entrada" to Case(State(connected = false, look = Look.PAPER)), "dia" to Case(s), "dia_abajo" to Case(s, down = 1), "dia_oscuro" to Case(s.copy(look = Look.NIGHT)),
                "dia_deporte" to Case(Sample.state(yesterday)), "dia_vacio" to Case(State(connected = true, today = Sample.today, look = Look.PAPER)),
                "noche" to Case(s, Tab.NIGHT), "noche_abajo" to Case(s, Tab.NIGHT, down = 2), "todo" to Case(s, Tab.TREND), "todo_abajo" to Case(s, Tab.TREND, down = 1), "evolucion" to Case(s, Tab.TREND, Metric.STEPS), "evolucion_pulso" to Case(s, Tab.TREND, Metric.REST),
                "evolucion_oscuro" to Case(s.copy(look = Look.NIGHT), Tab.TREND, Metric.HRV), "ajustes" to Case(s, sheet = SETTINGS), "ajustes_abajo" to Case(s, sheet = SETTINGS, down = 1),
                "semana" to Case(all, sheet = WEEK), "semana_abajo" to Case(all, sheet = WEEK, down = 1), "hallazgos" to Case(all, sheet = FINDINGS),
                "entreno" to Case(all, sheet = sheetOf(run)), "entreno_abajo" to Case(all, sheet = sheetOf(run), down = 1), "notas" to Case(all),
                "objetivo" to Case(s.copy(goal = 5000, cheered = Sample.today.toString())), "cargando" to Case(State(connected = true, busy = true, today = Sample.today, look = Look.PAPER)), "cargando_noche" to Case(State(connected = true, busy = true, today = Sample.today, look = Look.PAPER), Tab.NIGHT),
                "evolucion_90" to Case(s, Tab.TREND, Metric.SLEEP), "mapa" to Case(s, Tab.TREND, Metric.STEPS, down = 1), "mapa_oscuro" to Case(s.copy(look = Look.NIGHT), Tab.TREND, Metric.HRV, down = 1), "dia_oscuro_abajo" to Case(s.copy(look = Look.NIGHT), down = 1), "todo_oscuro" to Case(s.copy(look = Look.NIGHT), Tab.TREND, down = 1),
                "caducado" to Case(s.copy(trouble = Trouble.EXPIRED)), "version" to Case(s.copy(release = Release("1.1.0", "", "", 1, ""))),
            ).map { arrayOf(it.first, it.second) }
        }
    }
}

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "w393dp-h852dp-xhdpi", application = android.app.Application::class)
class GestureTest {
    @get:Rule val rule = createAndroidComposeRule<ComponentActivity>()
    private val strip get() = rule.onNodeWithContentDescription("Tira del día", substring = true)
    private fun minute() = strip.fetchSemanticsNode().config[androidx.compose.ui.semantics.SemanticsProperties.ProgressBarRangeInfo].current

    @Test fun thePaperMovesWithTheFingerAndStopsAtNow() {
        rule.setContent { Root(Sample.state(), object : Actions {}, { _, _ -> }, clock = ::clockAt) }
        rule.waitForIdle()
        val now = minute(); assertTrue("$now", now > 1000)
        strip.performTouchInput { swipeRight(durationMillis = 250) }; rule.waitForIdle()
        val back = minute(); assertTrue("$back", back < now - 100)
        repeat(6) { strip.performTouchInput { swipeLeft(durationMillis = 100) }; rule.waitForIdle() }
        assertEquals(Sample.NOW.toFloat(), minute(), .5f)
    }
    /** La medianoche no es un borde: el papel sigue y la pantalla entera cambia de día con él. */
    @Test fun thePaperGoesOnIntoThePreviousDayAndBack() {
        val state = mutableStateOf(Sample.full()); val shown = mutableListOf<LocalDate>()
        rule.setContent { Root(state.value, object : Actions { override fun show(date: LocalDate) { shown += date; state.value = state.value.copy(date = date) } }, { _, _ -> }, clock = ::clockAt) }
        rule.waitForIdle(); val eve = Sample.today.minusDays(1)
        var n = 0
        while (state.value.date == Sample.today && n++ < 12) { strip.performTouchInput { swipeRight(durationMillis = 220) }; rule.waitForIdle() }
        assertEquals(eve, state.value.date); assertEquals(listOf(eve), shown); assertTrue("${minute()}", minute() in 500f..1439f)
        rule.onAllNodesWithText("Ayer")[0].assertExists()
        while (state.value.date != Sample.today && n++ < 24) { strip.performTouchInput { swipeLeft(durationMillis = 220) }; rule.waitForIdle() }
        assertEquals(listOf(eve, Sample.today), shown)
        // Y si el día se elige arriba, es el papel el que viaja, sin avisar de los días por los que pasa.
        state.value = state.value.copy(date = Sample.today.minusDays(3)); rule.waitForIdle()
        assertEquals(2, shown.size); assertEquals(1440f, strip.fetchSemanticsNode().config[androidx.compose.ui.semantics.SemanticsProperties.ProgressBarRangeInfo].range.endInclusive, 1f)
    }
    @Test fun theNeedleGetsOutOfTheWayWhileMoving() {
        val state = mutableStateOf(Sample.full())
        rule.setContent { Root(state.value, object : Actions { override fun show(date: LocalDate) { state.value = state.value.copy(date = date) } }, { _, _ -> }, clock = ::clockAt) }
        rule.waitForIdle(); rule.mainClock.autoAdvance = false
        strip.performTouchInput { down(center.copy(x = 80f)); repeat(8) { moveBy(androidx.compose.ui.geometry.Offset(70f, 0f)) } }; rule.mainClock.advanceTimeBy(300); shoot("aguja_1")
        strip.performTouchInput { up() }; rule.mainClock.autoAdvance = true; rule.waitForIdle()
        strip.performSemanticsAction(androidx.compose.ui.semantics.SemanticsActions.SetProgress) { it(25f) }; rule.waitForIdle(); rule.mainClock.autoAdvance = false
        strip.performTouchInput { down(center); repeat(5) { moveBy(androidx.compose.ui.geometry.Offset(40f, 0f)) } }
        rule.mainClock.advanceTimeBy(130); shoot("aguja_2"); rule.mainClock.advanceTimeBy(120); shoot("aguja_3"); rule.mainClock.advanceTimeBy(700); shoot("aguja_4")
    }
    @Test fun aLateBandSaysSoAndOffersToSync() {
        var asked = 0; val s = Sample.full()
        rule.setContent { Root(s.copy(inside = s.inside + (Sample.today.toString() to Sample.inside(Sample.today, Sample.NOW - 25))), object : Actions { override fun band() { asked++ } }, { _, _ -> }, clock = ::clockAt) }
        rule.waitForIdle(); shoot("retraso"); rule.onNodeWithText("hasta las 17:15", substring = true).assertExists()
        rule.onNodeWithText("Sincronizar").reach().performClick(); assertEquals(1, asked)
    }
    /** El punto va por la misma curva que se dibuja: pasa cerca de cada lectura y sin saltos. */
    @Test fun theDotRidesTheLine() {
        val t = Trace(Sample.inside(yesterday), null, emptyList(), null)
        val way = (100..600).map { t.glide(it.toFloat())!! }
        way.zipWithNext { a, b -> assertTrue("$a $b", kotlin.math.abs(a - b) < 4f) }
        t.pulse.filter { it[0] in 100..600 }.forEach { assertEquals(it[1].toFloat(), t.glide(it[0] + 2f)!!, 4f) }
        assertNull(t.glide(718f)) // sin pulsera no hay punto
    }
    @Test fun newDataDoesNotMoveThePaperYouAreReading() {
        val state = mutableStateOf(Sample.state())
        rule.setContent { Root(state.value, object : Actions {}, { _, _ -> }, clock = ::clockAt) }
        rule.waitForIdle(); strip.performTouchInput { swipeRight(durationMillis = 250) }; rule.waitForIdle()
        val at = minute()
        state.value = state.value.copy(inside = mapOf(Sample.today.toString() to Sample.inside(Sample.today, Sample.NOW - 20))); rule.waitForIdle()
        assertEquals(at, minute(), .5f)
    }
    @Test fun metricOpensItsEvolutionAndADayCanBeOpenedFromTheChart() {
        var shown: LocalDate? = null
        rule.setContent { Root(Sample.state(), object : Actions { override fun show(date: LocalDate) { shown = date } }, { _, _ -> }, clock = ::clockAt) }
        rule.onRoot().performTouchInput { swipeUp(startY = height * .9f, endY = height * .5f, durationMillis = 400) }; rule.waitForIdle()
        rule.onNodeWithText("Distancia").performClick(); rule.waitForIdle()
        rule.onNodeWithContentDescription("Distancia, 30 días", substring = true).performTouchInput { click(center) }; rule.waitForIdle()
        rule.onNodeWithText("Ver el día").performScrollTo().performClick()
        assertNotNull(shown); assertTrue(shown!! < Sample.today)
    }
    /** Lo que queda al final de la hoja puede estar detrás de las pestañas: se sube un poco. */
    private fun SemanticsNodeInteraction.reach(): SemanticsNodeInteraction { performScrollTo(); rule.onRoot().performTouchInput { swipeUp(startY = height * .62f, endY = height * .42f, durationMillis = 700) }; rule.waitForIdle(); return this }
    @Test fun theStepsAreOnARuler() {
        rule.setContent { Root(Sample.state(), object : Actions {}, { _, _ -> }, clock = ::clockAt) }
        rule.waitForIdle(); rule.onNodeWithText("faltan 1.158", substring = true).reach(); shoot("regla"); rule.onNodeWithText("faltan 1.158", substring = true).performClick(); rule.waitForIdle()
        rule.onNode(hasText("Pasos") and isSelected()).assertExists()
    }
    @Test fun theWeekTakesYouToAnyOfItsDays() {
        var shown: LocalDate? = null
        rule.setContent { Root(Sample.state(), object : Actions { override fun show(date: LocalDate) { shown = date } }, { _, _ -> }, clock = ::clockAt) }
        rule.waitForIdle(); rule.onNodeWithContentDescription(longDate(Sample.today), substring = true).assertIsSelected()
        rule.onNodeWithContentDescription(longDate(Sample.today.minusDays(6)), substring = true).assertExists(); rule.onNodeWithContentDescription(longDate(Sample.today.minusDays(7)), substring = true).assertDoesNotExist()
        rule.onNodeWithContentDescription(longDate(Sample.today.minusDays(1)), substring = true).performClick(); assertEquals(Sample.today.minusDays(1), shown)
    }
    @Test fun theMapOpensADayAndThePeriodIsKept() {
        var shown: LocalDate? = null; var kept = 0
        rule.setContent { Root(Sample.state().copy(days = 7), object : Actions { override fun show(date: LocalDate) { shown = date }; override fun days(days: Int) { kept = days } }, { _, _ -> }, Tab.TREND, Metric.STEPS, clock = ::clockAt) }
        rule.waitForIdle(); rule.onNodeWithText("7 días").assertIsSelected()
        rule.onNodeWithText("90 días").performClick(); assertEquals(90, kept)
        rule.onNodeWithContentDescription("Pasos de $WEEKS semanas", substring = true).performScrollTo().performTouchInput { click(center) }; rule.waitForIdle(); shoot("mapa_casilla")
        rule.onNodeWithText("Abrir").reach().performClick(); assertTrue(shown!! in Sample.today.minusDays(70)..Sample.today.minusDays(20))
    }
    @Test fun aNoticeNeverCoversTheConnectButton() {
        val state = dev.javi.sismo.State(connected = false, message = "No se ha podido terminar la conexión.")
        rule.setContent { Root(state, object : Actions {}, { _, _ -> }, Tab.DAY, Metric.STEPS, clock = ::clockAt) }
        rule.waitForIdle()
        val notice = rule.onNodeWithText("No se ha podido", substring = true).getUnclippedBoundsInRoot()
        val button = rule.onNodeWithText("Conectar con Google").getUnclippedBoundsInRoot()
        assertTrue(notice.bottom < button.top)
    }
    @Test fun theChosenMetricIsInSight() {
        rule.setContent { Root(Sample.state(), object : Actions {}, { _, _ -> }, Tab.TREND, Metric.VO2, clock = ::clockAt) }
        rule.waitForIdle(); rule.onNode(hasText("VO₂ máx.") and isSelected()).assertIsDisplayed()
    }
    @Test fun swipingTurnsTheSheetAndTheTabTakesYouBack() {
        rule.setContent { Root(Sample.state(), object : Actions {}, { _, _ -> }, clock = ::clockAt) }
        rule.waitForIdle()
        rule.onRoot().performTouchInput { swipe(androidx.compose.ui.geometry.Offset(width * .9f, 130f), androidx.compose.ui.geometry.Offset(width * .1f, 130f), 200) }; rule.waitForIdle()
        rule.onNodeWithText("Noche").assertIsSelected()
        rule.onNodeWithText("Día").performClick(); rule.waitForIdle(); rule.onNodeWithText("Día").assertIsSelected()
    }
    @Test fun theSheetNextDoorDoesNotDragYouAway() {
        rule.setContent { Root(Sample.state(), object : Actions {}, { _, _ -> }, Tab.NIGHT, Metric.VO2, clock = ::clockAt) }
        rule.waitForIdle(); rule.onNodeWithText("Noche").assertIsSelected(); rule.onNodeWithText("Mientras dormías").assertExists()
    }
    @Test fun aMomentTakesThePaperThere() {
        rule.setContent { Root(Sample.state(), object : Actions {}, { _, _ -> }, clock = ::clockAt) }
        rule.waitForIdle(); val before = minute()
        rule.onNodeWithText("Despertar").performScrollTo().performClick(); rule.waitForIdle()
        assertEquals(Sample.book.night(Sample.today.toString())!!.end.toFloat(), minute(), 1f); assertTrue(minute() < before)
    }
    @Test fun twoFingersShowMoreOfTheDayWithoutLosingTheHour() {
        rule.setContent { Root(Sample.state(), object : Actions {}, { _, _ -> }, clock = ::clockAt) }
        rule.waitForIdle(); val before = minute()
        strip.performTouchInput { pinch(center.copy(x = 60f), center.copy(x = center.x - 30f), center.copy(x = width - 60f), center.copy(x = center.x + 30f)) }; rule.waitForIdle()
        assertEquals(before, minute(), 25f)
        rule.onNodeWithText("Día").assertIsSelected()
    }
    @Test fun aNoteIsWrittenAtTheNeedle() {
        val written = mutableListOf<Note>()
        rule.setContent { Root(Sample.state(), object : Actions { override fun note(note: Note) { written += note } }, { _, _ -> }, clock = ::clockAt) }
        rule.waitForIdle()
        rule.onNodeWithText("Anotar a las", substring = true).reach().performClick(); rule.waitForIdle()
        rule.onNodeWithText("Café").performClick()
        assertEquals(NoteKind.COFFEE, written.single().kind); assertEquals(minute(), written.single().minute.toFloat(), 1f); assertEquals(Sample.today.toString(), written.single().date)
    }
    @Test fun anotherDayCanBeTracedUnderneath() {
        val asked = mutableListOf<LocalDate>()
        rule.setContent { Root(Sample.full(), object : Actions { override fun peek(dates: List<LocalDate>) { asked += dates } }, { _, _ -> }, clock = ::clockAt) }
        rule.waitForIdle(); rule.onNodeWithText("Calcar otro día").reach().performClick(); rule.waitForIdle()
        assertTrue(Sample.today.minusDays(7) in asked); rule.onNodeWithText("calco: ", substring = true, useUnmergedTree = true).assertExists()
        rule.onRoot().captureRoboImage(File(System.getenv("SISMO_SHOTS") ?: "build/shots", "calco.png").path)
        rule.onNodeWithText("Quitar").performClick(); rule.waitForIdle(); rule.onNodeWithText("Calcar otro día").assertExists()
    }
    @Test fun aWorkoutOpensAndBackReturns() {
        rule.setContent { Root(Sample.state(yesterday), object : Actions {}, { _, _ -> }, clock = ::clockAt) }
        rule.waitForIdle(); rule.onAllNodesWithText("Pesas").onLast().reach().performClick(); rule.waitForIdle()
        rule.onNodeWithText("Frente a los anteriores").assertExists()
        rule.onNodeWithContentDescription("Volver").performClick(); rule.waitForIdle(); rule.onNodeWithText("Día").assertIsSelected()
    }
    private fun shoot(name: String) = rule.onRoot().captureRoboImage(File(System.getenv("SISMO_SHOTS") ?: "build/shots", "$name.png").path)
    @Test fun pullingTightensTheLineAndItCalmsDownWhenDone() {
        val state = mutableStateOf(Sample.state()); var asked = 0
        rule.setContent { Root(state.value, object : Actions { override fun refresh() { asked++; state.value = state.value.copy(busy = true) } }, { _, _ -> }, clock = ::clockAt) }
        rule.waitForIdle(); val home = rule.onAllNodesWithText("Hoy")[0].getUnclippedBoundsInRoot().top
        rule.mainClock.autoAdvance = false
        rule.onRoot().performTouchInput { down(androidx.compose.ui.geometry.Offset(width / 2f, 230f)); repeat(12) { moveBy(androidx.compose.ui.geometry.Offset(0f, 30f)) } }
        rule.mainClock.advanceTimeBy(100); shoot("recarga_1"); assertEquals(0, asked)
        rule.onRoot().performTouchInput { up() }
        rule.mainClock.advanceTimeBy(120); shoot("recarga_2"); assertEquals(1, asked)
        if (System.getenv("SISMO_FRAMES") != null) repeat(60) { rule.mainClock.advanceTimeByFrame(); shoot("f_%02d".format(it)) } else rule.mainClock.advanceTimeBy(1500)
        shoot("recarga_3"); assertTrue(rule.onAllNodesWithText("Hoy")[0].getUnclippedBoundsInRoot().top > home)
        state.value = state.value.copy(busy = false)
        rule.mainClock.advanceTimeBy(1900); shoot("recarga_4")
        if (System.getenv("SISMO_FRAMES") != null) repeat(90) { rule.mainClock.advanceTimeByFrame(); shoot("g_%02d".format(it)) }
        rule.mainClock.advanceTimeBy(3000); assertEquals(home.value, rule.onAllNodesWithText("Hoy")[0].getUnclippedBoundsInRoot().top.value, 1f)
    }
    /** A 60 fotogramas por segundo la aguja no puede saltarse la punta del latido. */
    @Test fun theNeedleClimbsTheBeatInSeveralFrames() {
        val step = PACE / 60
        assertTrue((0..2000).maxOf { val u = it / 2000f * (1 - step); kotlin.math.abs(ecg(u + step) - ecg(u)) } < .34f)
        assertEquals(0f, ecg(0f), .01f); assertEquals(0f, ecg(1f), .01f)
    }
    @Test fun updatingOnItsOwnMovesNothing() {
        val state = mutableStateOf(Sample.state())
        rule.setContent { Root(state.value, object : Actions {}, { _, _ -> }, clock = ::clockAt) }
        rule.waitForIdle(); val home = rule.onAllNodesWithText("Hoy")[0].getUnclippedBoundsInRoot().top
        rule.mainClock.autoAdvance = false; state.value = state.value.copy(busy = true); rule.waitForIdle(); rule.mainClock.advanceTimeBy(900); shoot("recarga_sola")
        assertEquals(home, rule.onAllNodesWithText("Hoy")[0].getUnclippedBoundsInRoot().top)
    }
    @Test fun theGoalIsStampedOnceAndThePaperComesBack() {
        val state = mutableStateOf(Sample.state()); var cheers = 0
        rule.setContent { Root(state.value, object : Actions { override fun cheered(date: LocalDate) { cheers++; state.value = state.value.copy(cheered = date.toString()) } }, { _, _ -> }, clock = ::clockAt) }
        rule.waitForIdle(); val before = minute(); assertEquals(0, cheers)
        state.value = state.value.copy(goal = 3000); rule.waitForIdle()
        rule.mainClock.advanceTimeBy(2700); shoot("sello"); rule.mainClock.advanceTimeBy(4000); rule.waitForIdle()
        assertEquals(1, cheers); assertEquals(before, minute(), 1f); rule.onNodeWithText("Objetivo").assertExists()
        state.value = state.value.copy(book = state.value.book.copy(syncedAt = 9)); rule.mainClock.advanceTimeBy(6000); rule.waitForIdle(); assertEquals(1, cheers)
    }
    @Test fun theNightIsReadWithTheFingerAndOnePhaseCanBeLit() {
        rule.setContent { Root(Sample.state(), object : Actions {}, { _, _ -> }, Tab.NIGHT, clock = ::clockAt) }
        rule.waitForIdle(); val land = rule.onNodeWithContentDescription("Fases del sueño", substring = true)
        land.performTouchInput { down(center); moveBy(androidx.compose.ui.geometry.Offset(60f, 0f)); moveBy(androidx.compose.ui.geometry.Offset(30f, 0f)); up() }; rule.waitForIdle()
        assertTrue(land.fetchSemanticsNode().config[androidx.compose.ui.semantics.SemanticsProperties.StateDescription].contains("lpm")); rule.onNodeWithText("Noche").assertIsSelected()
        shoot("noche_dedo")
        rule.onNodeWithText("Profundo").performClick(); rule.waitForIdle(); rule.onNodeWithText("Profundo").assertIsSelected(); shoot("noche_fase")
        rule.onNodeWithText("Profundo").performClick(); rule.waitForIdle(); rule.onNodeWithText("Profundo").assertIsNotSelected()
    }
    @Test fun expiredPermissionIsOneTapAway() {
        var asked = 0
        rule.setContent { Root(Sample.state().copy(trouble = Trouble.EXPIRED), object : Actions { override fun connect(battery: Boolean) { asked++ } }, { _, _ -> }, clock = ::clockAt) }
        rule.onNodeWithText("Conectar").performClick(); assertEquals(1, asked)
    }
}

/** Lo que se dibuja fuera de la pantalla: el widget y las imágenes para compartir. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "w393dp-h852dp-xhdpi", application = android.app.Application::class)
class PictureTest {
    private val context get() = org.robolectric.RuntimeEnvironment.getApplication()
    private fun save(name: String, b: android.graphics.Bitmap) {
        assertTrue((0 until b.width step 7).flatMap { x -> (0 until b.height step 7).map { y -> b.getPixel(x, y) } }.toSet().size > 8)
        File(System.getenv("SISMO_SHOTS") ?: "build/shots").apply { mkdirs() }.resolve("$name.png").outputStream().use { b.compress(android.graphics.Bitmap.CompressFormat.PNG, 100, it) }
    }
    @Test fun widgetFitsEverySize() {
        val s = Sample.state(); val t = Trace(s.inside.getValue(Sample.today.toString()), s.book.night(Sample.today.toString()), emptyList(), Sample.NOW)
        for ((w, h) in listOf(360 to 130, 160 to 130, 360 to 70, 360 to 260, 40 to 40)) save("widget_${w}x$h", picture(context, w * 2, h * 2, androidx.compose.ui.unit.Density(2f)) { widget(it, if (h == 260) Carbon else Paper, t, s.book, Sample.today, true) })
        save("widget_vacio", picture(context, 720, 260, androidx.compose.ui.unit.Density(2f)) { widget(it, Paper, Trace(Inside("x"), null, emptyList(), 600), Book(), Sample.today, false) })
    }
    /** El papel cambia con la hora, pero siempre se lee. */
    @Test fun lightNeverHurtsReading() {
        fun lum(c: androidx.compose.ui.graphics.Color): Float = with(androidx.compose.ui.graphics.Color(c.value)) { luminance() }
        for (ink in listOf(Paper, Carbon)) for (m in 0..1439 step 10) for (text in listOf(ink.ink, ink.soft, ink.pen)) {
            val a = lum(ink.light(m)); val b = lum(text); val ratio = (maxOf(a, b) + .05f) / (minOf(a, b) + .05f); assertTrue("$m $ratio", ratio >= 4.5f)
        }
        assertEquals(Paper.paper, Paper.light(13 * 60)); assertNotEquals(Paper.paper, Paper.light(20 * 60))
    }
    @Test fun hours() {
        val s = Sample.state()
        save("horas", picture(context, 1200, 300, androidx.compose.ui.unit.Density(2f)) { for (h in 0..23) for ((j, ink) in listOf(Paper, Carbon).withIndex()) drawRect(ink.light(h * 60 + 30), androidx.compose.ui.geometry.Offset(h * 50f, j * 150f), androidx.compose.ui.geometry.Size(50f, 150f)) })
        assertNotNull(s)
    }
    @Test fun postcards() {
        val s = Sample.full(); val now = java.time.LocalTime.of(17, 40)
        save("postal_dia", postcardImage(context, s, Card.Today(yesterday), now)!!); save("postal_noche", postcardImage(context, s, Card.Sleep(Sample.today), now)!!)
        save("postal_entreno", postcardImage(context, s, Card.Effort(Sample.book.workouts.last { it.type == "RUNNING" && it.date < Sample.today.toString() }), now)!!)
        assertNull(postcardImage(context, s, Card.Sleep(LocalDate.of(2020, 1, 1)), now))
    }
}
