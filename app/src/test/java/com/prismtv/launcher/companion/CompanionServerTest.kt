package com.prismtv.launcher.companion

import org.json.JSONObject
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import java.io.ByteArrayInputStream
import java.net.InetAddress
import java.net.Socket
import java.security.SecureRandom

/** The web server over a real socket (loopback, which only tests allow), and the HTTP reader on its own. */
@RunWith(RobolectricTestRunner::class)
class CompanionServerTest {
    private val host = object : CompanionHost {
        override fun tvName() = "TV"
        override fun state(phone: PairedPhone) = JSONObject()
        override fun call(phone: PairedPhone, op: String, args: JSONObject, payload: ByteArray) = CompanionReply.ok()
    }
    private val core = CompanionCore(host)
    private val server = CompanionServer(core, { path ->
        if (path == "/") CompanionServer.StaticFile("text/html; charset=utf-8", "<!doctype html>hi".toByteArray()) else null
    }, allowLoopback = true)
    private val loopback = InetAddress.getByName("127.0.0.1")
    private val port = server.start(loopback, 0)

    @After
    fun stop() = server.stop()

    /** Sends [raw] and returns the whole response as text (headers, then body). */
    private fun exchange(raw: ByteArray): String = Socket(loopback, port).use { s ->
        s.getOutputStream().write(raw)
        s.getOutputStream().flush()
        s.getInputStream().readBytes().toString(Charsets.ISO_8859_1)
    }

    private fun get(path: String, hostHeader: String = "127.0.0.1:$port") =
        exchange("GET $path HTTP/1.1\r\nHost: $hostHeader\r\n\r\n".toByteArray())

    @Test
    fun servesThePageWithItsSecurityPolicy() {
        val r = get("/")
        assertTrue(r, r.startsWith("HTTP/1.1 200"))
        assertTrue(r.contains("Content-Security-Policy: default-src 'none'"))
        assertTrue(r.contains("Cache-Control: no-store"))
        assertTrue(r.endsWith("<!doctype html>hi"))
        assertTrue(get("/secret").startsWith("HTTP/1.1 404"))
    }

    @Test
    fun anotherHostNameIsRefused() {
        // A website that points its own name at the TV (DNS rebinding) sends its name as the Host.
        assertTrue(get("/", "evil.example:$port").startsWith("HTTP/1.1 421"))
        assertTrue(exchange("GET / HTTP/1.1\r\n\r\n".toByteArray()).startsWith("HTTP/1.1 421"))
    }

    @Test
    fun pairsAndTalksOverHttp() {
        val key = B64.decode(core.newPairing(60_000))!!
        val rnd = SecureRandom()
        fun post(phone: String, json: JSONObject, origin: String = "http://127.0.0.1:$port"): Pair<String, ByteArray> {
            val nonce = ByteArray(24).also { rnd.nextBytes(it) }
            val body = nonce + SecretBox.seal(json.toString().toByteArray(), nonce, key)
            val head = "POST /api HTTP/1.1\r\nHost: 127.0.0.1:$port\r\nOrigin: $origin\r\nX-Prism-Phone: $phone\r\n" +
                "Content-Type: application/octet-stream\r\nContent-Length: ${body.size}\r\n\r\n"
            val raw = Socket(loopback, port).use { s ->
                s.getOutputStream().write(head.toByteArray() + body)
                s.getInputStream().readBytes()
            }
            val split = raw.indices.first { i -> i + 3 < raw.size && raw[i] == '\r'.code.toByte() && raw[i + 2] == '\r'.code.toByte() && raw[i + 1] == '\n'.code.toByte() && raw[i + 3] == '\n'.code.toByte() }
            return String(raw, 0, split, Charsets.ISO_8859_1) to raw.copyOfRange(split + 4, raw.size)
        }
        val c = System.currentTimeMillis() * 1000
        assertTrue(post("pair", JSONObject().put("c", c).put("op", "pair"), origin = "http://evil.example").first.startsWith("HTTP/1.1 403"))
        val (head, body) = post("pair", JSONObject().put("c", c).put("op", "pair").put("name", "iPhone"))
        assertTrue(head, head.startsWith("HTTP/1.1 200"))
        val opened = SecretBox.open(body.copyOfRange(24, body.size), body.copyOfRange(0, 24), key)!!
        val id = JSONObject(String(opened).substringBefore('\n')).getString("id")
        val (head2, _) = post(id, JSONObject().put("c", c + 1).put("op", "hello"))
        assertTrue(head2.startsWith("HTTP/1.1 200"))
        assertEquals(1, core.phones().size)
    }

    @Test
    fun oversizedOrChunkedBodiesAreRefused() {
        val big = "POST /api HTTP/1.1\r\nHost: 127.0.0.1:$port\r\nContent-Length: ${CompanionServer.MaxUploadBytes + 1}\r\n\r\n"
        assertTrue(exchange(big.toByteArray()).startsWith("HTTP/1.1 413"))
        val chunked = "POST /api HTTP/1.1\r\nHost: 127.0.0.1:$port\r\nTransfer-Encoding: chunked\r\n\r\n0\r\n\r\n"
        assertTrue(exchange(chunked.toByteArray()).startsWith("HTTP/1.1 411"))
        // GET takes no body at all.
        val getBody = "GET / HTTP/1.1\r\nHost: 127.0.0.1:$port\r\nContent-Length: 5\r\n\r\nhello"
        assertTrue(exchange(getBody.toByteArray()).startsWith("HTTP/1.1 413"))
    }

    @Test
    fun stoppedMeansNothingListens() {
        server.stop()
        assertFalse(server.running)
        assertTrue(runCatching { Socket(loopback, port).close() }.isFailure)
    }

    @Test
    fun onlyHomeNetworkAddressesCount() {
        fun local(s: String, lo: Boolean = false) = CompanionServer.isLocal(InetAddress.getByName(s), lo)
        assertTrue(local("192.168.4.20"))
        assertTrue(local("10.0.0.5"))
        assertTrue(local("172.20.1.1"))
        assertTrue(local("169.254.3.3"))
        assertTrue(local("100.100.1.1"))
        assertFalse(local("8.8.8.8"))
        assertFalse(local("172.32.0.1"))
        assertFalse(local("127.0.0.1"))
        assertTrue(local("127.0.0.1", lo = true))
        assertFalse(local("::1", lo = true))
    }

    @Test
    fun readsARequest() {
        val raw = "POST /api?x=1 HTTP/1.1\r\nHost: a:1\r\nX-Prism-Phone: abc\r\nX-Prism-Phone: def\r\nContent-Length: 3\r\n\r\nxyz"
        val r = CompanionHttp.read(ByteArrayInputStream(raw.toByteArray())) { _, _ -> 10 }
        assertEquals("POST", r.method)
        assertEquals("/api", r.path)
        assertEquals("abc", r.header("X-Prism-Phone"))
        assertEquals("xyz", String(r.body))
        val bad = listOf(
            "PUT / HTTP/1.1\r\n\r\n" to 405,
            "GET nope HTTP/1.1\r\n\r\n" to 400,
            "GET / HTTP/2\r\n\r\n" to 400,
            "POST / HTTP/1.1\r\n\r\n" to 411,
            "GET / HTTP/1.1\r\nBroken\r\n\r\n" to 400,
            "GET / HTTP/1.1\r\nX: " + "a".repeat(CompanionHttp.MaxHeaderBytes) to 431,
            "POST / HTTP/1.1\r\nContent-Length: 9\r\n\r\nabc" to 400,
        )
        for ((req, status) in bad) {
            val e = runCatching { CompanionHttp.read(ByteArrayInputStream(req.toByteArray())) { _, _ -> 100 } }.exceptionOrNull()
            assertEquals(req.take(30), status, (e as HttpError).status)
        }
    }
}
