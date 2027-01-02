package com.prismtv.launcher.data

import android.content.Context
import com.prismtv.launcher.BuildConfig

/**
 * The setup tour: one guided run, on a new install, through what Prism TV needs from the TV (the Home
 * app, Power & Home Button, notifications, recommendations and recent apps), a look, a backup to
 * restore, and Prism Pro. It shows once. Installs where an older Prism TV has been used never see it
 * on their own; Settings › About › Setup Tour runs it again.
 *
 * Whether this is a new install is decided once, the first time this version starts and before anything
 * else writes Prism's files (MainActivity.onCreate), from what older versions leave behind.
 * Kept in its own preferences file, so Reset Launcher and restoring a backup leave it alone.
 */
object SetupTour {
    enum class Step { Welcome, Restore, Home, Power, Access, Look, Pro, Done }

    private const val File = "prism_setup"
    private const val Pending = "pending"
    private const val Existing = "existing"
    private const val Finished = "done"

    /**
     * What Prism's own services write into prism_prefs without the launcher having been opened:
     * Power & Home Button notes each TV start, Shizuku setup notes a debugging yes, and reading the settings (the
     * keyboard, the screensaver) notes which starting look this TV has.
     */
    private val serviceKeys = setOf("startupBootAt", "startupAppBootAt", "adbAuthorized", PrefsStore.LooksKey)

    private fun sp(ctx: Context) = ctx.applicationContext.getSharedPreferences(File, Context.MODE_PRIVATE)

    /** Decides, once, whether this is a new install (the tour shows) or one that has been used. */
    fun decide(ctx: Context) {
        val sp = sp(ctx)
        if (sp.contains("state")) return
        // commit, not apply: this must be on disk before anything else writes Prism's files.
        sp.edit().putString("state", if (usedBefore(ctx)) Existing else Pending).putInt("decidedBy", BuildConfig.VERSION_CODE).commit()
    }

    /** Whether Prism TV has been used on this TV before, from what's on disk now ([earlierUse]). */
    fun usedBefore(ctx: Context): Boolean {
        val app = ctx.applicationContext
        val update = app.getSharedPreferences("prism_update", Context.MODE_PRIVATE)
        return earlierUse(
            lastRunVersion = update.getInt("lastRunVersion", 0),
            lastCheck = update.getLong("lastCheck", 0L),
            prefsKeys = app.getSharedPreferences("prism_prefs", Context.MODE_PRIVATE).all.keys,
            hasLayout = app.getSharedPreferences("prism_layout", Context.MODE_PRIVATE).all.isNotEmpty(),
        )
    }

    /**
     * Whether Prism TV has been used here before, from what older versions leave in this user's own
     * files: the version that last ran (written a few seconds after each start, in builds since
     * 2026-11-23), a Software Update check, a Home Screen layout, or any setting (the first start of
     * every older build wrote at least one, askedTvListings). Install dates aren't used: an app installed
     * over itself with adb before it was ever opened looks updated.
     */
    fun earlierUse(lastRunVersion: Int, lastCheck: Long, prefsKeys: Set<String>, hasLayout: Boolean): Boolean =
        lastRunVersion > 0 || lastCheck > 0L || hasLayout || (prefsKeys - serviceKeys).isNotEmpty()

    /** The tour hasn't been finished or skipped on this new install yet (or was asked for again). */
    fun pending(ctx: Context): Boolean = sp(ctx).getString("state", null) == Pending

    /** Where the tour was when Prism TV last stopped (it picks up there). */
    fun savedStep(ctx: Context): Step? = sp(ctx).getString("step", null)?.let { s -> Step.entries.firstOrNull { it.name == s } }

    /** A backup was restored during this tour, so it doesn't offer a look again. */
    fun restored(ctx: Context): Boolean = sp(ctx).getBoolean("restored", false)

    fun save(ctx: Context, step: Step, restored: Boolean) {
        sp(ctx).edit().putString("step", step.name).putBoolean("restored", restored).apply()
    }

    /** Finished, or skipped: it doesn't show again on its own. */
    fun finish(ctx: Context, skipped: Boolean) {
        sp(ctx).edit().putString("state", Finished).putBoolean("skipped", skipped).remove("step").remove("restored").apply()
    }

    /** Settings › About › Setup Tour: from the start again. */
    fun again(ctx: Context) {
        sp(ctx).edit().putString("state", Pending).remove("step").remove("restored").apply()
    }

    /** `dumpsys activity com.prismtv.launcher/.MainActivity`: what was decided, and when. */
    fun describe(ctx: Context): String {
        val sp = sp(ctx)
        return "state=${sp.getString("state", "undecided")} decidedBy=${sp.getInt("decidedBy", 0)}" +
            (sp.getString("step", null)?.let { " step=$it" } ?: "") +
            (if (sp.getBoolean("skipped", false)) " skipped" else "")
    }

    /**
     * The steps, in order. [restoring]: Restore from a Backup was chosen on the first step; [restored]:
     * a backup came back (its look with it, so Look is left out); [pro]: Prism Pro has something to say
     * on this TV (an invite code to enter, or the Play edition's free trial).
     */
    fun steps(restoring: Boolean, restored: Boolean, pro: Boolean): List<Step> = buildList {
        add(Step.Welcome)
        if (restoring && !restored) add(Step.Restore)
        add(Step.Home)
        add(Step.Power)
        add(Step.Access)
        if (!restored) add(Step.Look)
        if (pro) add(Step.Pro)
        add(Step.Done)
    }

    /** The page dots at the top: every step but Restore, which belongs to Welcome's dot. */
    fun dot(step: Step, steps: List<Step>): Pair<Int, Int> {
        val dots = steps.filter { it != Step.Restore }
        val at = if (step == Step.Restore) Step.Welcome else step
        return dots.indexOf(at).coerceAtLeast(0) to dots.size
    }
}
