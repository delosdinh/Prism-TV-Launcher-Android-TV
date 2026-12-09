package com.prismtv.launcher.home

import java.io.BufferedInputStream
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream
import java.net.InetSocketAddress
import java.net.Socket
import java.net.URI
import java.security.MessageDigest
import java.security.SecureRandom
import javax.net.ssl.SSLSocket
import javax.net.ssl.SSLSocketFactory

/**
 * A small WebSocket client (RFC 6455) for Home Assistant's `/api/websocket`: text messages, the
 * server's pings, and close. Prism has no HTTP library with WebSockets, and Home Assistant needs nothing
 * more than this. [connect] blocks until the handshake is done; messages then arrive on a reader thread
 * of their own, through [Listener].
 */
class HaWebSocket(private val url: String, private val listener: Listener) {
    interface Listener {
        fun onText(text: String)
        /** The connection ended: [error] is null after [close] or a close from the server. */
        fun onClosed(error: Throwable?)
    }

    private var socket: Socket? = null
    private var output: OutputStream? = null
    private val writeLock = Any()
    @Volatile private var closed = false
    private val random = SecureRandom()

    /** Opens the connection (blocking) and starts reading. Throws if Home Assistant can't be reached. */
    fun connect(connectTimeoutMs: Int = 8_000) {
        val uri = URI(url)
        val secure = when (uri.scheme) {
            "wss", "https" -> true
            "ws", "http" -> false
            else -> throw IOException("Not a WebSocket address: $url")
        }
        val host = uri.host ?: throw IOException("No host in $url")
        val port = if (uri.port > 0) uri.port else if (secure) 443 else 80
        val plain = Socket()
        plain.connect(InetSocketAddress(host, port), connectTimeoutMs)
        // Home Assistant pings every 55 seconds or so; a connection silent for much longer than that is gone.
        plain.soTimeout = 150_000
        plain.tcpNoDelay = true
        val s: Socket = if (secure) {
            ((SSLSocketFactory.getDefault() as SSLSocketFactory).createSocket(plain, host, port, true) as SSLSocket).also { it.startHandshake() }
        } else plain
        socket = s
        try {
            val input = BufferedInputStream(s.getInputStream(), 16 * 1024)
            val out = s.getOutputStream()
            output = out
            val key = base64(ByteArray(16).also(random::nextBytes))
            val path = (uri.rawPath?.ifEmpty { "/" } ?: "/") + (uri.rawQuery?.let { "?$it" } ?: "")
            val hostHeader = if (uri.port > 0) "$host:$port" else host
            val request = "GET $path HTTP/1.1\r\n" +
                "Host: $hostHeader\r\n" +
                "Upgrade: websocket\r\n" +
                "Connection: Upgrade\r\n" +
                "Sec-WebSocket-Key: $key\r\n" +
                "Sec-WebSocket-Version: 13\r\n" +
                "User-Agent: PrismTV\r\n\r\n"
            out.write(request.toByteArray(Charsets.ISO_8859_1))
            out.flush()
            val head = readHead(input)
            val status = head.lineSequence().firstOrNull().orEmpty()
            if (status.split(' ').getOrNull(1) != "101") throw IOException("WebSocket refused: $status")
            val accept = head.lineSequence()
                .firstOrNull { it.startsWith("sec-websocket-accept:", ignoreCase = true) }
                ?.substringAfter(':')?.trim()
            val expected = base64(MessageDigest.getInstance("SHA-1").digest((key + GUID).toByteArray(Charsets.ISO_8859_1)))
            if (accept != expected) throw IOException("WebSocket handshake didn't match")
            Thread({ readLoop(input) }, "PrismHaSocket").apply { isDaemon = true }.start()
        } catch (e: Exception) {
            runCatching { s.close() }
            throw e
        }
    }

    fun send(text: String) = sendFrame(OP_TEXT, text.toByteArray(Charsets.UTF_8))

    /** Closes the connection; [Listener.onClosed] follows with no error. */
    fun close() {
        if (closed) return
        closed = true
        runCatching { sendFrame(OP_CLOSE, byteArrayOf(0x03, 0xE8.toByte())) }
        runCatching { socket?.close() }
    }

    private fun sendFrame(opcode: Int, payload: ByteArray) {
        val out = output ?: throw IOException("Not connected")
        val mask = ByteArray(4).also(random::nextBytes)
        val frame = ByteArrayOutputStream(payload.size + 14)
        frame.write(0x80 or opcode)
        val n = payload.size
        when {
            n < 126 -> frame.write(0x80 or n)
            n < 65_536 -> {
                frame.write(0x80 or 126)
                frame.write(n ushr 8 and 0xFF)
                frame.write(n and 0xFF)
            }
            else -> {
                frame.write(0x80 or 127)
                for (shift in 56 downTo 0 step 8) frame.write((n.toLong() ushr shift and 0xFF).toInt())
            }
        }
        frame.write(mask)
        for (i in 0 until n) frame.write(payload[i].toInt() xor mask[i and 3].toInt())
        synchronized(writeLock) {
            out.write(frame.toByteArray())
            out.flush()
        }
    }

    private fun readLoop(input: InputStream) {
        var error: Throwable? = null
        val message = ByteArrayOutputStream()
        var messageOp = 0
        try {
            while (!closed) {
                val b0 = input.read()
                if (b0 < 0) throw IOException("Home Assistant closed the connection")
                val b1 = readByte(input)
                val fin = b0 and 0x80 != 0
                val op = b0 and 0x0F
                val masked = b1 and 0x80 != 0
                var len = (b1 and 0x7F).toLong()
                if (len == 126L) len = (readByte(input).toLong() shl 8) or readByte(input).toLong()
                else if (len == 127L) {
                    len = 0
                    repeat(8) { len = (len shl 8) or readByte(input).toLong() }
                }
                if (len < 0 || message.size() + len > MaxMessage) throw IOException("Message too large")
                val mask = if (masked) ByteArray(4).also { readFully(input, it) } else null
                val payload = ByteArray(len.toInt())
                readFully(input, payload)
                if (mask != null) for (i in payload.indices) payload[i] = (payload[i].toInt() xor mask[i and 3].toInt()).toByte()
                when (op) {
                    OP_PING -> sendFrame(OP_PONG, payload)
                    OP_PONG -> Unit
                    OP_CLOSE -> {
                        runCatching { sendFrame(OP_CLOSE, payload.copyOf(minOf(payload.size, 2))) }
                        break
                    }
                    OP_TEXT, OP_BINARY, OP_CONTINUATION -> {
                        if (op != OP_CONTINUATION) {
                            message.reset()
                            messageOp = op
                        }
                        message.write(payload)
                        if (fin) {
                            if (messageOp == OP_TEXT) listener.onText(message.toString("UTF-8"))
                            message.reset()
                        }
                    }
                }
            }
        } catch (e: Throwable) {
            if (!closed) error = e
        } finally {
            closed = true
            runCatching { socket?.close() }
            listener.onClosed(error)
        }
    }

    companion object {
        private const val GUID = "258EAFA5-E914-47DA-95CA-C5AB0DC85B11"
        private const val OP_CONTINUATION = 0
        private const val OP_TEXT = 1
        private const val OP_BINARY = 2
        private const val OP_CLOSE = 8
        private const val OP_PING = 9
        private const val OP_PONG = 10
        /** The whole state of a large home is a few MB; anything far bigger is a mistake. */
        private const val MaxMessage = 48L * 1024 * 1024

        /** The HTTP response head, up to the blank line (read byte by byte so no frame data is taken). */
        internal fun readHead(input: InputStream): String {
            val head = ByteArrayOutputStream()
            var last4 = 0
            while (true) {
                val b = input.read()
                if (b < 0) throw IOException("Connection closed during the handshake")
                head.write(b)
                last4 = (last4 shl 8) or b
                if (last4 == 0x0D0A0D0A) break
                if (head.size() > 16 * 1024) throw IOException("Handshake reply too large")
            }
            return head.toString("ISO-8859-1")
        }

        private fun readByte(input: InputStream): Int {
            val b = input.read()
            if (b < 0) throw IOException("Connection closed")
            return b
        }

        private fun readFully(input: InputStream, into: ByteArray) {
            var off = 0
            while (off < into.size) {
                val n = input.read(into, off, into.size - off)
                if (n < 0) throw IOException("Connection closed")
                off += n
            }
        }

        private const val B64 = "ABCDEFGHIJKLMNOPQRSTUVWXYZabcdefghijklmnopqrstuvwxyz0123456789+/"

        /** Standard Base64 (java.util.Base64 needs Android 8; Prism runs on 7). */
        internal fun base64(data: ByteArray): String {
            val sb = StringBuilder((data.size + 2) / 3 * 4)
            var i = 0
            while (i < data.size) {
                val b0 = data[i].toInt() and 0xFF
                val b1 = if (i + 1 < data.size) data[i + 1].toInt() and 0xFF else -1
                val b2 = if (i + 2 < data.size) data[i + 2].toInt() and 0xFF else -1
                sb.append(B64[b0 ushr 2])
                sb.append(B64[(b0 and 3 shl 4) or ((if (b1 < 0) 0 else b1) ushr 4)])
                sb.append(if (b1 < 0) '=' else B64[(b1 and 15 shl 2) or ((if (b2 < 0) 0 else b2) ushr 6)])
                sb.append(if (b2 < 0) '=' else B64[b2 and 63])
                i += 3
            }
            return sb.toString()
        }
    }
}
