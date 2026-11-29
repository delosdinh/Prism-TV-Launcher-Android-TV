package com.prismtv.launcher.data.media

import org.json.JSONArray
import org.json.JSONObject
import java.net.URLEncoder

/**
 * Jellyfin and Emby (they share the old Media Browser API): find out about a server, sign in (Jellyfin's
 * Quick Connect, or a user name and password), and read Continue Watching and Next Up.
 */
class MediaBrowserApi(
    val kind: MediaKind,
    private val device: String,
    private val deviceId: String,
    private val version: String,
) {
    data class ServerInfo(val kind: MediaKind, val name: String, val id: String, val version: String, val url: String)
    data class User(val id: String, val name: String, val hasPassword: Boolean)
    data class QuickConnect(val secret: String, val code: String)
    data class SignIn(val token: String, val userId: String, val userName: String, val serverId: String)

    /** Values inside the authorisation header can't hold quotes or commas. */
    private fun clean(s: String) = s.filter { it != '"' && it != ',' && it != '=' }.trim().ifBlank { "TV" }

    fun headers(token: String?): Map<String, String> {
        val fields = "Client=\"Prism TV\", Device=\"${clean(device)}\", DeviceId=\"${clean(deviceId)}\", Version=\"${clean(version)}\""
        val h = LinkedHashMap<String, String>()
        h["Accept"] = "application/json"
        if (kind == MediaKind.Emby) {
            h["X-Emby-Authorization"] = "Emby $fields"
            if (token != null) h["X-Emby-Token"] = token
        } else {
            h["Authorization"] = "MediaBrowser $fields" + (token?.let { ", Token=\"$it\"" } ?: "")
        }
        return h
    }

    /**
     * Who's at [address] ("192.168.1.20", "nas.local:8096", "https://media.example.com/jellyfin"). Emby
     * also answers under /emby. Tells Jellyfin and Emby apart, whichever you picked.
     */
    fun info(address: String): ServerInfo {
        var last: Exception? = null
        for (base in candidates(address)) {
            try {
                val o = JSONObject(MediaHttp.get("$base/System/Info/Public", mapOf("Accept" to "application/json"), connectMs = 3000, readMs = 5000))
                val id = o.str("Id") ?: continue
                val product = o.str("ProductName").orEmpty()
                val k = if (product.contains("jellyfin", ignoreCase = true)) MediaKind.Jellyfin else MediaKind.Emby
                return ServerInfo(k, o.str("ServerName") ?: k.label, id, o.str("Version").orEmpty(), base)
            } catch (e: Exception) {
                last = e
            }
        }
        throw last ?: java.io.IOException("No server at $address")
    }

    fun publicUsers(url: String): List<User> =
        JSONArray(MediaHttp.get("$url/Users/Public", headers(null))).objects().mapNotNull { u ->
            val id = u.str("Id") ?: return@mapNotNull null
            User(id, u.str("Name") ?: return@mapNotNull null, u.optBoolean("HasPassword", true))
        }

    /** Jellyfin 10.8 and later, when the server has it switched on. */
    fun quickConnectEnabled(url: String): Boolean =
        kind == MediaKind.Jellyfin && MediaHttp.get("$url/QuickConnect/Enabled", headers(null)).trim().equals("true", ignoreCase = true)

    fun startQuickConnect(url: String): QuickConnect {
        // POST since Jellyfin 10.9; 10.8 used GET.
        val body = try {
            MediaHttp.post("$url/QuickConnect/Initiate", headers(null))
        } catch (e: MediaHttpError) {
            if (e.code != 404 && e.code != 405) throw e
            MediaHttp.get("$url/QuickConnect/Initiate", headers(null))
        }
        val o = JSONObject(body)
        return QuickConnect(o.getString("Secret"), o.getString("Code"))
    }

    /** True once someone has entered the code in Jellyfin. */
    fun quickConnectReady(url: String, secret: String): Boolean =
        JSONObject(MediaHttp.get("$url/QuickConnect/Connect?secret=${enc(secret)}", headers(null))).optBoolean("Authenticated")

    fun finishQuickConnect(url: String, secret: String): SignIn =
        signInResult(MediaHttp.post("$url/Users/AuthenticateWithQuickConnect", headers(null), JSONObject().put("Secret", secret).toString()))

    /** A wrong password is a [MediaHttpError] with code 401. */
    fun signIn(url: String, user: String, password: String): SignIn =
        signInResult(
            MediaHttp.post(
                "$url/Users/AuthenticateByName", headers(null),
                JSONObject().put("Username", user).put("Pw", password).toString(),
            )
        )

    private fun signInResult(body: String): SignIn {
        val o = JSONObject(body)
        val user = o.getJSONObject("User")
        return SignIn(o.getString("AccessToken"), user.getString("Id"), user.str("Name").orEmpty(), o.str("ServerId") ?: user.str("ServerId").orEmpty())
    }

    /** Ends this TV's session on the server (best effort: the token is forgotten either way). */
    fun signOut(a: MediaAccount) {
        runCatching { MediaHttp.post("${a.url}/Sessions/Logout", headers(a.token), connectMs = 2000, readMs = 3000) }
    }

    /** Continue Watching: things part-way through, most recent first. */
    fun resume(a: MediaAccount, limit: Int = 24): List<MediaCard> =
        parseItems(
            MediaHttp.get(
                "${a.url}/Users/${enc(a.userId)}/Items/Resume?Limit=$limit&Recursive=true&MediaTypes=Video" +
                    "&Fields=$Fields&EnableImageTypes=Primary,Backdrop,Thumb&ImageTypeLimit=1&EnableTotalRecordCount=false",
                headers(a.token),
            ),
            a.url, a.serverId,
        )

    /** Next Up: the next episode of each show you're watching. */
    fun nextUp(a: MediaAccount, limit: Int = 24): List<MediaCard> =
        parseItems(
            MediaHttp.get(
                "${a.url}/Shows/NextUp?UserId=${enc(a.userId)}&Limit=$limit&Fields=$Fields" +
                    "&EnableImageTypes=Primary,Backdrop,Thumb&ImageTypeLimit=1&EnableTotalRecordCount=false",
                headers(a.token),
            ),
            a.url, a.serverId,
        )

    companion object {
        private const val Fields = "Overview,ProductionYear"
        const val DefaultPort = 8096

        private fun enc(s: String) = URLEncoder.encode(s, "UTF-8")

        /**
         * Addresses to try for what was typed: http:// and port 8096 when they're left out, and for Emby the
         * same under /emby. "https://…" is kept as typed.
         */
        fun candidates(address: String): List<String> {
            var a = address.trim().trimEnd('/')
            if (a.isEmpty()) return emptyList()
            val hasScheme = a.startsWith("http://", true) || a.startsWith("https://", true)
            if (!hasScheme) {
                val hostPort = a.substringBefore('/')
                val hasPort = Regex(":\\d+$").containsMatchIn(hostPort)
                a = "http://" + (if (hasPort) hostPort else "$hostPort:$DefaultPort") + a.removePrefix(hostPort)
            }
            return if (a.endsWith("/emby", true)) listOf(a) else listOf(a, "$a/emby")
        }

        /** Cards from an items answer ({"Items": […]}, or a bare list). [base] is the server's address. */
        fun parseItems(body: String, base: String, serverId: String): List<MediaCard> {
            val t = body.trim()
            val items = if (t.startsWith("[")) JSONArray(t) else JSONObject(t).optJSONArray("Items")
            return items.objects().mapNotNull { card(it, base, serverId) }
        }

        private fun card(o: JSONObject, base: String, serverId: String): MediaCard? {
            val id = o.str("Id") ?: return null
            val type = o.str("Type").orEmpty()
            val name = o.str("Name").orEmpty()
            val episode = type.equals("Episode", true)
            val user = o.optJSONObject("UserData")
            val runTicks = o.optLong("RunTimeTicks", 0L)
            val posTicks = user?.optLong("PlaybackPositionTicks", 0L) ?: 0L
            val pct = user?.optDouble("PlayedPercentage", Double.NaN) ?: Double.NaN
            val progress = when {
                !pct.isNaN() && pct > 0 -> (pct / 100.0).toFloat()
                runTicks > 0 && posTicks > 0 -> (posTicks.toDouble() / runTicks).toFloat()
                else -> -1f
            }.let { if (it > 0f) it.coerceAtMost(1f) else -1f }
            return MediaCard(
                id = id,
                title = (if (episode) o.str("SeriesName") else null) ?: name,
                subtitle = if (episode) episodeLine(o.optInt("ParentIndexNumber", -1).takeIf { it >= 0 }, o.optInt("IndexNumber", -1).takeIf { it >= 0 }, name)
                else o.optInt("ProductionYear", 0).takeIf { it > 0 }?.toString().orEmpty(),
                description = o.str("Overview").orEmpty(),
                art = art(o, base, episode),
                progress = progress,
                positionMs = posTicks / 10_000,
                lastPlayed = 0L,
                serverId = o.str("ServerId") ?: serverId,
                type = type.lowercase(),
            )
        }

        /** A 16:9 picture: an episode's still or its show's, a movie's backdrop. Null when the server has none. */
        private fun art(o: JSONObject, base: String, episode: Boolean): String? {
            val id = o.str("Id") ?: return null
            val tags = o.optJSONObject("ImageTags")
            val backdrops = o.optJSONArray("BackdropImageTags")
            fun url(item: String, type: String, tag: String) =
                "$base/Items/$item/Images/$type?maxWidth=1280&quality=85&tag=${enc(tag)}"
            if (episode) {
                tags?.str("Primary")?.let { return url(id, "Primary", it) }
                val thumbItem = o.str("ParentThumbItemId")
                val thumbTag = o.str("ParentThumbImageTag")
                if (thumbItem != null && thumbTag != null) return url(thumbItem, "Thumb", thumbTag)
                val backItem = o.str("ParentBackdropItemId")
                val backTag = o.optJSONArray("ParentBackdropImageTags")?.optString(0)?.takeIf { it.isNotBlank() }
                if (backItem != null && backTag != null) return url(backItem, "Backdrop/0", backTag)
                val series = o.str("SeriesId")
                val seriesTag = o.str("SeriesPrimaryImageTag")
                if (series != null && seriesTag != null) return url(series, "Primary", seriesTag)
                return null
            }
            backdrops?.optString(0)?.takeIf { it.isNotBlank() }?.let { return url(id, "Backdrop/0", it) }
            tags?.str("Thumb")?.let { return url(id, "Thumb", it) }
            tags?.str("Primary")?.let { return url(id, "Primary", it) }
            return null
        }
    }
}
