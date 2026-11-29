package com.prismtv.launcher.home

import org.json.JSONObject
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URI
import java.net.URL
import java.net.URLEncoder

/** How Prism signs in to Home Assistant. */
sealed class HaCredentials {
    /**
     * Home Assistant's own sign-in (on the phone or the TV): a refresh token that lasts until it's
     * revoked, and the half-hour access tokens it gives.
     */
    data class Login(
        val clientId: String,
        val refreshToken: String,
        val accessToken: String = "",
        val expiresAt: Long = 0L,
    ) : HaCredentials()

    /** A long-lived access token made in Home Assistant (Profile › Security). */
    data class LongLived(val token: String) : HaCredentials()
}

class HaAuthException(message: String, val invalid: Boolean = false) : IOException(message)

/** A reply from Home Assistant's REST API. */
class HaResponse(val code: Int, val body: ByteArray, val contentType: String?) {
    val text: String get() = body.toString(Charsets.UTF_8)
    fun json(): JSONObject = JSONObject(text)
}

/** Home Assistant's REST API and sign-in (homeassistant/components/auth). Blocking: call off the main thread. */
object HaAuth {
    /**
     * Home Assistant identifies apps by a web address (IndieAuth). It accepts a local network address
     * here, and a redirect on the same address needs nothing else checked, so the TV's own sign-in page
     * is both: Home Assistant lists the sign-in under this name in your profile.
     */
    fun clientId(tvHost: String, port: Int): String = "http://${hostForUrl(tvHost)}:$port/"

    fun authorizeUrl(base: String, clientId: String, redirectUri: String, state: String): String =
        "$base/auth/authorize?response_type=code" +
            "&client_id=${enc(clientId)}&redirect_uri=${enc(redirectUri)}&state=${enc(state)}"

    /** An authorisation code (from the sign-in page or the TV's own sign-in) for tokens. */
    fun exchangeCode(base: String, clientId: String, code: String): HaCredentials.Login {
        val r = request("POST", "$base/auth/token", form = mapOf("grant_type" to "authorization_code", "code" to code, "client_id" to clientId))
        if (r.code != 200) throw HaAuthException("Home Assistant didn't accept the sign-in (${r.code}).", invalid = r.code in 400..403)
        val o = r.json()
        return HaCredentials.Login(
            clientId = clientId,
            refreshToken = o.getString("refresh_token"),
            accessToken = o.getString("access_token"),
            expiresAt = System.currentTimeMillis() + o.optLong("expires_in", 1800) * 1000,
        )
    }

    /** A fresh access token. [HaAuthException.invalid] when the sign-in was revoked in Home Assistant. */
    fun refresh(base: String, c: HaCredentials.Login): HaCredentials.Login {
        val r = request("POST", "$base/auth/token", form = mapOf("grant_type" to "refresh_token", "refresh_token" to c.refreshToken, "client_id" to c.clientId))
        if (r.code != 200) throw HaAuthException("Home Assistant refused the sign-in (${r.code}).", invalid = r.code in 400..403)
        val o = r.json()
        return c.copy(accessToken = o.getString("access_token"), expiresAt = System.currentTimeMillis() + o.optLong("expires_in", 1800) * 1000)
    }

    /** Sign Out: ends this TV's sign-in in Home Assistant too (it disappears from your profile). */
    fun revoke(base: String, c: HaCredentials) {
        if (c !is HaCredentials.Login) return
        runCatching { request("POST", "$base/auth/revoke", form = mapOf("token" to c.refreshToken)) }
            .onFailure { runCatching { request("POST", "$base/auth/token", form = mapOf("action" to "revoke", "token" to c.refreshToken)) } }
    }

    /** Checks an address is Home Assistant (its API answers, if only to say it needs signing in). */
    fun probe(base: String, timeoutMs: Int = 4_000): Boolean = runCatching {
        val r = request("GET", "$base/api/", timeoutMs = timeoutMs)
        r.code == 401 && r.text.contains("Unauthorized") || r.code == 200 && r.text.contains("API running")
    }.getOrDefault(false)

    /** Checks a long-lived token (Home Assistant's API answers with it). */
    fun checkToken(base: String, token: String): Boolean {
        val r = request("GET", "$base/api/", bearer = token)
        if (r.code == 401 || r.code == 403) return false
        if (r.code != 200) throw IOException("Home Assistant answered ${r.code}")
        return true
    }

    /** The location's name (Settings › General in Home Assistant), e.g. "Home". */
    fun locationName(base: String, token: String): String? = runCatching {
        val r = request("GET", "$base/api/config", bearer = token)
        if (r.code == 200) r.json().optString("location_name").ifBlank { null } else null
    }.getOrNull()

    // ------------------------------------------------------------------ HTTP

    fun request(
        method: String,
        url: String,
        bearer: String? = null,
        form: Map<String, String>? = null,
        json: JSONObject? = null,
        timeoutMs: Int = 10_000,
        maxBytes: Int = 16 * 1024 * 1024,
    ): HaResponse {
        val c = URL(url).openConnection() as HttpURLConnection
        c.connectTimeout = timeoutMs
        c.readTimeout = timeoutMs.coerceAtLeast(10_000)
        c.instanceFollowRedirects = false
        c.requestMethod = method
        c.setRequestProperty("User-Agent", "PrismTV")
        if (bearer != null) c.setRequestProperty("Authorization", "Bearer $bearer")
        try {
            val body = when {
                form != null -> form.entries.joinToString("&") { "${enc(it.key)}=${enc(it.value)}" }.toByteArray() to "application/x-www-form-urlencoded"
                json != null -> json.toString().toByteArray() to "application/json"
                else -> null
            }
            if (body != null) {
                c.doOutput = true
                c.setRequestProperty("Content-Type", body.second)
                c.setFixedLengthStreamingMode(body.first.size)
                c.outputStream.use { it.write(body.first) }
            }
            val code = c.responseCode
            val stream = if (code >= 400) c.errorStream else c.inputStream
            val bytes = stream?.use { input ->
                val out = java.io.ByteArrayOutputStream()
                val buf = ByteArray(16 * 1024)
                while (true) {
                    val n = input.read(buf)
                    if (n < 0) break
                    out.write(buf, 0, n)
                    if (out.size() > maxBytes) throw IOException("Reply too large")
                }
                out.toByteArray()
            } ?: ByteArray(0)
            return HaResponse(code, bytes, c.contentType)
        } finally {
            c.disconnect()
        }
    }

    /**
     * An address as typed ("192.168.1.20", "homeassistant.local:8123", "https://ha.example.com/") made
     * into the form Prism keeps: scheme, host and port, no trailing slash. Home Assistant's own port is
     * 8123, so a plain host gets it.
     */
    fun normalise(input: String): String? {
        var s = input.trim().trimEnd('/')
        if (s.isEmpty()) return null
        if (!s.contains("://")) s = "http://$s"
        val uri = runCatching { URI(s) }.getOrNull() ?: return null
        val scheme = uri.scheme?.lowercase()?.takeIf { it == "http" || it == "https" } ?: return null
        val host = uri.host ?: return null
        val port = when {
            uri.port > 0 -> uri.port
            // An address with its own scheme keeps the scheme's port; a bare host is Home Assistant's 8123.
            input.contains("://") -> if (scheme == "https") 443 else 80
            else -> 8123
        }
        val default = scheme == "https" && port == 443 || scheme == "http" && port == 80
        val path = uri.rawPath.orEmpty().trimEnd('/')
        return "$scheme://${hostForUrl(host)}${if (default) "" else ":$port"}$path"
    }

    /** The WebSocket address for a base address. */
    fun websocketUrl(base: String): String = when {
        base.startsWith("https://") -> "wss://" + base.removePrefix("https://")
        else -> "ws://" + base.removePrefix("http://")
    } + "/api/websocket"

    /** "Home Assistant at 192.168.1.20" in a row: the host and any port that isn't the usual. */
    fun shortAddress(base: String): String = base.substringAfter("://").removeSuffix(":80").removeSuffix(":443")

    private fun hostForUrl(host: String) = if (host.contains(':') && !host.startsWith("[")) "[$host]" else host

    internal fun enc(s: String): String = URLEncoder.encode(s, "UTF-8")
}
