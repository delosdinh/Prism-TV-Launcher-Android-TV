package com.prismtv.launcher.home

import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import java.security.KeyStore
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

/**
 * Where Prism keeps its Home Assistant sign-in and what Control Centre shows. In a preferences file
 * of its own ("prism_home"), left out of Backup & Restore and Android's backups: Reset Launcher
 * doesn't sign you out. The sign-in itself (a refresh token or long-lived token) is encrypted with a
 * key in the TV's Android Keystore, which never leaves the TV.
 */
class HaStore(context: Context) {
    private val sp = context.applicationContext.getSharedPreferences("prism_home", Context.MODE_PRIVATE)

    var base: String
        get() = sp.getString("base", "") ?: ""
        set(v) = sp.edit().putString("base", v).apply()

    /** The location's name in Home Assistant ("Home"). */
    var name: String
        get() = sp.getString("name", "") ?: ""
        set(v) = sp.edit().putString("name", v).apply()

    /** Settings › Smart Home › Show in Control Centre. */
    var show: Boolean
        get() = sp.getBoolean("show", true)
        set(v) = sp.edit().putBoolean("show", v).apply()

    /** The tiles in Control Centre, in order; null until chosen (Prism picks a few the first time). */
    var tiles: List<String>?
        get() = sp.getString("tiles", null)?.let { s -> s.split(',').filter { it.isNotBlank() } }
        set(v) = sp.edit().apply { if (v == null) remove("tiles") else putString("tiles", v.joinToString(",")) }.apply()

    var cameras: List<String>?
        get() = sp.getString("cameras", null)?.let { s -> s.split(',').filter { it.isNotBlank() } }
        set(v) = sp.edit().apply { if (v == null) remove("cameras") else putString("cameras", v.joinToString(",")) }.apply()

    /** The sign-in, or null when signed out (or when the TV's key can't open it, e.g. after a restore). */
    var credentials: HaCredentials?
        get() {
            val secret = sp.getString("secret", null)?.let(::decrypt) ?: return null
            return when (sp.getString("kind", "")) {
                "login" -> HaCredentials.Login(sp.getString("clientId", "") ?: "", secret)
                "token" -> HaCredentials.LongLived(secret)
                else -> null
            }
        }
        set(v) {
            val e = sp.edit()
            when (v) {
                null -> e.remove("secret").remove("kind").remove("clientId")
                is HaCredentials.Login -> e.putString("kind", "login").putString("clientId", v.clientId).putString("secret", encrypt(v.refreshToken))
                is HaCredentials.LongLived -> e.putString("kind", "token").remove("clientId").putString("secret", encrypt(v.token))
            }
            e.apply()
        }

    fun signOut() {
        sp.edit().clear().apply()
    }

    private fun key(): SecretKey {
        val ks = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
        (ks.getKey(KeyAlias, null) as? SecretKey)?.let { return it }
        val gen = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, "AndroidKeyStore")
        gen.init(
            KeyGenParameterSpec.Builder(KeyAlias, KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT)
                .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                .setKeySize(256)
                .build()
        )
        return gen.generateKey()
    }

    private fun encrypt(plain: String): String {
        val c = Cipher.getInstance("AES/GCM/NoPadding")
        c.init(Cipher.ENCRYPT_MODE, key())
        val iv = c.iv
        val data = c.doFinal(plain.toByteArray(Charsets.UTF_8))
        return Base64.encodeToString(byteArrayOf(iv.size.toByte()) + iv + data, Base64.NO_WRAP)
    }

    private fun decrypt(stored: String): String? = runCatching {
        val all = Base64.decode(stored, Base64.NO_WRAP)
        val ivLen = all[0].toInt()
        val c = Cipher.getInstance("AES/GCM/NoPadding")
        c.init(Cipher.DECRYPT_MODE, key(), GCMParameterSpec(128, all, 1, ivLen))
        String(c.doFinal(all, 1 + ivLen, all.size - 1 - ivLen), Charsets.UTF_8)
    }.getOrNull()

    private companion object {
        const val KeyAlias = "prism_home_signin"
    }
}
