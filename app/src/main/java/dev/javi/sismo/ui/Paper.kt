package dev.javi.sismo.ui

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.relocation.BringIntoViewRequester
import androidx.compose.foundation.relocation.bringIntoViewRequester
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextMeasurer
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import dev.javi.sismo.Usual

val EDGE = 20.dp

@Composable
fun Say(text: String, style: TextStyle = Type.body, color: Color = LocalInk.current.ink, modifier: Modifier = Modifier, lines: Int = Int.MAX_VALUE, align: TextAlign = TextAlign.Start) =
    BasicText(text, modifier, style.copy(color = color, textAlign = align), maxLines = lines, overflow = TextOverflow.Ellipsis)

fun trace(width: Float) = Stroke(width, cap = StrokeCap.Round, join = StrokeJoin.Round)

/** Cuadrícula de electro: fina cada paso y gruesa cada cinco. [shift] la mueve con el papel. */
fun DrawScope.grid(ink: Ink, shift: Float = 0f, step: Dp = 6.dp, top: Float = 0f, bottom: Float = size.height) {
    val s = step.toPx()
    val first = kotlin.math.floor(shift / s).toInt()
    var i = first
    while (i * s - shift <= size.width) {
        val x = i * s - shift
        if (x >= 0) drawLine(if (Math.floorMod(i, 5) == 0) ink.coarse else ink.fine, Offset(x, top), Offset(x, bottom), 1f)
        i++
    }
    var j = 0
    while (top + j * s <= bottom + .5f) {
        drawLine(if (j % 5 == 0) ink.coarse else ink.fine, Offset(0f, top + j * s), Offset(size.width, top + j * s), 1f)
        j++
    }
}

/** Texto suelto en un dibujo. Se mide antes: drawText falla si empieza fuera del borde. */
fun DrawScope.put(measure: TextMeasurer, text: String, at: Offset, style: TextStyle) = drawText(measure.measure(text, style), topLeft = at)

/** El pulso de calibración con el que empieza toda tira: aquí abre cada apartado. */
@Composable
fun Heading(text: String, modifier: Modifier = Modifier, note: String? = null) {
    val ink = LocalInk.current
    Row(modifier.fillMaxWidth().padding(horizontal = EDGE).padding(top = 34.dp, bottom = 10.dp), verticalAlignment = Alignment.Bottom) {
        Canvas(Modifier.size(30.dp, 18.dp).align(Alignment.CenterVertically)) {
            val h = size.height - 2
            drawPath(Path().apply { moveTo(0f, h); lineTo(size.width * .22f, h); lineTo(size.width * .22f, 2f); lineTo(size.width * .62f, 2f); lineTo(size.width * .62f, h); lineTo(size.width * .85f, h) }, ink.pen, style = trace(2.2.dp.toPx()))
        }
        Say(text, Type.value, modifier = Modifier.weight(1f).padding(start = 4.dp).semantics { heading() })
        if (note != null) Say(note, Type.print, ink.soft, Modifier.padding(bottom = 5.dp))
    }
}

@Composable
fun Rule(modifier: Modifier = Modifier) {
    val ink = LocalInk.current
    Box(modifier.fillMaxWidth().padding(horizontal = EDGE).height(1.dp).background(ink.coarse))
}

/** Dónde cae el valor respecto a lo tuyo: la franja es lo habitual y la marca, este día. */
@Composable
fun Gauge(usual: Usual, value: Double?, color: Color, modifier: Modifier = Modifier) {
    val ink = LocalInk.current
    val low = minOf(usual.min, value ?: usual.min); val high = maxOf(usual.max, value ?: usual.max)
    val span = (high - low).takeIf { it > 0 } ?: 1.0
    fun at(v: Double) = ((v - low) / span).toFloat()
    val mark by animateFloatAsState(at(value ?: usual.low), spring(dampingRatio = .7f, stiffness = 180f), label = "marca")
    Canvas(modifier.height(16.dp)) {
        val inset = 3.dp.toPx(); val w = size.width - 2 * inset; val y = size.height / 2
        drawLine(ink.coarse, Offset(inset, y), Offset(inset + w, y), 1.dp.toPx())
        val a = inset + w * at(usual.low); val b = inset + w * at(usual.high)
        drawRect(color.copy(alpha = if (ink.night) .34f else .22f), Offset(a, y - 4.dp.toPx()), Size((b - a).coerceAtLeast(2f), 8.dp.toPx()))
        if (value != null) inset.let { drawLine(color, Offset(it + w * mark, 0f), Offset(it + w * mark, size.height), 3.dp.toPx(), StrokeCap.Round) }
    }
}

@Composable
fun Action(text: String, onClick: () -> Unit, modifier: Modifier = Modifier, filled: Boolean = true) {
    val ink = LocalInk.current
    Box(
        modifier.heightIn(min = 48.dp).then(if (filled) Modifier.background(ink.pen) else Modifier.border(1.5.dp, ink.ink))
            .clickable(role = Role.Button, onClick = onClick).padding(horizontal = 18.dp, vertical = 12.dp),
        Alignment.Center,
    ) { Say(text, Type.strong, if (filled) ink.onPen else ink.ink) }
}

/** Opciones excluyentes: la elegida queda subrayada a tinta, como marcada con el boli. */
@Composable
fun <T> Choices(options: List<Pair<T, String>>, chosen: T, onChoose: (T) -> Unit, modifier: Modifier = Modifier) {
    val ink = LocalInk.current
    val haptic = LocalHapticFeedback.current
    val seen = LocalSeen.current
    Row(modifier, Arrangement.spacedBy(4.dp)) {
        options.forEach { (value, label) ->
            val on = value == chosen
            val view = remember { BringIntoViewRequester() }
            // Tras el primer dibujo: antes, la fila aún no sabe cuánto mide. Y solo en la hoja
            // que se mira: desde la de al lado arrastraría también las pestañas.
            LaunchedEffect(on, seen) { if (on && seen) { withFrameNanos {}; withFrameNanos {}; view.bringIntoView() } }
            Column(
                Modifier.bringIntoViewRequester(view).heightIn(min = 48.dp).clickable(role = Role.RadioButton) { if (!on) haptic.performHapticFeedback(HapticFeedbackType.SegmentTick); onChoose(value) }.semantics { this[androidx.compose.ui.semantics.SemanticsProperties.Selected] = on }
                    .padding(horizontal = 10.dp).width(IntrinsicSize.Max),
                Arrangement.Center,
            ) {
                Say(label, if (on) Type.strong else Type.body, if (on) ink.ink else ink.soft)
                Box(Modifier.padding(top = 2.dp).fillMaxWidth().height(3.dp).background(if (on) ink.pen else Color.Transparent))
            }
        }
    }
}
