package dev.javi.sismo.data

import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.AtomicFile
import java.io.File
import java.security.KeyStore
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

interface Vault {
    fun read(name: String): String?
    fun write(name: String, value: String?)
    fun clear()
}

/** Ficheros cifrados con una clave que no sale del Android Keystore: son datos de salud. */
class KeystoreVault(context: Context) : Vault {
    private val dir = File(context.filesDir, "vault").apply { mkdirs() }

    private val key: SecretKey by lazy {
        val ks = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
        (ks.getKey(ALIAS, null) as? SecretKey) ?: KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, "AndroidKeyStore").run {
            init(
                KeyGenParameterSpec.Builder(ALIAS, KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT)
                    .setBlockModes(KeyProperties.BLOCK_MODE_GCM).setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                    .setKeySize(256).build(),
            )
            generateKey()
        }
    }

    @Synchronized
    override fun read(name: String): String? {
        val file = File(dir, name)
        if (!file.exists()) return null
        return runCatching {
            val raw = AtomicFile(file).readFully()
            val c = Cipher.getInstance(MODE)
            c.init(Cipher.DECRYPT_MODE, key, GCMParameterSpec(128, raw, 0, 12))
            String(c.doFinal(raw, 12, raw.size - 12))
        }.getOrNull()
    }

    @Synchronized
    override fun write(name: String, value: String?) {
        val file = AtomicFile(File(dir, name))
        if (value == null) { file.delete(); return }
        val c = Cipher.getInstance(MODE)
        c.init(Cipher.ENCRYPT_MODE, key)
        val raw = c.iv + c.doFinal(value.toByteArray())
        val out = file.startWrite()
        try { out.write(raw); file.finishWrite(out) } catch (e: java.io.IOException) { file.failWrite(out); throw e }
    }

    @Synchronized
    override fun clear() { dir.listFiles()?.forEach { it.delete() } }

    private companion object { const val ALIAS = "sismo"; const val MODE = "AES/GCM/NoPadding" }
}
