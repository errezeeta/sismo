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
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material3.*
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathMeasure
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.semantics.*
import androidx.compose.ui.unit.dp
import androidx.core.view.WindowCompat
import dev.javi.sismo.*
import dev.javi.sismo.State
import dev.javi.sismo.data.Trouble
import kotlinx.coroutines.delay
import java.time.*
import java.time.format.DateTimeFormatter

enum class Tab(val label: String) { DAY("Día"), NIGHT("Noche"), TREND("Evolución") }

@Composable
fun Root(state: State, actions: Actions, onMorning: (Boolean) -> Unit, first: Tab = Tab.DAY, metric0: Metric = Metric.STEPS, settings0: Boolean = false, clock: () -> LocalDateTime = LocalDateTime::now) {
    var tab by rememberSaveable { mutableStateOf(first) }
    var metric by rememberSaveable { mutableStateOf(metric0) }
    var days by rememberSaveable { mutableIntStateOf(30) }
    var settings by rememberSaveable { mutableStateOf(settings0) }
    val dark = when (state.look) { Look.AUTO -> isSystemInDarkTheme(); Look.PAPER -> false; Look.NIGHT -> true }
    // La noche se imprime siempre en papel oscuro.
    val night = dark || state.connected == true && tab == Tab.NIGHT && !settings
    val view = LocalView.current
    LaunchedEffect(night) {
        (view.context as? Activity)?.window?.let { w -> WindowCompat.getInsetsController(w, view).run { isAppearanceLightStatusBars = !night; isAppearanceLightNavigationBars = !night } }
    }
    val now by produceState(clock()) { while (true) { delay(60_000); value = clock() } }
    Inked(night) {
        val ink = LocalInk.current
        val snack = remember { SnackbarHostState() }
        LaunchedEffect(state.message) { state.message?.let { snack.showSnackbar(it); actions.read() } }
        Box(Modifier.fillMaxSize().background(ink.paper)) {
            Box(Modifier.fillMaxSize().statusBarsPadding().displayCutoutPadding()) {
                when {
                    state.connected == null -> Unit
                    state.connected == false -> Welcome(actions)
                    settings -> { BackHandler { settings = false }; SettingsScreen(state, actions, onMorning, now) { settings = false } }
                    else -> {
                        BackHandler(tab != Tab.DAY) { tab = Tab.DAY }
                        Column {
                            Notice(state, actions)
                            PullToRefreshBox(state.busy, actions::refresh, Modifier.weight(1f)) {
                                AnimatedContent(tab, transitionSpec = { fadeIn(tween(220, 60)) togetherWith fadeOut(tween(90)) }, label = "pestaña") { t ->
                                    when (t) {
                                        Tab.DAY -> DayScreen(state, actions, now.toLocalTime(), { settings = true }) { metric = it; tab = Tab.TREND }
                                        Tab.NIGHT -> NightScreen(state, actions) { metric = it; tab = Tab.TREND }
                                        Tab.TREND -> TrendScreen(state, metric, { metric = it }, days, { days = it }) { actions.show(it); tab = if (metric == Metric.SLEEP) Tab.NIGHT else Tab.DAY }
                                    }
                                }
                            }
                        }
                        Tabs(tab, Modifier.align(Alignment.BottomCenter)) { tab = it }
                    }
                }
            }
            // Con pestañas, justo encima de ellas; sin ellas, arriba, para no tapar los botones.
            val tabs = state.connected == true && !settings
            SnackbarHost(snack, if (tabs) Modifier.align(Alignment.BottomCenter).navigationBarsPadding().padding(bottom = 76.dp) else Modifier.align(Alignment.TopCenter).statusBarsPadding()) {
                Box(Modifier.padding(16.dp).fillMaxWidth().background(ink.ink).padding(16.dp)) { Say(it.visuals.message, Type.body, ink.paper) }
            }
        }
    }
}

/** Una sola línea de tinta: donde estás, el trazo sube y hace el pulso de calibración. */
@Composable
private fun Tabs(tab: Tab, modifier: Modifier, onTab: (Tab) -> Unit) {
    val ink = LocalInk.current
    val haptic = LocalHapticFeedback.current
    val at by animateFloatAsState(tab.ordinal.toFloat(), spring(dampingRatio = .78f, stiffness = 320f), label = "trazo")
    Box(modifier.fillMaxWidth().background(ink.paper).navigationBarsPadding()) {
        Canvas(Modifier.fillMaxWidth().height(62.dp)) {
            val w = size.width / Tab.entries.size; val low = 20.dp.toPx(); val high = 4.dp.toPx(); val in0 = 14.dp.toPx()
            val a = w * at + in0; val b = w * (at + 1) - in0
            drawPath(Path().apply { moveTo(0f, low); lineTo(a, low); lineTo(a, high); lineTo(b, high); lineTo(b, low); lineTo(size.width, low) }, ink.ink, style = trace(2.dp.toPx()))
        }
        Row(Modifier.fillMaxWidth().height(62.dp)) {
            Tab.entries.forEach { t ->
                Box(
                    Modifier.weight(1f).fillMaxHeight().clickable(remember { androidx.compose.foundation.interaction.MutableInteractionSource() }, null, role = Role.Tab) {
                        if (t != tab) haptic.performHapticFeedback(HapticFeedbackType.SegmentTick); onTab(t)
                    }.semantics { selected = t == tab }.padding(top = 12.dp),
                    Alignment.Center,
                ) { Say(t.label, if (t == tab) Type.strong else Type.body, if (t == tab) ink.ink else ink.soft) }
            }
        }
    }
}

/** Qué falla y qué puedes hacer. Los datos guardados siguen a la vista. */
@Composable
private fun Notice(state: State, actions: Actions) {
    val ink = LocalInk.current
    val t = state.trouble
    val release = state.release
    if (t == null && release == null) return
    Row(Modifier.fillMaxWidth().background(ink.fine).padding(start = EDGE, end = 10.dp, top = 8.dp, bottom = 8.dp).semantics { liveRegion = LiveRegionMode.Polite }, verticalAlignment = Alignment.CenterVertically) {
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
private fun SettingsScreen(state: State, actions: Actions, onMorning: (Boolean) -> Unit, now: LocalDateTime, onBack: () -> Unit) = Page {
    val ink = LocalInk.current
    Row(Modifier.padding(top = 6.dp, start = 6.dp), verticalAlignment = Alignment.CenterVertically) {
        IconButton(onBack) { Icon(Icons.AutoMirrored.Filled.ArrowBack, "Volver", tint = ink.ink) }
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
        Action("−", { actions.goal((state.goal - 500).coerceAtLeast(1000)) }, Modifier.width(56.dp).semantics { contentDescription = "Bajar 500 pasos" }, false)
        Say(number(state.goal.toDouble()), Type.title, modifier = Modifier.widthIn(min = 96.dp), align = androidx.compose.ui.text.style.TextAlign.Center)
        Action("+", { actions.goal((state.goal + 500).coerceAtMost(40000)) }, Modifier.width(56.dp).semantics { contentDescription = "Subir 500 pasos" }, false)
    }
    Heading("Papel")
    Choices(listOf(Look.AUTO to "Según el móvil", Look.PAPER to "Claro", Look.NIGHT to "Oscuro"), state.look, actions::look, Modifier.padding(horizontal = 10.dp))
    Heading("Aviso de la mañana")
    Row(Modifier.fillMaxWidth().clickable(role = Role.Switch) { onMorning(!state.morning) }.padding(horizontal = EDGE, vertical = 4.dp).semantics(mergeDescendants = true) { toggleableState = if (state.morning) androidx.compose.ui.state.ToggleableState.On else androidx.compose.ui.state.ToggleableState.Off }, verticalAlignment = Alignment.CenterVertically) {
        Say("Cómo has dormido, en una frase, un rato después de despertarte.", modifier = Modifier.weight(1f).padding(end = 16.dp))
        Switch(state.morning, null, colors = SwitchDefaults.colors(checkedTrackColor = ink.pen, checkedThumbColor = ink.onPen, uncheckedTrackColor = ink.fine, uncheckedThumbColor = ink.soft, uncheckedBorderColor = ink.soft))
    }
    Heading("Sismo ${BuildConfig.VERSION_NAME}")
    Column(Modifier.padding(horizontal = EDGE), Arrangement.spacedBy(12.dp)) {
        if (state.release != null && state.progress == null) Action("Actualizar a la ${state.release.version}", actions::update)
        else Say(state.progress?.let { "Descargando… ${(it * 100).toInt()} %" } ?: "No hay ninguna versión nueva.")
        Say("Tus datos se guardan cifrados en este móvil. No es un producto sanitario: si algo te preocupa, consulta a un médico.", color = ink.soft)
        var sure by remember { mutableStateOf(false) }
        Action(if (sure) "Sí, borrar los datos de este móvil" else "Desconectar", { if (sure) actions.disconnect() else sure = true }, filled = sure)
    }
}

@Composable
private fun Pair(name: String, value: String) = Column { Say(name, Type.strong); Say(value, color = LocalInk.current.soft) }
