package dev.javi.sismo

import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.widget.RemoteViews
import androidx.compose.ui.unit.Density
import dev.javi.sismo.data.Book
import dev.javi.sismo.data.Inside
import dev.javi.sismo.ui.*
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.time.LocalDate
import java.time.LocalTime

/** La tira de hoy en la pantalla de inicio, dibujada con la misma tinta que la app. */
class Widget : AppWidgetProvider() {
    override fun onUpdate(context: Context, manager: AppWidgetManager, ids: IntArray) = paint(context)
    override fun onAppWidgetOptionsChanged(context: Context, manager: AppWidgetManager, id: Int, options: Bundle?) = paint(context)

    private fun paint(context: Context) {
        val pending = goAsync()
        CoroutineScope(Dispatchers.Default).launch { try { refresh(context) } finally { pending.finish() } }
    }

    companion object {
        /** Lee lo guardado: el widget nunca sale a la red. */
        suspend fun refresh(context: Context) = withContext(Dispatchers.Default) {
            val app = context.applicationContext as? App ?: return@withContext
            val manager = AppWidgetManager.getInstance(app)
            val ids = manager.getAppWidgetIds(ComponentName(app, Widget::class.java))
            if (ids.isEmpty()) return@withContext
            val today = LocalDate.now()
            val connected = app.repo.api.connected
            val book = if (connected) app.repo.saved() else Book()
            val inside = (if (connected) app.repo.savedInside(today.toString()) else null) ?: Inside(today.toString())
            val trace = Trace(inside, book.night(today.toString()), book.workouts.filter { it.date == inside.date }, LocalTime.now().let { it.hour * 60 + it.minute })
            val open = PendingIntent.getActivity(app, 1, Intent(app, MainActivity::class.java), PendingIntent.FLAG_IMMUTABLE)
            val density = app.resources.displayMetrics.density
            for (id in ids) {
                val o = manager.getAppWidgetOptions(id)
                val w = o.getInt(AppWidgetManager.OPTION_APPWIDGET_MIN_WIDTH).takeIf { it > 0 } ?: 300
                val h = o.getInt(AppWidgetManager.OPTION_APPWIDGET_MAX_HEIGHT).takeIf { it > 0 } ?: 120
                // Dos imágenes por widget: a densidad 2 pesan poco y se ven bien.
                val d = minOf(density, 2f)
                fun shot(ink: Ink) = picture(app, (w * d).toInt(), (h * d).toInt(), Density(d)) { widget(it, ink, trace, book, today, connected) }
                val day = if (app.prefs.look == Look.NIGHT) Carbon else Paper
                val night = if (app.prefs.look == Look.PAPER) Paper else Carbon
                val views = RemoteViews(app.packageName, R.layout.widget)
                views.setImageViewBitmap(R.id.light, shot(day)); views.setImageViewBitmap(R.id.dark, shot(night))
                views.setContentDescription(android.R.id.background, if (connected) "Sismo. " + headline(book, today, today) else "Sismo. Abre la app para conectar.")
                views.setOnClickPendingIntent(android.R.id.background, open)
                manager.updateAppWidget(id, views)
            }
        }
    }
}
