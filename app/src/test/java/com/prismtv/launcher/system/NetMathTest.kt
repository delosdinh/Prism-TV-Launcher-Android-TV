package com.prismtv.launcher.system

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Control Centre › Wi-Fi's Connection panel: bands, signal words, verdicts and the speed arithmetic. */
class NetMathTest {

    @Test
    fun wifiFrequenciesBecomeBandAndChannel() {
        assertEquals("2.4 GHz · Channel 1", NetMath.band(2412))
        assertEquals("2.4 GHz · Channel 6", NetMath.band(2437))
        assertEquals("2.4 GHz · Channel 14", NetMath.band(2484))
        assertEquals("5 GHz · Channel 36", NetMath.band(5180))
        assertEquals("5 GHz · Channel 149", NetMath.band(5745))
        assertEquals("6 GHz · Channel 1", NetMath.band(5955))
        assertNull(NetMath.band(-1))
        assertNull(NetMath.band(60480))
    }

    @Test
    fun signalWordsFollowTheTimePillsThresholds() {
        assertEquals("Excellent" to 4, NetMath.signal(-48))
        assertEquals("Good" to 3, NetMath.signal(-62))
        assertEquals("Fair" to 2, NetMath.signal(-72))
        assertEquals("Weak" to 1, NetMath.signal(-80))
    }

    @Test
    fun verdictsSayWhatTheSpeedIsGoodFor() {
        assertTrue(NetMath.verdict(243.0).startsWith("Plenty for 4K"))
        assertEquals("Fast enough for 4K HDR streaming.", NetMath.verdict(25.0))
        assertTrue(NetMath.verdict(16.0).contains("most apps"))
        assertTrue(NetMath.verdict(8.0).startsWith("Fine for HD"))
        assertEquals("Too slow for smooth streaming.", NetMath.verdict(1.2))
    }

    @Test
    fun speedLeavesOutTheFirstSecond() {
        // A slow first second, then 100 Mbit/s (12.5 MB a second).
        val samples = listOf(
            longArrayOf(500, 1_000_000),
            longArrayOf(1000, 2_000_000),
            longArrayOf(2000, 14_500_000),
            longArrayOf(3000, 27_000_000),
            longArrayOf(4000, 39_500_000),
        )
        assertEquals(100.0, NetMath.mbps(samples)!!, 0.01)
    }

    @Test
    fun aShortTestLeavesOutItsFirst30Percent() {
        // A gigabit line finishes 50 MB in 0.5 s: the first 0.1 s (TLS, slow start) is left out.
        val samples = listOf(
            longArrayOf(100, 2_000_000),
            longArrayOf(200, 14_000_000),
            longArrayOf(300, 26_000_000),
            longArrayOf(400, 38_000_000),
            longArrayOf(500, 50_000_000),
        )
        assertEquals(960.0, NetMath.mbps(samples)!!, 0.01)
    }

    @Test
    fun noBytesMeansNoSpeed() {
        assertNull(NetMath.mbps(emptyList()))
        assertNull(NetMath.mbps(listOf(longArrayOf(7000, 0))))
    }

    @Test
    fun pingIsTheMedianAndJitterTheAverageChange() {
        assertEquals(12 to 2, NetMath.pingAndJitter(listOf(10.0, 14.0, 12.0, 13.0, 11.0)))
        assertEquals(20 to 0, NetMath.pingAndJitter(listOf(20.0)))
        assertNull(NetMath.pingAndJitter(emptyList()))
    }

    @Test
    fun speedsUnderTenKeepADecimal() {
        assertEquals("8.4", NetMath.mbpsText(8.43).replace(',', '.'))
        assertEquals("244", NetMath.mbpsText(243.6))
    }
}
