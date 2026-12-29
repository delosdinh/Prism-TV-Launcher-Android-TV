package com.prismtv.launcher.system

import android.content.Context
import android.net.ConnectivityManager
import android.net.LinkProperties
import android.net.NetworkCapabilities
import android.net.wifi.WifiInfo
import android.net.wifi.WifiManager
import android.os.Build
import android.util.Log
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.prismtv.launcher.i18n.I18n
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.io.IOException
import java.net.HttpURLConnection
import java.net.Inet4Address
import java.net.InetAddress
import java.net.URL
import java.net.UnknownHostException
import java.util.concurrent.ConcurrentLinkedQueue
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicLong
import kotlin.math.abs

/**
 * What Control Centre's Connection panel says about the TV's network. All of it is readable without a
 * permission prompt, except the Wi-Fi network's name: Android hides that from apps without location
 * access, so [name] is then just "Wi-Fi".
 */
data class NetDetails(
    val connected: Boolean,
    val ethernet: Boolean,
    val name: String,
    /** Wi-Fi signal in dBm, when Android says. */
    val rssi: Int? = null,
    /** "5 GHz · Channel 44". */
    val band: String? = null,
    /** "Wi-Fi 6". */
    val standard: String? = null,
    /** Wi-Fi's link rate, or the Ethernet port's speed (when the TV lets apps read it), in Mbit/s. */
    val linkMbps: Int? = null,
    val ip: String? = null,
    val router: String? = null,
    val dns: String? = null,
    /** Android's own internet check passed on this network. */
    val validated: Boolean = false,
    /** The network wants a sign-in page first (hotel Wi-Fi). */
    val signIn: Boolean = false,
) {
    val fiveGhzOrMore: Boolean get() = band != null && !band.startsWith("2.4")

    companion object {
        val Offline = NetDetails(connected = false, ethernet = false, name = "Not Connected")
    }
}

/** The internet check that runs whenever the Connection panel opens: a few tiny requests, about 10 KB. */
sealed interface InternetState {
    data object Idle : InternetState
    data object Checking : InternetState
    /** Online. [pingMs] is null when only the fallback check got through (the test server can't be reached). */
    data class Online(val pingMs: Int?, val jitterMs: Int?) : InternetState
    data class Problem(val title: String, val hint: String) : InternetState
}

data class SpeedResult(
    val mbps: Double,
    val pingMs: Int?,
    val jitterMs: Int?,
    /** What the test downloaded. */
    val bytes: Long,
    /** When it ran (System.currentTimeMillis). */
    val at: Long,
)

sealed interface SpeedState {
    data object Idle : SpeedState
    /** [mbps]: the speed over the last second (null until there's enough to say). */
    data class Running(val pinging: Boolean, val mbps: Double?, val fraction: Float, val bytes: Long) : SpeedState
    data class Done(val result: SpeedResult) : SpeedState
    data class Failed(val message: String) : SpeedState
}

/**
 * Control Centre › Wi-Fi: the network's details, an internet check and a download speed test, kept as
 * Compose state for the Connection panel. [onFinished] says how a speed test ended (true: it measured).
 */
class ConnectionCheck(
    private val ctx: Context,
    private val scope: CoroutineScope,
    private val onFinished: (Boolean) -> Unit,
) {
    var details by mutableStateOf<NetDetails?>(null)
        private set
    var internet by mutableStateOf<InternetState>(InternetState.Idle)
        private set
    var speed by mutableStateOf<SpeedState>(SpeedState.Idle)
        private set
    /** The last test that measured, kept across restarts ("Last tested 3:42 PM"). */
    var last by mutableStateOf<SpeedResult?>(null)
        private set

    val testing: Boolean get() = speed is SpeedState.Running

    private var lastLoaded = false
    private var checkJob: Job? = null
    private var testJob: Job? = null
    private var run: SpeedTest.Run? = null
    /** CI screenshots: fixed values that the TV's real network doesn't overwrite. */
    private var demo = false

    /** The panel opened: read the network and check the internet (cheap; the speed test waits to be asked). */
    fun open() {
        if (demo) return
        if (!lastLoaded) {
            lastLoaded = true
            scope.launch(Dispatchers.IO) {
                val saved = loadLast()
                withContext(Dispatchers.Main) { if (last == null) last = saved }
            }
        }
        refresh()
        checkInternet()
    }

    /** Re-reads the network (signal, link rate): every couple of seconds while the panel is open. */
    fun refresh() {
        if (demo) return
        scope.launch(Dispatchers.IO) {
            val d = runCatching { NetInfo.read(ctx) }.getOrElse { NetDetails.Offline }
            withContext(Dispatchers.Main) { if (!demo && d != details) details = d }
        }
    }

    fun checkInternet() {
        if (demo || testing) return
        checkJob?.cancel()
        internet = InternetState.Checking
        checkJob = scope.launch {
            val d = withContext(Dispatchers.IO) { runCatching { NetInfo.read(ctx) }.getOrElse { NetDetails.Offline } }
            if (!demo) details = d
            val state = withContext(Dispatchers.IO) { NetInfo.checkInternet(d) }
            if (!demo) internet = state
        }
    }

    fun toggleSpeedTest() = if (testing) stopSpeedTest() else startSpeedTest()

    fun startSpeedTest() {
        if (demo || testing) return
        // The test pings too: it answers the internet check that's still running.
        checkJob?.cancel()
        if (internet == InternetState.Checking) internet = InternetState.Idle
        val r = SpeedTest.Run()
        run = r
        speed = SpeedState.Running(pinging = true, mbps = null, fraction = 0f, bytes = 0)
        testJob = scope.launch {
            val outcome = try {
                withContext(Dispatchers.IO) {
                    SpeedTest.run(r) { pinging, mbps, fraction, bytes ->
                        scope.launch(Dispatchers.Main) {
                            if (run === r && testing) speed = SpeedState.Running(pinging, mbps, fraction, bytes)
                        }
                    }
                }
            } catch (e: kotlinx.coroutines.CancellationException) {
                throw e
            } catch (e: Throwable) {
                Log.w(Tag, "speed test failed", e)
                Result.failure<SpeedResult>(e)
            } finally {
                r.cancel()
            }
            if (run !== r) return@launch
            run = null
            outcome.fold(
                onSuccess = { res ->
                    speed = SpeedState.Done(res)
                    last = res
                    if (res.pingMs != null) internet = InternetState.Online(res.pingMs, res.jitterMs)
                    scope.launch(Dispatchers.IO) { saveLast(res) }
                    onFinished(true)
                },
                onFailure = { e ->
                    speed = SpeedState.Failed(failureText(e))
                    onFinished(false)
                    // Say what's wrong, if it's the connection rather than the test server.
                    checkInternet()
                },
            )
        }
    }

    /** Stop pressed, or the panel closed: whatever it downloaded so far is all it uses. */
    fun stopSpeedTest() {
        val r = run ?: return
        run = null
        r.cancel()
        testJob?.cancel()
        speed = SpeedState.Idle
    }

    private fun failureText(e: Throwable): String = when {
        details?.connected == false -> "The TV isn't connected to a network."
        e is UnknownHostException -> "The TV couldn't look up the test server. Check the internet connection."
        e is SpeedTest.NoData -> "The test server didn't send anything. Try again in a minute."
        else -> "The test server couldn't be reached. Try again in a minute."
    }

    /** CI screenshots: a fixed panel (`--es netCheck wifi|ethernet|testing|offline|idle`); null goes back to the real network. */
    fun demo(kind: String?) {
        if (kind == null) {
            if (demo) {
                demo = false
                details = null
                internet = InternetState.Idle
                speed = SpeedState.Idle
                last = null
                lastLoaded = false
            }
            return
        }
        stopSpeedTest()
        checkJob?.cancel()
        demo = true
        val wifi = NetDetails(
            connected = true, ethernet = false, name = "Prism Home", rssi = -52, band = "5 GHz · " + I18n.f("Channel %d", 44),
            standard = "Wi-Fi 6", linkMbps = 1201, ip = "192.168.1.42", router = "192.168.1.1", dns = "1.1.1.1, 1.0.0.1",
            validated = true,
        )
        val ethernet = NetDetails(
            connected = true, ethernet = true, name = "Ethernet", linkMbps = 1000, ip = "192.168.1.40",
            router = "192.168.1.1", dns = "192.168.1.1", validated = true,
        )
        val hourAgo = System.currentTimeMillis() - 3_600_000L
        when (kind) {
            "ethernet", "testing" -> {
                details = ethernet
                internet = InternetState.Online(9, 1)
                last = SpeedResult(611.0, 9, 1, 49_800_000, hourAgo)
                speed = if (kind == "testing") SpeedState.Running(false, 588.4, 0.46f, 23_000_000) else SpeedState.Done(last!!)
            }
            "offline" -> {
                details = NetDetails.Offline
                internet = InternetState.Problem("Not Connected", "Connect to Wi-Fi or plug in Ethernet in Network Settings.")
                last = null
                speed = SpeedState.Idle
            }
            "weak" -> {
                details = wifi.copy(rssi = -76, band = "2.4 GHz · " + I18n.f("Channel %d", 6), standard = "Wi-Fi 4", linkMbps = 52)
                internet = InternetState.Online(31, 9)
                last = SpeedResult(18.6, 31, 9, 16_400_000, System.currentTimeMillis())
                speed = SpeedState.Done(last!!)
            }
            "idle" -> {
                details = wifi
                internet = InternetState.Online(14, 2)
                last = null
                speed = SpeedState.Idle
            }
            else -> {
                details = wifi
                internet = InternetState.Online(14, 2)
                last = SpeedResult(243.6, 14, 2, 50_000_000, System.currentTimeMillis())
                speed = SpeedState.Done(last!!)
            }
        }
    }

    /** `dumpsys activity com.prismtv.launcher/.MainActivity net`: what the panel would show, read now. */
    fun dumpLines(): List<String> {
        val d = runCatching { NetInfo.read(ctx) }.getOrElse { return listOf("network: unreadable ($it)") }
        val l = last ?: loadLast()
        return listOf(
            "network: $d",
            "internet: $internet",
            "speed: $speed",
            "last test: " + (l?.let { "${"%.1f".format(it.mbps)} Mbit/s, ping ${it.pingMs} ms, jitter ${it.jitterMs} ms, ${it.bytes / 1_000_000} MB, at ${java.util.Date(it.at)}" } ?: "none"),
        )
    }

    private fun prefs() = ctx.getSharedPreferences("prism_connection", Context.MODE_PRIVATE)

    private fun loadLast(): SpeedResult? = runCatching {
        val p = prefs()
        val at = p.getLong("at", 0L)
        if (at == 0L) return@runCatching null
        SpeedResult(
            mbps = p.getFloat("mbps", 0f).toDouble(),
            pingMs = p.getInt("ping", -1).takeIf { it >= 0 },
            jitterMs = p.getInt("jitter", -1).takeIf { it >= 0 },
            bytes = p.getLong("bytes", 0L),
            at = at,
        )
    }.getOrNull()

    private fun saveLast(r: SpeedResult) {
        runCatching {
            prefs().edit()
                .putFloat("mbps", r.mbps.toFloat())
                .putInt("ping", r.pingMs ?: -1)
                .putInt("jitter", r.jitterMs ?: -1)
                .putLong("bytes", r.bytes)
                .putLong("at", r.at)
                .apply()
        }
    }

    companion object {
        const val Tag = "PrismNet"
    }
}

/** Reads the network's details and checks the internet. Blocking: call off the main thread. */
object NetInfo {

    fun read(ctx: Context): NetDetails {
        val cm = ctx.getSystemService(Context.CONNECTIVITY_SERVICE) as ConnectivityManager
        val net = cm.activeNetwork ?: return NetDetails.Offline
        val caps = cm.getNetworkCapabilities(net) ?: return NetDetails.Offline
        val lp = cm.getLinkProperties(net)
        val ethernet = caps.hasTransport(NetworkCapabilities.TRANSPORT_ETHERNET)
        val wifi = !ethernet && caps.hasTransport(NetworkCapabilities.TRANSPORT_WIFI)
        val validated = caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_VALIDATED)
        val signIn = caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_CAPTIVE_PORTAL)
        val ip = lp?.let(::address)
        val router = lp?.let(::gateway)
        val dns = lp?.let(::dns)
        if (!wifi) {
            return NetDetails(
                connected = true, ethernet = ethernet, name = if (ethernet) "Ethernet" else "Network",
                linkMbps = if (ethernet) lp?.interfaceName?.let(::ethernetMbps) else null,
                ip = ip, router = router, dns = dns, validated = validated, signIn = signIn,
            )
        }
        val info = wifiInfo(ctx, caps)
        var rssi = info?.rssi ?: Int.MIN_VALUE
        if ((rssi <= -127 || rssi >= 0) && Build.VERSION.SDK_INT >= 29) rssi = caps.signalStrength
        val freq = info?.frequency ?: -1
        val link = info?.let {
            val rx = if (Build.VERSION.SDK_INT >= 29) it.rxLinkSpeedMbps else -1
            if (rx > 0) rx else it.linkSpeed
        }?.takeIf { it > 0 }
        val standard = if (Build.VERSION.SDK_INT >= 30 && info != null) wifiStandard(info.wifiStandard, freq) else null
        return NetDetails(
            connected = true, ethernet = false,
            name = info?.let { ssid(it) } ?: "Wi-Fi",
            rssi = rssi.takeIf { it > -127 && it < 0 },
            band = NetMath.band(freq),
            standard = standard,
            linkMbps = link,
            ip = ip, router = router, dns = dns, validated = validated, signIn = signIn,
        )
    }

    @Suppress("DEPRECATION")
    private fun wifiInfo(ctx: Context, caps: NetworkCapabilities): WifiInfo? {
        if (Build.VERSION.SDK_INT >= 31) (caps.transportInfo as? WifiInfo)?.let { return it }
        return runCatching { (ctx.applicationContext.getSystemService(Context.WIFI_SERVICE) as WifiManager).connectionInfo }.getOrNull()
    }

    /** The network's name, when Android shares it (it needs location access on Android 8.1 and later). */
    private fun ssid(info: WifiInfo): String? {
        val s = info.ssid?.trim()?.removeSurrounding("\"") ?: return null
        return s.takeIf { it.isNotBlank() && s != "<unknown ssid>" && s != "0x" }
    }

    /** WifiInfo.getWifiStandard(): 4 = 802.11n, 5 = ac, 6 = ax, 8 = be. */
    private fun wifiStandard(std: Int, freq: Int): String? = when (std) {
        4 -> "Wi-Fi 4"
        5 -> "Wi-Fi 5"
        6 -> if (freq >= 5925) "Wi-Fi 6E" else "Wi-Fi 6"
        7 -> "WiGig"
        8 -> "Wi-Fi 7"
        else -> null
    }

    private fun address(lp: LinkProperties): String? {
        val all = lp.linkAddresses.map { it.address }
        return (all.firstOrNull { it is Inet4Address } ?: all.firstOrNull { !it.isLinkLocalAddress && !it.isLoopbackAddress })?.hostAddress
    }

    private fun gateway(lp: LinkProperties): String? {
        val gws = lp.routes.filter { it.isDefaultRoute }.mapNotNull { it.gateway }.filter { !it.isAnyLocalAddress }
        return (gws.firstOrNull { it is Inet4Address } ?: gws.firstOrNull())?.hostAddress?.substringBefore('%')
    }

    private fun dns(lp: LinkProperties): String? {
        if (Build.VERSION.SDK_INT >= 28 && lp.isPrivateDnsActive) {
            return lp.privateDnsServerName?.let { I18n.f("%s (Private)", it) } ?: "Private DNS"
        }
        val servers = lp.dnsServers
        val shown = servers.filterIsInstance<Inet4Address>().ifEmpty { servers }.take(2)
        return shown.mapNotNull { it.hostAddress?.substringBefore('%') }.joinToString(", ").ifBlank { null }
    }

    /** The Ethernet port's negotiated speed. Many TVs don't let apps read it: then nothing is shown. */
    private fun ethernetMbps(iface: String): Int? = runCatching {
        File("/sys/class/net/$iface/speed").readText().trim().toInt()
    }.getOrNull()?.takeIf { it > 0 }

    /**
     * Online, or what's wrong: not connected, a sign-in page, names (DNS) not resolving, or no way out
     * to the internet. The test server is tried first (its ping is the panel's), then Google's
     * connectivity check, so a blocked test server alone doesn't read as "no internet".
     */
    fun checkInternet(d: NetDetails): InternetState {
        if (!d.connected) return InternetState.Problem("Not Connected", "Connect to Wi-Fi or plug in Ethernet in Network Settings.")
        if (d.signIn) return InternetState.Problem("Sign-In Needed", "This network wants you to sign in before the TV can go online. Open Network Settings.")
        val ping = runCatching { SpeedTest.ping(null) }
        ping.getOrNull()?.let { return InternetState.Online(it.first, it.second) }
        val dnsWorks = runCatching { InetAddress.getByName("www.google.com") }.isSuccess
        if (!dnsWorks) {
            return InternetState.Problem("Can't Look Up Websites", "The network isn't answering name lookups (DNS). Restarting the router usually fixes it.")
        }
        val google = runCatching {
            val c = URL("https://www.google.com/generate_204").openConnection() as HttpURLConnection
            c.connectTimeout = 6000
            c.readTimeout = 6000
            c.useCaches = false
            try {
                c.responseCode in 200..399
            } finally {
                c.disconnect()
            }
        }.getOrDefault(false)
        Log.i(ConnectionCheck.Tag, "internet check: test server ${ping.exceptionOrNull()}, fallback ok $google")
        return if (google) InternetState.Online(null, null)
        else InternetState.Problem("No Internet", "The TV is on the network, but the internet can't be reached. Restarting the router usually fixes it.")
    }
}

/** The arithmetic behind the panel, kept apart so the unit tests can check it. */
object NetMath {

    /** "5 GHz · Channel 44" from a Wi-Fi frequency in MHz. */
    fun band(freq: Int): String? {
        if (freq <= 0) return null
        val (band, channel) = when {
            freq == 2484 -> "2.4 GHz" to 14
            freq in 2400..2500 -> "2.4 GHz" to (freq - 2407) / 5
            freq in 4900..5899 -> "5 GHz" to (freq - 5000) / 5
            freq in 5925..7125 -> "6 GHz" to (freq - 5950) / 5
            else -> return null
        }
        return "$band · " + I18n.f("Channel %d", channel)
    }

    /** Signal quality in words, from dBm, with 1–4 bars. */
    fun signal(rssi: Int): Pair<String, Int> = when {
        rssi >= -55 -> "Excellent" to 4
        rssi >= -65 -> "Good" to 3
        rssi >= -72 -> "Fair" to 2
        else -> "Weak" to 1
    }

    /** What a download speed means for streaming. */
    fun verdict(mbps: Double): String = when {
        mbps >= 50 -> "Plenty for 4K HDR streaming, with room to spare."
        mbps >= 25 -> "Fast enough for 4K HDR streaming."
        mbps >= 15 -> "Fine for 4K on most apps. Some may drop to HD."
        mbps >= 5 -> "Fine for HD. 4K may buffer or drop to HD."
        mbps >= 3 -> "Enough for SD. HD may buffer."
        else -> "Too slow for smooth streaming."
    }

    /** "243", or "8.4" under 10 Mbit/s. */
    fun mbpsText(mbps: Double): String = if (mbps < 10) "%.1f".format(mbps) else "%.0f".format(mbps)

    /**
     * The download speed from (time ms, bytes) samples of a test: everything after the first second (or
     * the first 30% of a short test), while connections were still speeding up, is what counts.
     */
    fun mbps(samples: List<LongArray>): Double? {
        val end = samples.lastOrNull() ?: return null
        if (end[0] <= 0 || end[1] <= 0) return null
        val skip = minOf(1000L, end[0] * 3 / 10)
        val from = samples.lastOrNull { it[0] <= skip } ?: longArrayOf(0, 0)
        val ms = end[0] - from[0]
        val bytes = end[1] - from[1]
        if (ms <= 0 || bytes <= 0) return null
        return bytes * 8.0 / ms / 1000.0
    }

    /** Median round trip, and jitter (the average change from one round trip to the next). */
    fun pingAndJitter(times: List<Double>): Pair<Int, Int>? {
        if (times.isEmpty()) return null
        val sorted = times.sorted()
        val median = if (sorted.size % 2 == 1) sorted[sorted.size / 2] else (sorted[sorted.size / 2 - 1] + sorted[sorted.size / 2]) / 2
        val jitter = if (times.size < 2) 0.0 else times.zipWithNext { a, b -> abs(b - a) }.average()
        return Math.round(median).toInt().coerceAtLeast(1) to Math.round(jitter).toInt()
    }
}

/**
 * The download speed test, against Cloudflare's free speed test server (speed.cloudflare.com, the one
 * behind its own speed test page: no account or key, and its nearest data centre answers). It downloads
 * [MaxBytes] at most and stops after [MainMillis] on slower connections, so a test uses no more than
 * about 50 MB, and much less below 50 Mbit/s.
 */
object SpeedTest {
    private const val Base = "https://speed.cloudflare.com/__down?bytes="
    const val MaxBytes = 50_000_000L
    private const val MainMillis = 7_000L
    private const val Workers = 4
    /** Roughly what the ping's six requests and the TLS setup cost, for "Used 48 MB". */
    private const val PingBytes = 12_000L

    class NoData : IOException("no data")

    /** One test's open connections, so Stop can close them mid-download. */
    class Run {
        val stop = AtomicBoolean(false)
        val open = ConcurrentLinkedQueue<HttpURLConnection>()
        fun cancel() {
            stop.set(true)
            open.forEach { runCatching { it.disconnect() } }
        }
    }

    private fun connect(bytes: Long, run: Run?): HttpURLConnection {
        val c = URL(Base + bytes).openConnection() as HttpURLConnection
        c.connectTimeout = 6000
        c.readTimeout = 6000
        c.useCaches = false
        // Android asks for gzip on its own: the test needs the bytes as they are.
        c.setRequestProperty("Accept-Encoding", "identity")
        run?.open?.add(c)
        return c
    }

    /**
     * Ping: six tiny requests on one connection. The first sets the connection up (DNS, TCP, TLS) and
     * isn't counted; the server's own time for each (its Server-Timing header) is taken off the rest.
     */
    fun ping(run: Run?, count: Int = 6): Pair<Int, Int> {
        val times = ArrayList<Double>()
        for (i in 0 until count) {
            if (run?.stop?.get() == true) throw IOException("stopped")
            val t0 = System.nanoTime()
            val c = connect(0, run)
            try {
                val code = c.responseCode
                val t1 = System.nanoTime()
                if (code !in 200..299) throw IOException("HTTP $code")
                c.inputStream.use { s -> while (s.read() >= 0) Unit }
                val server = serverMillis(c.getHeaderField("Server-Timing"))
                if (i > 0) times += ((t1 - t0) / 1e6 - server).coerceAtLeast(0.5)
            } finally {
                run?.open?.remove(c)
            }
        }
        return NetMath.pingAndJitter(times) ?: throw IOException("no ping")
    }

    /** "cfRequestDuration;dur=11.99" → 11.99. */
    private fun serverMillis(h: String?): Double =
        h?.let { Regex("dur=([0-9.]+)").find(it)?.groupValues?.get(1)?.toDoubleOrNull() } ?: 0.0

    /**
     * Ping, then the download: [Workers] downloads at once share [MaxBytes], sampled every 100 ms until
     * they finish or [MainMillis] passes. [progress] gets (pinging, Mbit/s over the last second, 0–1, bytes).
     */
    suspend fun run(run: Run, progress: (Boolean, Double?, Float, Long) -> Unit): Result<SpeedResult> = coroutineScope {
        val (pingMs, jitterMs) = ping(run)
        progress(false, null, 0.03f, 0)
        val total = AtomicLong()
        val lastByte = AtomicLong()
        val failure = java.util.concurrent.atomic.AtomicReference<Throwable?>(null)
        val start = System.nanoTime()
        val each = MaxBytes / Workers
        val workers = (0 until Workers).map {
            launch(Dispatchers.IO) {
                try {
                    fetch(each, run, total, lastByte)
                } catch (e: Throwable) {
                    if (!run.stop.get()) failure.compareAndSet(null, e)
                }
            }
        }
        val samples = ArrayList<LongArray>()
        try {
            while (true) {
                delay(100)
                val ms = (System.nanoTime() - start) / 1_000_000
                val bytes = total.get()
                samples += longArrayOf(ms, bytes)
                val recent = samples.lastOrNull { it[0] <= ms - 1000 } ?: samples.first()
                val live = if (ms - recent[0] >= 300 && bytes > recent[1]) (bytes - recent[1]) * 8.0 / (ms - recent[0]) / 1000.0 else null
                val fraction = maxOf(ms.toFloat() / MainMillis, bytes.toFloat() / MaxBytes).coerceIn(0f, 1f)
                progress(false, live, 0.03f + 0.97f * fraction, bytes)
                if (ms >= MainMillis || workers.none { it.isActive }) break
            }
        } finally {
            run.cancel()
        }
        // The last sample, at the moment the last byte came in when the downloads finished before time.
        val bytes = total.get()
        if (workers.none { it.isActive } && bytes >= MaxBytes - Workers) {
            val ms = (lastByte.get() - start) / 1_000_000
            if (ms > 0) {
                samples.removeAll { it[0] >= ms }
                samples += longArrayOf(ms, bytes)
            }
        }
        val mbps = NetMath.mbps(samples)
        val used = bytes + PingBytes
        Log.i(
            ConnectionCheck.Tag,
            "speed test: ${mbps?.let { "%.1f".format(it) }} Mbit/s, ping $pingMs ms, jitter $jitterMs ms, " +
                "${used / 1000} kB in ${samples.lastOrNull()?.get(0)} ms, failure ${failure.get()}",
        )
        if (mbps == null || bytes < 100_000) {
            Result.failure(failure.get() ?: NoData())
        } else {
            Result.success(SpeedResult(mbps, pingMs, jitterMs, used, System.currentTimeMillis()))
        }
    }

    private fun fetch(bytes: Long, run: Run, total: AtomicLong, lastByte: AtomicLong) {
        if (run.stop.get()) return
        val c = connect(bytes, run)
        try {
            val code = c.responseCode
            if (code !in 200..299) throw IOException("HTTP $code")
            val buf = ByteArray(64 * 1024)
            c.inputStream.use { s ->
                while (!run.stop.get()) {
                    val n = s.read(buf)
                    if (n < 0) break
                    total.addAndGet(n.toLong())
                    lastByte.set(System.nanoTime())
                }
            }
        } finally {
            run.open.remove(c)
        }
    }
}
