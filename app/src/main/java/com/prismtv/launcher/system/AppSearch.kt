package com.prismtv.launcher.system

import android.app.SearchManager
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri

/**
 * Search inside your apps: after Prism Search's own results, "Search YouTube / Netflix / Plex…" opens
 * that app's own search with what's typed, and Google (Android TV's own search) looks across every app
 * that takes part in it.
 *
 * Only routes known to work are used. Measured on the SHIELD (Android 11) on 2026-11-27 with `am start`:
 * YouTube's results link, the Play Store's market://search and Android TV's GLOBAL_SEARCH all open
 * results for the query. Apps' searchable activities (ACTION_SEARCH) aren't trusted by default: there
 * 7plus crashed on one ("Bottom navigation items cannot be empty") and Vimu ignored the query, and
 * YouTube's main activity, given one, only showed its profile picker.
 */
object AppSearch {
    /**
     * How to search inside one app: a [link] with the query in it, its searchable [activity], or
     * Android TV's own search ([global]).
     */
    data class Route(val pkg: String, val link: String? = null, val activity: String? = null, val global: Boolean = false)

    /** Android TV's (and Google TV's) own search, "Google": results from every app that takes part. */
    const val GooglePkg = "com.google.android.katniss"
    private const val GlobalSearch = "android.search.action.GLOBAL_SEARCH"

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

    /** Apps whose searchable activity (ACTION_SEARCH with the query) opens their search. */
    private val searchable = setOf(
        "com.crunchyroll.crunchyroid",
        "com.android.chrome",
    )

    /** Stores go last: you're usually looking for something to watch, not an app. */
    private val stores = setOf("com.android.vending", "com.amazon.venezia", "cm.aptoidetv.pt")

    /** Well-known apps first (after the ones you used last), in this order; the rest A to Z. */
    private val popular = listOf(
        "com.google.android.youtube.tv", "com.netflix.ninja", "com.plexapp.android",
        "com.crunchyroll.crunchyroid", "com.android.chrome",
    )

    /** Sort key: popular apps by their place in [popular], then everything else, stores last. */
    fun rank(pkg: String): Int = when {
        pkg in stores -> 2000
        else -> popular.indexOf(pkg).let { if (it >= 0) it else 1000 }
    }

    /** A store's card: it goes last, even when you used it lately. */
    fun isStore(pkg: String): Boolean = pkg in stores

    /**
     * Every app on this TV that Prism can search inside, by package. A few resolves (a few
     * milliseconds); run off the main thread when Search opens.
     */
    fun routes(ctx: Context): Map<String, Route> {
        val pm = ctx.packageManager
        val me = ctx.packageName
        val out = HashMap<String, Route>()
        fun resolves(intent: Intent): String? = try {
            pm.resolveActivity(intent, PackageManager.MATCH_DEFAULT_ONLY)?.activityInfo?.takeIf { it.exported }?.packageName
        } catch (_: Throwable) {
            null
        }
        // Searchable activities, for the apps known to honour them.
        val found = try {
            pm.queryIntentActivities(Intent(Intent.ACTION_SEARCH), 0)
        } catch (_: Throwable) {
            emptyList()
        }
        for (ri in found) {
            val a = ri.activityInfo ?: continue
            if (a.packageName !in searchable || !a.exported || a.packageName == me) continue
            // An activity behind a permission Prism doesn't hold would refuse to start.
            if (a.permission != null && pm.checkPermission(a.permission, me) != PackageManager.PERMISSION_GRANTED) continue
            if (!out.containsKey(a.packageName)) out[a.packageName] = Route(a.packageName, activity = a.name)
        }
        // A link the app takes beats its searchable activity: it opens the results page itself.
        for ((pkg, link) in links) {
            val probe = Intent(Intent.ACTION_VIEW, Uri.parse(link.replace("{q}", "prism"))).setPackage(pkg)
            if (resolves(probe) == pkg) out[pkg] = Route(pkg, link = link)
        }
        // Google's search on Android TV and Google TV (other TVs' global searches aren't known to take a query).
        if (resolves(Intent(GlobalSearch).setPackage(GooglePkg)) == GooglePkg) out[GooglePkg] = Route(GooglePkg, global = true)
        return out
    }

    /** The intent that opens [r]'s search for [query]. */
    fun intent(r: Route, query: String): Intent {
        val q = query.trim()
        val intent = when {
            r.global -> Intent(GlobalSearch).setPackage(r.pkg).putExtra(SearchManager.QUERY, q)
            r.link != null -> Intent(Intent.ACTION_VIEW, Uri.parse(r.link.replace("{q}", Uri.encode(q)))).setPackage(r.pkg)
            else -> Intent(Intent.ACTION_SEARCH)
                .setComponent(ComponentName(r.pkg, r.activity ?: ""))
                .putExtra(SearchManager.QUERY, q)
                .putExtra(SearchManager.USER_QUERY, q)
        }
        return intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
    }
}
