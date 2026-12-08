package com.prismtv.launcher.data.media

import org.json.JSONArray
import org.json.JSONObject

/** The media servers Prism TV can show rows from. */
enum class MediaKind(val label: String) {
    Plex("Plex"),
    Jellyfin("Jellyfin"),
    Emby("Emby");

    /** Apps on the TV that play this server's titles, best first. */
    val apps: List<String>
        get() = when (this) {
            Plex -> listOf("com.plexapp.android")
            Jellyfin -> listOf("org.jellyfin.androidtv", "dev.jdtech.jellyfin")
            Emby -> listOf("tv.emby.embyatv", "com.mb.android")
        }
}

/** A Plex Media Server the account can use, with its addresses (on this network first). */
data class PlexServer(
    val name: String,
    val machineId: String,
    /** The server's own token for this account (shared servers have their own). */
    val token: String,
    val uris: List<String>,
    val owned: Boolean,
) {
    fun toJson(): JSONObject = JSONObject()
        .put("name", name).put("machineId", machineId).put("token", token)
        .put("uris", JSONArray(uris)).put("owned", owned)

    companion object {
        fun fromJson(o: JSONObject): PlexServer? {
            val id = o.optString("machineId").ifBlank { return null }
            val uris = o.optJSONArray("uris")?.let { a -> (0 until a.length()).map { a.getString(it) } }.orEmpty()
            return PlexServer(o.optString("name"), id, o.optString("token"), uris, o.optBoolean("owned"))
        }
    }
}

/**
 * A signed-in media server account. Plex is the plex.tv account (with every server it can use);
 * Jellyfin and Emby are one user on one server. Kept encrypted on the TV ([MediaAccounts]).
 */
data class MediaAccount(
    /** Stable and safe in prefs keys (no tabs or new lines): "plex-<uuid>", "jellyfin-<server>-<user>". */
    val id: String,
    val kind: MediaKind,
    /** The server's name (Plex: "Plex"). */
    val name: String,
    /** Who is signed in. */
    val user: String,
    val token: String,
    /** Jellyfin and Emby: the server's address. */
    val url: String = "",
    val userId: String = "",
    val serverId: String = "",
    /** Plex: the servers this account can use. */
    val servers: List<PlexServer> = emptyList(),
) {
    fun toJson(): JSONObject = JSONObject()
        .put("id", id).put("kind", kind.name).put("name", name).put("user", user).put("token", token)
        .put("url", url).put("userId", userId).put("serverId", serverId)
        .put("servers", JSONArray().apply { servers.forEach { put(it.toJson()) } })

    companion object {
        fun fromJson(o: JSONObject): MediaAccount? {
            val kind = runCatching { MediaKind.valueOf(o.optString("kind")) }.getOrNull() ?: return null
            val id = o.optString("id").ifBlank { return null }
            val token = o.optString("token").ifBlank { return null }
            val servers = o.optJSONArray("servers")?.let { a ->
                (0 until a.length()).mapNotNull { a.optJSONObject(it)?.let(PlexServer::fromJson) }
            }.orEmpty()
            return MediaAccount(
                id, kind, o.optString("name"), o.optString("user"), token,
                o.optString("url"), o.optString("userId"), o.optString("serverId"), servers,
            )
        }

        /** Letters, digits and dashes only, so ids can sit inside widget keys. */
        fun safeId(vararg parts: String): String =
            parts.joinToString("-") { p -> p.filter { it.isLetterOrDigit() || it == '-' }.take(48) }
    }
}

/** One title from a server's row: what its card shows, and what's needed to open it. */
data class MediaCard(
    /** The server's id for the item (Plex: its ratingKey). */
    val id: String,
    /** The movie or show. */
    val title: String,
    /** "S1, E3 · Episode Name" for an episode, the year for a movie. */
    val subtitle: String,
    val description: String,
    /** A 16:9 picture, or null. */
    val art: String?,
    /** How far through (0–1), or -1 when not started. */
    val progress: Float,
    val positionMs: Long,
    /** When it was last played (Plex: for mixing several servers' rows), or 0. */
    val lastPlayed: Long,
    /** Plex: the server's machine id; Jellyfin and Emby: the server id. */
    val serverId: String,
    /** movie, episode, show… as the server says it. */
    val type: String,
    /** Plex Watchlist: the title's watch.plex.tv slug, when known. */
    val slug: String? = null,
    /** Headers [art] needs (Plex's token). */
    val artHeaders: Map<String, String> = emptyMap(),
)

/** Small JSON helpers shared by the server clients. */
internal fun JSONObject.str(name: String): String? =
    if (isNull(name)) null else optString(name).takeIf { it.isNotBlank() && it != "null" }

internal fun JSONArray?.objects(): List<JSONObject> =
    if (this == null) emptyList() else (0 until length()).mapNotNull { optJSONObject(it) }

internal fun episodeLine(season: Int?, episode: Int?, name: String?): String {
    val se = listOfNotNull(season?.let { "S$it" }, episode?.let { "E$it" }).joinToString(", ")
    return listOfNotNull(se.ifBlank { null }, name?.takeIf { it.isNotBlank() }).joinToString(" · ")
}
