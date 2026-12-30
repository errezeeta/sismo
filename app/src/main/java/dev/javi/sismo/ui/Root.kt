@file:OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class)
package dev.javi.sismo.ui

import android.app.Activity
import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.*
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material3.*
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.material3.pulltorefresh.rememberPullToRefreshState
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.PathMeasure
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.semantics.*
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.core.view.WindowCompat
import dev.javi.sismo.*
import dev.javi.sismo.State
import dev.javi.sismo.data.Trouble
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlin.math.abs
import java.time.*
import java.time.format.DateTimeFormatter

enum class Tab(val label: String) { DAY("Día"), NIGHT("Noche"), TREND("Evolución") }

/** Hojas que se abren encima de las tres de siempre. */
const val SETTINGS = "ajustes"
const val WEEK = "semana"
const val FINDINGS = "hallazgos"
fun sheetOf(w: dev.javi.sismo.data.Workout) = "entreno ${w.date} ${w.start}"

@Composable
fun Root(state: State, actions: Actions, onAlert: (Alert, Boolean) -> Unit, first: Tab = Tab.DAY, metric0: Metric? = null, sheet0: String? = null, clock: () -> LocalDateTime = LocalDateTime::now) {
    val pager = rememberPagerState(first.ordinal) { Tab.entries.size }
    val tab = Tab.entries[pager.targetPage]
    val scope = rememberCoroutineScope()
    var metric by rememberSaveable { mutableStateOf(metric0) }
    // De qué hoja se llegó a una medida, para volver a ella.
    var origin by rememberSaveable { mutableStateOf<Tab?>(null) }
    var days by rememberSaveable { mutableIntStateOf(state.days) }
    var sheet by rememberSaveable { mutableStateOf(sheet0) }
    val scrolls = Tab.entries.map { rememberScrollState() }
    fun go(to: Tab) = scope.launch { pager.animateScrollToPage(to.ordinal, animationSpec = spring(dampingRatio = 1f, stiffness = 380f)) }
    fun open(m: Metric, from: Tab) { metric = m; origin = from; scope.launch { scrolls[Tab.TREND.ordinal].scrollTo(0) }; go(Tab.TREND) }

    val dark = when (state.look) { Look.AUTO -> isSystemInDarkTheme(); Look.PAPER -> false; Look.NIGHT -> true }
    val sheets = state.connected == true && sheet == null
    // La noche se imprime siempre en papel oscuro.
    val night = dark || sheets && tab == Tab.NIGHT
    val view = LocalView.current
    LaunchedEffect(night) {
        (view.context as? Activity)?.window?.let { w -> WindowCompat.getInsetsController(w, view).run { isAppearanceLightStatusBars = !night; isAppearanceLightNavigationBars = !night } }
    }
    val now by produceState(clock()) { while (true) { delay(60_000); value = clock() } }
    val bar = WindowInsets.statusBars.union(WindowInsets.displayCutout).asPaddingValues().calculateTopPadding()
    Inked(night) {
        val ink = LocalInk.current
        val snack = remember { SnackbarHostState() }
        LaunchedEffect(state.message) { state.message?.let { snack.showSnackbar(it); actions.read() } }
        Box(Modifier.fillMaxSize().background(ink.paper)) {
            when {
                state.connected == null -> Unit
                state.connected == false -> Welcome(actions)
                sheet != null -> {
                    val close = { sheet = null }
                    BackHandler(onBack = close)
                    fun day(d: LocalDate) { actions.show(d); sheet = null; go(Tab.DAY) }
                    AnimatedContent(sheet, transitionSpec = { fadeIn(tween(200)) togetherWith fadeOut(tween(90)) }, label = "hoja") { open ->
                        // La hoja sube desde abajo, como si la sacaras del montón.
                        val up = remember { Animatable(1f) }
                        LaunchedEffect(Unit) { up.animateTo(0f, tween(320, easing = CubicBezierEasing(.2f, .8f, .2f, 1f))) }
                        Box(Modifier.graphicsLayer { translationY = 56.dp.toPx() * up.value; alpha = 1 - up.value }) { when (open) {
                            null -> Unit
                            SETTINGS -> SettingsScreen(state, actions, onAlert, now, bar, close)
                            WEEK -> WeekScreen(state, actions, now.toLocalTime(), bar, close, ::day)
                            FINDINGS -> FindingsScreen(state, bar, close)
                            else -> {
                                val w = state.book.workouts.firstOrNull { sheetOf(it) == open }
                                if (w == null) LaunchedEffect(open) { sheet = null } else key(open) { WorkoutScreen(state, w, actions, bar, close) { sheet = sheetOf(it) } }
                            }
                        } }
                    }
                }
                else -> {
                    BackHandler(tab != Tab.DAY) {
                        if (tab == Tab.TREND && metric != null && origin == null) metric = null else { go(origin.takeIf { tab == Tab.TREND } ?: Tab.DAY); origin = null }
                    }
                    val notice = state.trouble != null || state.release != null
                    Column {
                        if (notice) Notice(state, actions, bar)
                        // Tres hojas una al lado de la otra: de la clara a la oscura se pasa arrastrando.
                        HorizontalPager(pager, Modifier.weight(1f), beyondViewportPageCount = 1, key = { it }) { page ->
                            val t = Tab.entries[page]; val top = if (notice) 0.dp else bar; val scroll = scrolls[page]
                            CompositionLocalProvider(LocalSeen provides (pager.currentPage == page)) {
                                Inked(dark || t == Tab.NIGHT) {
                                    val pull = rememberPullToRefreshState()
                                    // Solo se abre hueco cuando tiras tú; si se actualiza sola, basta un hilo.
                                    var pulled by remember { mutableStateOf(false) }
                                    PullToRefreshBox(
                                        pulled, { pulled = true; actions.refresh() }, Modifier.fillMaxSize().background(if (t == Tab.DAY && state.date == state.today) LocalInk.current.light(now.hour * 60 + now.minute) else LocalInk.current.paper), pull,
                                        indicator = { Refreshing(pulled, state.busy && (pulled || !state.first), state.trouble != null, fresh(state), { pull.distanceFraction }, Modifier.align(Alignment.TopCenter).padding(top = top)) { pulled = false } },
                                    ) {
                                        Box(Modifier.graphicsLayer { translationY = SLACK.toPx() * pull.distanceFraction.coerceIn(0f, 1.15f) }) {
                                        when (t) {
                                            Tab.DAY -> DayScreen(state, actions, now.toLocalTime(), scroll, top, { sheet = SETTINGS }, { sheet = sheetOf(it) }) { open(it, t) }
                                            Tab.NIGHT -> NightScreen(state, actions, scroll, top) { open(it, t) }
                                            Tab.TREND -> TrendScreen(state, metric, { metric = it; origin = null }, days, { days = it; actions.days(it) }, scroll, top, { sheet = it }) { actions.show(it); go(if (metric == Metric.SLEEP) Tab.NIGHT else Tab.DAY) }
                                        }
                                        }
                                    }
                                }
                            }
                        }
                    }
                    Tabs(tab, { pager.currentPage + pager.currentPageOffsetFraction }, dark, Modifier.align(Alignment.BottomCenter)) { t ->
                        if (t != tab) { if (t == Tab.TREND) origin = null; go(t) }
                        // En la que ya estás: primero sale de la medida y luego vuelve arriba.
                        else if (t == Tab.TREND && metric != null) { metric = null; origin = null }
                        else scope.launch { scrolls[t.ordinal].animateScrollTo(0) }
                    }
                }
            }
            // Con pestañas, justo encima de ellas; sin ellas, arriba, para no tapar los botones.
            SnackbarHost(snack, if (sheets) Modifier.align(Alignment.BottomCenter).navigationBarsPadding().padding(bottom = 76.dp) else Modifier.align(Alignment.TopCenter).statusBarsPadding()) {
                Box(Modifier.padding(16.dp).fillMaxWidth().background(ink.ink, androidx.compose.foundation.shape.RoundedCornerShape(NIB * 2)).padding(16.dp)) { Say(it.visuals.message, Type.body, ink.paper) }
            }
        }
    }
}

/** Qué se dice al terminar de actualizar: hasta cuándo hay datos, que es lo que se quería saber. */
private fun fresh(s: State): String = when {
    s.trouble != null -> "Sin datos nuevos"
    else -> s.inside[s.today.toString()]?.pulse?.lastOrNull()?.let { "Hasta las ${clock(it[0] + 5)}" } ?: "Al día"
}

/** Una sola línea de tinta: donde estás, el trazo sube y hace el pulso de calibración. */
@Composable
private fun Tabs(tab: Tab, at: () -> Float, dark: Boolean, modifier: Modifier, onTab: (Tab) -> Unit) {
    val haptic = LocalHapticFeedback.current
    var before by remember { mutableStateOf(tab) }
    LaunchedEffect(tab) { if (tab != before) { before = tab; haptic.performHapticFeedback(HapticFeedbackType.SegmentTick) } }
    // La barra vira con la hoja que va entrando, sin saltos.
    fun shade(a: Ink.() -> Color): Color = lerp(Paper.a(), Carbon.a(), if (dark) 1f else (1 - abs(at() - Tab.NIGHT.ordinal)).coerceIn(0f, 1f))
    Box(modifier.fillMaxWidth()) {
        Canvas(Modifier.matchParentSize()) {
            val low = 34.dp.toPx(); val high = 18.dp.toPx(); val in0 = 14.dp.toPx(); val w = size.width / Tab.entries.size
            val paper = shade { paper }
            // El papel se funde con lo que hay detrás.
            drawRect(Brush.verticalGradient(listOf(paper.copy(alpha = 0f), paper), 0f, high), size = Size(size.width, high)); drawRect(paper, Offset(0f, high - 1))
            val a = w * at() + in0; val b = w * (at() + 1) - in0
            drawPath(Path().apply { moveTo(0f, low); lineTo(a, low); lineTo(a, high); lineTo(b, high); lineTo(b, low); lineTo(size.width, low) }, shade { ink }, style = trace(2.dp.toPx()))
        }
        Row(Modifier.navigationBarsPadding().padding(top = 14.dp).fillMaxWidth().height(62.dp)) {
            Tab.entries.forEach { t ->
                Box(
                    Modifier.weight(1f).fillMaxHeight().clickable(remember { androidx.compose.foundation.interaction.MutableInteractionSource() }, null, role = Role.Tab) {
                        onTab(t)
                    }.semantics { selected = t == tab }.padding(top = 12.dp),
                    Alignment.Center,
                ) { Say(t.label, if (t == tab) Type.strong else Type.body, if (t == tab) shade { ink } else shade { soft }) }
            }
        }
    }
}

/** Qué falla y qué puedes hacer. Los datos guardados siguen a la vista. */
@Composable
private fun Notice(state: State, actions: Actions, top: Dp) {
    val ink = LocalInk.current
    val t = state.trouble
    val release = state.release
    if (t == null && release == null) return
    Row(Modifier.fillMaxWidth().background(ink.fine).padding(top = top).padding(start = EDGE, end = 10.dp, top = 8.dp, bottom = 8.dp).semantics { liveRegion = LiveRegionMode.Polite }, verticalAlignment = Alignment.CenterVertically) {
        if (t != null) {
            Column(Modifier.weight(1f).padding(end = 10.dp)) {
                Say(t.text, Type.strong)
                if (state.book.syncedAt > 0) Say("Ves lo guardado ${ago(state.book.syncedAt)}.", Type.body, ink.soft)
            }
            Action(if (t.reconnect) "Conectar" else "Reintentar", { if (t.reconnect) actions.connect() else actions.refresh() })
        } else if (release != null) {
            Say(state.progress?.let { "Descargando… ${(it * 100).toInt()} %" } ?: "Versión ${release.version} lista", Type.strong, modifier = Modifier.weight(1f))
            if (state.progress == null) Action("Actualizar", actions::update)
        }
    }
}

fun ago(millis: Long, now: Long = System.currentTimeMillis()): String {
    val minutes = (now - millis) / 60_000
    return when {
        minutes < 1 -> "ahora mismo"
        minutes < 60 -> "hace $minutes min"
        minutes < 24 * 60 -> "hace ${minutes / 60} h"
        else -> "el " + Instant.ofEpochMilli(millis).atZone(ZoneId.systemDefault()).format(DateTimeFormatter.ofPattern("d MMM, HH:mm", ES))
    }
}

// --- Entrada ---------------------------------------------------------------------

@Composable
private fun Welcome(actions: Actions) {
    val ink = LocalInk.current
    val drawn = remember { Animatable(0f) }
    LaunchedEffect(Unit) { drawn.animateTo(1f, tween(1700, 200, CubicBezierEasing(.3f, 0f, .2f, 1f))) }
    Column(Modifier.fillMaxSize().navigationBarsPadding(), Arrangement.SpaceBetween) {
        Canvas(Modifier.fillMaxWidth().weight(1f).clearAndSetSemantics {}) {
            grid(ink)
            val u = size.width / 100; val y = size.height * .62f
            val line = Path().apply {
                moveTo(0f, y); lineTo(14 * u, y); lineTo(14 * u, y - 26 * u); lineTo(30 * u, y - 26 * u); lineTo(30 * u, y); lineTo(44 * u, y)
                lineTo(50 * u, y - 7 * u); lineTo(55 * u, y); lineTo(59 * u, y); lineTo(63 * u, y - 52 * u); lineTo(69 * u, y + 18 * u); lineTo(73 * u, y); lineTo(84 * u, y)
            }
            val m = PathMeasure().apply { setPath(line, false) }
            val part = Path()
            m.getSegment(0f, m.length * drawn.value, part, true)
            drawPath(part, ink.ink, style = trace(5.dp.toPx()))
            val tip = m.getPosition(m.length * drawn.value.coerceAtLeast(.001f))
            if (tip != Offset.Unspecified) drawCircle(ink.pen, 9.dp.toPx(), tip)
        }
        Column(Modifier.padding(EDGE).padding(bottom = 12.dp)) {
            Say("Sismo", Type.hero, modifier = Modifier.semantics { heading() })
            Say("El sismógrafo de tu cuerpo. Lo que mide tu Fitbit Air, escrito en una tira que recorres con el dedo.", Type.lead, modifier = Modifier.padding(top = 8.dp, bottom = 22.dp))
            Action("Conectar con Google", { actions.connect() }, Modifier.fillMaxWidth())
            Say("Entra con la cuenta que usas en Fitbit y deja marcadas todas las casillas. Sismo solo lee.", color = ink.soft, modifier = Modifier.padding(top = 12.dp))
        }
    }
}

// --- Ajustes ----------------------------------------------------------------------

@Composable
private fun SettingsScreen(state: State, actions: Actions, onAlert: (Alert, Boolean) -> Unit, now: LocalDateTime, top: Dp, onBack: () -> Unit) = Page("Ajustes", top = top) {
    val ink = LocalInk.current
    Row(Modifier.padding(top = 6.dp, start = 6.dp), verticalAlignment = Alignment.CenterVertically) {
        IconButton(onBack) { Icon(Glyphs.Back, "Volver", tint = ink.ink) }
        Say("Ajustes", Type.title, modifier = Modifier.semantics { heading() })
    }
    Heading("Conexión")
    val device = state.book.device
    Column(Modifier.padding(horizontal = EDGE), Arrangement.spacedBy(12.dp)) {
        if (device != null) Pair(device.name.ifBlank { "Pulsera" }, listOfNotNull(
            device.battery?.let { "$it % de batería" },
            device.syncedAt?.let { runCatching { "sincronizó ${ago(Instant.parse(it).toEpochMilli())}" }.getOrNull() },
        ).joinToString(", ").ifBlank { "sin datos" })
        Pair("Google Health", when {
            state.trouble?.reconnect == true -> state.trouble.text
            state.book.syncedAt > 0 -> "leído ${ago(state.book.syncedAt)}"
            else -> "sin leer todavía"
        })
        state.book.google.expiresAt?.let { runCatching { OffsetDateTime.parse(it) }.getOrNull() }?.let {
            Say("Google te pedirá volver a conectar el ${it.atZoneSameInstant(ZoneId.systemDefault()).format(DateTimeFormatter.ofPattern("EEEE d 'a las' HH:mm", ES))}. Pasa cada 7 días mientras tu proyecto de Google Cloud siga en pruebas.", color = ink.soft)
        }
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            Action("Volver a conectar", { actions.connect() }, filled = state.trouble?.reconnect == true)
        }
        if (!state.book.google.battery && state.book.syncedAt > 0) {
            Say("Para ver la batería y la última sincronización de la pulsera, Google pide un permiso más.", color = ink.soft)
            Action("Dar permiso", { actions.connect(true) }, filled = false)
        }
    }
    Heading("Pasos al día")
    Row(Modifier.padding(horizontal = EDGE), Arrangement.spacedBy(14.dp), Alignment.CenterVertically) {
        Action("−", { actions.goal((state.goal - 500).coerceAtLeast(1000)) }, Modifier.width(56.dp).semantics { contentDescription = "Bajar 500 pasos" }, false, Glyphs.Less)
        Say(number(state.goal.toDouble()), Type.title, modifier = Modifier.widthIn(min = 96.dp), align = androidx.compose.ui.text.style.TextAlign.Center)
        Action("+", { actions.goal((state.goal + 500).coerceAtMost(40000)) }, Modifier.width(56.dp).semantics { contentDescription = "Subir 500 pasos" }, false, Glyphs.More)
    }
    Heading("Papel")
    Choices(listOf(Look.AUTO to "Según el móvil", Look.PAPER to "Claro", Look.NIGHT to "Oscuro"), state.look, actions::look, Modifier.padding(horizontal = 10.dp))
    Heading("Avisos")
    Alert.entries.forEachIndexed { i, a ->
        val on = a in state.alerts
        if (i > 0) Rule()
        Row(Modifier.fillMaxWidth().clickable(role = Role.Switch) { onAlert(a, !on) }.padding(horizontal = EDGE, vertical = 10.dp).semantics(mergeDescendants = true) { toggleableState = if (on) androidx.compose.ui.state.ToggleableState.On else androidx.compose.ui.state.ToggleableState.Off }, verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f).padding(end = 16.dp)) { Say(a.label, Type.strong); Say(a.about, color = ink.soft) }
            Toggle(on)
        }
    }
    Heading("Sismo ${BuildConfig.VERSION_NAME}")
    Column(Modifier.padding(horizontal = EDGE), Arrangement.spacedBy(12.dp)) {
        if (state.release != null && state.progress == null) Action("Actualizar a la ${state.release.version}", actions::update)
        else Say(state.progress?.let { "Descargando… ${(it * 100).toInt()} %" } ?: "No hay ninguna versión nueva.")
        Say("Tus datos y tus notas se guardan cifrados en este móvil. Las notas no están en ningún otro sitio: si desinstalas Sismo, se pierden. No es un producto sanitario: si algo te preocupa, consulta a un médico.", color = ink.soft)
        var sure by remember { mutableStateOf(false) }
        Action(if (sure) if (state.notes.isEmpty()) "Sí, borrar los datos de este móvil" else "Sí, borrar los datos y mis ${state.notes.size} notas" else "Desconectar", { if (sure) actions.disconnect() else sure = true }, filled = sure)
    }
}

@Composable
private fun Pair(name: String, value: String) = Column { Say(name, Type.strong); Say(value, color = LocalInk.current.soft) }
