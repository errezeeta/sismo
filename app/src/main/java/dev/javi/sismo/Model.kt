package dev.javi.sismo

import android.app.Application
import android.content.SharedPreferences
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import dev.javi.sismo.data.*
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import java.io.File
import java.time.LocalDate

enum class Look { AUTO, PAPER, NIGHT }

/** Ajustes que no son datos de salud. */
class Prefs(private val p: SharedPreferences) {
    var goal: Int
        get() = p.getInt("goal", 8000)
        set(v) = p.edit().putInt("goal", v).apply()
    var look: Look
        get() = runCatching { Look.valueOf(p.getString("look", null)!!) }.getOrDefault(Look.AUTO)
        set(v) = p.edit().putString("look", v.name).apply()
    var morning: Boolean
        get() = p.getBoolean("morning", false)
        set(v) = p.edit().putBoolean("morning", v).apply()
    var told: String?
        get() = p.getString("told", null)
        set(v) = p.edit().putString("told", v).apply()
}

data class State(
    /** Null mientras se abre lo guardado. */
    val connected: Boolean? = null,
    val book: Book = Book(),
    val inside: Map<String, Inside> = emptyMap(),
    val today: LocalDate = LocalDate.now(),
    val date: LocalDate = today,
    val busy: Boolean = false,
    val trouble: Trouble? = null,
    val message: String? = null,
    val goal: Int = 8000,
    val look: Look = Look.AUTO,
    val morning: Boolean = false,
    val release: Release? = null,
    val progress: Float? = null,
    val open: String? = null,
    val apk: File? = null,
) {
    /** Primera carga: aún no se sabe si hay datos o no. */
    val first get() = busy && book.syncedAt == 0L
}

interface Actions {
    fun refresh() = Unit
    fun show(date: LocalDate) = Unit
    fun connect(battery: Boolean = false) = Unit
    fun disconnect() = Unit
    fun goal(steps: Int) = Unit
    fun look(look: Look) = Unit
    fun update() = Unit
    fun read() = Unit
}

class Model(app: Application) : AndroidViewModel(app), Actions {
    private val app = app as App
    private val repo get() = app.repo
    private val prefs = this.app.prefs
    private val _state = MutableStateFlow(State(goal = prefs.goal, look = prefs.look, morning = prefs.morning))
    val state = _state.asStateFlow()
    private var ticking: Job? = null
    private var behind: Job? = null
    private var checkedAt = 0L

    init {
        viewModelScope.launch {
            val book = repo.saved()
            val today = LocalDate.now()
            val inside = repo.savedInside(today.toString())
            _state.update {
                it.copy(connected = repo.api.connected, book = book, inside = if (inside == null) emptyMap() else mapOf(inside.date to inside))
            }
            start()
        }
    }

    private var visible = false
    fun foreground(on: Boolean) { visible = on; ticking?.cancel(); if (on && _state.value.connected != null) start() }

    /** Con la app a la vista, los datos se renuevan solos cada cinco minutos. */
    private fun start() {
        if (!visible) return
        ticking?.cancel()
        ticking = viewModelScope.launch {
            launch { checkUpdate() }
            if (_state.value.connected == true) { Fresh.schedule(app, true); recall() }
            while (true) {
                val today = LocalDate.now()
                _state.update { if (it.today == today) it else it.copy(today = today, date = if (it.date == it.today) today else it.date) }
                if (_state.value.connected == true && System.currentTimeMillis() - _state.value.book.syncedAt > 2 * 60_000) refresh()
                delay(5 * 60_000)
            }
        }
    }

    /** Lo que se haya bajado en segundo plano desde la última vez. */
    private suspend fun recall() {
        val book = repo.saved()
        if (book.syncedAt <= _state.value.book.syncedAt) return
        keep(book)
        repo.savedInside(LocalDate.now().toString())?.let(::keep)
    }

    override fun refresh() {
        if (_state.value.busy) return
        _state.update { it.copy(busy = true) }
        viewModelScope.launch {
            val date = _state.value.date
            val trouble = repo.open(date.toString(), ::keep, ::keep)
            _state.update { it.copy(busy = false, trouble = trouble) }
            if (trouble == null) backstage(date)
        }
    }

    /** Lo que no corre prisa, cuando ya tienes delante lo de hoy. Si falla, se repite en la siguiente vuelta. */
    private fun backstage(date: LocalDate) {
        if (behind?.isActive == true) return
        behind = viewModelScope.launch {
            launch { quietly { repo.history()?.let(::keep) } }
            launch { quietly { repo.ahead((1L..6L).map { date.minusDays(it).toString() }, ::keep) } }
        }
    }
    private suspend fun quietly(block: suspend () -> Unit) { try { block() } catch (_: SismoException) {} }

    override fun show(date: LocalDate) {
        if (date > _state.value.today) return
        _state.update { it.copy(date = date) }
        if (_state.value.connected == true) viewModelScope.launch { attempt { look(date) }; quietly { repo.ahead(listOf(date.minusDays(1).toString()), ::keep) } }
    }

    private suspend fun look(date: LocalDate) {
        val key = date.toString()
        if (key !in _state.value.inside) repo.savedInside(key)?.let { keep(it) }
        keep(repo.inside(key))
    }
    private fun keep(b: Book) = _state.update { if (it.connected == true) it.copy(book = b) else it }
    private fun keep(i: Inside) = _state.update { it.copy(inside = it.inside + (i.date to i)) }

    private suspend fun attempt(block: suspend () -> Unit) {
        try { block() } catch (e: CancellationException) { throw e } catch (e: SismoException) { _state.update { it.copy(trouble = e.trouble) } }
    }

    override fun connect(battery: Boolean) {
        viewModelScope.launch {
            try {
                // Si ya veías la batería, volver a conectar no debe perder ese permiso.
                val url = repo.api.startLogin(battery || _state.value.book.google.battery)
                _state.update { it.copy(open = url) }
            } catch (e: SismoException) { say(e.trouble.text) }
        }
    }
    fun opened() = _state.update { it.copy(open = null) }

    fun finishLogin(handoff: String?, state: String?) {
        viewModelScope.launch {
            try {
                repo.api.finishLogin(handoff, state)
                _state.update { it.copy(connected = true, trouble = null) }
                Fresh.schedule(app, true)
                refresh()
            } catch (e: SismoException) { say("No se ha podido terminar la conexión. Vuelve a intentarlo.") }
        }
    }

    override fun disconnect() {
        viewModelScope.launch {
            behind?.cancel()
            Fresh.schedule(app, false)
            repo.forget()
            morning(false)
            _state.update { it.copy(connected = false, book = Book(), inside = emptyMap(), trouble = null, date = it.today) }
        }
    }

    override fun goal(steps: Int) { prefs.goal = steps; _state.update { it.copy(goal = steps) } }
    override fun look(look: Look) { prefs.look = look; _state.update { it.copy(look = look) } }
    fun morning(on: Boolean) { prefs.morning = on; Morning.schedule(app, on); _state.update { it.copy(morning = on) } }
    fun say(text: String) = _state.update { it.copy(message = text) }
    override fun read() = _state.update { it.copy(message = null) }

    private suspend fun checkUpdate() {
        if (System.currentTimeMillis() - checkedAt < 6 * 3_600_000) return
        // Sin red o con GitHub caído se vuelve a mirar en la siguiente apertura.
        runCatching { app.updater.newer(BuildConfig.VERSION_NAME) }.onSuccess { r -> checkedAt = System.currentTimeMillis(); _state.update { it.copy(release = r) } }
    }

    override fun update() {
        val release = _state.value.release ?: return
        if (_state.value.progress != null) return
        _state.update { it.copy(progress = 0f) }
        viewModelScope.launch {
            try {
                val apk = app.updater.download(release, File(app.cacheDir, "updates/sismo-${release.version}.apk")) { p -> _state.update { it.copy(progress = p) } }
                _state.update { it.copy(apk = apk, progress = null) }
            } catch (e: java.io.IOException) {
                _state.update { it.copy(progress = null) }
                say("No se ha podido descargar la versión nueva. Vuelve a intentarlo.")
            }
        }
    }
    fun installing() = _state.update { it.copy(apk = null) }
}
