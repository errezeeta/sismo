package dev.javi.sismo.data

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.File
import java.io.IOException
import java.security.MessageDigest

data class Release(val version: String, val notes: String, val url: String, val size: Long, val sha256: String)

/** Versiones nuevas desde las releases públicas del repositorio, sin cuenta ni token. */
class Updater(private val http: OkHttpClient, private val repo: String, private val base: String = "https://api.github.com") {
    @Serializable private data class Asset(val name: String, val browser_download_url: String, val size: Long = 0, val digest: String? = null)
    @Serializable private data class Latest(val tag_name: String, val body: String? = null, val assets: List<Asset> = emptyList())

    suspend fun newer(current: String): Release? = withContext(Dispatchers.IO) {
        val request = Request.Builder().url("$base/repos/$repo/releases/latest").header("Accept", "application/vnd.github+json").build()
        http.newCall(request).execute().use { res ->
            if (!res.isSuccessful) throw IOException("GitHub ${res.code}")
            val latest = JSON.decodeFromString<Latest>(res.body!!.string())
            val version = latest.tag_name.removePrefix("v")
            val apk = latest.assets.firstOrNull { it.name.endsWith(".apk") } ?: return@use null
            // Sin huella no se puede comprobar la descarga, así que no se ofrece.
            val sha = apk.digest?.removePrefix("sha256:") ?: return@use null
            if (isNewer(version, current)) Release(version, latest.body.orEmpty().trim(), apk.browser_download_url, apk.size, sha) else null
        }
    }

    suspend fun download(r: Release, target: File, progress: (Float) -> Unit): File = withContext(Dispatchers.IO) {
        target.parentFile?.run { deleteRecursively(); mkdirs() }
        val sha = MessageDigest.getInstance("SHA-256")
        val client = http.newBuilder().callTimeout(0, java.util.concurrent.TimeUnit.SECONDS).build()
        client.newCall(Request.Builder().url(r.url).build()).execute().use { res ->
            if (!res.isSuccessful) throw IOException("Descarga ${res.code}")
            var total = 0L
            res.body!!.byteStream().use { input ->
                target.outputStream().use { out ->
                    val buffer = ByteArray(64 * 1024)
                    while (true) {
                        val n = input.read(buffer)
                        if (n < 0) break
                        out.write(buffer, 0, n); sha.update(buffer, 0, n); total += n
                        if (r.size > 0) progress(total.toFloat() / r.size)
                    }
                }
            }
        }
        if (!sha.digest().joinToString("") { "%02x".format(it) }.equals(r.sha256, true)) {
            target.delete()
            throw IOException("La descarga está dañada")
        }
        target
    }

    companion object {
        fun isNewer(a: String, b: String): Boolean {
            val x = a.split(".").map { it.toIntOrNull() ?: return false }
            val y = b.split(".").map { it.toIntOrNull() ?: 0 }
            for (i in 0 until maxOf(x.size, y.size)) x.getOrElse(i) { 0 }.compareTo(y.getOrElse(i) { 0 }).let { if (it != 0) return it > 0 }
            return false
        }
    }
}
