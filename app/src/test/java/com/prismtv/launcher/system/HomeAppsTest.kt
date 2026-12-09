package com.prismtv.launcher.system

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class HomeAppsTest {
    @Test
    fun setupWizardsAreRecognised() {
        assertTrue(HomeApps.isSetupWizard("com.google.android.tungsten.setupwraith", "com.google.android.tungsten.setupwraith.MainActivity", "Android TV Setup"))
        assertTrue(HomeApps.isSetupWizard("com.android.provision", "com.android.provision.DefaultActivity", null))
        assertTrue(HomeApps.isSetupWizard("com.xiaomi.mitv.setupwizard", "com.xiaomi.mitv.setupwizard.HomeActivity", null))
        assertTrue(HomeApps.isSetupWizard("com.mitv.oem.setup", ".Main", null))
        // Only the label gives it away.
        assertTrue(HomeApps.isSetupWizard("com.vendor.welcome", "com.vendor.welcome.Start", "Setup Wizard"))
    }

    @Test
    fun launchersAreNot() {
        assertFalse(HomeApps.isSetupWizard("com.google.android.apps.tv.launcherx", "com.google.android.apps.tv.launcherx.home.HomeActivity", "Google TV Home"))
        assertFalse(HomeApps.isSetupWizard("com.google.android.tvlauncher", "com.google.android.tvlauncher.MainActivity", "Android TV Home"))
        assertFalse(HomeApps.isSetupWizard("com.mitv.tvhome.atv", "com.mitv.tvhome.atv.MainActivity", "PatchWall"))
        assertFalse(HomeApps.isSetupWizard("com.prismtv.launcher", "com.prismtv.launcher.MainActivity", "Prism TV"))
        // A known launcher stays a launcher whatever its label says.
        assertFalse(HomeApps.isSetupWizard("com.google.android.tvlauncher", "x.SetupActivity", "Setup"))
    }

    @Test
    fun ugoosFirstRunIsAWizardNotTheLauncherToSwitchBackTo() {
        // Ugoos AM9 Pro (Dec 2026): its Home filter is MAIN + DEVICE_INITIALIZATION_WIZARD, HOME + SETUP_WIZARD, priority 777.
        val actions = listOf("android.intent.action.MAIN", "android.intent.action.DEVICE_INITIALIZATION_WIZARD")
        val categories = listOf(
            "android.intent.category.HOME", "android.intent.category.DEFAULT", "android.intent.category.SETUP_WIZARD",
            "android.intent.category.LAUNCHER",
        )
        assertTrue(HomeApps.declaresWizard(actions, categories))
        assertTrue(HomeApps.isSetupWizard("com.ugoos.ugoosfirstrun", "com.ugoos.ugoosfirstrun.MasterActivity", "Ugoos first run"))
        // Its filter alone gives it away, whatever it's called.
        assertTrue(HomeApps.isSetupWizard("com.vendor.welcome", "com.vendor.welcome.MasterActivity", "Welcome", declared = true))
        assertTrue(HomeApps.isSetupWizard("com.vendor.welcome", "com.vendor.welcome.MasterActivity", "First Run"))
        // Ugoos's own launcher (ULauncher) and AOSP's Launcher3 are launchers.
        assertFalse(HomeApps.declaresWizard(listOf("android.intent.action.MAIN"), listOf("android.intent.category.HOME", "android.intent.category.DEFAULT")))
        assertFalse(HomeApps.isSetupWizard("com.uapplication.launcher", "com.uapplication.launcher.LauncherActivity", "ULauncher"))
        assertFalse(HomeApps.isSetupWizard("com.android.launcher3", "com.android.launcher3.Launcher", "Launcher3"))
        // A known launcher stays a launcher whatever its filter says.
        assertFalse(HomeApps.isSetupWizard("com.google.android.tvlauncher", "com.google.android.tvlauncher.MainActivity", "Android TV Home", declared = true))
    }

    @Test
    fun theTvsOwnLauncherOutranksSparesAndInstalledOnes() {
        val ulauncher = HomeApps.launcherRank("com.uapplication.launcher", system = true)!!
        val launcher3 = HomeApps.launcherRank("com.android.launcher3", system = true)!!
        val otherBuiltIn = HomeApps.launcherRank("com.vendor.tvhome", system = true)!!
        val installed = HomeApps.launcherRank("com.example.launcher", system = false)!!
        assertTrue(ulauncher < launcher3)
        assertTrue(otherBuiltIn < launcher3)
        assertTrue(launcher3 < installed)
        // Known launchers keep their order, ahead of everything else.
        assertTrue(HomeApps.launcherRank("com.google.android.apps.tv.launcherx", system = true)!! < HomeApps.launcherRank("com.google.android.tvlauncher", system = true)!!)
        assertTrue(HomeApps.launcherRank("com.google.android.tvlauncher", system = false)!! < otherBuiltIn)
    }

    @Test
    fun fallbackHomeScreensAreNoLauncher() {
        // Settings' FallbackHome answers Home at -1000; a TV maker's own Settings fork is still no launcher.
        assertNull(HomeApps.launcherRank("com.droidlogic.tv.settings", system = true, priority = -1000))
        assertNull(HomeApps.launcherRank("com.example.launcher", system = false, priority = -1))
        assertEquals(100, HomeApps.launcherRank("com.vendor.tvhome", system = true, priority = 0))
        // A known launcher stays one.
        assertNotNull(HomeApps.launcherRank("com.uapplication.launcher", system = true, priority = -1))
        assertTrue("com.android.tv.settings" in HomeApps.settingsPackages)
    }

    @Test
    fun finishCommandMakesPrismHomeOnlyIfTheWizardTurnedOff() {
        val c = HomeApps.finishWizardCommand("com.x.setupwizard", "com.prismtv.launcher/com.prismtv.launcher.MainActivity")
        assertTrue(c.contains("pm disable-user --user 0 com.x.setupwizard && cmd package set-home-activity --user 0 com.prismtv.launcher/"))
        assertTrue(c.contains("settings put secure user_setup_complete 1"))
    }
}
