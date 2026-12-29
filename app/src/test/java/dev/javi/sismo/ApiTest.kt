package dev.javi.sismo

import dev.javi.sismo.data.*
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.encodeToString
import okhttp3.mockwebserver.Dispatcher
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import okhttp3.mockwebserver.RecordedRequest
import org.junit.After
import org.junit.Assert.*
import org.junit.Test
import java.io.File
import java.io.IOException
import java.security.MessageDigest

class MemoryVault : Vault {
    val map = java.util.concurrent.ConcurrentHashMap<String, String>()
    override fun read(name: String) = map[name]
    override fun write(name: String, value: String?) { if (value == null) map.remove(name) else map[name] = value }
    override fun clear() = map.clear()
}

class ApiTest {
    private val server = MockWebServer().apply { start() }
    private val vault = MemoryVault().apply { write(Api.SESSION, "sesion") }
    private val api = Api(httpClient(), vault, server.url("/").toString(), 0)
    @After fun stop() = server.shutdown()

    private fun reply(code: Int, body: String = "{}", vararg headers: Pair<String, String>) =
        server.enqueue(MockResponse().setResponseCode(code).setBody(body).apply { headers.forEach { setHeader(it.first, it.second) } })
    private fun trouble(block: suspend () -> Unit) = try { runBlocking { block() }; null } catch (e: SismoException) { e.trouble }
    private val sync = """{"today":"2026-12-29","from":"2026-12-23","updatedAt":"x","days":[{"date":"2026-12-29","steps":10,"rest":54.0}],
        "nights":[{"date":"2026-12-29","start":-30,"end":400,"asleep":380,"stages":{"DEEP":60},"segments":[["DEEP",-30,30]],"naps":[]}],"workouts":[],"device":null,"missing":[],"google":{"expiresAt":null,"battery":false},"nuevo":1}"""

    @Test fun readsTheServerAnswerAndRenewsTheSession() = runBlocking {
        reply(200, sync, "X-Sismo-Session" to "nueva")
        val s = api.sync("Europe/Madrid", 7)
        assertEquals(Segment("DEEP", -30, 30), s.nights[0].segments[0]); assertEquals(10, s.days[0].steps)
        val r = server.takeRequest()
        assertEquals("/v2/sync?timezone=Europe%2FMadrid&days=7", r.path!!.replace("Europe/Madrid", "Europe%2FMadrid")); assertEquals("Bearer sesion", r.getHeader("Authorization"))
        assertEquals("nueva", vault.read(Api.SESSION))
    }
    @Test fun everyFailureSaysWhatToDo() {
        for ((code, detail, expected) in listOf(
            Triple(401, "x", Trouble.SESSION), Triple(403, "x", Trouble.ACCOUNT), Triple(409, "google_expired", Trouble.EXPIRED),
            Triple(409, "google_permission", Trouble.PERMISSION), Triple(502, "google_unavailable", Trouble.GOOGLE),
        )) { reply(code, """{"detail":"$detail"}"""); assertEquals(expected, trouble { api.sync("UTC", 7) }) }
        // Un permiso caducado no borra la sesión ni lo guardado.
        assertEquals("sesion", vault.read(Api.SESSION))
    }
    @Test fun retriesOnceWhenTheServerIsWakingUp() = runBlocking {
        reply(503); reply(200, sync)
        assertEquals("2026-12-29", api.sync("UTC", 7).today); assertEquals(2, server.requestCount)
    }
    @Test fun offlineIsNotTheServersFault() { server.shutdown(); assertEquals(Trouble.OFFLINE, trouble { api.sync("UTC", 7) }) }

    @Test fun loginChecksTheStateItStarted() = runBlocking {
        vault.clear()
        reply(200, """{"authorizationUrl":"https://accounts.google.com/o/x","state":"s"}""")
        assertEquals("https://accounts.google.com/o/x", api.startLogin(false))
        val url = server.takeRequest().requestUrl!!
        assertEquals("sismo", url.queryParameter("client")); assertEquals("false", url.queryParameter("device"))
        val state = url.queryParameter("app_state")
        reply(200, """{"sessionToken":"t","email":"e"}""")
        api.finishLogin("ticket", state)
        assertTrue(api.connected); assertTrue(server.takeRequest().body.readUtf8().contains("\"handoff\":\"ticket\""))
        // Un enlace que no hemos pedido no puede entrar.
        assertEquals(Trouble.SESSION, trouble { api.finishLogin("otro", "otro") })
    }
    @Test fun loginNeverOpensAnotherSite() {
        reply(200, """{"authorizationUrl":"https://malo.example/","state":"s"}"""); assertEquals(Trouble.SERVER, trouble { api.startLogin(false) })
    }

    @Test fun asksForTheWholeHistoryOnceADay() = runBlocking {
        var now = 1_000_000_000_000L
        val repo = Repo(api, vault) { now }
        fun days() = server.takeRequest().requestUrl!!.queryParameter("days")
        reply(200, sync); repo.refresh(); assertEquals("7", days())
        reply(200, sync); assertNotNull(repo.history()); assertEquals("90", days())
        assertNull(repo.history())
        now += 25 * 3_600_000L; reply(200, sync); assertNotNull(repo.history()); assertEquals("90", days())
        assertEquals(1, repo.saved().nights.size)
        repo.forget(); assertTrue(vault.map.isEmpty())
    }
    /** La tira no espera al resumen, que es lo lento. */
    @Test fun theStripDoesNotWaitForTheSummary() = runBlocking {
        val shown = mutableListOf<String>()
        server.dispatcher = object : Dispatcher() {
            override fun dispatch(request: RecordedRequest) =
                if ("/v2/day" in request.path!!) MockResponse().setBody("""{"date":"2026-12-29"}""")
                else MockResponse().setBody(sync).setBodyDelay(700, java.util.concurrent.TimeUnit.MILLISECONDS)
        }
        assertNull(Repo(api, vault).open("2026-12-29", { shown += "resumen" }, { shown += "tira" }))
        assertEquals(listOf("tira", "resumen"), shown)
    }
    @Test fun disconnectingHalfwayLeavesNothingBehind() = runBlocking {
        val repo = Repo(api, vault)
        server.dispatcher = object : Dispatcher() {
            override fun dispatch(request: RecordedRequest): MockResponse { vault.clear(); return MockResponse().setBody(sync).setHeader("X-Sismo-Session", "nueva") }
        }
        repo.refresh(); assertTrue(vault.map.isEmpty())
    }
    @Test fun settledDaysAreNotAskedAgain() = runBlocking {
        val repo = Repo(api, vault)
        reply(200, """{"date":"2026-01-10","pulse":[[1,60,55,70]],"steps":[]}"""); repo.inside("2026-01-10")
        assertEquals(60, repo.inside("2026-01-10").pulse[0][1]); assertEquals(1, server.requestCount)
    }

    @Test fun updateIsCheckedAgainstItsFingerprint() = runBlocking {
        val sha = MessageDigest.getInstance("SHA-256").digest("apk".toByteArray()).joinToString("") { "%02x".format(it) }
        fun latest(d: String?) = """{"tag_name":"v1.2.0","body":"Notas","assets":[{"name":"s.apk","browser_download_url":"${server.url("/s.apk")}","size":3${if (d == null) "" else ",\"digest\":\"sha256:$d\""}}]}"""
        val updater = Updater(httpClient(), "a/b", server.url("/").toString().trimEnd('/'))
        val target = File.createTempFile("sismo", "").let { it.delete(); File(it, "x.apk") }
        reply(200, latest(sha)); val r = updater.newer("1.0.0")!!
        reply(200, "apk"); assertEquals("apk", updater.download(r, target) {}.readText())
        reply(200, "otro"); try { updater.download(r, target) {}; fail() } catch (_: IOException) {}
        assertFalse(target.exists())
        reply(200, latest(sha)); assertNull(updater.newer("1.2.0"))
        reply(200, latest(null)); assertNull(updater.newer("1.0.0"))
    }
    @Test fun bookSurvivesBeingSaved() { assertEquals(Sample.book, JSON.decodeFromString<Book>(JSON.encodeToString(Sample.book))) }
}
