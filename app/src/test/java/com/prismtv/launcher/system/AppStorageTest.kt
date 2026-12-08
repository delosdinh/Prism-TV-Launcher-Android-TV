package com.prismtv.launcher.system

import com.prismtv.launcher.system.AppStorage.Entry
import com.prismtv.launcher.system.AppStorage.Sort
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.TimeZone

class AppStorageTest {
    private val utc = TimeZone.getTimeZone("UTC")
    private val day = 24L * 3600 * 1000
    // 2026-11-28 18:00 UTC
    private val now = 1_795_888_800_000L

    @Test
    fun agoCountsCalendarDays() {
        assertNull(AppStorage.ago(0L, now, utc))
        assertEquals("Today", AppStorage.ago(now - 3_600_000, now, utc))
        // 02:00 the same day is still today; 23:00 the day before is yesterday.
        assertEquals("Today", AppStorage.ago(now - 16 * 3_600_000, now, utc))
        assertEquals("Yesterday", AppStorage.ago(now - 19 * 3_600_000, now, utc))
        assertEquals("3 Days Ago", AppStorage.ago(now - 3 * day, now, utc))
        assertEquals("1 Week Ago", AppStorage.ago(now - 8 * day, now, utc))
        assertEquals("4 Weeks Ago", AppStorage.ago(now - 29 * day, now, utc))
        assertEquals("1 Month Ago", AppStorage.ago(now - 45 * day, now, utc))
        assertEquals("11 Months Ago", AppStorage.ago(now - 340 * day, now, utc))
        assertEquals("Over a Year Ago", AppStorage.ago(now - 400 * day, now, utc))
        assertEquals("Over 2 Years Ago", AppStorage.ago(now - 800 * day, now, utc))
        // A clock that has gone backwards (a time in the future) reads as today, never "-1 Days Ago".
        assertEquals("Today", AppStorage.ago(now + 2 * day, now, utc))
    }

    private fun e(pkg: String, label: String, app: Long, data: Long = 0, cache: Long = 0, used: Long = 0) =
        Entry(pkg = pkg, label = label, appBytes = app, dataBytes = data, cacheBytes = cache, lastUsed = used)

    @Test
    fun sortsBySizeLastUseAndName() {
        val big = e("a.big", "Zed", 900, 100, 0, used = now - day)
        val small = e("a.small", "alpha", 10, used = now - 300 * day)
        val never = e("a.never", "Beta", 50)
        val unmeasured = Entry("a.later", "Gamma")
        val all = listOf(small, unmeasured, never, big)
        assertEquals(listOf("a.big", "a.never", "a.small", "a.later"), AppStorage.sorted(all, Sort.Size).map { it.pkg })
        // The longest unopened first, starting with no record at all.
        assertEquals(listOf("a.never", "a.later", "a.small", "a.big"), AppStorage.sorted(all, Sort.LastUsed).map { it.pkg })
        assertEquals(listOf("a.small", "a.never", "a.later", "a.big"), AppStorage.sorted(all, Sort.Name).map { it.pkg })
    }

    @Test
    fun totalsAndWhatCanBeDeleted() {
        val full = e("p", "P", 100, 200, 30)
        assertEquals(330L, full.total)
        assertTrue(full.full)
        // Without Usage Access only the app's own files are known.
        val apkOnly = Entry("p", "P", appBytes = 100)
        assertEquals(100L, apkOnly.total)
        assertFalse(apkOnly.full)
        assertEquals(AppStorage.Unknown, Entry("p", "P").total)
        assertTrue(Entry("p", "P").deletable)
        assertFalse(Entry("p", "P", system = true).deletable)
        assertTrue(Entry("p", "P", system = true, updatedSystem = true).deletable)
    }

    @Test
    fun cleanerCommandOnlyTakesSafeNames() {
        val apk = "/data/app/~~Xy9_a-b==/com.prismtv.launcher-Q1w2==/base.apk"
        assertEquals(
            "CLASSPATH='$apk' app_process /system/bin com.prismtv.launcher.system.CacheCleaner com.a.b org.c 2>&1",
            AppStorage.cleanerCommand(apk, listOf("com.a.b", "org.c")),
        )
        assertNull(AppStorage.cleanerCommand(apk, listOf("com.a; rm -rf /")))
        assertNull(AppStorage.cleanerCommand("/data/app/x'y/base.apk", listOf("com.a")))
        assertNull(AppStorage.cleanerCommand(apk, emptyList()))
    }

    @Test
    fun clearAllTrimsCachesAndReadsTheAnswer() {
        // pm trim-caches only ever deletes cache files (never pm clear, which deletes data).
        assertTrue(AppStorage.TrimCommand.startsWith("pm trim-caches "))
        assertFalse(AppStorage.TrimCommand.contains("pm clear"))
        assertNull(AppStorage.trimError("done\n"))
        assertNull(AppStorage.trimError("  done  "))
        assertEquals("Error: java.lang.SecurityException: nope", AppStorage.trimError("Error: java.lang.SecurityException: nope\n"))
        assertEquals("Android didn't answer.", AppStorage.trimError(""))
    }

    @Test
    fun parsesTheCleanersOutput() {
        val r = AppStorage.parse("cleared com.a\nfailed com.b: SecurityException nope\n  cleared com.c \ndone\n")
        assertEquals(setOf("com.a", "com.c"), r.cleared)
        assertEquals(setOf("com.b"), r.failed)
        assertTrue(r.finished)
        assertNull(r.error)
        val broken = AppStorage.parse("error: ClassNotFoundException android.os.ServiceManager")
        assertFalse(broken.finished)
        assertEquals("ClassNotFoundException android.os.ServiceManager", broken.error)
        // As the shell on Android 9+, where Android would ignore it: it says so instead of waiting.
        val shell = AppStorage.parse("error: needs root (running as uid 2000, which Android ignores)")
        assertTrue(shell.cleared.isEmpty())
        assertFalse(shell.finished)
        assertTrue(shell.error!!.startsWith("needs root"))
        // Cut short by a time limit: what was cleared still counts.
        val cut = AppStorage.parse("cleared com.a\ncleared com.b")
        assertEquals(2, cut.cleared.size)
        assertFalse(cut.finished)
    }
}
