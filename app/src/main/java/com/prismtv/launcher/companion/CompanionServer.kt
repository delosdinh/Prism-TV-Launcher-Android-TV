package com.prismtv.launcher.companion

import java.net.Inet4Address
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.ServerSocket
import java.net.Socket
import java.util.concurrent.RejectedExecutionException
import java.util.concurrent.SynchronousQueue
import java.util.concurrent.ThreadPoolExecutor
import java.util.concurrent.TimeUnit
import kotlin.random.Random

/**
 * The phone page's web server, on the TV's home-network address only (never every interface, so nothing
 * listens on a VPN or anywhere else), and only while PhoneCompanion wants it running. It answers phones on the
 * local network alone, only for its own address as the Host (a website can't reach it through a DNS
 * trick), serves a fixed set of files, and passes POST /api to [core], where everything is encrypted.
 */
class CompanionServer(
    private val core: CompanionCore,
    /** The page's files by path ("/" is the page), or null. */
    private val files: (String) -> StaticFile?,
    /** Tests and the desktop preview only: also answer 127.0.0.1. */
    private val allowLoopback: Boolean = false,
) {
    class StaticFile(val type: String, val bytes: ByteArray)

    companion object {
        const val MaxUploadBytes = 24 * 1024 * 1024
        const val MaxConnections = 12
        private const val ReadTimeoutMs = 15_000
        private const val StopWaitMs = 250L

        /** Page security: only its own scripts, styles and API; no framing, no forms, no plugins. */
        const val PagePolicy = "default-src 'none'; script-src 'self'; style-src 'self'; img-src 'self' blob: data:; " +
            "connect-src 'self'; manifest-src 'self'; base-uri 'none'; form-action 'none'; frame-ancestors 'none'"

        /** Addresses on the same home network: 10/8, 172.16/12, 192.168/16, 169.254/16 (and 100.64/10, used by some mesh routers). */
        fun isLocal(a: InetAddress, loopback: Boolean = false): Boolean {
            if (a !is Inet4Address) return false
            if (a.isSiteLocalAddress || a.isLinkLocalAddress) return true
            if (loopback && a.isLoopbackAddress) return true
            val b = a.address
            return (b[0].toInt() and 0xff) == 100 && (b[1].toInt() and 0xc0) == 64
        }
    }

    @Volatile private var socket: ServerSocket? = null
    @Volatile private var acceptThread: Thread? = null
    @Volatile var address: InetAddress? = null
        private set
    @Volatile var port: Int = 0
        private set
    val running: Boolean get() = socket?.isClosed == false

    private val pool = ThreadPoolExecutor(0, MaxConnections, 30, TimeUnit.SECONDS, SynchronousQueue()) { r ->
        Thread(r, "PrismCompanionConn").apply { isDaemon = true }
    }

    /** "ip:port", as the phone's browser sends it in Host. */
    val hostPort: String get() = "${address?.hostAddress}:$port"

    /**
     * Listens on [addr], on [preferredPort] when it's free (so a phone that paired before finds the TV
     * again) or else a random high port. Returns the port.
     */
    @Synchronized
    fun start(addr: InetAddress, preferredPort: Int): Int {
        if (running && address == addr) return port
        stop()
        core.open()
        val candidates = listOf(preferredPort).filter { it in 1024..65535 } + List(12) { Random.nextInt(49152, 65535) }
        var last: Exception? = null
        for (p in candidates) {
            try {
                val s = ServerSocket()
                s.reuseAddress = true
                s.bind(InetSocketAddress(addr, p), 16)
                socket = s
                address = addr
                port = s.localPort
                acceptThread = Thread({ acceptLoop(s) }, "PrismCompanion").apply { isDaemon = true }.also { it.start() }
                return port
            } catch (e: Exception) {
                last = e
            }
        }
        throw last ?: IllegalStateException("no port")
    }

    @Synchronized
    fun stop() {
        socket?.let { runCatching { it.close() } }
        socket = null
        // close() only wakes the thread blocked in accept(), and the port keeps taking connections until that
        // thread lets go of it. Waiting for it (well under a millisecond, normally) makes "stopped" mean nothing
        // listens, and lets a quick restart take the same port again (phones that paired find the TV there).
        acceptThread?.takeIf { it !== Thread.currentThread() }?.let { t ->
            try {
                t.join(StopWaitMs)
            } catch (_: InterruptedException) {
                Thread.currentThread().interrupt()
            }
        }
        acceptThread = null
        core.close()
    }

    private fun acceptLoop(s: ServerSocket) {
        while (!s.isClosed) {
            val c = try {
                s.accept()
            } catch (_: Exception) {
                break
            }
            try {
                pool.execute { serve(c) }
            } catch (_: RejectedExecutionException) {
                runCatching { c.close() } // too many at once
            }
        }
    }

    private fun serve(c: Socket) {
        c.use { sock ->
            try {
                sock.soTimeout = ReadTimeoutMs
                val remote = sock.inetAddress
                if (!isLocal(remote, allowLoopback)) return
                val ip = remote.hostAddress ?: return
                if (core.blocked(ip)) {
                    CompanionHttp.write(sock.getOutputStream(), 429, "text/plain", "busy".toByteArray())
                    return
                }
                val req = CompanionHttp.read(sock.getInputStream()) { method, path ->
                    if (method == "POST" && path == "/api") MaxUploadBytes else 0
                }
                val host = req.header("host")
                if (host != hostPort && !(allowLoopback && host == "localhost:$port")) throw HttpError(421, "host")
                val out = sock.getOutputStream()
                when (req.method) {
                    "GET" -> {
                        val f = files(req.path) ?: throw HttpError(404, "not found")
                        val extra = if (f.type.startsWith("text/html")) listOf("Content-Security-Policy" to PagePolicy) else emptyList()
                        CompanionHttp.write(out, 200, f.type, f.bytes, extra)
                    }
                    "POST" -> {
                        if (req.path != "/api") throw HttpError(404, "not found")
                        // Browsers send Origin on POST: it must be this page.
                        req.header("origin")?.let { if (it != "http://$host") throw HttpError(403, "origin") }
                        val r = core.handle(req.header("x-prism-phone"), ip, req.body)
                        CompanionHttp.write(out, r.status, r.contentType, r.body)
                    }
                }
            } catch (e: HttpError) {
                runCatching { CompanionHttp.write(sock.getOutputStream(), e.status, "text/plain", (e.message ?: "").toByteArray()) }
            } catch (_: Exception) {
                // The phone went away mid-request (Wi-Fi, screen locked): nothing to answer.
            }
        }
    }
}
