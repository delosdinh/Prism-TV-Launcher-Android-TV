package com.prismtv.launcher.companion

import org.json.JSONObject
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import java.security.SecureRandom

/** Pairing, encryption, replays and limits, with a phone written in Kotlin (the page does the same in JS). */
@RunWith(RobolectricTestRunner::class)
class CompanionCoreTest {
    private var now = 1_800_000_000_000L
    private val calls = ArrayList<String>()
    private var saved: List<PairedPhone> = emptyList()

    private val host = object : CompanionHost {
        override fun tvName() = "Living Room"
        override fun state(phone: PairedPhone) = JSONObject().put("field", JSONObject.NULL)
        override fun call(phone: PairedPhone, op: String, args: JSONObject, payload: ByteArray): CompanionReply {
            calls += "$op:${args.optString("text")}:${payload.size}"
            return CompanionReply(JSONObject().put("ok", true).put("echo", args.optString("text")), payload)
        }
        override fun savePhones(phones: List<PairedPhone>) { saved = phones }
    }
    private val core = CompanionCore(host, clock = { now })
    private val rnd = SecureRandom()

    /** A phone: seals requests, opens answers. */
    private inner class Phone(var key: ByteArray) {
        var id = "pair"
        var counter = now * 1000

        fun send(op: String, args: JSONObject = JSONObject(), payload: ByteArray = ByteArray(0), c: Long = ++counter): Pair<Int, Pair<JSONObject, ByteArray>?> {
            val head = JSONObject(args.toString()).put("c", c).put("op", op).toString().toByteArray()
            val plain = head + byteArrayOf('\n'.code.toByte()) + payload
            val nonce = ByteArray(24).also { rnd.nextBytes(it) }
            val r = core.handle(id, "192.168.4.20", nonce + SecretBox.seal(plain, nonce, key), pollMs = 200)
            if (r.status != 200) return r.status to null
            val opened = SecretBox.open(r.body.copyOfRange(24, r.body.size), r.body.copyOfRange(0, 24), key)!!
            val nl = opened.indexOf('\n'.code.toByte())
            return 200 to (JSONObject(String(opened, 0, nl)) to opened.copyOfRange(nl + 1, opened.size))
        }

        fun pair(name: String = "iPhone"): JSONObject {
            val (status, body) = send("pair", JSONObject().put("name", name))
            assertEquals(200, status)
            id = body!!.first.getString("id")
            return body.first
        }
    }

    private fun scan(): Phone = Phone(B64.decode(core.newPairing(60_000))!!)

    @Test
    fun aScannedCodePairsOncePerPhone() {
        val code = core.newPairing(60_000)
        val first = Phone(B64.decode(code)!!)
        val hello = first.pair()
        assertEquals("Living Room", hello.getString("tv"))
        assertEquals("iPhone", hello.getString("phone"))
        assertEquals(1, saved.size)
        // The same code doesn't pair a second phone.
        val second = Phone(B64.decode(code)!!)
        assertEquals(401, second.send("pair").first)
        assertEquals(1, core.phones().size)
    }

    @Test
    fun anExpiredCodeDoesNotPair() {
        val phone = Phone(B64.decode(core.newPairing(1_000))!!)
        now += 2_000
        assertEquals(401, phone.send("pair").first)
    }

    @Test
    fun requestsAndPayloadsRoundTripEncrypted() {
        val phone = scan().also { it.pair() }
        val photo = ByteArray(200_000).also { rnd.nextBytes(it) }
        val (status, body) = phone.send("photo", JSONObject().put("text", "hi"), photo)
        assertEquals(200, status)
        assertEquals("hi", body!!.first.getString("echo"))
        assertArrayEquals(photo, body.second)
        assertEquals("photo:hi:200000", calls.last())
    }

    @Test
    fun aCopiedRequestIsRefused() {
        val phone = scan().also { it.pair() }
        val c = phone.counter + 10
        assertEquals(200, phone.send("text", JSONObject().put("text", "a"), c = c).first)
        assertEquals(409, phone.send("text", JSONObject().put("text", "a"), c = c).first)
        // A little out of order is fine (a poll and a keystroke in flight together)…
        assertEquals(200, phone.send("text", JSONObject().put("text", "b"), c = c - 3).first)
        assertEquals(409, phone.send("text", JSONObject().put("text", "b"), c = c - 3).first)
        // …far older isn't.
        assertEquals(409, phone.send("text", JSONObject().put("text", "c"), c = c - 100).first)
        assertEquals(listOf("text:a:0", "text:b:0"), calls)
    }

    @Test
    fun theWrongKeyOrAnUnknownPhoneIsRefused() {
        val phone = scan().also { it.pair() }
        val impostor = Phone(ByteArray(32).also { rnd.nextBytes(it) }).also { it.id = phone.id }
        assertEquals(401, impostor.send("text").first)
        val stranger = Phone(phone.key).also { it.id = "nobody" }
        assertEquals(401, stranger.send("text").first)
        assertTrue(calls.isEmpty())
    }

    @Test
    fun tooManyFailuresTurnAnAddressAway() {
        val phone = scan().also { it.pair() }
        val impostor = Phone(ByteArray(32)).also { it.id = phone.id }
        repeat(CompanionCore.MaxFailures) { impostor.send("text") }
        assertTrue(core.blocked("192.168.4.20"))
        assertEquals(429, phone.send("text").first) // the same address, even with the right key
        now += CompanionCore.BlockMs + 1
        assertEquals(200, phone.send("text").first)
    }

    @Test
    fun forgottenPhonesCanNoLongerTalk() {
        val phone = scan().also { it.pair() }
        core.forget(phone.id)
        assertEquals(401, phone.send("hello").first)
        assertTrue(saved.isEmpty())
    }

    @Test
    fun onlyEightPhonesAreKeptAndOldOnesExpire() {
        val phones = (1..9).map { i -> now += 1000; scan().also { it.pair("Phone $i") } }
        assertEquals(CompanionCore.MaxPhones, core.phones().size)
        assertFalse(core.phones().any { it.id == phones.first().id })
        core.load(PhoneStore.decode(PhoneStore.encode(core.phones())))
        assertEquals(CompanionCore.MaxPhones, core.phones().size)
        now += CompanionCore.ExpireMs + 1
        core.load(core.phones())
        assertTrue(core.phones().isEmpty())
    }

    @Test
    fun pollWaitsForAChange() {
        val phone = scan().also { it.pair() }
        val rev = phone.send("hello").second!!.first.getLong("rev")
        // Nothing changed: the poll comes back after its time with the same revision.
        assertEquals(rev, phone.send("poll", JSONObject().put("rev", rev)).second!!.first.getLong("rev"))
        val t = Thread { Thread.sleep(50); core.changed() }.apply { start() }
        val after = phone.send("poll", JSONObject().put("rev", rev)).second!!.first.getLong("rev")
        t.join()
        assertTrue(after > rev)
    }

    @Test
    fun savedPhonesRememberTheirCounters() {
        val phone = scan().also { it.pair() }
        val c = phone.counter + 5
        assertEquals(200, phone.send("text", c = c).first)
        val restored = PhoneStore.decode(PhoneStore.encode(core.phones()))
        val fresh = CompanionCore(host, clock = { now })
        fresh.load(restored)
        assertEquals(c, restored.single().highest)
        // After a restart nothing at or below the saved counter is taken again.
        val again = fresh.handle(phone.id, "192.168.4.20", sealAt(phone, c - 1), 0)
        assertEquals(409, again.status)
    }

    private fun sealAt(phone: Phone, c: Long): ByteArray {
        val plain = JSONObject().put("c", c).put("op", "text").toString().toByteArray()
        val nonce = ByteArray(24).also { rnd.nextBytes(it) }
        return nonce + SecretBox.seal(plain, nonce, phone.key)
    }

    @Test
    fun answersArePaddedToHideTheirLength() {
        val a = core.padded(JSONObject().put("t", "a"))
        val b = core.padded(JSONObject().put("t", "a much longer piece of text"))
        assertEquals(0, a.toByteArray().size % CompanionCore.Pad)
        assertEquals(a.length, b.length)
        assertEquals("a", JSONObject(a).getString("t"))
    }

    @Test
    fun base64urlRoundTrips() {
        for (n in 0..40) {
            val b = ByteArray(n).also { rnd.nextBytes(it) }
            val s = B64.encode(b)
            assertFalse(s.contains('=') || s.contains('+') || s.contains('/'))
            assertArrayEquals(b, B64.decode(s))
        }
        assertNull(B64.decode("ab*d"))
        assertNotEquals(B64.encode(byteArrayOf(1)), B64.encode(byteArrayOf(2)))
    }

    @Test
    fun replayWindow() {
        val w = ReplayWindow()
        assertTrue(w.accept(10))
        assertFalse(w.accept(10))
        assertTrue(w.accept(200))
        assertTrue(w.accept(150))
        assertFalse(w.accept(150))
        assertFalse(w.accept(100)) // more than 64 below
        assertFalse(w.accept(-1))
        val restored = ReplayWindow(200)
        assertFalse(restored.accept(199))
        assertTrue(restored.accept(201))
    }
}
