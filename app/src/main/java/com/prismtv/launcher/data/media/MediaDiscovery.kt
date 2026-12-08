package com.prismtv.launcher.data.media

import org.json.JSONObject
import java.net.DatagramPacket
import java.net.DatagramSocket
import java.net.InetAddress
import java.net.NetworkInterface
import java.net.SocketTimeoutException

/**
 * Finds Jellyfin and Emby servers on the home network, the way their own apps do: a UDP broadcast on
 * port 7359 ("who is JellyfinServer?"), which each server answers with its name and address.
 */
object MediaDiscovery {
    data class Found(val kind: MediaKind, val name: String, val url: String, val id: String)

    const val Port = 7359

    fun question(kind: MediaKind): String = if (kind == MediaKind.Emby) "who is EmbyServer?" else "who is JellyfinServer?"

    /** Servers that answered within [waitMs]; asks twice, since a broadcast can go missing on Wi-Fi. */
    fun find(kind: MediaKind, waitMs: Long = 2500, targets: List<InetAddress> = broadcastTargets()): List<Found> {
        val out = LinkedHashMap<String, Found>()
        runCatching {
            DatagramSocket().use { s ->
                s.broadcast = true
                s.soTimeout = 300
                val msg = question(kind).toByteArray()
                fun ask() = targets.forEach { t -> runCatching { s.send(DatagramPacket(msg, msg.size, t, Port)) } }
                ask()
                val start = System.currentTimeMillis()
                var askedAgain = false
                val buf = ByteArray(4096)
                while (System.currentTimeMillis() - start < waitMs) {
                    if (!askedAgain && System.currentTimeMillis() - start > waitMs / 3) {
                        ask()
                        askedAgain = true
                    }
                    try {
                        val p = DatagramPacket(buf, buf.size)
                        s.receive(p)
                        parse(kind, String(p.data, 0, p.length), p.address?.hostAddress)?.let { f -> out.putIfAbsent(f.id, f) }
                    } catch (_: SocketTimeoutException) {
                    }
                }
            }
        }
        return out.values.toList()
    }

    /** A server's answer: {"Address":"http://192.168.1.20:8096","Id":"…","Name":"Living Room"}. */
    fun parse(kind: MediaKind, text: String, from: String? = null): Found? = runCatching {
        val o = JSONObject(text.trim())
        val id = o.str("Id") ?: return null
        val address = o.str("Address") ?: from?.let { "http://$it:${MediaBrowserApi.DefaultPort}" } ?: return null
        Found(kind, o.str("Name") ?: kind.label, address.trimEnd('/'), id)
    }.getOrNull()

    /** Each network's own broadcast address (more reliable on Wi-Fi than 255.255.255.255), then that one. */
    private fun broadcastTargets(): List<InetAddress> {
        val out = ArrayList<InetAddress>()
        runCatching {
            NetworkInterface.getNetworkInterfaces()?.toList().orEmpty()
                .filter { runCatching { it.isUp && !it.isLoopback }.getOrDefault(false) }
                .forEach { nif -> nif.interfaceAddresses.mapNotNullTo(out) { it.broadcast } }
        }
        runCatching { out += InetAddress.getByName("255.255.255.255") }
        return out.distinct()
    }
}
