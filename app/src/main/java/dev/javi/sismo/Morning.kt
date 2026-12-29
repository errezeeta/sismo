package dev.javi.sismo

import android.content.Context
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
        if (!app.prefs.on(Alert.MORNING) || app.prefs.told(Alert.MORNING) == today.toString() || LocalTime.now().hour !in 5..13 || !app.repo.api.connected) return Result.success()
        val text = try {
            val book = app.repo.refresh()
            val night = book.night(today.toString()) ?: return Result.success()
            if (!ready(night.endedAt, OffsetDateTime.now())) return Result.success()
            headline(book, today, today)
        } catch (e: SismoException) {
            if (!e.trouble.reconnect) return Result.success()
            "${e.trouble.text} Abre Sismo para volver a conectar."
        }
        if (Notices.show(app, Alert.MORNING, text)) app.prefs.tell(Alert.MORNING, today.toString())
        return Result.success()
    }

    companion object {
        private const val NAME = "morning"

        fun ready(endedAt: String, now: OffsetDateTime): Boolean {
            val since = runCatching { Duration.between(OffsetDateTime.parse(endedAt), now) }.getOrNull() ?: return false
            return since >= Duration.ofMinutes(15) && since <= Duration.ofHours(5)
        }

        fun schedule(context: Context, on: Boolean) {
            val work = WorkManager.getInstance(context)
            if (!on) { work.cancelUniqueWork(NAME); return }
            work.enqueueUniquePeriodicWork(
                NAME, ExistingPeriodicWorkPolicy.UPDATE,
                PeriodicWorkRequestBuilder<Morning>(30, TimeUnit.MINUTES)
                    .setConstraints(Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build()).build(),
            )
        }
    }
}
