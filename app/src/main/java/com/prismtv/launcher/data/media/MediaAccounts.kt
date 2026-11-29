package com.prismtv.launcher.data.media

import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import org.json.JSONArray
import java.security.KeyStore
import java.util.UUID
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

/** Seals and opens the saved sign-ins. */
interface Sealer {
    fun seal(plain: ByteArray): ByteArray?
    fun open(sealed: ByteArray): ByteArray?
}

/**
 * AES-GCM with a key that lives in the TV's Android Keystore and can't be read out of it, so the saved
 * tokens are no use off this TV (a copied preferences file or backup can't be opened elsewhere).
 */
object KeystoreSealer : Sealer {
    private const val Alias = "prism_media_v1"
    private const val Transform = "AES/GCM/NoPadding"

    @Synchronized
    private fun key(): SecretKey {
        val ks = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
        (ks.getEntry(Alias, null) as? KeyStore.SecretKeyEntry)?.let { return it.secretKey }
        val gen = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, "AndroidKeyStore")
        gen.init(
            KeyGenParameterSpec.Builder(Alias, KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT)
                .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                .setKeySize(256)
                .build()
        )
        return gen.generateKey()
    }

    override fun seal(plain: ByteArray): ByteArray? = runCatching {
        val c = Cipher.getInstance(Transform)
        c.init(Cipher.ENCRYPT_MODE, key())
        val iv = c.iv
        byteArrayOf(iv.size.toByte()) + iv + c.doFinal(plain)
    }.getOrNull()

    override fun open(sealed: ByteArray): ByteArray? = runCatching {
        val n = sealed[0].toInt()
        val c = Cipher.getInstance(Transform)
        c.init(Cipher.DECRYPT_MODE, key(), GCMParameterSpec(128, sealed, 1, n))
        c.doFinal(sealed, 1 + n, sealed.size - 1 - n)
    }.getOrNull()
}

/**
 * The signed-in media servers, sealed with [sealer] in their own preferences file ([File]). That file is
 * left out of Android's backups and Prism's own Backup & Restore, and Reset Launcher leaves it alone (sign
 * out in Settings › Home Screen › Media Servers).
 */
class MediaAccounts(context: Context, private val sealer: Sealer = KeystoreSealer) {
    private val sp = context.applicationContext.getSharedPreferences(File, Context.MODE_PRIVATE)

    /** This TV's id for Plex, Jellyfin and Emby (they list signed-in devices by it). Not a secret. */
    val clientId: String
        get() = sp.getString("clientId", null) ?: UUID.randomUUID().toString().also { sp.edit().putString("clientId", it).apply() }

    /** False when the last save couldn't be sealed (the Keystore failed): sign-ins then last until Prism restarts. */
    var savedSecurely = true
        private set

    fun load(): List<MediaAccount> {
        val raw = sp.getString("accounts", null) ?: return emptyList()
        val plain = runCatching { sealer.open(Base64.decode(raw, Base64.NO_WRAP)) }.getOrNull() ?: return emptyList()
        return runCatching {
            val a = JSONArray(String(plain, Charsets.UTF_8))
            (0 until a.length()).mapNotNull { a.optJSONObject(it)?.let(MediaAccount::fromJson) }
        }.getOrDefault(emptyList())
    }

    fun save(accounts: List<MediaAccount>): Boolean {
        if (accounts.isEmpty()) {
            sp.edit().remove("accounts").apply()
            savedSecurely = true
            return true
        }
        val json = JSONArray().apply { accounts.forEach { put(it.toJson()) } }.toString().toByteArray(Charsets.UTF_8)
        val sealed = sealer.seal(json)
        if (sealed == null) {
            // Never written in the clear: without the Keystore they're kept in memory only.
            savedSecurely = false
            return false
        }
        sp.edit().putString("accounts", Base64.encodeToString(sealed, Base64.NO_WRAP)).apply()
        savedSecurely = true
        return true
    }

    companion object {
        const val File = "prism_media"
    }
}
