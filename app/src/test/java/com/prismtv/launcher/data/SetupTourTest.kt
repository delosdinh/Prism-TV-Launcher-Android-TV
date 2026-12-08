package com.prismtv.launcher.data

import com.prismtv.launcher.data.SetupTour.Step
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class SetupTourTest {
    @Test
    fun aNewInstallSeesTheTour() {
        assertFalse(SetupTour.earlierUse(lastRunVersion = 0, lastCheck = 0L, prefsKeys = emptySet(), hasLayout = false))
    }

    @Test
    fun whatPrismsServicesWriteOnTheirOwnDoesNotCount() {
        // Power & Home Button turned on by adb and the TV restarted before Prism TV was opened.
        assertFalse(SetupTour.earlierUse(0, 0L, setOf("startupBootAt", "adbAuthorized"), hasLayout = false))
    }

    @Test
    fun anInstallThatWasUsedNeverSeesIt() {
        // Every build since 2026-11-23 writes the version a few seconds after it starts.
        assertTrue(SetupTour.earlierUse(lastRunVersion = 1407, lastCheck = 0L, prefsKeys = emptySet(), hasLayout = false))
        // Older builds: Software Update checked, a layout saved, or any setting (askedTvListings at the first start).
        assertTrue(SetupTour.earlierUse(0, lastCheck = 1_764_000_000_000L, prefsKeys = emptySet(), hasLayout = false))
        assertTrue(SetupTour.earlierUse(0, 0L, emptySet(), hasLayout = true))
        assertTrue(SetupTour.earlierUse(0, 0L, setOf("askedTvListings"), hasLayout = false))
        assertTrue(SetupTour.earlierUse(0, 0L, setOf("startupBootAt", "appearance"), hasLayout = false))
    }

    @Test
    fun stepsFollowWhatWasChosen() {
        assertEquals(
            listOf(Step.Welcome, Step.Home, Step.Power, Step.Access, Step.Look, Step.Pro, Step.Done),
            SetupTour.steps(restoring = false, restored = false, pro = true),
        )
        assertEquals(
            listOf(Step.Welcome, Step.Restore, Step.Home, Step.Power, Step.Access, Step.Look, Step.Done),
            SetupTour.steps(restoring = true, restored = false, pro = false),
        )
        // A restored backup brings its look: no Look, and no Restore to go back to.
        assertEquals(
            listOf(Step.Welcome, Step.Home, Step.Power, Step.Access, Step.Done),
            SetupTour.steps(restoring = true, restored = true, pro = false),
        )
    }

    @Test
    fun restoreSharesWelcomesDot() {
        val steps = SetupTour.steps(restoring = true, restored = false, pro = true)
        assertEquals(0 to 7, SetupTour.dot(Step.Welcome, steps))
        assertEquals(0 to 7, SetupTour.dot(Step.Restore, steps))
        assertEquals(1 to 7, SetupTour.dot(Step.Home, steps))
        assertEquals(6 to 7, SetupTour.dot(Step.Done, steps))
    }
}
