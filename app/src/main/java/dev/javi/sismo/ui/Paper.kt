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
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.material3.Icon
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextMeasurer
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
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

private val FIGURE = Regex("""\d{1,2}:\d{2}( min/km)?|\d+ h( \d+ min)?|[+−-]?\b\d[\d.,]*+( (min|lpm|km|kcal|ms|rpm|pasos|%|°C))?+(?! días)""")
/** Una frase con sus cifras en negrita, para encontrarlas de un vistazo. */
@Composable
fun Told(text: String, modifier: Modifier = Modifier, style: TextStyle = Type.lead) {
    val marked = remember(text) { buildAnnotatedString { append(text); FIGURE.findAll(text).forEach { addStyle(SpanStyle(fontWeight = FontWeight.SemiBold), it.range.first, it.range.last + 1) } } }
    BasicText(marked, modifier, style.copy(color = LocalInk.current.ink))
}

/** Las esquinas de todo lo que lleva relleno: una punta de pluma, no un canto vivo. */
val NIB = 3.dp
fun DrawScope.block(color: Color, at: Offset, area: Size, alpha: Float = 1f, round: Dp = NIB) =
    drawRoundRect(color, at, area, CornerRadius(minOf(round.toPx(), area.width / 2, area.height / 2)), alpha = alpha)

/** Sigue los puntos sin esquinas: de punto medio a punto medio, así no inventa picos. */
fun Path.flow(points: List<Offset>, join: Boolean = false) {
    if (points.isEmpty()) return
    if (join) lineTo(points[0].x, points[0].y) else moveTo(points[0].x, points[0].y)
    points.zipWithNext { a, b -> quadraticTo(a.x, a.y, (a.x + b.x) / 2, (a.y + b.y) / 2) }
    lineTo(points.last().x, points.last().y)
}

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
    val drawn by drawnOnce(text, 900)
    Column(modifier.fillMaxWidth().padding(top = 32.dp, bottom = 8.dp)) {
        // La línea cruza el papel entero y solo se levanta donde empieza el apartado, igual que en las pestañas.
        Canvas(Modifier.fillMaxWidth().height(12.dp)) {
            val low = size.height - 1.dp.toPx(); val high = 1.dp.toPx(); val a = EDGE.toPx(); val b = a + 22.dp.toPx()
            clipRect(right = size.width * drawn) {
                drawLine(ink.coarse, Offset(b, low), Offset(size.width, low), 1.5.dp.toPx())
                drawPath(Path().apply { moveTo(0f, low); lineTo(a, low); lineTo(a, high); lineTo(b, high); lineTo(b, low) }, ink.pen, style = trace(2.dp.toPx()))
            }
        }
        Row(Modifier.padding(horizontal = EDGE).padding(top = 10.dp), verticalAlignment = Alignment.Bottom) {
            Say(text, Type.value, modifier = Modifier.weight(1f).semantics { heading() })
            if (note != null) Say(note, Type.print, ink.soft, Modifier.padding(bottom = 5.dp))
        }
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
        block(color.copy(alpha = if (ink.night) .34f else .22f), Offset(a, y - 4.dp.toPx()), Size((b - a).coerceAtLeast(2f), 8.dp.toPx()))
        if (value != null) inset.let { drawLine(color, Offset(it + w * mark, 0f), Offset(it + w * mark, size.height), 3.dp.toPx(), StrokeCap.Round) }
    }
}

@Composable
fun Action(text: String, onClick: () -> Unit, modifier: Modifier = Modifier, filled: Boolean = true, sign: ImageVector? = null) {
    val ink = LocalInk.current
    Box(
        modifier.heightIn(min = 48.dp).clip(RoundedCornerShape(NIB * 2)).then(if (filled) Modifier.background(ink.pen) else Modifier.border(1.5.dp, ink.ink, RoundedCornerShape(NIB * 2)))
            .clickable(role = Role.Button, onClick = onClick).padding(horizontal = 18.dp, vertical = 12.dp),
        Alignment.Center,
    ) { if (sign != null) Icon(sign, null, tint = ink.ink) else Say(text, Type.strong, if (filled) ink.onPen else ink.ink) }
}

/** Un interruptor con forma de regleta: al encenderlo, la marca cruza y deja tinta. */
@Composable
fun Toggle(on: Boolean) {
    val ink = LocalInk.current
    val at by animateFloatAsState(if (on) 1f else 0f, spring(dampingRatio = .65f, stiffness = 500f), label = "interruptor")
    Canvas(Modifier.size(50.dp, 28.dp)) {
        val p = at.coerceIn(0f, 1f); val edge = 1.5.dp.toPx(); val r = CornerRadius(NIB.toPx() * 2); val pad = 5.dp.toPx(); val knob = 16.dp.toPx()
        drawRoundRect(lerp(ink.fine, ink.pen, p), cornerRadius = r)
        drawRoundRect(lerp(ink.soft, ink.pen, p), Offset(edge / 2, edge / 2), Size(size.width - edge, size.height - edge), r, Stroke(edge))
        val x = pad + (size.width - 2 * pad - knob) * at
        drawRoundRect(lerp(ink.soft, ink.onPen, p), Offset(x, pad), Size(knob, size.height - 2 * pad), CornerRadius(NIB.toPx()))
    }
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
