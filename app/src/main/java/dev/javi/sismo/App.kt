package dev.javi.sismo

import android.Manifest
import android.app.Application
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.provider.Settings
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.viewModels
import androidx.browser.customtabs.CustomTabsIntent
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.core.content.FileProvider
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import dev.javi.sismo.data.*
import dev.javi.sismo.ui.Root
import java.io.File

class App : Application() {
    val http by lazy { httpClient() }
    val vault: Vault by lazy { KeystoreVault(this) }
    val repo by lazy { Repo(Api(http, vault, BuildConfig.SERVER), vault) }
    val updater by lazy { Updater(http, BuildConfig.REPO) }
    val prefs by lazy { Prefs(getSharedPreferences("ajustes", MODE_PRIVATE)) }
}

class MainActivity : ComponentActivity() {
    private val model: Model by viewModels()

    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge()
        super.onCreate(savedInstanceState)
        if (savedInstanceState == null) callback(intent)
        setContent {
            val state by model.state.collectAsStateWithLifecycle()
            LaunchedEffect(state.open) { state.open?.let { model.opened(); browse(it) } }
            LaunchedEffect(state.picture) { state.picture?.let { model.shared(); send(it) } }
            LaunchedEffect(state.apk) { state.apk?.let { model.installing(); install(it) } }
            Root(state, model, onAlert = ::alert)
        }
    }

    override fun onStart() { super.onStart(); model.foreground(true) }
    override fun onStop() { super.onStop(); model.foreground(false) }
    override fun onNewIntent(intent: Intent) { super.onNewIntent(intent); callback(intent) }

    private fun callback(intent: Intent?) {
        val uri = intent?.data ?: return
        if (uri.scheme != "sismo" || uri.host != "oauth") return
        if (uri.getQueryParameter("error") != null) model.say("No se ha dado el permiso a Google Health.")
        else model.finishLogin(uri.getQueryParameter("handoff"), uri.getQueryParameter("app_state"))
        intent.data = null
    }

    private fun browse(url: String) {
        runCatching { CustomTabsIntent.Builder().build().launchUrl(this, Uri.parse(url)) }
            .onFailure { model.say("No se ha podido abrir el navegador.") }
    }

    private var asking: Alert? = null
    private val askNotifications = registerForActivityResult(ActivityResultContracts.RequestPermission()) { ok ->
        if (ok) asking?.let { model.alert(it, true) } else model.say("Sin permiso de notificaciones no hay aviso. Actívalo en los ajustes de Android.")
    }

    private fun alert(a: Alert, on: Boolean) {
        if (!on || Notices.allowed(this)) model.alert(a, on)
        else { asking = a; askNotifications.launch(Manifest.permission.POST_NOTIFICATIONS) }
    }

    private fun send(image: File) {
        val uri = FileProvider.getUriForFile(this, "$packageName.files", image)
        val send = Intent(Intent.ACTION_SEND).setType("image/png").putExtra(Intent.EXTRA_STREAM, uri).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        send.clipData = android.content.ClipData.newRawUri(null, uri)
        startActivity(Intent.createChooser(send, null))
    }

    private fun install(apk: File) {
        if (!packageManager.canRequestPackageInstalls()) {
            model.say("Permite que Sismo instale aplicaciones y vuelve a pulsar Actualizar.")
            startActivity(Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES, Uri.parse("package:$packageName")))
            return
        }
        val uri = FileProvider.getUriForFile(this, "$packageName.files", apk)
        runCatching {
            startActivity(
                Intent(Intent.ACTION_VIEW).setDataAndType(uri, "application/vnd.android.package-archive").addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION),
            )
        }.onFailure { model.say("Android no ha podido abrir el instalador.") }
    }
}
