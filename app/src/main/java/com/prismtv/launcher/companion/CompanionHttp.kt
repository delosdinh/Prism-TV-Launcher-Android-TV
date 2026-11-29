package com.prismtv.launcher.companion

import java.io.ByteArrayOutputStream
import java.io.InputStream
import java.io.OutputStream

/** A request the companion server accepts: GET for the page's files, POST for the (encrypted) API. */
class HttpRequest(
    val method: String,
    val path: String,
    /** Header names in lower case; a repeated header keeps its first value. */
    val headers: Map<String, String>,
    val body: ByteArray,
) {
    fun header(name: String): String? = headers[name.lowercase()]
}

/** A request that's refused before it reaches the companion: answered with [status] and closed. */
class HttpError(val status: Int, message: String) : Exception(message)

/**
 * Just enough HTTP/1.1 for the phone page, and nothing a browser doesn't need: GET and POST only, a
 * Content-Length body (no chunked uploads), one request per connection, and hard limits on the header
 * and body sizes so a stray client can't make the TV hold a lot of memory.
 */
object CompanionHttp {
    const val MaxHeaderBytes = 16 * 1024

    /**
     * Reads one request from [input]. [maxBody] gives the largest body allowed for a method and path
     * (0 refuses any body). Throws [HttpError] for anything malformed or too big.
     */
    fun read(input: InputStream, maxBody: (method: String, path: String) -> Int): HttpRequest {
        val head = readHead(input)
        val lines = head.split("\r\n").let { if (it.size == 1) head.split("\n") else it }
        val start = lines.first().split(' ')
        if (start.size != 3 || !start[2].startsWith("HTTP/1.")) throw HttpError(400, "bad request line")
        val method = start[0]
        if (method != "GET" && method != "POST") throw HttpError(405, "method")
        val target = start[1]
        if (!target.startsWith("/") || target.length > 512) throw HttpError(400, "target")
        val path = target.substringBefore('?').substringBefore('#')
        val headers = LinkedHashMap<String, String>()
        for (line in lines.drop(1)) {
            if (line.isEmpty()) continue
            val colon = line.indexOf(':')
            if (colon <= 0) throw HttpError(400, "header")
            val name = line.substring(0, colon).trim().lowercase()
            if (name !in headers) headers[name] = line.substring(colon + 1).trim()
        }
        if (headers.containsKey("transfer-encoding")) throw HttpError(411, "chunked bodies aren't accepted")
        val length = headers["content-length"]?.let { it.toLongOrNull() ?: throw HttpError(400, "content-length") } ?: 0L
        if (length < 0) throw HttpError(400, "content-length")
        if (length > maxBody(method, path)) throw HttpError(413, "body too large")
        if (method == "POST" && !headers.containsKey("content-length")) throw HttpError(411, "length required")
        val body = ByteArray(length.toInt())
        var got = 0
        while (got < body.size) {
            val n = input.read(body, got, body.size - got)
            if (n < 0) throw HttpError(400, "body ended early")
            got += n
        }
        return HttpRequest(method, path, headers, body)
    }

    /** The bytes up to the blank line after the headers (which isn't included). */
    private fun readHead(input: InputStream): String {
        val buf = ByteArrayOutputStream(1024)
        var last4 = 0
        while (true) {
            val b = input.read()
            if (b < 0) throw HttpError(400, if (buf.size() == 0) "empty" else "headers ended early")
            buf.write(b)
            last4 = (last4 shl 8) or b
            if (last4 == 0x0d0a0d0a) return buf.toString(Charsets.ISO_8859_1.name()).dropLast(4)
            if (last4 and 0xffff == 0x0a0a) return buf.toString(Charsets.ISO_8859_1.name()).dropLast(2)
            if (buf.size() > MaxHeaderBytes) throw HttpError(431, "headers too large")
        }
    }

    private val reasons = mapOf(
        200 to "OK", 204 to "No Content", 400 to "Bad Request", 401 to "Unauthorized", 403 to "Forbidden",
        404 to "Not Found", 405 to "Method Not Allowed", 409 to "Conflict", 411 to "Length Required",
        413 to "Payload Too Large", 421 to "Misdirected Request", 429 to "Too Many Requests",
        431 to "Request Header Fields Too Large", 500 to "Internal Server Error", 503 to "Service Unavailable",
    )

    /** Headers every response carries: nothing is cached, framed, sniffed or sent on as a referrer. */
    private val common = listOf(
        "Cache-Control" to "no-store",
        "X-Content-Type-Options" to "nosniff",
        "Referrer-Policy" to "no-referrer",
        "X-Frame-Options" to "DENY",
        "Cross-Origin-Resource-Policy" to "same-origin",
        "Connection" to "close",
    )

    fun write(out: OutputStream, status: Int, contentType: String?, body: ByteArray, extra: List<Pair<String, String>> = emptyList()) {
        val sb = StringBuilder()
        sb.append("HTTP/1.1 ").append(status).append(' ').append(reasons[status] ?: "Status").append("\r\n")
        if (contentType != null) sb.append("Content-Type: ").append(contentType).append("\r\n")
        sb.append("Content-Length: ").append(body.size).append("\r\n")
        for ((k, v) in common + extra) sb.append(k).append(": ").append(v).append("\r\n")
        sb.append("\r\n")
        out.write(sb.toString().toByteArray(Charsets.ISO_8859_1))
        out.write(body)
        out.flush()
    }
}
