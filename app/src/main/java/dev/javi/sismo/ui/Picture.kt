package dev.javi.sismo.ui

import android.content.Context
import android.graphics.Bitmap
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Canvas
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.graphics.drawscope.CanvasDrawScope
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.graphics.drawscope.inset
import androidx.compose.ui.text.TextMeasurer
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.font.createFontFamilyResolver
import androidx.compose.ui.unit.*
import dev.javi.sismo.*
import dev.javi.sismo.data.*
import java.time.LocalDate

/** Dibuja fuera de la pantalla, con las mismas letras y la misma tinta: para el widget y para compartir. */
fun picture(context: Context, width: Int, height: Int, density: Density, draw: DrawScope.(TextMeasurer) -> Unit): Bitmap {
    val image = ImageBitmap(width.coerceAtLeast(1), height.coerceAtLeast(1))
    val measure = TextMeasurer(createFontFamilyResolver(context), density, LayoutDirection.Ltr)
    CanvasDrawScope().draw(density, LayoutDirection.Ltr, Canvas(image), Size(image.width.toFloat(), image.height.toFloat())) { draw(measure) }
    return image.asAndroidBitmap()
}

private fun DrawScope.right(m: TextMeasurer, text: String, x: Float, y: Float, style: TextStyle): Float =
    m.measure(text, style, maxLines = 1, softWrap = false).let { drawText(it, topLeft = Offset(x - it.size.width, y)); it.size.width.toFloat() }
private fun DrawScope.left(m: TextMeasurer, text: String, x: Float, y: Float, style: TextStyle): Float =
    m.measure(text, style, maxLines = 1, softWrap = false).let { drawText(it, topLeft = Offset(x, y)); it.size.width.toFloat() }
/** Texto en varias líneas; devuelve lo que ocupa de alto. */
private fun DrawScope.block(m: TextMeasurer, text: String, x: Float, y: Float, width: Float, style: TextStyle): Float =
    m.measure(text, style, constraints = Constraints(maxWidth = width.toInt())).let { drawText(it, topLeft = Offset(x, y)); it.size.height.toFloat() }

fun DrawScope.widget(m: TextMeasurer, ink: Ink, t: Trace, book: Book, today: LocalDate, connected: Boolean) {
    val e = 14.dp.toPx(); val key = today.toString()
    drawRect(ink.paper); grid(ink)
    if (!connected || t.pulse.isEmpty() && book.day(key) == null) {
        left(m, "Sismo", e, e * .7f, Type.title.copy(color = ink.ink))
        block(m, if (connected) "Aún no ha llegado nada de hoy." else "Abre la app para conectar.", e, e * .7f + 40.dp.toPx(), size.width - 2 * e, Type.body.copy(color = ink.soft))
        return
    }
    val tall = size.height > 84.dp.toPx()
    val last = t.pulse.lastOrNull()
    val big = if (tall) Type.hero.copy(fontSize = 38.sp, lineHeight = 40.sp) else Type.value
    val w = left(m, last?.get(1)?.toString() ?: "––", e, e * .5f, big.copy(color = ink.ink))
    val base = e * .5f + (if (tall) 22 else 11).dp.toPx()
    left(m, "lpm" + (last?.let { " · " + clock(it[0] + 5) } ?: ""), e + w + 5.dp.toPx(), base, Type.print.copy(color = ink.soft))
    if (size.width > 220.dp.toPx()) {
        val steps = Metric.STEPS.value(book, key); val slept = Metric.SLEEP.value(book, key)
        var y = e * .6f
        if (steps != null) { right(m, number(steps) + " pasos", size.width - e, y, Type.strong.copy(color = ink.move)); y += 20.dp.toPx() }
        if (slept != null && tall) right(m, Metric.SLEEP.text(slept) + " de sueño", size.width - e, y, Type.strong.copy(color = ink.sleep))
    }
    val top = if (tall) e * .5f + 46.dp.toPx() else e * .5f + 32.dp.toPx()
    if (size.height - top > 16.dp.toPx()) inset(e, top, e, e * .8f) { wholeDay(t, ink); drawCircle(ink.pen, 3.5.dp.toPx(), Offset(((last?.get(0) ?: 0) - t.from) / (1440f - t.from) * size.width, wholeY(t, last?.get(1) ?: t.low))) }
}

val CARD = Size(393f, 491f) // en dp: 4:5, que es como lo enseñan casi todas las aplicaciones

private fun DrawScope.frame(m: TextMeasurer, ink: Ink, title: String, sub: String) {
    val e = 24.dp.toPx()
    drawRect(ink.paper); grid(ink)
    left(m, title, e, e, Type.title.copy(color = ink.ink)); left(m, sub, e, e + 40.dp.toPx(), Type.print.copy(color = ink.soft))
    // La firma: el pulso de calibración.
    val y = size.height - 24.dp.toPx(); val w = m.measure("Sismo", Type.value).size.width; val x = size.width - e - w - 32.dp.toPx(); val h = 14.dp.toPx(); val u = 6.dp.toPx()
    drawPath(Path().apply { moveTo(x, y); lineTo(x + u, y); lineTo(x + u, y - h); lineTo(x + 3 * u, y - h); lineTo(x + 3 * u, y); lineTo(x + 4 * u, y) }, ink.pen, style = trace(2.2.dp.toPx()))
    left(m, "Sismo", size.width - e - w, y - 21.dp.toPx(), Type.value.copy(color = ink.ink))
}
/** Cifras una al lado de otra, con su nombre debajo. */
private fun DrawScope.figures(m: TextMeasurer, ink: Ink, y: Float, all: List<Triple<String, String, Color>>) {
    val e = 24.dp.toPx(); val step = (size.width - 2 * e) / all.size.coerceAtLeast(1)
    all.forEachIndexed { i, (value, name, color) -> left(m, value, e + i * step, y, Type.value.copy(color = color)); left(m, name, e + i * step, y + 32.dp.toPx(), Type.print.copy(color = ink.soft)) }
}

fun DrawScope.dayCard(m: TextMeasurer, ink: Ink, t: Trace, book: Book, date: LocalDate, today: LocalDate) {
    frame(m, ink, dayTitle(date, today), longDate(date))
    val key = date.toString()
    figures(m, ink, 104.dp.toPx(), listOfNotNull(
        Metric.STEPS.value(book, key)?.let { Triple(number(it), "pasos", ink.move) },
        Metric.SLEEP.value(book, key)?.let { Triple(Metric.SLEEP.text(it), "de sueño", ink.sleep) },
        Metric.REST.value(book, key)?.let { Triple(number(it), "lpm en reposo", ink.ink) },
    ))
    inset(0f, 182.dp.toPx(), 0f, 66.dp.toPx()) {
        val scale = size.width / (1440f - t.from); val shift = t.from * scale
        val top = 18.dp.toPx(); val bottom = size.height - 18.dp.toPx()
        drawRect(ink.paper); grid(ink, 0f, top = top, bottom = bottom)
        holes(ink, 0f, 9.dp.toPx()); holes(ink, 0f, size.height - 9.dp.toPx())
        clipRect { paint(t, ink, scale, shift, top, bottom, 1.4f) }
        for (h in 0..20 step 4) put(m, clock(h * 60), Offset(h * 60 * scale - shift + 3.dp.toPx(), top + 3.dp.toPx()), Type.print.copy(color = ink.soft))
    }
}

fun DrawScope.nightCard(m: TextMeasurer, ink: Ink, night: Night, inside: Inside?, date: LocalDate, today: LocalDate) {
    frame(m, ink, if (date == today) "Esta noche" else "Noche del ${shortDate(date)}", "${clock(night.start)} – ${clock(night.end)}")
    left(m, duration(night.asleep), 24.dp.toPx(), 92.dp.toPx(), Type.hero.copy(color = ink.ink))
    inset(0f, 170.dp.toPx(), 0f, 116.dp.toPx()) { hypnogram(m, ink, night, pulseOf(night, inside), 1f) }
    val e = 24.dp.toPx(); val step = (size.width - 2 * e) / 4
    Stage.entries.reversed().forEachIndexed { i, s ->
        left(m, duration(night.minutes(s)), e + i * step, size.height - 104.dp.toPx(), Type.strong.copy(color = ink.of(s))); left(m, s.label, e + i * step, size.height - 82.dp.toPx(), Type.print.copy(color = ink.soft))
    }
}

fun DrawScope.workoutCard(m: TextMeasurer, ink: Ink, w: Workout, inside: Inside?) {
    frame(m, ink, w.title(), "${longDate(LocalDate.parse(w.date))} · ${clock(w.start)}–${clock(w.end)}")
    figures(m, ink, 104.dp.toPx(), listOfNotNull(
        Triple(duration(w.minutes), "de actividad", ink.move),
        w.meters.takeIf { it > 0 }?.let { Triple(number(it / 1000.0, 1) + " km", w.pace() ?: "de distancia", ink.ink) },
        w.pulse.takeIf { it > 0 }?.let { Triple("$it", "lpm de media", ink.pen) },
    ))
    inset(0f, 182.dp.toPx(), 0f, 66.dp.toPx()) { effort(m, ink, w, inside?.pulse.orEmpty(), 1f) }
}

/** El tramo de un entreno, con lo que tarda el pulso en bajar. */
fun DrawScope.effort(m: TextMeasurer, ink: Ink, w: Workout, pulse: List<List<Int>>, drawn: Float) {
    val from = w.start - 15; val to = w.end + 30; val bottom = size.height - 20.dp.toPx()
    val some = pulse.filter { it.size == 4 && it[0] in from..to }
    grid(ink, bottom = bottom)
    fun x(minute: Int) = (minute - from).toFloat() / (to - from) * size.width
    drawRect(ink.move.copy(alpha = if (ink.night) .24f else .14f), Offset(x(w.start), 0f), Size(x(w.end) - x(w.start), bottom))
    if (some.size > 2) {
        val lo = some.minOf { it[2] } - 8; val hi = some.maxOf { it[3] } + 8
        fun y(v: Int) = bottom - (v - lo).toFloat() / (hi - lo) * bottom
        clipRect(right = size.width * drawn) {
            drawPath(Path().apply { flow(some.map { Offset(x(it[0] + 2), y(it[3])) }); flow(some.asReversed().map { Offset(x(it[0] + 2), y(it[2])) }, true); close() }, ink.ink.copy(alpha = .13f))
            drawPath(Path().apply { flow(some.map { Offset(x(it[0] + 2), y(it[1])) }) }, heat(ink) { bottom - (it - lo) / (hi - lo) * bottom }, style = trace(2.4.dp.toPx()))
        }
        val top = some.maxBy { it[3] }
        if (drawn == 1f) { val c = Offset(x(top[0] + 2), y(top[3])); drawLine(ink.pen, c, Offset(c.x, y(top[1])), 1.4.dp.toPx()); drawCircle(ink.paper, 5.5.dp.toPx(), c); drawCircle(ink.pen, 3.8.dp.toPx(), c); put(m, "máx. ${top[3]} lpm", c + Offset(9.dp.toPx(), -8.dp.toPx()), Type.printBold.copy(color = ink.pen)) }
    }
    for (at in listOf(w.start, w.end)) put(m, clock(at), Offset(x(at) + 2, bottom + 3.dp.toPx()), Type.print.copy(color = ink.soft))
}
