package com.prismtv.launcher.companion

import org.json.JSONArray
import org.json.JSONObject
import java.security.SecureRandom

/** A phone paired with this TV: its own key (from the QR code it scanned) and the last counter it used. */
class PairedPhone(
    val id: String,
    var name: String,
    val key: ByteArray,
    val created: Long,
    var lastSeen: Long,
    highest: Long = -1,
) {
    internal val window = ReplayWindow(highest)
    val highest: Long get() = window.highest

    fun toJson(): JSONObject = JSONObject()
        .put("id", id).put("name", name).put("key", B64.encode(key))
        .put("created", created).put("seen", lastSeen).put("hi", highest)

    companion object {
        fun fromJson(o: JSONObject): PairedPhone? = runCatching {
            val key = B64.decode(o.getString("key")) ?: return null
            if (key.size != SecretBox.KeyBytes) return null
            PairedPhone(o.getString("id"), o.optString("name", "Phone"), key, o.optLong("created"), o.optLong("seen"), o.optLong("hi", -1))
        }.getOrNull()
    }
}

/**
 * Each message from a phone carries a counter that only goes up (its clock in microseconds, kept rising),
 * so a message copied off the network can't be sent again. Counters may arrive a little out of order
 * (a poll and a keystroke in flight together): the last 64 below the highest are remembered, as IPsec does.
 */
class ReplayWindow(start: Long = -1) {
    var highest = start
        private set
    /** Bit i: counter (highest - i) was seen. A window restored from storage treats all of it as seen. */
    private var seen = if (start >= 0) -1L else 0L

    @Synchronized
    fun accept(c: Long): Boolean {
        if (c < 0) return false
        if (c > highest) {
            val shift = c - highest
            seen = if (highest < 0 || shift >= 64) 1L else (seen shl shift.toInt()) or 1L
            highest = c
            return true
        }
        val back = highest - c
        if (back >= 64) return false
        val bit = 1L shl back.toInt()
        if (seen and bit != 0L) return false
        seen = seen or bit
        return true
    }
}

/** What the phone page's requests do on the TV (PhoneCompanion on Android; a fake in tests). */
interface CompanionHost {
    fun tvName(): String
    /** The page's view of the TV right now: the text box in use, whether Pro is on, and so on. */
    fun state(phone: PairedPhone): JSONObject
    /** Any request that isn't pairing, polling or the phone's own bookkeeping. */
    fun call(phone: PairedPhone, op: String, args: JSONObject, payload: ByteArray): CompanionReply
    /** A phone scanned the code and is paired now. */
    fun paired(phone: PairedPhone) = Unit
    /** Save the phones (pairing, forgetting, renaming, and now and then the counters). */
    fun savePhones(phones: List<PairedPhone>) = Unit
}

class CompanionReply(val json: JSONObject, val payload: ByteArray = ByteArray(0)) {
    companion object {
        fun ok(): CompanionReply = CompanionReply(JSONObject().put("ok", true))
        /** A refusal the page shows as is ([message] is written for people). */
        fun error(code: String, message: String): CompanionReply =
            CompanionReply(JSONObject().put("ok", false).put("error", code).put("message", message))
    }
}

/**
 * The phone companion's protocol, without sockets (CompanionServer carries it). Pairing: the TV shows a
 * QR code with a fresh 32-byte key in the URL's fragment, which browsers never send. The first message
 * sealed with that key pairs the phone: it gets an id, the key becomes its own, and the TV makes a new
 * key for the next phone (one code, one phone). After that each request is `nonce ‖ secretbox(JSON
 * header \n payload)`, with the phone's id in the X-Prism-Phone header, and each answer is sealed the
 * same way. Without the key nothing can be read, changed or sent, and nothing is accepted twice.
 */
class CompanionCore(
    private val host: CompanionHost,
    private val clock: () -> Long = System::currentTimeMillis,
    private val random: SecureRandom = SecureRandom(),
) {
    companion object {
        const val MaxPhones = 8
        /** A phone not seen for this long is forgotten. */
        const val ExpireMs = 90L * 24 * 60 * 60 * 1000
        const val MaxPollMs = 25_000L
        /** Failed requests from one address before it's turned away for [BlockMs]. */
        const val MaxFailures = 30
        const val BlockMs = 10L * 60 * 1000
        /** Every sealed JSON header is padded to a multiple of this, so its length says little. */
        const val Pad = 128
        private const val SaveEveryMs = 5_000L
    }

    private val lock = Object()
    private val phones = LinkedHashMap<String, PairedPhone>()
    private var pendingKey: ByteArray? = null
    private var pendingUntil = 0L
    private var rev = 1L
    private var closed = false
    private var lastSave = 0L
    private val failures = HashMap<String, MutableList<Long>>()
    private val blockedUntil = HashMap<String, Long>()

    /** When a paired phone last made a request (0 = not since the server started). */
    @Volatile var lastPhoneAt = 0L
        private set

    // ------------------------------------------------------------------------------- phones

    fun load(saved: List<PairedPhone>) = synchronized(lock) {
        phones.clear()
        val now = clock()
        saved.filter { now - it.lastSeen < ExpireMs }.sortedBy { it.lastSeen }.takeLast(MaxPhones).forEach { phones[it.id] = it }
    }

    fun phones(): List<PairedPhone> = synchronized(lock) { phones.values.sortedByDescending { it.lastSeen } }

    fun forget(id: String) {
        synchronized(lock) { phones.remove(id) ?: return }
        host.savePhones(phones())
        changed()
    }

    fun forgetAll() {
        synchronized(lock) { phones.clear() }
        host.savePhones(emptyList())
        changed()
    }

    // ------------------------------------------------------------------------------- pairing

    /** A new key for the QR code, valid for [validMs]; any earlier one stops working. Returns it, base64url. */
    fun newPairing(validMs: Long): String = synchronized(lock) {
        val key = ByteArray(SecretBox.KeyBytes).also { random.nextBytes(it) }
        pendingKey?.fill(0)
        pendingKey = key
        pendingUntil = clock() + validMs
        B64.encode(key)
    }

    /** Keeps the current code working for [validMs] more (while it's on screen). Null if there's none. */
    fun extendPairing(validMs: Long): String? = synchronized(lock) {
        val key = pendingKey ?: return null
        pendingUntil = maxOf(pendingUntil, clock() + validMs)
        B64.encode(key)
    }

    fun endPairing() = synchronized(lock) {
        pendingKey?.fill(0)
        pendingKey = null
    }

    // ------------------------------------------------------------------------------- changes

    /** Something the page shows changed: wake the phones waiting in a poll. */
    fun changed() = synchronized(lock) {
        rev++
        lock.notifyAll()
    }

    /** The server stopped: release every waiting poll. */
    fun close() = synchronized(lock) {
        closed = true
        lock.notifyAll()
    }

    fun open() = synchronized(lock) { closed = false }

    // ------------------------------------------------------------------------------- requests

    class Response(val status: Int, val body: ByteArray, val contentType: String)

    private fun plain(status: Int, error: String) =
        Response(status, JSONObject().put("error", error).toString().toByteArray(), "application/json")

    /** True while [remote] is turned away for too many failed requests. */
    fun blocked(remote: String): Boolean = synchronized(lock) {
        val until = blockedUntil[remote] ?: return false
        if (clock() >= until) {
            blockedUntil.remove(remote)
            false
        } else true
    }

    private fun fail(remote: String, status: Int, error: String): Response {
        synchronized(lock) {
            val now = clock()
            val list = failures.getOrPut(remote) { ArrayList() }
            list.removeAll { now - it > BlockMs }
            list += now
            if (list.size >= MaxFailures) {
                blockedUntil[remote] = now + BlockMs
                list.clear()
            }
        }
        return plain(status, error)
    }

    /**
     * One POST to /api: [phoneHeader] is X-Prism-Phone ("pair" for the first message after scanning).
     * Blocks for up to [pollMs] when the phone is waiting for a change.
     */
    fun handle(phoneHeader: String?, remote: String, body: ByteArray, pollMs: Long = MaxPollMs): Response {
        if (blocked(remote)) return plain(429, "busy")
        if (phoneHeader.isNullOrEmpty() || body.size < SecretBox.NonceBytes + SecretBox.TagBytes) return fail(remote, 400, "bad")
        val pairing = phoneHeader == "pair"
        val now = clock()
        val (key, phone) = synchronized(lock) {
            if (pairing) {
                val k = pendingKey?.takeIf { now < pendingUntil } ?: return fail(remote, 401, "expired")
                k.copyOf() to null
            } else {
                val p = phones[phoneHeader] ?: return fail(remote, 401, "unpaired")
                p.key to p
            }
        }
        val nonce = body.copyOfRange(0, SecretBox.NonceBytes)
        val opened = SecretBox.open(body.copyOfRange(SecretBox.NonceBytes, body.size), nonce, key)
            ?: return fail(remote, 401, if (pairing) "expired" else "unpaired")
        val nl = opened.indexOf('\n'.code.toByte()).let { if (it < 0) opened.size else it }
        val head = runCatching { JSONObject(String(opened, 0, nl, Charsets.UTF_8)) }.getOrNull() ?: return fail(remote, 400, "bad")
        val payload = if (nl < opened.size) opened.copyOfRange(nl + 1, opened.size) else ByteArray(0)
        val counter = head.optLong("c", -1)
        val op = head.optString("op")

        if (pairing) {
            if (op != "pair") return fail(remote, 400, "bad")
            val p = pair(key, head.optString("name"), counter) ?: return fail(remote, 401, "expired")
            host.paired(p)
            val out = hello(p).put("id", p.id)
            return sealed(out, ByteArray(0), key)
        }
        phone!!
        // A message seen before (or far older than the newest) is a copy: refused, and the phone retries with a new counter.
        if (!phone.window.accept(counter)) return fail(remote, 409, "replay")
        lastPhoneAt = now
        phone.lastSeen = now
        saveSoon()

        val reply: CompanionReply = when (op) {
            "hello" -> CompanionReply(hello(phone))
            "poll" -> CompanionReply(poll(phone, head.optLong("rev", -1), pollMs.coerceAtMost(MaxPollMs)))
            "rename" -> {
                phone.name = cleanName(head.optString("name"))
                host.savePhones(phones())
                CompanionReply.ok()
            }
            "forget" -> {
                forget(phone.id)
                CompanionReply.ok()
            }
            else -> runCatching { host.call(phone, op, head, payload) }
                .getOrElse { CompanionReply.error("failed", "That didn't work on the TV. Try again.") }
        }
        return sealed(reply.json, reply.payload, key)
    }

    private fun pair(key: ByteArray, name: String, counter: Long): PairedPhone? {
        val now = clock()
        val p = synchronized(lock) {
            // The code works once: whoever scans it next gets a new one.
            if (pendingKey?.contentEquals(key) != true) return null
            pendingKey = null
            var id: String
            do id = B64.encode(ByteArray(9).also { random.nextBytes(it) }) while (phones.containsKey(id))
            val p = PairedPhone(id, cleanName(name), key, now, now, -1)
            p.window.accept(counter)
            phones.values.removeAll { now - it.lastSeen >= ExpireMs }
            while (phones.size >= MaxPhones) phones.values.minByOrNull { it.lastSeen }?.let { phones.remove(it.id) }
            phones[id] = p
            p
        }
        lastPhoneAt = now
        host.savePhones(phones())
        changed()
        return p
    }

    private fun cleanName(s: String): String =
        s.filter { !it.isISOControl() }.trim().take(40).ifEmpty { "Phone" }

    private fun hello(phone: PairedPhone): JSONObject =
        state(phone).put("tv", host.tvName()).put("phone", phone.name)

    private fun state(phone: PairedPhone): JSONObject {
        val r = synchronized(lock) { rev }
        return JSONObject().put("rev", r).put("state", host.state(phone))
    }

    /** Waits until something changes after [after] (or the time's up, or the server stops). */
    private fun poll(phone: PairedPhone, after: Long, waitMs: Long): JSONObject {
        synchronized(lock) {
            // Real elapsed time (not [clock], which tests set by hand).
            val until = System.nanoTime() + waitMs * 1_000_000
            while (rev <= after && !closed && phones.containsKey(phone.id)) {
                val left = (until - System.nanoTime()) / 1_000_000
                if (left <= 0) break
                lock.wait(left)
            }
        }
        return state(phone)
    }

    private fun saveSoon() {
        val now = clock()
        if (now - lastSave < SaveEveryMs) return
        lastSave = now
        host.savePhones(phones())
    }

    /** Seals an answer: nonce ‖ secretbox(JSON (padded) \n payload). */
    private fun sealed(json: JSONObject, payload: ByteArray, key: ByteArray): Response {
        val text = padded(json).toByteArray(Charsets.UTF_8)
        val plain = ByteArray(text.size + 1 + payload.size)
        text.copyInto(plain)
        plain[text.size] = '\n'.code.toByte()
        payload.copyInto(plain, text.size + 1)
        val nonce = ByteArray(SecretBox.NonceBytes).also { random.nextBytes(it) }
        val box = SecretBox.seal(plain, nonce, key)
        return Response(200, nonce + box, "application/octet-stream")
    }

    /** [json] with a run of spaces in "_" so its length is a multiple of [Pad] bytes. */
    internal fun padded(json: JSONObject): String {
        json.remove("_")
        val bare = json.toString()
        val len = bare.toByteArray(Charsets.UTF_8).size
        val extra = 7 // ,"_":"" (or {"_":""} for an empty object, one byte fewer)
        val total = ((len + extra + Pad - 1) / Pad) * Pad
        json.put("_", " ".repeat(total - len - extra))
        val out = json.toString()
        json.remove("_")
        return out
    }
}

/** Base64url without padding (java.util.Base64 is Android 8+, android.util.Base64 isn't in plain JVM tests). */
object B64 {
    private const val Chars = "ABCDEFGHIJKLMNOPQRSTUVWXYZabcdefghijklmnopqrstuvwxyz0123456789-_"
    private val index = IntArray(128) { -1 }.also { t -> Chars.forEachIndexed { i, c -> t[c.code] = i } }

    fun encode(b: ByteArray): String {
        val sb = StringBuilder((b.size * 4 + 2) / 3)
        var i = 0
        while (i + 3 <= b.size) {
            val n = ((b[i].toInt() and 0xff) shl 16) or ((b[i + 1].toInt() and 0xff) shl 8) or (b[i + 2].toInt() and 0xff)
            sb.append(Chars[n ushr 18]).append(Chars[(n ushr 12) and 63]).append(Chars[(n ushr 6) and 63]).append(Chars[n and 63])
            i += 3
        }
        when (b.size - i) {
            1 -> {
                val n = (b[i].toInt() and 0xff) shl 16
                sb.append(Chars[n ushr 18]).append(Chars[(n ushr 12) and 63])
            }
            2 -> {
                val n = ((b[i].toInt() and 0xff) shl 16) or ((b[i + 1].toInt() and 0xff) shl 8)
                sb.append(Chars[n ushr 18]).append(Chars[(n ushr 12) and 63]).append(Chars[(n ushr 6) and 63])
            }
        }
        return sb.toString()
    }

    /** Null for anything that isn't base64url (padding '=' is tolerated). */
    fun decode(s: String): ByteArray? {
        val t = s.trimEnd('=')
        if (t.length % 4 == 1) return null
        val out = ByteArray(t.length * 3 / 4)
        var acc = 0
        var bits = 0
        var o = 0
        for (c in t) {
            val v = if (c.code < 128) index[c.code] else -1
            if (v < 0) return null
            acc = (acc shl 6) or v
            bits += 6
            if (bits >= 8) {
                bits -= 8
                out[o++] = (acc ushr bits).toByte()
            }
        }
        return out
    }
}

/** For the phones list in the TV's settings: JSON in one preferences string. */
object PhoneStore {
    fun encode(list: List<PairedPhone>): String = JSONArray().also { a -> list.forEach { a.put(it.toJson()) } }.toString()

    fun decode(s: String?): List<PairedPhone> {
        if (s.isNullOrBlank()) return emptyList()
        val a = runCatching { JSONArray(s) }.getOrNull() ?: return emptyList()
        return (0 until a.length()).mapNotNull { i -> a.optJSONObject(i)?.let { PairedPhone.fromJson(it) } }
    }
}
