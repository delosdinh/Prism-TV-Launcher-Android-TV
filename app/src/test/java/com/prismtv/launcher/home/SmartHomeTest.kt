package com.prismtv.launcher.home

import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.net.HttpURLConnection
import java.net.InetAddress
import java.net.ServerSocket
import java.net.URL
import java.security.MessageDigest

/**
 * Smart Home without a Home Assistant: the compressed states, registries, picks, the Home column's
 * layout, motion JPEG, addresses, the phone sign-in page's guards, and WebSocket framing.
 * (The same code was also checked against a real Home Assistant 2025.11: sign-in from the phone page,
 * long-lived tokens, refresh and revoke, subscribe_entities, services, snapshots and motion JPEG.)
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class SmartHomeTest {
    private fun j(s: String) = JSONObject(s)

    @Test
    fun compressedStatesAddChangeAndRemove() {
        val st = HaStates()
        st.apply(j("""{"a":{"light.lamp":{"s":"on","a":{"friendly_name":"Lamp","brightness":128,"supported_color_modes":["brightness"]},"c":"x","lc":1.0},
            "switch.kettle":{"s":"off","a":{"friendly_name":"Kettle"},"c":"y","lc":1.0}}}"""))
        val lamp = st.entity("light.lamp")!!
        assertEquals("Lamp", lamp.name)
        assertTrue(lamp.on && lamp.dimmable)
        assertEquals(50, lamp.brightnessPct)
        assertEquals(HaAction.Toggle, lamp.action)
        val changed = st.apply(j("""{"c":{"light.lamp":{"+":{"s":"off","a":{"color_mode":null},"lu":2.0},"-":{"a":["brightness"]}}}}"""))
        assertEquals(setOf("light.lamp"), changed)
        val off = st.entity("light.lamp")!!
        assertFalse(off.on)
        assertNull(off.brightnessPct)
        assertEquals("Lamp", off.name)
        st.apply(j("""{"r":["switch.kettle"]}"""))
        assertNull(st.entity("switch.kettle"))
        // A tile pressed: on at once, before Home Assistant says so.
        st.assume("light.lamp", "on", mapOf("brightness" to 255))
        assertEquals(100, st.entity("light.lamp")!!.brightnessPct)
    }

    @Test
    fun entityKinds() {
        assertEquals(HaAction.Activate, HaEntity.from("scene.movie", "unknown", JSONObject()).action)
        assertFalse(HaEntity.from("scene.movie", "unknown", JSONObject()).unavailable)
        assertTrue(HaEntity.from("light.x", "unavailable", JSONObject()).unavailable)
        assertEquals(HaAction.Press, HaEntity.from("button.ring", "unknown", JSONObject()).action)
        assertFalse(HaEntity.from("light.onoff", "on", j("""{"supported_color_modes":["onoff"]}""")).dimmable)
        assertTrue(HaEntity.from("camera.door", "idle", j("""{"supported_features":2}""")).canStream)
        assertFalse(HaEntity.from("camera.door", "idle", j("""{"supported_features":1}""")).canStream)
        assertEquals("Living Room Lamp", HaEntity.prettyId("light.living_room_lamp"))
    }

    @Test
    fun registryRoomsAndHiddenThings() {
        val reg = HaRegistry.parse(
            JSONArray("""[{"area_id":"lounge","name":"Lounge"},{"area_id":"kitchen","name":"Kitchen"}]"""),
            JSONArray("""[{"id":"dev1","area_id":"kitchen"},{"id":"dev2","area_id":null}]"""),
            j("""{"entities":[{"ei":"light.a","ai":"lounge"},{"ei":"light.b","di":"dev1"},{"ei":"switch.child_lock","di":"dev1","ec":0},{"ei":"light.hidden","hb":true},{"ei":"light.c","di":"dev2"}]}"""),
        )
        assertEquals("Lounge", reg.area("light.a"))
        assertEquals("Kitchen", reg.area("light.b"))
        assertNull(reg.area("light.c"))
        assertEquals(setOf("switch.child_lock", "light.hidden"), reg.notForTiles)
        val all = listOf("switch.kettle", "light.hidden", "switch.child_lock", "light.b", "light.a", "fan.x", "scene.y", "light.gone")
            .map { HaEntity.from(it, if (it == "light.gone") "unavailable" else "off", JSONObject()) }
        // Lights first, by room; nothing hidden, no settings, nothing unavailable.
        assertEquals(listOf("light.b", "light.a", "switch.kettle", "fan.x"), HaDefaults.tiles(all, reg))
    }

    @Test
    fun homeColumnLayoutAndArrows() {
        val L = SmartHomeLayout
        val slots = L.slots(tiles = 3, cameras = 1, setup = false)
        assertEquals(4, slots.size)
        val (t0, t1, t2, cam) = slots
        assertEquals(L.TileFocus + 1, L.move(slots, t0, SmartHomeLayout.Dir.Right)!!.focus)
        assertEquals(t2.focus, L.move(slots, t0, SmartHomeLayout.Dir.Down)!!.focus)
        // The odd tile out goes down to the camera, and so does the tile beside the gap.
        assertEquals(cam.focus, L.move(slots, t2, SmartHomeLayout.Dir.Down)!!.focus)
        assertEquals(cam.focus, L.move(slots, t1, SmartHomeLayout.Dir.Down)!!.focus)
        assertNull(L.move(slots, t1, SmartHomeLayout.Dir.Right))
        assertNull(L.move(slots, t0, SmartHomeLayout.Dir.Up))
        assertEquals(t2.focus, L.move(slots, cam, SmartHomeLayout.Dir.Up)!!.focus)
        assertEquals(L.BigCameraH, cam.h)
        // From Power (y 99), in through the right-hand tile.
        assertEquals(t1.focus, L.entry(slots, 99f)!!.focus)
        assertEquals(cam.focus, L.entry(slots, 300f)!!.focus)
        // Several cameras: two to a row.
        val four = L.slots(0, 4, false)
        assertEquals(L.SmallCameraH, four[0].h)
        assertEquals(four[1].focus, L.move(four, four[0], SmartHomeLayout.Dir.Right)!!.focus)
        assertEquals(four[2].focus, L.move(four, four[0], SmartHomeLayout.Dir.Down)!!.focus)
        // Nothing chosen: one wide tile to set it up.
        assertEquals(listOf(L.SetupFocus), L.slots(0, 0, false).map { it.focus })
        assertTrue(L.isHome(L.SetupFocus) && !L.isHome(200))
    }

    @Test
    fun motionJpegWithAndWithoutLengths() {
        val a = byteArrayOf(0xFF.toByte(), 0xD8.toByte(), 1, 2, 3, 0xFF.toByte(), 0xD9.toByte())
        val b = byteArrayOf(0xFF.toByte(), 0xD8.toByte(), 9, 0xFF.toByte(), 0x00, 0xFF.toByte(), 0xD9.toByte())
        val out = ByteArrayOutputStream()
        out.write("--frame\r\nContent-Type: image/jpeg\r\nContent-Length: ${a.size}\r\n\r\n".toByteArray()); out.write(a); out.write("\r\n".toByteArray())
        out.write("--frame\r\nContent-Type: image/jpeg\r\n\r\n".toByteArray()); out.write(b); out.write("\r\n".toByteArray())
        val r = MjpegReader(ByteArrayInputStream(out.toByteArray()))
        assertTrue(a.contentEquals(r.next()))
        assertTrue(b.contentEquals(r.next()))
        assertNull(r.next())
    }

    @Test
    fun addresses() {
        assertEquals("http://192.168.1.20:8123", HaAuth.normalise(" 192.168.1.20 "))
        assertEquals("http://homeassistant.local:8123", HaAuth.normalise("homeassistant.local:8123/"))
        assertEquals("https://ha.example.com", HaAuth.normalise("https://ha.example.com/"))
        assertEquals("http://ha.lan", HaAuth.normalise("http://ha.lan"))
        assertEquals("https://ha.example.com:8443/base", HaAuth.normalise("https://ha.example.com:8443/base/"))
        assertNull(HaAuth.normalise("ftp://x"))
        assertNull(HaAuth.normalise(""))
        assertEquals("wss://ha.example.com/api/websocket", HaAuth.websocketUrl("https://ha.example.com"))
        assertEquals("ws://192.168.1.20:8123/api/websocket", HaAuth.websocketUrl("http://192.168.1.20:8123"))
        assertEquals("http://192.168.1.5:8765/", HaAuth.clientId("192.168.1.5", 8765))
        val url = HaAuth.authorizeUrl("http://ha:8123", "http://tv:8765/", "http://tv:8765/s/done", "st")
        assertTrue(url, url.startsWith("http://ha:8123/auth/authorize?response_type=code&client_id=http%3A%2F%2Ftv%3A8765%2F&redirect_uri=http%3A%2F%2Ftv%3A8765%2Fs%2Fdone&state=st"))
        assertEquals("192.168.1.20:8123", HaAuth.shortAddress("http://192.168.1.20:8123"))
    }

    @Test
    fun signInPageGuards() {
        assertTrue(HaPairServer.allowed(InetAddress.getByName("192.168.4.20")))
        assertTrue(HaPairServer.allowed(InetAddress.getByName("10.0.0.2")))
        assertTrue(HaPairServer.allowed(InetAddress.getByName("100.101.1.2")))
        assertTrue(HaPairServer.allowed(InetAddress.getByName("fd00::1")))
        assertFalse(HaPairServer.allowed(InetAddress.getByName("8.8.8.8")))
        assertFalse(HaPairServer.allowed(InetAddress.getByName("2001:4860::1")))
        assertEquals(mapOf("address" to "http://a:8123", "token" to "x y"), HaPairServer.parseForm("address=http%3A%2F%2Fa%3A8123&token=x+y"))
        assertEquals("&lt;b&gt; &quot;x&quot; &amp; &#39;y&#39;", HaPairServer.esc("<b> \"x\" & 'y'"))

        val server = HaPairServer(InetAddress.getByName("127.0.0.1"), "http://ha:8123", object : HaPairServer.Listener {
            override fun onSignedIn(base: String, credentials: HaCredentials, name: String?) = throw AssertionError("signed in")
        })
        server.start()
        try {
            fun get(url: String, host: String? = null): Pair<Int, String> {
                val c = URL(url).openConnection() as HttpURLConnection
                if (host != null) c.setRequestProperty("Host", host)
                val code = c.responseCode
                val body = (if (code >= 400) c.errorStream else c.inputStream)?.use { it.readBytes().toString(Charsets.UTF_8) }.orEmpty()
                return code to body
            }
            val page = get(server.url)
            assertEquals(200, page.first)
            assertTrue(page.second.contains("value=\"http://ha:8123\""))
            assertEquals(404, get(server.url.replace(Regex("/[^/]+/$"), "/guess/")).first)
            assertTrue(get("${server.url}done?code=x&state=forged").second.contains("come from this TV"))
        } finally {
            server.stop()
        }
    }

    @Test
    fun websocketFramesBothWays() {
        assertEquals("dGhlIHNhbXBsZSBub25jZQ==", HaWebSocket.base64("the sample nonce".toByteArray()))
        assertEquals("YQ==", HaWebSocket.base64("a".toByteArray()))
        assertEquals("YWI=", HaWebSocket.base64("ab".toByteArray()))
        val ss = ServerSocket(0, 1, InetAddress.getByName("127.0.0.1"))
        val big = "x".repeat(70_000)
        val got = java.util.concurrent.LinkedBlockingQueue<String>()
        // A tiny server: handshake, then a ping, a 70 KB message, and back whatever the client sends.
        val t = Thread {
            ss.accept().use { s ->
                val input = s.getInputStream()
                val head = HaWebSocket.readHead(input)
                val key = head.lines().first { it.startsWith("Sec-WebSocket-Key:") }.substringAfter(':').trim()
                val accept = HaWebSocket.base64(MessageDigest.getInstance("SHA-1").digest((key + "258EAFA5-E914-47DA-95CA-C5AB0DC85B11").toByteArray()))
                val out = s.getOutputStream()
                out.write("HTTP/1.1 101 Switching Protocols\r\nUpgrade: websocket\r\nConnection: Upgrade\r\nSec-WebSocket-Accept: $accept\r\n\r\n".toByteArray())
                out.write(byteArrayOf(0x89.toByte(), 0))
                val payload = big.toByteArray()
                out.write(byteArrayOf(0x81.toByte(), 127, 0, 0, 0, 0, 0, (payload.size ushr 16).toByte(), (payload.size ushr 8).toByte(), payload.size.toByte()))
                out.write(payload)
                out.flush()
                // Read frames from the client (masked): first a pong for the ping, then a text message.
                repeat(2) {
                    val b0 = input.read(); val b1 = input.read()
                    var len = b1 and 0x7F
                    if (len == 126) len = (input.read() shl 8) or input.read()
                    val mask = ByteArray(4).also { m -> for (i in 0..3) m[i] = input.read().toByte() }
                    val data = ByteArray(len) { i -> (input.read() xor mask[i and 3].toInt()).toByte() }
                    if (b0 and 0x0F == 1) got.put(String(data))
                }
                out.write(byteArrayOf(0x88.toByte(), 0))
                out.flush()
                Thread.sleep(200)
            }
        }
        t.start()
        val messages = java.util.concurrent.LinkedBlockingQueue<String>()
        val closed = java.util.concurrent.CountDownLatch(1)
        val ws = HaWebSocket("ws://127.0.0.1:${ss.localPort}/api/websocket", object : HaWebSocket.Listener {
            override fun onText(text: String) { messages.put(text) }
            override fun onClosed(error: Throwable?) { closed.countDown() }
        })
        ws.connect()
        assertEquals(big, messages.poll(5, java.util.concurrent.TimeUnit.SECONDS))
        val reply = "y".repeat(300)
        ws.send(reply)
        assertEquals(reply, got.poll(5, java.util.concurrent.TimeUnit.SECONDS))
        assertTrue(closed.await(5, java.util.concurrent.TimeUnit.SECONDS))
        ss.close()
        assertNotNull(ws)
    }
}
