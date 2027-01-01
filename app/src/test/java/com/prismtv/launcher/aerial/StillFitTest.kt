package com.prismtv.launcher.aerial

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** Which pictures fill the screen, which are shown whole, and how far each is shrunk while it's read. */
class StillFitTest {
    private fun whole(w: Int, h: Int) = StillFit.whole(w, h, 1920, 1080)
    private fun sample(w: Int, h: Int) = StillFit.sample(w, h, 1920, 1080)

    @Test
    fun cameraShapesFillTheScreen() {
        assertFalse(whole(3840, 2160))
        assertFalse(whole(4032, 3024))
        assertFalse(whole(6000, 4000))
        assertFalse(whole(0, 0))
    }

    @Test
    fun uprightSquareAndVeryWidePicturesAreShownWhole() {
        assertTrue(whole(3024, 4032))
        assertTrue(whole(1080, 2400))
        assertTrue(whole(2000, 2000))
        assertTrue(whole(8000, 2000))
    }

    @Test
    fun aPictureKeepsAPixelForEachOfTheScreens() {
        assertEquals(1, sample(1920, 1080))
        assertEquals(2, sample(4032, 3024))
        assertEquals(4, sample(8000, 6000))
        // Shown whole: an upright photo needs the screen's height, a panorama its width.
        assertEquals(2, sample(3024, 4032))
        assertEquals(4, sample(8000, 2000))
        assertEquals(1, sample(600, 800))
    }
}
