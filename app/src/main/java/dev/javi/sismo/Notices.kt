package dev.javi.sismo

import android.Manifest
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import androidx.core.app.NotificationCompat
import dev.javi.sismo.data.Book
import java.time.DayOfWeek
import java.time.LocalDate
import java.time.LocalTime

/** Los avisos que se pueden pedir. Todos vienen apagados. */
enum class Alert(val key: String, val label: String, val title: String, val about: String) {
    MORNING("morning", "Cada mañana", "Buenos días", "Cómo has dormido, en una frase, un rato después de despertarte."),
    STRAIN("strain", "Fuera de lo tuyo", "Hoy, con calma", "Si varias señales, como el pulso en reposo y la temperatura, se desvían a la vez dos días seguidos."),
    WEEK("week", "Resumen del domingo", "Tu semana", "Cómo ha ido la semana y una sola cosa en la que fijarte en la siguiente."),
}

object Notices {
    fun allowed(context: Context) =
        Build.VERSION.SDK_INT < 33 || context.checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED

    fun show(context: Context, alert: Alert, text: String): Boolean {
        if (!allowed(context)) return false
        val manager = context.getSystemService(NotificationManager::class.java)
        manager.createNotificationChannel(NotificationChannel(alert.key, alert.label, NotificationManager.IMPORTANCE_DEFAULT))
        val open = PendingIntent.getActivity(context, 0, Intent(context, MainActivity::class.java), PendingIntent.FLAG_IMMUTABLE)
        manager.notify(
            1 + alert.ordinal,
            NotificationCompat.Builder(context, alert.key).setSmallIcon(R.drawable.ic_note).setColor(0xFFD4213D.toInt()).setContentTitle(alert.title)
                .setContentText(text).setStyle(NotificationCompat.BigTextStyle().bigText(text)).setContentIntent(open).setAutoCancel(true)
                // Son datos de salud: en la pantalla de bloqueo solo sale el título.
                .setVisibility(NotificationCompat.VISIBILITY_PRIVATE).build(),
        )
        return true
    }

    /** Lo que toca avisar con los datos recién llegados. */
    fun check(app: App, book: Book, today: LocalDate = LocalDate.now(), now: LocalTime = LocalTime.now()) {
        val prefs = app.prefs
        if (prefs.on(Alert.STRAIN) && now.hour in 7..21) {
            // Una vez por racha: no se repite hasta pasados cinco días.
            val quiet = prefs.told(Alert.STRAIN)?.let { LocalDate.parse(it) }?.let { today < it.plusDays(5) } ?: false
            if (!quiet) strain(book, today)?.let { if (show(app, Alert.STRAIN, it)) prefs.tell(Alert.STRAIN, today.toString()) }
        }
        if (prefs.on(Alert.WEEK) && today.dayOfWeek == DayOfWeek.SUNDAY && now.hour >= 19 && prefs.told(Alert.WEEK) != today.toString()) {
            weekText(week(book, monday(today), today, prefs.goal))?.let { if (show(app, Alert.WEEK, it)) prefs.tell(Alert.WEEK, today.toString()) }
        }
    }

    fun weekText(w: Week): String? {
        val facts = w.facts.take(2).joinToString(". ") { "${it.label}: ${it.value}" }.ifEmpty { return null }
        return facts + "." + (w.focus?.let { " Para la próxima: ${it.first.replaceFirstChar { c -> c.lowercase() }}." } ?: "")
    }
}
