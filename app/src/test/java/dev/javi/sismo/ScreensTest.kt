package dev.javi.sismo

import androidx.activity.ComponentActivity
import androidx.compose.runtime.mutableStateOf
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
        rule.onNodeWithText("Anotar a las", substring = true).performScrollTo().performClick(); rule.waitForIdle()
        rule.onNodeWithText("Café").performClick()
        assertEquals(NoteKind.COFFEE, written.single().kind); assertEquals(minute(), written.single().minute.toFloat(), 1f); assertEquals(Sample.today.toString(), written.single().date)
    }
    @Test fun anotherDayCanBeTracedUnderneath() {
        val asked = mutableListOf<LocalDate>()
        rule.setContent { Root(Sample.full(), object : Actions { override fun peek(dates: List<LocalDate>) { asked += dates } }, { _, _ -> }, clock = ::clockAt) }
        rule.waitForIdle(); rule.onNodeWithText("Calcar otro día").performClick(); rule.waitForIdle()
        assertEquals(listOf(Sample.today.minusDays(7)), asked); rule.onNodeWithText("calco: ", substring = true, useUnmergedTree = true).assertExists()
        rule.onRoot().captureRoboImage(File(System.getenv("SISMO_SHOTS") ?: "build/shots", "calco.png").path)
        rule.onNodeWithText("Quitar").performClick(); rule.waitForIdle(); rule.onNodeWithText("Calcar otro día").assertExists()
    }
    @Test fun aWorkoutOpensAndBackReturns() {
        rule.setContent { Root(Sample.state(yesterday), object : Actions {}, { _, _ -> }, clock = ::clockAt) }
        rule.waitForIdle(); rule.onAllNodesWithText("Pesas").onLast().performScrollTo().performClick(); rule.waitForIdle()
        rule.onNodeWithText("Frente a los anteriores").assertExists()
        rule.onNodeWithContentDescription("Volver").performClick(); rule.waitForIdle(); rule.onNodeWithText("Día").assertIsSelected()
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
    @Test fun postcards() {
        val s = Sample.full(); val now = java.time.LocalTime.of(17, 40)
        save("postal_dia", postcardImage(context, s, Card.Today(yesterday), now)!!); save("postal_noche", postcardImage(context, s, Card.Sleep(Sample.today), now)!!)
        save("postal_entreno", postcardImage(context, s, Card.Effort(Sample.book.workouts.last { it.type == "RUNNING" && it.date < Sample.today.toString() }), now)!!)
        assertNull(postcardImage(context, s, Card.Sleep(LocalDate.of(2020, 1, 1)), now))
    }
}
