package com.prismtv.launcher.data.media

import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL

/** A server answered with an error ([code] is its HTTP status: 401 for a wrong password). */
class MediaHttpError(val code: Int, message: String) : IOException(message)

/** Plain HTTP for the media server clients: short timeouts, so a server that's off doesn't hold up Home. */
internal object MediaHttp {
    fun get(url: String, headers: Map<String, String>, connectMs: Int = 4000, readMs: Int = 8000): String =
        send("GET", url, headers, null, null, connectMs, readMs)

    fun post(
        url: String,
        headers: Map<String, String>,
        body: String? = null,
        contentType: String = "application/json",
        connectMs: Int = 4000,
        readMs: Int = 8000,
    ): String = send("POST", url, headers, body, contentType, connectMs, readMs)

    private fun send(
        method: String,
        url: String,
        headers: Map<String, String>,
        body: String?,
        contentType: String?,
        connectMs: Int,
        readMs: Int,
    ): String {
        val c = URL(url).openConnection() as HttpURLConnection
        try {
            c.requestMethod = method
            c.connectTimeout = connectMs
            c.readTimeout = readMs
            c.instanceFollowRedirects = true
            c.useCaches = false
            headers.forEach { (k, v) -> c.setRequestProperty(k, v) }
            if (method == "POST") {
                c.doOutput = true
                if (contentType != null) c.setRequestProperty("Content-Type", contentType)
                c.outputStream.use { it.write((body ?: "").toByteArray()) }
            }
            val code = c.responseCode
            if (code >= 400) {
                // Never the URL itself in the message: Plex addresses can carry a token.
                throw MediaHttpError(code, "HTTP $code from ${URL(url).host}")
            }
            return (c.inputStream ?: return "").use { it.readBytes().toString(Charsets.UTF_8) }
        } finally {
            c.disconnect()
        }
    }
}
