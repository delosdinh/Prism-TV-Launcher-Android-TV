package com.prismtv.launcher.data.media

import org.json.JSONArray
import org.json.JSONObject
import java.net.URLEncoder

/**
 * Plex: sign in with a code at plex.tv/link (no typing on the TV), find the account's servers, and read
 * each server's Continue Watching and the account's Watchlist.
 */
class PlexApi(
    private val clientId: String,
    private val device: String,
    private val version: String,
    private val platformVersion: String = android.os.Build.VERSION.RELEASE ?: "",
) {
    data class Pin(val id: Long, val code: String, val expiresAt: Long)
    data class Account(val uuid: String, val name: String)

    fun headers(token: String? = null): Map<String, String> {
        val h = linkedMapOf(
            "Accept" to "application/json",
            "X-Plex-Product" to "Prism TV",
            "X-Plex-Version" to version,
            "X-Plex-Client-Identifier" to clientId,
            "X-Plex-Platform" to "Android",
            "X-Plex-Platform-Version" to platformVersion,
            "X-Plex-Device" to device,
            "X-Plex-Device-Name" to device,
            "X-Plex-Model" to device,
        )
        if (token != null) h["X-Plex-Token"] = token
        return h
    }

    /** A short code to enter at plex.tv/link. */
    fun createPin(now: Long = System.currentTimeMillis()): Pin {
        val o = JSONObject(MediaHttp.post("$PlexTv/api/v2/pins?strong=false", headers(), "", contentType = "application/x-www-form-urlencoded"))
        return Pin(o.getLong("id"), o.getString("code"), now + o.optLong("expiresIn", 900L) * 1000)
    }

    /** The account's token once the code has been entered, or null while it's still waiting. */
    fun pinToken(id: Long): String? = JSONObject(MediaHttp.get("$PlexTv/api/v2/pins/$id", headers())).str("authToken")

    fun account(token: String): Account {
        val o = JSONObject(MediaHttp.get("$PlexTv/api/v2/user", headers(token)))
        val name = o.str("friendlyName") ?: o.str("title") ?: o.str("username") ?: "Plex"
        return Account(o.str("uuid") ?: o.optLong("id").toString(), name)
    }

    /** The Plex Media Servers this account can use. */
    fun servers(token: String): List<PlexServer> =
        parseServers(MediaHttp.get("$PlexTv/api/v2/resources?includeHttps=1&includeRelay=1&includeIPv6=0", headers(token)))

    /** True if the server answers at [uri] (a quick check before reading its rows). */
    fun reachable(uri: String, server: PlexServer): Boolean = runCatching {
        MediaHttp.get("$uri/identity", headers(server.token), connectMs = 2500, readMs = 3000)
        true
    }.getOrDefault(false)

    /** Continue Watching (On Deck on older servers) on one server, at the address that answered. */
    fun continueWatching(server: PlexServer, uri: String, limit: Int = 24): List<MediaCard> {
        val h = headers(server.token)
        val body = try {
            MediaHttp.get("$uri/hubs/continueWatching/items?X-Plex-Container-Start=0&X-Plex-Container-Size=$limit", h)
        } catch (e: MediaHttpError) {
            if (e.code != 404 && e.code != 400) throw e
            MediaHttp.get("$uri/library/onDeck?X-Plex-Container-Start=0&X-Plex-Container-Size=$limit", h)
        }
        return parseItems(body, uri, server)
    }

    /** The account's Watchlist (titles saved on any Plex app or watch.plex.tv; no server needed). */
    fun watchlist(token: String, limit: Int = 24): List<MediaCard> =
        parseWatchlist(
            MediaHttp.get(
                "$Discover/library/sections/watchlist/all?includeCollections=0&includeExternalMedia=0" +
                    "&X-Plex-Container-Start=0&X-Plex-Container-Size=$limit",
                headers(token),
            )
        )

    companion object {
        private const val PlexTv = "https://plex.tv"
        private const val Discover = "https://discover.provider.plex.tv"

        private fun enc(s: String) = URLEncoder.encode(s, "UTF-8")

        /** plex.tv's resources list: servers only, each with its addresses ordered local, remote, relay. */
        fun parseServers(body: String): List<PlexServer> = JSONArray(body).objects().mapNotNull { r ->
            val provides = r.str("provides").orEmpty()
            if (!provides.split(',').any { it.trim() == "server" }) return@mapNotNull null
            val id = r.str("clientIdentifier") ?: return@mapNotNull null
            val conns = r.optJSONArray("connections").objects()
            fun rank(c: JSONObject) = when {
                c.optBoolean("relay") -> 2
                c.optBoolean("local") -> 0
                else -> 1
            }
            val uris = ArrayList<String>()
            conns.sortedBy(::rank).forEach { c ->
                c.str("uri")?.let { uris += it.trimEnd('/') }
                // A server on this network also answers on plain http (TVs whose clocks or certificates
                // trip over plex.direct still get through).
                if (c.optBoolean("local") && !c.optBoolean("relay")) {
                    val addr = c.str("address")
                    val port = c.optInt("port", 32400)
                    if (addr != null && !addr.contains(':')) uris += "http://$addr:$port"
                }
            }
            PlexServer(r.str("name") ?: "Plex", id, r.str("accessToken").orEmpty(), uris.distinct(), r.optBoolean("owned"))
        }

        /**
         * A picture from the server, resized by it (so a 4K backdrop arrives as 1280 × 720). The token goes in
         * a header ([MediaCard.artHeaders]), never the address, so it can't end up in logs.
         */
        fun photo(uri: String, path: String): String =
            "$uri/photo/:/transcode?width=1280&height=720&minSize=1&upscale=1&url=${enc(path)}"

        fun parseItems(body: String, uri: String, server: PlexServer): List<MediaCard> {
            val mc = JSONObject(body).optJSONObject("MediaContainer") ?: return emptyList()
            // /hubs/…/items lists Metadata directly; some servers wrap it in a Hub.
            val items = mc.optJSONArray("Metadata") ?: mc.optJSONArray("Hub").objects().firstOrNull()?.optJSONArray("Metadata")
            return items.objects().mapNotNull { m ->
                val key = m.str("ratingKey") ?: return@mapNotNull null
                val type = m.str("type").orEmpty()
                val episode = type == "episode"
                val duration = m.optLong("duration", 0L)
                val offset = m.optLong("viewOffset", 0L)
                val art = if (episode) m.str("thumb") ?: m.str("grandparentArt") ?: m.str("art")
                else m.str("art") ?: m.str("thumb")
                MediaCard(
                    id = key,
                    title = (if (episode) m.str("grandparentTitle") else null) ?: m.str("title").orEmpty(),
                    subtitle = if (episode) episodeLine(m.optInt("parentIndex", -1).takeIf { it >= 0 }, m.optInt("index", -1).takeIf { it >= 0 }, m.str("title"))
                    else m.optInt("year", 0).takeIf { it > 0 }?.toString().orEmpty(),
                    description = m.str("summary").orEmpty(),
                    art = art?.let { if (it.startsWith("http")) it else photo(uri, it) },
                    artHeaders = if (art != null && !art.startsWith("http")) mapOf("X-Plex-Token" to server.token) else emptyMap(),
                    progress = if (duration > 0 && offset > 0) (offset.toFloat() / duration).coerceIn(0f, 1f) else -1f,
                    positionMs = offset,
                    lastPlayed = m.optLong("lastViewedAt", 0L) * 1000,
                    serverId = server.machineId,
                    type = type,
                )
            }
        }

        fun parseWatchlist(body: String): List<MediaCard> {
            val mc = JSONObject(body).optJSONObject("MediaContainer") ?: return emptyList()
            return mc.optJSONArray("Metadata").objects().mapNotNull { m ->
                val key = m.str("ratingKey") ?: return@mapNotNull null
                val art = (m.str("art") ?: m.str("thumb"))?.takeIf { it.startsWith("http") }
                MediaCard(
                    id = key,
                    title = m.str("title") ?: return@mapNotNull null,
                    subtitle = m.optInt("year", 0).takeIf { it > 0 }?.toString().orEmpty(),
                    description = m.str("summary").orEmpty(),
                    art = art,
                    progress = -1f,
                    positionMs = 0L,
                    lastPlayed = 0L,
                    serverId = "",
                    type = m.str("type").orEmpty(),
                    slug = m.str("slug"),
                )
            }
        }
    }
}
