package com.prismtv.launcher.system

/**
 * Which of the TV's Home handlers are launchers, and which are the setup wizard.
 *
 * A setup wizard registers for Home (with a raised priority) so it opens first on a new TV, and is meant
 * to switch that off when setup finishes. Some TVs (a Xiaomi seen in Nov 2026) leave it on. Android then
 * answers "Setup Wizard" when asked for the Home app, whatever the person chose, because a handler with a
 * higher priority wins before the person's choice is looked at. Settings › Home App must not offer the
 * wizard as "the TV's own launcher" (switching back to it runs setup again) and can offer to finish it.
 *
 * Others do switch it off, but only the wizard's Home screen, not its whole app: a Ugoos AM9 Pro's
 * "Ugoos first run" (com.ugoos.ugoosfirstrun/.MasterActivity, Dec 2026). Android won't make a switched-off
 * screen the Home app ("Error: Failed to set default home."), and `pm enable <package>` doesn't switch it
 * back on, so it can't be the launcher to switch back to either.
 */
object HomeApps {
    /** The TV's own launchers, best first. */
    val knownLaunchers = listOf(
        "com.google.android.apps.tv.launcherx", "com.google.android.tvlauncher", "com.google.android.leanbacklauncher",
        "com.amazon.tv.launcher", "com.android.tv.launcher",
        // Xiaomi PatchWall.
        "com.mitv.tvhome.atv", "com.mitv.tvhome",
        // Ugoos's own (ULauncher).
        "com.uapplication.launcher",
    )

    /**
     * AOSP's phone and tablet launcher. Some TV boxes keep one beside their own TV launcher (a Ugoos AM9 Pro has
     * Launcher3 and ULauncher), so it's only the TV's own launcher when there's nothing better.
     */
    private val spareLaunchers = setOf("com.android.launcher3", "com.android.launcher2", "com.android.launcher")

    /**
     * Android's Settings apps. They answer Home only with a fallback screen that stands in until a launcher
     * starts, so they're never the launcher to switch back to, nor a setup wizard to turn off.
     */
    val settingsPackages = setOf("com.android.settings", "com.android.tv.settings")

    /** What a setup wizard's intent filter says about it: Android's own marks for one. */
    const val CATEGORY_SETUP_WIZARD = "android.intent.category.SETUP_WIZARD"
    const val ACTION_DEVICE_INITIALIZATION_WIZARD = "android.intent.action.DEVICE_INITIALIZATION_WIZARD"

    private val wizardPackages = setOf(
        "com.google.android.tungsten.setupwraith", "com.google.android.setupwizard", "com.android.provision",
        "com.google.android.apps.tv.setup",
    )
    private val wizardWords = listOf("setupwizard", "setupwraith", "setup_wizard", "provision", "oobe", "tvsetup", "firstrun", "first_run", "firstboot")
    private val wizardLabel = Regex("""\bset\s*-?\s*up\b|wizard|oobe|provision|\bfirst\s*-?\s*(run|boot)\b""", RegexOption.IGNORE_CASE)

    /** An intent filter with these [actions] and [categories] is a setup wizard's. */
    fun declaresWizard(actions: Collection<String>, categories: Collection<String>): Boolean =
        CATEGORY_SETUP_WIZARD in categories || ACTION_DEVICE_INITIALIZATION_WIZARD in actions

    /**
     * A setup wizard (or the provisioning screen), by its package, activity and label, and [declared] when
     * its Home intent filter carries a wizard's marks ([declaresWizard]).
     */
    fun isSetupWizard(pkg: String, cls: String?, label: String?, declared: Boolean = false): Boolean {
        if (pkg in wizardPackages) return true
        if (pkg in knownLaunchers) return false
        if (declared) return true
        val p = pkg.lowercase()
        if (wizardWords.any { p.contains(it) } || p.split('.').any { it == "setup" }) return true
        val c = cls.orEmpty().substringAfterLast('.').lowercase()
        if (c.contains("setupwizard") || c.contains("wraith")) return true
        return label != null && wizardLabel.containsMatchIn(label)
    }

    /**
     * How likely a Home handler that isn't a setup wizard is the TV's own launcher, lowest first: the
     * [knownLaunchers] in their order, then other launchers built into the TV ([system]), then AOSP's
     * [spareLaunchers], then launchers someone installed. Null when it isn't a launcher at all: a Home
     * [priority] below zero is a fallback screen's (Settings' FallbackHome answers at -1000, below every app),
     * whatever package a TV maker put it in.
     */
    fun launcherRank(pkg: String, system: Boolean, priority: Int = 0): Int? {
        val known = knownLaunchers.indexOf(pkg)
        return when {
            known >= 0 -> known
            priority < 0 -> null
            !system -> 300
            pkg in spareLaunchers -> 200
            else -> 100
        }
    }

    /**
     * The command that does what a finished setup wizard does itself: marks setup done, turns the wizard
     * [wizardPackage] off (Android's shell can't turn off one screen of an app, only the whole app;
     * `pm enable` [wizardPackage] undoes it, and a factory reset brings it back) and makes [prismMain] Home.
     */
    fun finishWizardCommand(wizardPackage: String, prismMain: String): String =
        "settings put global device_provisioned 1; settings put secure user_setup_complete 1; " +
            "settings put secure tv_user_setup_complete 1; pm disable-user --user 0 $wizardPackage && " +
            "cmd package set-home-activity --user 0 $prismMain"
}
