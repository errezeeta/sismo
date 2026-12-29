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
import androidx.work.*
import dev.javi.sismo.data.SismoException
import java.time.Duration
import java.time.LocalDate
import java.time.LocalTime
import java.time.OffsetDateTime
import java.util.concurrent.TimeUnit

/** El resumen de la noche, una vez al día y un rato después de despertarte. */
class Morning(context: Context, params: WorkerParameters) : CoroutineWorker(context, params) {
    override suspend fun doWork(): Result {
        val app = applicationContext as App
        val today = LocalDate.now()
        if (!app.prefs.morning || app.prefs.told == today.toString() || LocalTime.now().hour !in 5..13 || !app.repo.api.connected) return Result.success()
        val text = try {
            val book = app.repo.refresh()
            val night = book.night(today.toString()) ?: return Result.success()
            if (!ready(night.endedAt, OffsetDateTime.now())) return Result.success()
            headline(book, today, today)
        } catch (e: SismoException) {
            if (!e.trouble.reconnect) return Result.success()
            "${e.trouble.text} Abre Sismo para volver a conectar."
        }
        if (notify(app, text)) app.prefs.told = today.toString()
        return Result.success()
    }

    companion object {
        private const val NAME = "morning"

        fun ready(endedAt: String, now: OffsetDateTime): Boolean {
            val since = runCatching { Duration.between(OffsetDateTime.parse(endedAt), now) }.getOrNull() ?: return false
            return since >= Duration.ofMinutes(15) && since <= Duration.ofHours(5)
        }

        fun allowed(context: Context) =
            Build.VERSION.SDK_INT < 33 || context.checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED

        fun schedule(context: Context, on: Boolean) {
            val work = WorkManager.getInstance(context)
            if (!on) { work.cancelUniqueWork(NAME); return }
            work.enqueueUniquePeriodicWork(
                NAME, ExistingPeriodicWorkPolicy.UPDATE,
                PeriodicWorkRequestBuilder<Morning>(30, TimeUnit.MINUTES)
                    .setConstraints(Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build()).build(),
            )
        }

        private fun notify(context: Context, text: String): Boolean {
            if (!allowed(context)) return false
            val manager = context.getSystemService(NotificationManager::class.java)
            manager.createNotificationChannel(NotificationChannel(NAME, "Resumen de la mañana", NotificationManager.IMPORTANCE_DEFAULT))
            val open = PendingIntent.getActivity(context, 0, Intent(context, MainActivity::class.java), PendingIntent.FLAG_IMMUTABLE)
            manager.notify(
                1,
                NotificationCompat.Builder(context, NAME).setSmallIcon(R.drawable.ic_note).setColor(0xFFD4213D.toInt()).setContentTitle("Buenos días")
                    .setContentText(text).setStyle(NotificationCompat.BigTextStyle().bigText(text)).setContentIntent(open).setAutoCancel(true)
                    // Son datos de salud: en la pantalla de bloqueo solo sale el título.
                    .setVisibility(NotificationCompat.VISIBILITY_PRIVATE).build(),
            )
            return true
        }
    }
}
