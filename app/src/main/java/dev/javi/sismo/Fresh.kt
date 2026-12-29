package dev.javi.sismo

import android.content.Context
import androidx.work.*
import dev.javi.sismo.data.SismoException
import java.time.LocalDate
import java.util.concurrent.TimeUnit

/** Baja los datos cada hora sin abrir la app, para que al abrirla ya estén. */
class Fresh(context: Context, params: WorkerParameters) : CoroutineWorker(context, params) {
    override suspend fun doWork(): Result {
        val repo = (applicationContext as App).repo
        if (!repo.api.connected) return Result.success()
        // Si falla, lo dirá la app al abrirla: aquí no se molesta a nadie.
        try {
            repo.open(LocalDate.now().toString(), {}, {}) ?: repo.history()
        } catch (_: SismoException) {}
        val app = applicationContext as App
        Notices.check(app, repo.saved())
        Widget.refresh(app)
        return Result.success()
    }

    companion object {
        private const val NAME = "fresh"

        fun schedule(context: Context, on: Boolean) {
            val work = WorkManager.getInstance(context)
            if (!on) { work.cancelUniqueWork(NAME); return }
            work.enqueueUniquePeriodicWork(
                NAME, ExistingPeriodicWorkPolicy.KEEP,
                PeriodicWorkRequestBuilder<Fresh>(1, TimeUnit.HOURS)
                    .setConstraints(Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).setRequiresBatteryNotLow(true).build()).build(),
            )
        }
    }
}
