package dev.javi.sismo

import android.content.Context
import android.graphics.Bitmap
import androidx.compose.ui.unit.Density
import dev.javi.sismo.data.Inside
import dev.javi.sismo.ui.*
import java.io.File
import java.time.LocalTime

private const val WIDTH = 1080

/** La tira, la noche o el entreno en una imagen. Se queda en la caché hasta que la mandas. */
fun postcard(context: Context, s: State, card: Card): File? {
    val bitmap = postcardImage(context, s, card, LocalTime.now()) ?: return null
    val dir = File(context.cacheDir, "share").apply { deleteRecursively(); mkdirs() }
    return File(dir, "sismo.png").also { f -> f.outputStream().use { bitmap.compress(Bitmap.CompressFormat.PNG, 100, it) } }
}

fun postcardImage(context: Context, s: State, card: Card, now: LocalTime): Bitmap? {
    val density = Density(WIDTH / CARD.width)
    val ink = if (s.look == Look.NIGHT || card is Card.Sleep) Carbon else Paper
    val height = (WIDTH * CARD.height / CARD.width).toInt()
    return when (card) {
        is Card.Today -> {
            val key = card.date.toString()
            val trace = Trace(s.inside[key] ?: Inside(key), s.book.night(key), s.book.workouts.filter { it.date == key }, if (card.date == s.today) now.hour * 60 + now.minute else null)
            picture(context, WIDTH, height, density) { dayCard(it, ink, trace, s.book, card.date, s.today) }
        }
        is Card.Sleep -> {
            val night = s.book.night(card.date.toString()) ?: return null
            picture(context, WIDTH, height, density) { nightCard(it, ink, night, s.inside[card.date.toString()], card.date, s.today) }
        }
        is Card.Effort -> picture(context, WIDTH, height, density) { workoutCard(it, ink, card.workout, s.inside[card.workout.date]) }
    }
}
