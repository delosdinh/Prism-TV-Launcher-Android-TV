package com.prismtv.launcher.home

import java.io.BufferedInputStream
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.io.InputStream
import java.net.Inet4Address
import java.net.Inet6Address
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.ServerSocket
import java.net.Socket
import java.net.URLDecoder
import java.security.SecureRandom
import java.util.concurrent.atomic.AtomicInteger

/**
 * Settings › Smart Home › Sign In: a small web page the TV serves on your network while the QR code
 * shows. The phone opens it, goes on to Home Assistant's own sign-in page (passwords and two-factor
 * codes stay between the phone and Home Assistant), and Home Assistant sends the phone back here
 * with a one-time code the TV turns into its sign-in. A long-lived access token pasted on the phone
 * works too.
 *
 * Only reachable while the page is open in Settings, only from private network addresses, and only
 * at a random address in the QR code (also checked against the Host header, so another site can't
 * reach it through DNS tricks).
 */
class HaPairServer(
    private val bind: InetAddress,
    /** The Home Assistant found on the network or typed on the TV, filled in on the phone's page. */
    private val suggested: String?,
    private val listener: Listener,
) {
    interface Listener {
        /** The phone opened the page (the TV can say "Continue on your phone"). */
        fun onPhoneOpened() {}
        /** Signed in. Called on the server's own thread. */
        fun onSignedIn(base: String, credentials: HaCredentials, name: String?)
    }

    private val random = SecureRandom()
    private val secret = randomToken(22)
    private var server: ServerSocket? = null
    @Volatile private var running = false
    private val active = AtomicInteger()
    @Volatile private var pendingBase: String? = null
    @Volatile private var pendingState: String? = null
    @Volatile var finished = false
        private set

    val port: Int get() = server?.localPort ?: 0
    private val hostPort: String get() = "${bind.hostAddress}:$port"
    /** What the QR code opens. */
    val url: String get() = "http://$hostPort/$secret/"
    val clientId: String get() = HaAuth.clientId(bind.hostAddress ?: "", port)

    fun start() {
        // Prism's usual port when it's free, so the address stays the same between tries; any port otherwise.
        fun listen(port: Int): ServerSocket {
            val s = ServerSocket()
            try {
                s.reuseAddress = true
                s.bind(InetSocketAddress(bind, port), 8)
                return s
            } catch (e: IOException) {
                runCatching { s.close() }
                throw e
            }
        }
        val s = try { listen(PreferredPort) } catch (e: IOException) { listen(0) }
        server = s
        running = true
        Thread({ acceptLoop(s) }, "PrismHaPair").apply { isDaemon = true }.start()
    }

    fun stop() {
        running = false
        runCatching { server?.close() }
        server = null
    }

    private fun acceptLoop(s: ServerSocket) {
        while (running) {
            val c = try { s.accept() } catch (e: IOException) { break }
            if (!allowed(c.inetAddress) || active.get() >= 4) {
                runCatching { c.close() }
                continue
            }
            active.incrementAndGet()
            Thread({
                try {
                    c.soTimeout = 15_000
                    handle(c)
                } catch (_: Throwable) {
                } finally {
                    runCatching { c.close() }
                    active.decrementAndGet()
                }
            }, "PrismHaPairClient").apply { isDaemon = true }.start()
        }
    }

    private fun handle(c: Socket) {
        val input = BufferedInputStream(c.getInputStream(), 8 * 1024)
        val req = readRequest(input) ?: return
        val out = c.getOutputStream()
        fun reply(r: Reply) {
            out.write(r.bytes())
            out.flush()
        }
        if (!req.host.equals(hostPort, ignoreCase = true)) return reply(Reply(421, "text/plain", "Misdirected request"))
        if (req.path == "/$secret") return reply(Reply(303, "text/plain", "", location = url))
        if (!req.path.startsWith("/$secret/")) return reply(Reply(404, "text/plain", "Not found"))
        val route = req.path.removePrefix("/$secret/")
        when {
            finished -> reply(page(done = true))
            req.method == "GET" && route.isEmpty() -> {
                listener.onPhoneOpened()
                reply(page())
            }
            req.method == "POST" && route == "go" -> {
                val base = HaAuth.normalise(req.form["address"].orEmpty())
                    ?: return reply(page(error = "That doesn't look like a Home Assistant address.", address = req.form["address"]))
                if (!HaAuth.probe(base)) return reply(page(error = "Prism TV can't reach Home Assistant at ${HaAuth.shortAddress(base)}. Check the address, and that the TV and Home Assistant are on the same network.", address = base))
                val state = randomToken(16)
                pendingBase = base
                pendingState = state
                reply(Reply(303, "text/plain", "", location = HaAuth.authorizeUrl(base, clientId, "${url}done", state)))
            }
            req.method == "GET" && route == "done" -> {
                val base = pendingBase
                val code = req.query["code"]
                if (base == null || code.isNullOrEmpty() || req.query["state"] != pendingState) {
                    return reply(page(error = "That sign-in didn't come from this TV. Start again from the TV's code.", address = base))
                }
                try {
                    val creds = HaAuth.exchangeCode(base, clientId, code)
                    pendingState = null
                    val name = HaAuth.locationName(base, creds.accessToken)
                    finished = true
                    listener.onSignedIn(base, creds, name)
                    reply(page(done = true))
                } catch (e: Exception) {
                    reply(page(error = "Home Assistant didn't accept the sign-in: ${e.message}", address = base))
                }
            }
            req.method == "POST" && route == "token" -> {
                val base = HaAuth.normalise(req.form["address"].orEmpty())
                    ?: return reply(page(error = "That doesn't look like a Home Assistant address.", address = req.form["address"], token = true))
                val token = req.form["token"].orEmpty().filterNot { it.isWhitespace() }
                if (token.length < 20) return reply(page(error = "Paste the whole token: it's a long line of letters and numbers.", address = base, token = true))
                try {
                    if (!HaAuth.checkToken(base, token)) return reply(page(error = "Home Assistant didn't accept that token.", address = base, token = true))
                    val name = HaAuth.locationName(base, token)
                    finished = true
                    listener.onSignedIn(base, HaCredentials.LongLived(token), name)
                    reply(page(done = true))
                } catch (e: Exception) {
                    reply(page(error = "Prism TV can't reach Home Assistant at ${HaAuth.shortAddress(base)}.", address = base, token = true))
                }
            }
            else -> reply(Reply(404, "text/plain", "Not found"))
        }
    }

    // ------------------------------------------------------------------ the page

    private fun page(error: String? = null, address: String? = null, token: Boolean = false, done: Boolean = false): Reply {
        val a = esc(address ?: suggested ?: "http://homeassistant.local:8123")
        val body = if (done) """
            <div class="card done">
              <div class="tick">✓</div>
              <h1>Prism TV is signed in</h1>
              <p>Your lights, switches and cameras are in Control Centre on the TV. You can close this page.</p>
            </div>
        """ else """
            <div class="card">
              <h1>Sign in to Home Assistant</h1>
              <p>Prism TV shows your lights, switches and cameras in Control Centre. Sign in with your Home Assistant account; the TV never sees your password.</p>
              ${if (error != null) "<p class=\"error\">${esc(error)}</p>" else ""}
              <form method="post" action="go">
                <label for="a">Home Assistant address</label>
                <input id="a" name="address" value="$a" inputmode="url" autocapitalize="off" autocorrect="off" spellcheck="false">
                <button type="submit">Continue to Home Assistant</button>
              </form>
            </div>
            <details class="card"${if (token) " open" else ""}>
              <summary>Use a long-lived access token instead</summary>
              <p>In Home Assistant, open your profile, then Security, and create a long-lived access token. Paste it here.</p>
              <form method="post" action="token">
                <label for="a2">Home Assistant address</label>
                <input id="a2" name="address" value="$a" inputmode="url" autocapitalize="off" autocorrect="off" spellcheck="false">
                <label for="t">Access token</label>
                <textarea id="t" name="token" rows="4" autocapitalize="off" autocorrect="off" spellcheck="false"></textarea>
                <button type="submit" class="secondary">Connect</button>
              </form>
            </details>
        """
        val html = """<!doctype html>
<html lang="en"><head><meta charset="utf-8">
<meta name="viewport" content="width=device-width, initial-scale=1">
<meta name="referrer" content="no-referrer">
<title>Prism TV · Home Assistant</title>
<style>
:root{color-scheme:light dark;--bg:#f2f2f7;--card:#fff;--text:#1c1c1e;--sub:#6c6c70;--line:#d1d1d6;--accent:#0a84ff;--err:#d70015}
@media (prefers-color-scheme:dark){:root{--bg:#000;--card:#1c1c1e;--text:#f2f2f7;--sub:#98989f;--line:#38383a;--err:#ff6961}}
*{box-sizing:border-box}body{margin:0;background:var(--bg);color:var(--text);font:17px/1.4 -apple-system,BlinkMacSystemFont,"Segoe UI",Roboto,sans-serif;padding:24px 16px}
main{max-width:460px;margin:0 auto}.brand{font-weight:600;color:var(--sub);font-size:15px;margin:0 0 12px 4px}
.card{background:var(--card);border-radius:16px;padding:20px;margin-bottom:16px}h1{font-size:24px;margin:0 0 8px}p{color:var(--sub);margin:0 0 16px}
label{display:block;font-size:14px;color:var(--sub);margin:12px 0 6px}input,textarea{width:100%;font:inherit;color:var(--text);background:var(--bg);border:1px solid var(--line);border-radius:10px;padding:12px}
textarea{font-family:ui-monospace,Menlo,monospace;font-size:13px}button{width:100%;margin-top:16px;font:inherit;font-weight:600;color:#fff;background:var(--accent);border:0;border-radius:12px;padding:14px}
button.secondary{background:transparent;color:var(--accent);border:1px solid var(--accent)}summary{font-weight:600;cursor:pointer}details p{margin-top:12px}
.error{color:var(--err)}.done{text-align:center}.tick{width:56px;height:56px;line-height:56px;border-radius:50%;background:#34c759;color:#fff;font-size:30px;margin:8px auto 16px}
</style></head><body><main><p class="brand">Prism TV</p>$body</main></body></html>"""
        return Reply(200, "text/html; charset=utf-8", html)
    }

    // ------------------------------------------------------------------ HTTP

    private class Request(val method: String, val path: String, val query: Map<String, String>, val host: String, val form: Map<String, String>)

    private class Reply(val code: Int, val type: String, val body: String, val location: String? = null) {
        fun bytes(): ByteArray {
            val b = body.toByteArray(Charsets.UTF_8)
            val reason = when (code) { 200 -> "OK"; 303 -> "See Other"; 404 -> "Not Found"; 421 -> "Misdirected Request"; else -> "Error" }
            val head = StringBuilder("HTTP/1.1 $code $reason\r\n")
                .append("Content-Type: $type\r\n")
                .append("Content-Length: ${b.size}\r\n")
                .append("Cache-Control: no-store\r\n")
                .append("Referrer-Policy: no-referrer\r\n")
                .append("X-Frame-Options: DENY\r\n")
                .append("X-Content-Type-Options: nosniff\r\n")
                .append("Connection: close\r\n")
            if (location != null) head.append("Location: $location\r\n")
            head.append("\r\n")
            return head.toString().toByteArray(Charsets.ISO_8859_1) + b
        }
    }

    private fun readRequest(input: InputStream): Request? {
        val head = try { HaWebSocket.readHead(input) } catch (e: IOException) { return null }
        val lines = head.split("\r\n")
        val parts = lines.first().split(' ')
        if (parts.size < 3) return null
        val method = parts[0]
        val target = parts[1]
        var host = ""
        var length = 0
        for (line in lines.drop(1)) {
            val i = line.indexOf(':')
            if (i <= 0) continue
            val name = line.substring(0, i).trim().lowercase()
            val value = line.substring(i + 1).trim()
            if (name == "host") host = value
            if (name == "content-length") length = value.toIntOrNull() ?: return null
        }
        if (length !in 0..MaxBody) return null
        val body = ByteArray(length)
        var off = 0
        while (off < length) {
            val n = input.read(body, off, length - off)
            if (n < 0) return null
            off += n
        }
        val path = target.substringBefore('?')
        val query = parseForm(target.substringAfter('?', ""))
        val form = if (method == "POST") parseForm(body.toString(Charsets.UTF_8)) else emptyMap()
        return Request(method, path, query, host, form)
    }

    private fun randomToken(n: Int): String {
        val chars = "abcdefghijkmnopqrstuvwxyzABCDEFGHJKLMNPQRSTUVWXYZ23456789"
        return String(CharArray(n) { chars[random.nextInt(chars.length)] })
    }

    companion object {
        const val PreferredPort = 8765
        private const val MaxBody = 16 * 1024

        internal fun parseForm(s: String): Map<String, String> = s.split('&').filter { it.isNotEmpty() }.associate { kv ->
            val k = kv.substringBefore('=')
            val v = kv.substringAfter('=', "")
            runCatching { URLDecoder.decode(k, "UTF-8") }.getOrDefault(k) to runCatching { URLDecoder.decode(v, "UTF-8") }.getOrDefault(v)
        }

        internal fun esc(s: String): String = buildString {
            for (ch in s) when (ch) {
                '<' -> append("&lt;")
                '>' -> append("&gt;")
                '&' -> append("&amp;")
                '"' -> append("&quot;")
                '\'' -> append("&#39;")
                else -> append(ch)
            }
        }

        /** Addresses on your own network: private IPv4 ranges, link-local, this TV itself, and IPv6 local ranges. */
        fun allowed(a: InetAddress): Boolean = when {
            a.isLoopbackAddress || a.isSiteLocalAddress || a.isLinkLocalAddress -> true
            a is Inet6Address -> (a.address[0].toInt() and 0xFE) == 0xFC
            a is Inet4Address -> {
                // 100.64.0.0/10 (carrier-grade NAT, also Tailscale and similar).
                val b = a.address
                (b[0].toInt() and 0xFF) == 100 && (b[1].toInt() and 0xC0) == 64
            }
            else -> false
        }
    }
}
