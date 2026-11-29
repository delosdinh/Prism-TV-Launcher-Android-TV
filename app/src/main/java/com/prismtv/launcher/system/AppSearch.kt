package com.prismtv.launcher.system

import android.app.SearchManager
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri

/**
 * Search inside your apps: after Prism Search's own results, "Search YouTube / Netflix / Plex…" opens
 * that app's own search with what's typed.
 *
 * Apps that take part in Android TV's search have a searchable activity (ACTION_SEARCH, with the query
 * in SearchManager.QUERY). The big streaming apps mostly don't: they search only through a link of
 * their own, kept in [links]. Both were read from the test TVs (SHIELD, Android 11; AM9, Android 14)
 * with `cmd package query-activities` and opened there with `am start`.
 */
object AppSearch {
    /** How to search inside one app: a [link] with the query in it, or its searchable [activity]. */
    data class Route(val pkg: String, val link: String? = null, val activity: String? = null)

    /**
     * Links an app answers with its own search results. {q} is the query, URL-encoded. Each is used
     * only when the app on this TV says it takes it (so an old version that doesn't is left out).
     */
    private val links: Map<String, String> = linkedMapOf(
        "com.google.android.youtube.tv" to "https://www.youtube.com/results?search_query={q}",
        "com.netflix.ninja" to "nflx://www.netflix.com/search?q={q}",
        "com.plexapp.android" to "plex://search?query={q}",
        "com.android.vending" to "market://search?q={q}&c=apps",
    )

    /** Stores go last: you're usually looking for something to watch, not an app. */
    private val stores = setOf("com.android.vending", "com.amazon.venezia", "cm.aptoidetv.pt")

    /** Well-known apps first (after the ones you used last), in this order; the rest A to Z. */
    private val popular = listOf(
        "com.google.android.youtube.tv", "com.netflix.ninja", "com.plexapp.android",
        "com.amazon.amazonvideo.livingroom", "com.disney.disneyplus", "com.wbd.stream", "com.hbo.hbonow",
        "com.apple.atve.androidtv.appletv", "org.jellyfin.androidtv", "tv.emby.embyatv", "org.xbmc.kodi",
        "com.crunchyroll.crunchyroid", "tv.twitch.android.app", "com.spotify.tv.android",
    )

    /** Sort key: popular apps by their place in [popular], then everything else, stores last. */
    fun rank(pkg: String): Int = when {
        pkg in stores -> 2000
        else -> popular.indexOf(pkg).let { if (it >= 0) it else 1000 }
    }

    /**
     * Every app on this TV that Prism can search inside, by package. One package query and a few
     * resolves (a few milliseconds); run off the main thread when Search opens.
     */
    fun routes(ctx: Context): Map<String, Route> {
        val pm = ctx.packageManager
        val me = ctx.packageName
        val out = HashMap<String, Route>()
        val searchable = try {
            pm.queryIntentActivities(Intent(Intent.ACTION_SEARCH), 0)
        } catch (_: Throwable) {
            emptyList()
        }
        for (ri in searchable) {
            val a = ri.activityInfo ?: continue
            if (!a.exported || a.packageName == me) continue
            // An activity behind a permission Prism doesn't hold would refuse to start.
            if (a.permission != null && pm.checkPermission(a.permission, me) != PackageManager.PERMISSION_GRANTED) continue
            if (!out.containsKey(a.packageName)) out[a.packageName] = Route(a.packageName, activity = a.name)
        }
        // A link the app takes beats its searchable activity: it opens the results page itself.
        for ((pkg, link) in links) {
            val probe = Intent(Intent.ACTION_VIEW, Uri.parse(link.replace("{q}", "prism"))).setPackage(pkg)
            val ok = try {
                pm.resolveActivity(probe, PackageManager.MATCH_DEFAULT_ONLY) != null
            } catch (_: Throwable) {
                false
            }
            if (ok) out[pkg] = Route(pkg, link = link)
        }
        return out
    }

    /** The intent that opens [r]'s search for [query]. */
    fun intent(r: Route, query: String): Intent {
        val q = query.trim()
        val intent = if (r.link != null) {
            Intent(Intent.ACTION_VIEW, Uri.parse(r.link.replace("{q}", Uri.encode(q)))).setPackage(r.pkg)
        } else {
            Intent(Intent.ACTION_SEARCH)
                .setComponent(ComponentName(r.pkg, r.activity ?: ""))
                .putExtra(SearchManager.QUERY, q)
                .putExtra(SearchManager.USER_QUERY, q)
        }
        return intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
    }
}
