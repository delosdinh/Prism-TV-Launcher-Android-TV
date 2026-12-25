package com.prismtv.launcher.aerial

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import com.prismtv.launcher.data.AerialSource
import com.prismtv.launcher.data.LauncherPrefs
import com.prismtv.launcher.data.PrefsStore
import com.prismtv.launcher.data.ScreensaverClock
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** Settings › Screensaver › Source › Black: nothing on the screen, whatever the clock and weather are set to. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class AerialFrameTest {
    private val ctx = ApplicationProvider.getApplicationContext<Context>()

    private fun started(source: AerialSource): AerialFrame {
        PrefsStore(ctx).save(
            LauncherPrefs(
                aerialSource = source,
                screensaverClock = ScreensaverClock.Large,
                screensaverWeather = true,
                screensaverNowPlaying = true,
            ),
        )
        return AerialFrame(ctx).apply { start() }
    }

    @Test
    fun blackShowsNothingAndKeepsTheScreenOnLikeTheAerials() {
        val frame = started(AerialSource.Black)
        assertEquals(0, frame.childCount)
        assertTrue(frame.keepScreenOn)
        // Half an hour after Start After: the TV's own sleep timer may run.
        frame.holdScreen = false
        assertFalse(frame.keepScreenOn)
        frame.holdScreen = true
        assertTrue(frame.keepScreenOn)
        frame.stop()
        assertFalse(frame.keepScreenOn)
        assertEquals(0, frame.childCount)
    }

    @Test
    fun otherSourcesStillPlay() {
        val frame = started(AerialSource.Prism)
        assertEquals(1, frame.childCount)
        frame.stop()
        assertEquals(0, frame.childCount)
    }
}
