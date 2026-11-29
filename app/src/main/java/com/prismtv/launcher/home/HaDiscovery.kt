package com.prismtv.launcher.home

import android.content.Context
import android.net.nsd.NsdManager
import android.net.nsd.NsdServiceInfo
import android.os.Handler
import android.os.Looper
import java.net.Inet4Address
import java.util.concurrent.Executors

/** A Home Assistant found on the network. */
data class HaServer(val name: String, val base: String, val version: String = "")

/**
 * Finds Home Assistant on the TV's network: it announces itself over mDNS (Bonjour) as
 * `_home-assistant._tcp` with its name, version and addresses. Addresses some routers' DNS knows
 * (homeassistant.local, homeassistant) are tried too. Results arrive on the main thread.
 */
class HaDiscovery(context: Context, private val onChange: (List<HaServer>) -> Unit) {
    private val ctx = context.applicationContext
    private val main = Handler(Looper.getMainLooper())
    private val nsd = ctx.getSystemService(Context.NSD_SERVICE) as? NsdManager
    private val found = LinkedHashMap<String, HaServer>()
    private val toResolve = ArrayDeque<NsdServiceInfo>()
    private var resolving = false
    private var listener: NsdManager.DiscoveryListener? = null
    private val probes = Executors.newFixedThreadPool(3)
    @Volatile private var running = false

    /** Once only: a stopped search isn't started again (make a new one). */
    fun start() {
        if (running || probes.isShutdown) return
        running = true
        val l = object : NsdManager.DiscoveryListener {
            override fun onStartDiscoveryFailed(serviceType: String?, errorCode: Int) { listener = null }
            override fun onStopDiscoveryFailed(serviceType: String?, errorCode: Int) = Unit
            override fun onDiscoveryStarted(serviceType: String?) = Unit
            override fun onDiscoveryStopped(serviceType: String?) = Unit
            override fun onServiceFound(info: NsdServiceInfo) {
                main.post { queue(info) }
            }
            override fun onServiceLost(info: NsdServiceInfo) = Unit
        }
        listener = l
        runCatching { nsd?.discoverServices(ServiceType, NsdManager.PROTOCOL_DNS_SD, l) }.onFailure { listener = null }
        // Names some networks give Home Assistant, for when mDNS doesn't get through (Wi-Fi isolation, VLANs).
        for (host in listOf("homeassistant.local", "homeassistant", "homeassistant.lan")) {
            probes.execute {
                val base = "http://$host:8123"
                if (running && HaAuth.probe(base, 3_000)) main.post { add(HaServer("Home Assistant", base), probed = true) }
            }
        }
    }

    fun stop() {
        running = false
        listener?.let { l -> runCatching { nsd?.stopServiceDiscovery(l) } }
        listener = null
        toResolve.clear()
        probes.shutdown()
    }

    private fun queue(info: NsdServiceInfo) {
        if (!running) return
        toResolve.addLast(info)
        resolveNext()
    }

    /** One at a time: older Android refuses a second resolve while one is running. */
    @Suppress("DEPRECATION")
    private fun resolveNext() {
        if (resolving || !running) return
        val info = toResolve.removeFirstOrNull() ?: return
        resolving = true
        val done = { main.post { resolving = false; resolveNext() } }
        try {
            nsd?.resolveService(info, object : NsdManager.ResolveListener {
                override fun onResolveFailed(serviceInfo: NsdServiceInfo?, errorCode: Int) { done() }
                override fun onServiceResolved(s: NsdServiceInfo) {
                    val attrs = runCatching { s.attributes }.getOrNull().orEmpty()
                    fun attr(k: String) = attrs[k]?.toString(Charsets.UTF_8)?.trim().orEmpty()
                    val host = s.host
                    val ip = host?.hostAddress
                    val internal = HaAuth.normalise(attr("internal_url"))
                    // Prefer the address itself: TVs often can't look up .local names. An https address
                    // Home Assistant gives for inside the home is kept, since its certificate names it.
                    val base = when {
                        internal != null && internal.startsWith("https://") -> internal
                        ip != null && s.port > 0 -> "http://${if (host is Inet4Address) ip else "[$ip]"}:${s.port}"
                        internal != null -> internal
                        else -> HaAuth.normalise(attr("base_url"))
                    }
                    if (base != null) {
                        val name = attr("location_name").ifEmpty { s.serviceName ?: "Home Assistant" }
                        main.post { add(HaServer(name, base, attr("version"))) }
                    }
                    done()
                }
            })
        } catch (e: Exception) {
            done()
        }
    }

    private val probed = HashSet<String>()

    private fun add(s: HaServer, probed: Boolean = false) {
        if (!running) return
        // One Home Assistant can answer both ways; what it announces itself (with its name) wins over a
        // guessed name, which only shows when nothing announced itself.
        if (probed) {
            if (found.keys.any { it !in this.probed }) return
            this.probed += s.base
        } else {
            this.probed.forEach { found.remove(it) }
            this.probed.clear()
        }
        found[s.base] = s
        onChange(found.values.toList())
    }

    private companion object {
        const val ServiceType = "_home-assistant._tcp"
    }
}
