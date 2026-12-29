package dev.javi.sismo.data

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import kotlinx.serialization.SerializationException
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import java.io.IOException
import java.security.MessageDigest
import java.security.SecureRandom
import java.util.Base64
import java.util.concurrent.TimeUnit

/** Por qué no han llegado los datos, dicho como lo que puedes hacer tú. */
enum class Trouble(val text: String, val reconnect: Boolean = false) {
    OFFLINE("No hay conexión a internet."),
    GOOGLE("Google Health no responde ahora mismo."),
    SERVER("El servidor de Sismo no responde ahora mismo."),
    EXPIRED("Google ha caducado el permiso para leer tu pulsera.", true),
    PERMISSION("Falta algún permiso de Google Health. Al conectar, deja todas las casillas marcadas.", true),
    SESSION("Tu sesión ha terminado.", true),
    ACCOUNT("Esa cuenta de Google no es la de esta app.", true),
}

class SismoException(val trouble: Trouble, cause: Throwable? = null) : IOException(trouble.name, cause)

fun httpClient(): OkHttpClient = OkHttpClient.Builder()
    // El servidor se apaga cuando nadie lo usa y tarda unos segundos en arrancar.
    .connectTimeout(15, TimeUnit.SECONDS).readTimeout(50, TimeUnit.SECONDS).callTimeout(60, TimeUnit.SECONDS).build()

class Api(private val http: OkHttpClient, private val vault: Vault, server: String, private val pause: Long = 1500) {
    private val base = server.toHttpUrl()

    val connected get() = vault.read(SESSION) != null

    suspend fun sync(zone: String, days: Int): Sync =
        get(url("v2/sync").addQueryParameter("timezone", zone).addQueryParameter("days", "$days").build())

    suspend fun day(zone: String, date: String): Inside =
        get(url("v2/day").addQueryParameter("timezone", zone).addQueryParameter("date", date).build())

    // --- entrar con Google (PKCE) ---------------------------------------------

    @Serializable private data class Pending(val state: String, val verifier: String)

    /** Dirección de Google en la que se da el permiso. */
    suspend fun startLogin(battery: Boolean): String = withContext(Dispatchers.IO) {
        val pending = Pending(random(24), random(32))
        val challenge = B64.encodeToString(MessageDigest.getInstance("SHA-256").digest(pending.verifier.toByteArray()))
        val body = send(
            Request.Builder().url(
                url("auth/google/start").addQueryParameter("app_state", pending.state).addQueryParameter("code_challenge", challenge)
                    .addQueryParameter("client", "sismo").addQueryParameter("device", "$battery").build(),
            ).build(),
        ).body
        val target = field(body, "authorizationUrl")
        if (target?.startsWith("https://accounts.google.com/") != true) throw SismoException(Trouble.SERVER)
        vault.write(PENDING, JSON.encodeToString(pending))
        target
    }

    suspend fun finishLogin(handoff: String?, state: String?) = withContext(Dispatchers.IO) {
        val pending = vault.read(PENDING)?.let { JSON.decodeFromString<Pending>(it) }
        vault.write(PENDING, null)
        if (handoff == null || pending == null || pending.state != state) throw SismoException(Trouble.SESSION)
        val json = JSON.encodeToString(mapOf("handoff" to handoff, "app_state" to pending.state, "code_verifier" to pending.verifier))
        val body = send(
            Request.Builder().url(url("auth/google/exchange").build()).post(json.toRequestBody("application/json".toMediaType())).build(),
        ).body
        vault.write(SESSION, field(body, "sessionToken") ?: throw SismoException(Trouble.SERVER))
    }

    // --- peticiones -------------------------------------------------------------

    private class Answer(val body: String, val session: String?)

    private suspend inline fun <reified T> get(url: HttpUrl): T = withContext(Dispatchers.IO) {
        val session = vault.read(SESSION) ?: throw SismoException(Trouble.SESSION)
        val request = Request.Builder().url(url).header("Authorization", "Bearer $session").build()
        val answer = try { send(request) } catch (e: SismoException) {
            // Un segundo intento cubre el cambio de wifi a datos y el arranque del servidor.
            if (e.trouble != Trouble.OFFLINE && e.trouble != Trouble.SERVER) throw e
            delay(pause)
            send(request)
        }
        answer.session?.let { if (connected) vault.write(SESSION, it) }
        try { JSON.decodeFromString<T>(answer.body) } catch (e: SerializationException) { throw SismoException(Trouble.SERVER, e) }
    }

    private fun send(request: Request): Answer {
        val response = try { http.newCall(request).execute() } catch (e: IOException) { throw SismoException(Trouble.OFFLINE, e) }
        response.use { res ->
            val body = try { res.body!!.string() } catch (e: IOException) { throw SismoException(Trouble.OFFLINE, e) }
            if (res.isSuccessful) return Answer(body, res.header("X-Sismo-Session"))
            val detail = field(body, "detail")
            throw SismoException(
                when {
                    res.code == 401 -> Trouble.SESSION
                    res.code == 403 -> Trouble.ACCOUNT
                    detail == "google_expired" -> Trouble.EXPIRED
                    detail == "google_permission" -> Trouble.PERMISSION
                    detail == "google_unavailable" -> Trouble.GOOGLE
                    else -> Trouble.SERVER
                },
            )
        }
    }

    private fun url(path: String) = base.newBuilder().addPathSegments(path)
    private fun field(body: String, name: String) =
        runCatching { JSON.parseToJsonElement(body).jsonObject[name]?.jsonPrimitive?.takeIf { it.isString }?.content }.getOrNull()
    private fun random(bytes: Int) = B64.encodeToString(ByteArray(bytes).also(SecureRandom()::nextBytes))

    companion object {
        const val SESSION = "session"
        private const val PENDING = "pending"
        private val B64 = Base64.getUrlEncoder().withoutPadding()
    }
}
