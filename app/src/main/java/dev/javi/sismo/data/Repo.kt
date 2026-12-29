package dev.javi.sismo.data

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.serialization.encodeToString
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId

/** Enseña lo guardado al instante y pide a Google solo lo que puede haber cambiado. */
class Repo(val api: Api, private val vault: Vault, private val clock: () -> Long = System::currentTimeMillis) {
    private val lock = Mutex()
    private val zone get() = ZoneId.systemDefault()

    suspend fun saved(): Book = withContext(Dispatchers.IO) { load() }

    suspend fun refresh(): Book = lock.withLock {
        withContext(Dispatchers.IO) {
            val old = load()
            // Una vez al día se repasan los 90 días, por si la pulsera sincronizó tarde.
            val full = clock() - old.fullAt > DAY
            val sync = api.sync(zone.id, if (full) 90 else 7)
            old.merge(sync, clock(), full && sync.missing.isEmpty()).also { vault.write(BOOK, JSON.encodeToString(it)) }
        }
    }

    suspend fun savedInside(date: String): Inside? = withContext(Dispatchers.IO) {
        vault.read("day-$date")?.let { runCatching { JSON.decodeFromString<Inside>(it) }.getOrNull() }
    }

    /** El día por dentro. Pasados dos días ya no cambia y no se vuelve a pedir. */
    suspend fun inside(date: String): Inside {
        savedInside(date)?.let { saved ->
            val settled = LocalDate.parse(date).plusDays(2).atStartOfDay(zone).toInstant()
            if (Instant.ofEpochMilli(saved.savedAt) >= settled) return saved
        }
        val fresh = api.day(zone.id, date).copy(savedAt = clock())
        withContext(Dispatchers.IO) { vault.write("day-$date", JSON.encodeToString(fresh)) }
        return fresh
    }

    suspend fun forget() = lock.withLock { withContext(Dispatchers.IO) { vault.clear() } }

    private fun load() = vault.read(BOOK)?.let { runCatching { JSON.decodeFromString<Book>(it) }.getOrNull() } ?: Book()

    private companion object { const val BOOK = "book"; const val DAY = 86_400_000L }
}
