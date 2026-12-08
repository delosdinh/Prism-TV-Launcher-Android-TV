package com.prismtv.launcher.data.media

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import com.prismtv.launcher.BuildConfig
import com.prismtv.launcher.data.AuthArt
import com.prismtv.launcher.data.HeroItem
import com.prismtv.launcher.data.NoArt
import com.prismtv.launcher.data.UriArt
import com.prismtv.launcher.data.WidgetRow
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import java.io.IOException
import java.util.concurrent.ConcurrentHashMap

/**
 * Home Screen rows from your own media servers (Prism Pro, with the other widgets): Continue Watching and
 * Next Up from Jellyfin and Emby, Continue Watching (from every server) and the Watchlist from Plex. Each
 * card opens in the server's own app on the TV.
 */
class MediaServers(context: Context, sealer: Sealer = KeystoreSealer) {
    private val ctx = context.applicationContext
    private val store = MediaAccounts(ctx, sealer)
    private val device: String = (Build.MODEL ?: "").trim().ifBlank { "Android TV" }
    private val version: String = BuildConfig.VERSION_NAME

    @Volatile
    var accounts: List<MediaAccount> = store.load()
        private set

    /** False when this TV's Keystore couldn't seal the sign-ins (they then last until Prism restarts). */
    val savedSecurely: Boolean get() = store.savedSecurely

    val plex: PlexApi by lazy { PlexApi(store.clientId, device, version) }

    fun api(kind: MediaKind) = MediaBrowserApi(kind, device, store.clientId, version)

    /** What each account's rows last loaded (by account, then row: "continue", "nextup", "watchlist"). */
    private val cards = ConcurrentHashMap<String, Map<String, List<MediaCard>>>()
    /** How each account's last refresh went: shown in Settings and `dumpsys … media`. */
    val status = ConcurrentHashMap<String, String>()
    private val refreshedAt = ConcurrentHashMap<String, Long>()
    /** Plex: the address each server last answered on. */
    private val plexUris = ConcurrentHashMap<String, String>()
    private val plexServersAt = ConcurrentHashMap<String, Long>()

    /** Adds [a], or replaces the account with its id. Returns false if it couldn't be saved securely. */
    @Synchronized
    fun put(a: MediaAccount): Boolean {
        accounts = accounts.filterNot { it.id == a.id } + a
        return store.save(accounts)
    }

    /** Signs out of [id] (network for Jellyfin and Emby: call off the main thread). */
    fun remove(id: String) {
        val a: MediaAccount?
        synchronized(this) {
            a = accounts.firstOrNull { it.id == id }
            accounts = accounts.filterNot { it.id == id }
            store.save(accounts)
        }
        cards.remove(id)
        status.remove(id)
        if (a != null && a.kind != MediaKind.Plex) api(a.kind).signOut(a)
    }

    /** Plex: the account behind [token], with its servers. */
    fun plexAccount(token: String): MediaAccount {
        val acc = plex.account(token)
        val servers = runCatching { plex.servers(token) }.getOrDefault(emptyList())
        plexServersAt[MediaAccount.safeId("plex", acc.uuid)] = System.currentTimeMillis()
        return MediaAccount(MediaAccount.safeId("plex", acc.uuid), MediaKind.Plex, "Plex", acc.name, token, userId = acc.uuid, servers = servers)
    }

    /** Jellyfin or Emby: the account for a sign-in on [info]'s server. */
    fun account(info: MediaBrowserApi.ServerInfo, s: MediaBrowserApi.SignIn): MediaAccount = MediaAccount(
        MediaAccount.safeId(info.kind.name.lowercase(), info.id, s.userId), info.kind, info.name, s.userName, s.token,
        url = info.url, userId = s.userId, serverId = s.serverId.ifBlank { info.id },
    )

    /** Reads every account's rows, side by side (network: call off the main thread). */
    suspend fun refresh() = coroutineScope {
        accounts.map { a -> async(Dispatchers.IO) { refresh(a) } }.awaitAll()
        Unit
    }

    private fun refresh(a: MediaAccount) {
        try {
            val got = if (a.kind == MediaKind.Plex) refreshPlex(a) else refreshBrowser(a)
            cards[a.id] = got
            status[a.id] = "OK"
        } catch (e: MediaHttpError) {
            if (e.code == 401) {
                cards.remove(a.id)
                status[a.id] = SignInAgain
            } else {
                status[a.id] = CantReach
            }
        } catch (_: Exception) {
            // Off, or away from home: its last rows stay.
            status[a.id] = CantReach
        }
        refreshedAt[a.id] = System.currentTimeMillis()
    }

    private fun refreshBrowser(a: MediaAccount): Map<String, List<MediaCard>> {
        val api = api(a.kind)
        val resume = api.resume(a)
        val next = runCatching { api.nextUp(a) }.getOrElse { cards[a.id]?.get(NextUp).orEmpty() }
        // Next Up leaves out what's already in Continue Watching.
        val started = resume.map { it.id }.toSet()
        return mapOf(Continue to resume, NextUp to next.filterNot { it.id in started })
    }

    private fun refreshPlex(a: MediaAccount): Map<String, List<MediaCard>> {
        var acct = a
        val now = System.currentTimeMillis()
        // The server list every half hour (servers change address, or get shared with you).
        if (now - (plexServersAt[a.id] ?: 0L) > 30 * 60_000L) {
            try {
                val servers = plex.servers(a.token)
                plexServersAt[a.id] = now
                if (servers != a.servers) {
                    acct = a.copy(servers = servers)
                    put(acct)
                }
            } catch (e: MediaHttpError) {
                if (e.code == 401) throw e
            } catch (_: Exception) {
            }
        }
        val before = cards[a.id]
        val continuing = acct.servers.flatMap { s ->
            runCatching { serverCards(s) }.getOrElse { before?.get(Continue).orEmpty().filter { it.serverId == s.machineId } }
        }.sortedByDescending { it.lastPlayed }.take(30)
        val watchlist = try {
            plex.watchlist(a.token)
        } catch (e: MediaHttpError) {
            if (e.code == 401) throw e
            before?.get(Watchlist).orEmpty()
        } catch (_: Exception) {
            before?.get(Watchlist).orEmpty()
        }
        return mapOf(Continue to continuing, Watchlist to watchlist)
    }

    /** One Plex server's Continue Watching, from the address that answered last time or the first that does now. */
    private fun serverCards(s: PlexServer): List<MediaCard> {
        plexUris[s.machineId]?.let { uri ->
            try {
                return plex.continueWatching(s, uri)
            } catch (_: Exception) {
                plexUris.remove(s.machineId)
            }
        }
        for (uri in s.uris) {
            if (!plex.reachable(uri, s)) continue
            plexUris[s.machineId] = uri
            return plex.continueWatching(s, uri)
        }
        throw IOException("${s.name} isn't answering")
    }

    /** Widget rows for every account (cards open in the server's app when it's on the TV). */
    fun rows(): List<WidgetRow> = MediaRows.build(ctx, accounts, cards)

    /** For `dumpsys activity com.prismtv.launcher/.MainActivity media`: no tokens or full addresses. */
    fun report(): List<String> {
        if (accounts.isEmpty()) return listOf("no media servers signed in")
        val now = System.currentTimeMillis()
        return listOf("saved securely: $savedSecurely") + accounts.map { a ->
            val got = cards[a.id].orEmpty().entries.joinToString(", ") { "${it.key}=${it.value.size}" }
            val ago = refreshedAt[a.id]?.let { "${(now - it) / 1000}s ago" } ?: "never"
            val where = if (a.kind == MediaKind.Plex) "${a.servers.size} servers (" + a.servers.joinToString { s ->
                "${s.name}: " + (plexUris[s.machineId]?.let { u -> runCatching { Uri.parse(u).let { "${it.scheme}://${it.host}:${it.port}" } }.getOrNull() } ?: "not reached")
            } + ")" else runCatching { Uri.parse(a.url).host }.getOrNull().orEmpty()
            "${a.kind.label} '${a.name}' user '${a.user}' $where: ${status[a.id] ?: "not loaded"} ($ago) $got · app ${MediaRows.clientPackage(ctx, a.kind) ?: "not installed"}"
        }
    }

    companion object {
        const val Continue = "continue"
        const val NextUp = "nextup"
        const val Watchlist = "watchlist"
        const val CantReach = "Can't Reach"
        const val SignInAgain = "Sign In Again"
    }
}

/** Turns server cards into widget rows and cards, and works out how each opens. */
object MediaRows {
    const val KeyPrefix = "ms:"

    fun key(a: MediaAccount, what: String) = "$KeyPrefix${a.id}:$what"

    /** The rows an account of [kind] has, in order. */
    fun rowsFor(kind: MediaKind): List<String> =
        if (kind == MediaKind.Plex) listOf(MediaServers.Continue, MediaServers.Watchlist) else listOf(MediaServers.Continue, MediaServers.NextUp)

    fun title(what: String) = when (what) {
        MediaServers.NextUp -> "Next Up"
        MediaServers.Watchlist -> "Watchlist"
        else -> "Continue Watching"
    }

    /** "Jellyfin", or "Jellyfin · Living Room" when there's more than one Jellyfin server. */
    fun label(a: MediaAccount, all: List<MediaAccount>): String =
        if (a.kind != MediaKind.Plex && all.count { it.kind == a.kind } > 1) "${a.kind.label} · ${a.name}" else a.kind.label

    /** Stands in for the app's package when it isn't installed (the row still shows; cards say to install it). */
    fun placeholder(kind: MediaKind) = "media.${kind.name.lowercase()}"

    /** The installed app that plays [kind]'s titles, best first. */
    fun clientPackage(ctx: Context, kind: MediaKind): String? = kind.apps.firstOrNull { pkg ->
        runCatching { ctx.packageManager.getPackageInfo(pkg, 0); true }.getOrDefault(false)
    }

    fun build(ctx: Context, accounts: List<MediaAccount>, cards: Map<String, Map<String, List<MediaCard>>>): List<WidgetRow> =
        accounts.flatMap { a ->
            val got = cards[a.id] ?: return@flatMap emptyList()
            val pkg = clientPackage(ctx, a.kind)
            val label = label(a, accounts)
            rowsFor(a.kind).map { what ->
                WidgetRow(
                    key(a, what),
                    pkg ?: placeholder(a.kind),
                    title(what),
                    got[what].orEmpty().map { card(ctx, a, it, what, pkg) },
                    label,
                )
            }
        }

    fun card(ctx: Context, a: MediaAccount, c: MediaCard, what: String, pkg: String?): HeroItem = HeroItem(
        key = "$KeyPrefix${a.kind.name}:${a.id}:${c.serverId}:${c.id}:$what",
        appId = pkg ?: placeholder(a.kind),
        appLabel = a.kind.label,
        title = c.title,
        meta = c.subtitle,
        description = c.description,
        art = when {
            c.art == null -> NoArt
            c.artHeaders.isNotEmpty() -> AuthArt(c.art, c.artHeaders)
            else -> UriArt(c.art)
        },
        intentUri = pkg?.let { open(ctx, a, c, it)?.toUri(Intent.URI_INTENT_SCHEME) },
        progress = c.progress,
    )

    /** The kind of server a card came from (null for other cards). */
    fun kindOf(item: HeroItem): MediaKind? =
        if (!item.key.startsWith(KeyPrefix)) null
        else runCatching { MediaKind.valueOf(item.key.removePrefix(KeyPrefix).substringBefore(':')) }.getOrNull()

    /**
     * How a card opens in [pkg]: Plex resumes the title (plex://server://…), Jellyfin's TV app opens its
     * page (StartupActivity's ItemId), Emby opens emby://items/<server>/<item>. Apps without a known link
     * (Findroid) just open.
     */
    fun open(ctx: Context, a: MediaAccount, c: MediaCard, pkg: String): Intent? {
        val pm = ctx.packageManager
        fun resolves(i: Intent) = runCatching { i.resolveActivity(pm) != null }.getOrDefault(false)
        val link: Intent? = when (a.kind) {
            MediaKind.Plex -> when {
                c.serverId.isNotBlank() -> {
                    val q = if (c.positionMs > 0) "?viewOffset=${c.positionMs}&autoPlay=1" else "?autoPlay=1"
                    Intent(Intent.ACTION_VIEW, Uri.parse("plex://server://${c.serverId}/com.plexapp.plugins.library/library/metadata/${c.id}$q"))
                }
                c.slug != null -> Intent(
                    Intent.ACTION_VIEW,
                    Uri.parse("https://watch.plex.tv/${if (c.type == "show") "show" else "movie"}/${Uri.encode(c.slug)}"),
                )
                else -> null
            }
            MediaKind.Jellyfin -> if (pkg == "org.jellyfin.androidtv") {
                Intent(Intent.ACTION_VIEW).setClassName(pkg, "org.jellyfin.androidtv.ui.startup.StartupActivity").putExtra("ItemId", c.id)
            } else null
            MediaKind.Emby -> Intent(Intent.ACTION_VIEW, Uri.parse("emby://items/${Uri.encode(c.serverId)}/${Uri.encode(c.id)}"))
        }?.also { if (it.component == null) it.setPackage(pkg) }
        if (link != null && resolves(link)) return link
        return pm.getLeanbackLaunchIntentForPackage(pkg) ?: pm.getLaunchIntentForPackage(pkg)
    }
}
