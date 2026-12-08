package com.prismtv.launcher.system

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class RemoteBatteryTest {
    private val none = 101

    @Test
    fun noWarningAboveLow() {
        assertNull(RemoteBattery.warningDue(100, none))
        assertNull(RemoteBattery.warningDue(21, none))
    }

    @Test
    fun warnsOnceAtLowThenAgainWhenVeryLow() {
        assertEquals(20, RemoteBattery.warningDue(20, none))
        assertEquals(20, RemoteBattery.warningDue(15, none))
        // Already warned at 20%: nothing more until it's very low.
        assertNull(RemoteBattery.warningDue(14, 20))
        assertEquals(10, RemoteBattery.warningDue(10, 20))
        assertNull(RemoteBattery.warningDue(5, 10))
    }

    @Test
    fun aVeryLowFirstReadingWarnsOnceOnly() {
        assertEquals(10, RemoteBattery.warningDue(3, none))
        assertNull(RemoteBattery.warningDue(3, 10))
    }

    @Test
    fun newBatteriesStartOver() {
        assertTrue(RemoteBattery.rearms(50))
        assertTrue(RemoteBattery.rearms(100))
        assertFalse(RemoteBattery.rearms(49))
    }
}
