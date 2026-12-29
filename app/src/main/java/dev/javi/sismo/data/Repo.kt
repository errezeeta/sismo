package dev.javi.sismo.data

import dev.javi.sismo.Note
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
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

    /** Lo reciente, que es lo que se mira: una semana. */
    suspend fun refresh(): Book = fetch(7)

    /** Una vez al día se repasan los 90 días, por si la pulsera sincronizó tarde. Null si aún no toca. */
    suspend fun history(): Book? = if (clock() - saved().fullAt > DAY) fetch(90) else null

    /** La red, fuera del cerrojo: un repaso largo no hace esperar a lo de hoy. */
    private suspend fun fetch(days: Int): Book {
        val sync = api.sync(zone.id, days)
        return lock.withLock {
            withContext(Dispatchers.IO) {
                // Si te has desconectado mientras llegaba, no se guarda nada.
                if (!api.connected) return@withContext Book()
                load().merge(sync, clock(), days == 90 && sync.missing.isEmpty()).also { vault.write(BOOK, JSON.encodeToString(it)) }
            }
        }
    }

    /** La tira y el resumen se piden a la vez y cada uno se enseña en cuanto llega. */
    suspend fun open(date: String, onBook: (Book) -> Unit, onInside: (Inside) -> Unit): Trouble? = coroutineScope {
        val strip = async { trouble { onInside(inside(date)) } }
        val summary = async { trouble { onBook(refresh()) } }
        summary.await() ?: strip.await()
    }

    private suspend fun trouble(block: suspend () -> Unit): Trouble? =
        try { block(); null } catch (e: SismoException) { e.trouble }

    /** Deja bajados los días de alrededor para que al pasar de uno a otro ya estén. */
    suspend fun ahead(dates: List<String>, onInside: (Inside) -> Unit = {}) {
        for (date in dates) if (savedInside(date) == null) onInside(inside(date))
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
        lock.withLock { withContext(Dispatchers.IO) { if (api.connected) vault.write("day-$date", JSON.encodeToString(fresh)) } }
        return fresh
    }

    /** Lo que has apuntado. Solo está en este móvil. */
    suspend fun notes(): List<Note> = withContext(Dispatchers.IO) { loadNotes() }
    suspend fun note(note: Note, on: Boolean): List<Note> = lock.withLock {
        withContext(Dispatchers.IO) {
            (loadNotes() - note + if (on) listOf(note) else emptyList()).sortedWith(compareBy({ it.date }, { it.minute })).also { vault.write(NOTES, JSON.encodeToString(it)) }
        }
    }
    private fun loadNotes(): List<Note> = vault.read(NOTES)?.let { JSON.decodeFromString<List<Note>>(it) }.orEmpty()

    suspend fun forget() = lock.withLock { withContext(Dispatchers.IO) { vault.clear() } }

    private fun load() = vault.read(BOOK)?.let { runCatching { JSON.decodeFromString<Book>(it) }.getOrNull() } ?: Book()

    private companion object { const val BOOK = "book"; const val NOTES = "notes"; const val DAY = 86_400_000L }
}
