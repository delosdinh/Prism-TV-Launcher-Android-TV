package com.prismtv.launcher.system

import android.app.usage.StorageStatsManager
import android.app.usage.UsageStatsManager
import android.content.Context
import android.content.Intent
import android.content.pm.ApplicationInfo
import android.content.pm.PackageManager
import android.os.Build
import android.os.Environment
import android.os.Process
import android.os.StatFs
import android.os.storage.StorageManager
import androidx.compose.runtime.Immutable
import com.prismtv.launcher.i18n.I18n
import java.io.File

/**
 * Settings › Storage: what each app takes up, when it was last opened, and clearing apps' caches.
 *
 * Sizes are Android's own (StorageStatsManager, Android 8+), the same figures as Settings › Apps. For other
 * apps Android only gives them with Usage Access, the permission Recent Apps already asks for, which also says
 * when each app was last on screen. Without it, only each app's own files (its APKs) can be measured.
 *
 * Clearing another app's cache is something only Android's shell user and root may do (DELETE_CACHE_FILES),
 * so the GitHub edition runs [CacheCleaner] as the shell, through Shizuku, root or the TV's USB debugging. App
 * data, sign-ins and settings stay. The Play edition shows sizes and Delete only.
 */
object AppStorage {
    /** Not measured yet (or couldn't be). */
    const val Unknown = -1L

    @Immutable
    data class Entry(
        val pkg: String,
        val label: String,
        /** The app itself: its APKs (and, on Android 8+, its compiled code). */
        val appBytes: Long = Unknown,
        /** What the app keeps: data, settings, downloads. Without the cache. */
        val dataBytes: Long = Unknown,
        val cacheBytes: Long = Unknown,
        /** When it was last on screen (0: not in Android's records, which go back up to two years). */
        val lastUsed: Long = 0L,
        val installed: Long = 0L,
        val updated: Long = 0L,
        val version: String = "",
        /** Came with the TV (can't be deleted; only its updates can). */
        val system: Boolean = false,
        /** A built-in app that has been updated: Delete removes the updates. */
        val updatedSystem: Boolean = false,
    ) {
        /** Data and cache were measured too (Usage Access), not only the app's own files. */
        val full: Boolean get() = dataBytes >= 0 && cacheBytes >= 0
        val measured: Boolean get() = appBytes >= 0
        val total: Long get() = if (!measured) Unknown else appBytes + dataBytes.coerceAtLeast(0) + cacheBytes.coerceAtLeast(0)
        /** Delete is possible: anything you installed, and updates to built-in apps. */
        val deletable: Boolean get() = !system || updatedSystem
    }

    /** The TV's own storage, where apps live. */
    data class Space(val free: Long, val total: Long)

    fun space(ctx: Context): Space? = runCatching {
        val st = StatFs(Environment.getDataDirectory().path)
        // Android 8+: the size Settings shows ("16 GB"), not what's left after the system partitions.
        val total = if (Build.VERSION.SDK_INT >= 26) {
            runCatching {
                (ctx.getSystemService(Context.STORAGE_STATS_SERVICE) as StorageStatsManager).getTotalBytes(StorageManager.UUID_DEFAULT)
            }.getOrNull()
        } else null
        Space(st.availableBytes, total?.takeIf { it > 0 } ?: st.totalBytes)
    }.getOrNull()

    /**
     * The apps worth listing: everything you installed, built-in apps that have been updated (Google Play
     * services, YouTube…) and built-in apps you can open. Android's own parts (no icon, never updated) aren't.
     * Names, dates and last use only: sizes come from [measure].
     */
    fun apps(ctx: Context): List<Entry> {
        val pm = ctx.packageManager
        val launchable = HashSet<String>()
        for (category in listOf(Intent.CATEGORY_LEANBACK_LAUNCHER, Intent.CATEGORY_LAUNCHER)) {
            runCatching {
                pm.queryIntentActivities(Intent(Intent.ACTION_MAIN).addCategory(category), 0)
                    .mapTo(launchable) { it.activityInfo.packageName }
            }
        }
        val used = lastUsed(ctx)
        @Suppress("DEPRECATION")
        val packages = runCatching { pm.getInstalledPackages(0) }.getOrDefault(emptyList())
        return packages.mapNotNull { p ->
            val info = p.applicationInfo ?: return@mapNotNull null
            if (!info.enabled) return@mapNotNull null
            val system = (info.flags and ApplicationInfo.FLAG_SYSTEM) != 0
            val updated = (info.flags and ApplicationInfo.FLAG_UPDATED_SYSTEM_APP) != 0
            if (system && !updated && p.packageName !in launchable) return@mapNotNull null
            Entry(
                pkg = p.packageName,
                label = runCatching { info.loadLabel(pm).toString() }.getOrDefault(p.packageName).ifBlank { p.packageName },
                lastUsed = used[p.packageName] ?: 0L,
                installed = p.firstInstallTime,
                updated = p.lastUpdateTime,
                version = p.versionName.orEmpty(),
                system = system,
                updatedSystem = updated,
            )
        }
    }

    /** [e] with its sizes. Blocking (Android adds the files up): call off the main thread. */
    fun measure(ctx: Context, e: Entry): Entry {
        val info = runCatching { ctx.packageManager.getApplicationInfo(e.pkg, 0) }.getOrNull() ?: return e
        if (Build.VERSION.SDK_INT >= 26) {
            val stats = runCatching {
                (ctx.getSystemService(Context.STORAGE_STATS_SERVICE) as StorageStatsManager)
                    .queryStatsForPackage(info.storageUuid, e.pkg, Process.myUserHandle())
            }.getOrNull()
            if (stats != null) {
                val cache = stats.cacheBytes.coerceAtLeast(0)
                return e.copy(appBytes = stats.appBytes, dataBytes = (stats.dataBytes - cache).coerceAtLeast(0), cacheBytes = cache)
            }
        }
        // No Usage Access (or Android 7): the app's own files only.
        val apks = listOfNotNull(info.sourceDir) + info.splitSourceDirs.orEmpty()
        val bytes = apks.distinct().sumOf { runCatching { File(it).length() }.getOrDefault(0L) }
        return e.copy(appBytes = bytes, dataBytes = Unknown, cacheBytes = Unknown)
    }

    /**
     * When each app was last on screen, from Android's usage records (kept up to two years). Android 10+ says
     * when an app was visible; before that, the last time it was used, which background work can move too.
     */
    fun lastUsed(ctx: Context): Map<String, Long> = runCatching {
        val usm = ctx.getSystemService(Context.USAGE_STATS_SERVICE) as UsageStatsManager
        val now = System.currentTimeMillis()
        val out = HashMap<String, Long>()
        for (s in usm.queryUsageStats(UsageStatsManager.INTERVAL_YEARLY, now - 2 * Year, now).orEmpty()) {
            val t = if (Build.VERSION.SDK_INT >= 29) s.lastTimeVisible else s.lastTimeUsed
            // Records without a real time (or one from before Android TV existed) count as no record.
            if (t > Since2010 && t <= now + Day && t > (out[s.packageName] ?: 0L)) out[s.packageName] = t
        }
        out
    }.getOrDefault(emptyMap())

    /** How Settings › Storage orders the apps. */
    enum class Sort(val label: String) { Size("Size"), LastUsed("Last Used"), Name("Name") }

    /**
     * Size: biggest first. Last Used: the longest unopened first (no record at all first of all, biggest of those
     * first), which is where clutter hides. Name: A to Z. Apps not measured yet go after the measured ones.
     */
    fun sorted(list: List<Entry>, by: Sort): List<Entry> {
        val name = compareBy<Entry> { it.label.lowercase() }
        return when (by) {
            Sort.Size -> list.sortedWith(compareByDescending<Entry> { it.total }.then(name))
            Sort.LastUsed -> list.sortedWith(compareBy<Entry> { it.lastUsed }.thenByDescending { it.total }.then(name))
            Sort.Name -> list.sortedWith(name)
        }
    }

    // ------------------------------------------------------------------ clearing caches

    private val SafePackage = Regex("[A-Za-z0-9_.]+")
    private val SafePath = Regex("[A-Za-z0-9_.~=+/-]+")

    /**
     * The shell command that clears [pkgs]' caches through [CacheCleaner], or null if Prism TV's APK path or a
     * package name can't be passed safely.
     */
    fun cleanerCommand(apk: String, pkgs: Collection<String>): String? {
        if (!apk.matches(SafePath) || pkgs.isEmpty() || pkgs.any { !it.matches(SafePackage) }) return null
        return "CLASSPATH='$apk' app_process /system/bin ${CacheCleaner.ClassName} ${pkgs.joinToString(" ")} 2>&1"
    }

    /**
     * Clear All Caches: asks Android to free far more space than the TV has, so it deletes every app's cache
     * files, the same clean-up Android does itself when it runs out of space (it also drops unused copies of
     * shared libraries and old unfinished installs). Data, settings and sign-ins stay. Android's shell user may
     * do this (CLEAR_APP_CACHE) on every version, so it works through Shizuku, root or USB debugging. Prism TV's
     * own cache, its saved aerials, goes too.
     *
     * (Clearing apps one by one isn't possible as the shell since Android 9: see [CacheCleaner].)
     */
    const val TrimCommand = "pm trim-caches 1000G 2>&1 && echo done"

    /** What [TrimCommand] printed: null when it ran to the end, otherwise what went wrong. */
    fun trimError(output: String): String? {
        val lines = output.lineSequence().map { it.trim() }.filter { it.isNotEmpty() }.toList()
        return if (lines.any { it == "done" }) null else lines.firstOrNull() ?: "Android didn't answer."
    }

    /** What a clearing run reported: the packages cleared, and whether it ran to the end. */
    data class Cleared(val cleared: Set<String>, val failed: Set<String>, val finished: Boolean, val error: String?)

    fun parse(output: String): Cleared {
        val cleared = HashSet<String>()
        val failed = HashSet<String>()
        var finished = false
        var error: String? = null
        for (line in output.lineSequence().map { it.trim() }) {
            when {
                line.startsWith("cleared ") -> cleared += line.removePrefix("cleared ").trim()
                line.startsWith("failed ") -> failed += line.removePrefix("failed ").substringBefore(':').trim()
                line == "done" -> finished = true
                line.startsWith("error:") && error == null -> error = line.removePrefix("error:").trim()
            }
        }
        return Cleared(cleared, failed - cleared, finished, error)
    }

    /**
     * True when one app's cache can be cleared through [CacheCleaner] without asking Settings: as root (Shizuku
     * running as root, or su once Root Access is on in Closing Apps), or on Android 7 and 8 through any shell.
     */
    fun canClearAsShell(ctx: Context, rootAllowed: Boolean): Boolean = !com.prismtv.launcher.BuildConfig.PLAY && (
        (ShizukuShell.ready() && ShizukuShell.isRoot()) || (rootAllowed && RootShell.present()) ||
            (Build.VERSION.SDK_INT < 28 && ShellRunner.available(ctx, rootAllowed)))

    /**
     * Clears one app's cache through [CacheCleaner] (see [canClearAsShell]). Null when there's no such way, or it
     * didn't run to the end (root refused, say): Prism TV then presses Clear Cache in Settings instead. Blocking.
     */
    fun clearAsShell(ctx: Context, pkg: String, rootAllowed: Boolean): Cleared? {
        if (com.prismtv.launcher.BuildConfig.PLAY || !pkg.matches(SafePackage) || pkg == ctx.packageName) return null
        val cmd = cleanerCommand(ctx.applicationInfo.sourceDir.orEmpty(), listOf(pkg)) ?: return null
        val old = Build.VERSION.SDK_INT < 28
        val (via, out) = when {
            ShizukuShell.ready() && (old || ShizukuShell.isRoot()) -> "Shizuku" to ShizukuShell.exec(cmd)?.second
            rootAllowed && RootShell.present() -> "root" to RootShell.exec(cmd)?.second
            old -> "USB debugging" to (ShellRunner.run(ctx, cmd, allowPrompt = true, rootAllowed = false) as? LocalAdb.Result.Ok)?.output
            else -> return null
        }
        val c = out?.let(::parse)
        android.util.Log.i("PrismStorage", "clear $pkg via $via: cleared ${c?.cleared?.contains(pkg)}, finished ${c?.finished}, error ${c?.error ?: out?.take(120)}")
        return c?.takeIf { it.finished && it.error == null }
    }

    /** Clear All Caches through the shell ([TrimCommand]): null when it worked, otherwise why not. Blocking. */
    fun trimCaches(ctx: Context, rootAllowed: Boolean): String? {
        val error = when (val r = ShellRunner.run(ctx, TrimCommand, allowPrompt = true, rootAllowed = rootAllowed)) {
            is LocalAdb.Result.Ok -> trimError(r.output)
            LocalAdb.Result.Unreachable -> "Prism TV Launcher can't reach this TV's debugging."
            LocalAdb.Result.NotAllowed -> "The TV didn't allow debugging for Prism TV Launcher."
            LocalAdb.Result.Off -> "USB debugging is off."
            is LocalAdb.Result.Failed -> r.why
        }
        android.util.Log.i("PrismStorage", "trim caches: ${error ?: "done"}")
        return error
    }

    /**
     * `dumpsys activity com.prismtv.launcher/.MainActivity storage [clear <package>]`: what Settings › Storage
     * measures on this TV, how long it takes, and (with clear) one app's cache cleared the way Clear Cache does.
     */
    fun report(ctx: Context, clear: String?, rootAllowed: Boolean): List<String> {
        val out = ArrayList<String>()
        val usage = runCatching {
            val aom = ctx.getSystemService(Context.APP_OPS_SERVICE) as android.app.AppOpsManager
            @Suppress("DEPRECATION")
            aom.checkOpNoThrow(android.app.AppOpsManager.OPSTR_GET_USAGE_STATS, Process.myUid(), ctx.packageName) == android.app.AppOpsManager.MODE_ALLOWED
        }.getOrDefault(false)
        val t0 = android.os.SystemClock.elapsedRealtime()
        val listed = apps(ctx)
        val t1 = android.os.SystemClock.elapsedRealtime()
        val measured = listed.map { measure(ctx, it) }
        val t2 = android.os.SystemClock.elapsedRealtime()
        val mb = { b: Long -> if (b < 0) "?" else "%.1f MB".format(b / 1_048_576.0) }
        out += "usage access $usage, shell ${ShellRunner.available(ctx, rootAllowed)} (Shizuku ${ShizukuShell.ready()}${if (ShizukuShell.ready() && ShizukuShell.isRoot()) " as root" else ""}, " +
            "root ${rootAllowed && RootShell.present()}, USB debugging ${LocalAdb.enabled(ctx)}), one app's cache through the shell ${canClearAsShell(ctx, rootAllowed)}, " +
            "through Settings ${PrismAccessibilityService.canCloseApps}"
        space(ctx)?.let { out += "free ${mb(it.free)} of ${mb(it.total)}" }
        out += "listed ${listed.size} apps in ${t1 - t0} ms, measured in ${t2 - t1} ms (${measured.count { it.full }} with data and cache)"
        out += "apps total ${mb(measured.sumOf { it.total.coerceAtLeast(0) })}, caches ${mb(measured.sumOf { it.cacheBytes.coerceAtLeast(0) })}"
        for (e in sorted(measured, Sort.Size).take(15)) {
            out += "${e.pkg} \"${e.label}\": total ${mb(e.total)} (app ${mb(e.appBytes)}, data ${mb(e.dataBytes)}, cache ${mb(e.cacheBytes)}), " +
                "last opened ${ago(e.lastUsed) ?: "no record"}${if (e.system) if (e.updatedSystem) ", built in, updated" else ", built in" else ""}"
        }
        out += "longest unopened: " + sorted(measured, Sort.LastUsed).take(5).joinToString { "${it.label} (${ago(it.lastUsed) ?: "no record"})" }
        if (clear != null) {
            val e = measured.firstOrNull { it.pkg == clear }
            if (e == null) {
                out += "clear: $clear isn't listed"
            } else {
                val c0 = android.os.SystemClock.elapsedRealtime()
                val r = clearAsShell(ctx, clear, rootAllowed)
                val c1 = android.os.SystemClock.elapsedRealtime()
                val after = measure(ctx, e)
                out += "clear $clear: " + (if (r == null) "no root here (Clear Cache presses the button in Settings instead), "
                    else "cleared ${r.cleared.isNotEmpty()}, failed ${r.failed}, ") +
                    "${c1 - c0} ms; cache ${mb(e.cacheBytes)} -> ${mb(after.cacheBytes)}, data ${mb(e.dataBytes)} -> ${mb(after.dataBytes)}"
            }
        }
        return out
    }

    // ------------------------------------------------------------------ labels

    private const val Day = 24L * 3600 * 1000
    private const val Year = 365L * Day
    private const val Since2010 = 1_262_304_000_000L

    /** "Today", "Yesterday", "3 Days Ago", "2 Weeks Ago", "5 Months Ago", "Over a Year Ago"; null with no record. */
    fun ago(t: Long, now: Long = System.currentTimeMillis(), zone: java.util.TimeZone = java.util.TimeZone.getDefault()): String? {
        if (t <= 0L) return null
        val days = dayNumber(now, zone) - dayNumber(t, zone)
        return when {
            days <= 0 -> "Today"
            days == 1L -> "Yesterday"
            days < 7 -> I18n.f("%d Days Ago", days)
            days < 30 -> (days / 7).let { if (it == 1L) "1 Week Ago" else I18n.f("%d Weeks Ago", it) }
            days < 365 -> (days / 30).coerceAtLeast(1).let { if (it == 1L) "1 Month Ago" else I18n.f("%d Months Ago", it) }
            days < 730 -> "Over a Year Ago"
            else -> I18n.f("Over %d Years Ago", days / 365)
        }
    }

    private fun dayNumber(t: Long, zone: java.util.TimeZone): Long = Math.floorDiv(t + zone.getOffset(t), Day)

    /** "1.2 GB", "340 MB", "12 kB": Android's own short form (as Settings › Apps shows it). */
    fun size(ctx: Context, bytes: Long): String =
        if (bytes < 0) "—" else android.text.format.Formatter.formatShortFileSize(ctx, bytes)
}
