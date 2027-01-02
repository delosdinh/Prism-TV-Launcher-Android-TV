package com.prismtv.launcher.aerial

/** How a still fits the screen in the screensaver's slideshows. */
internal object StillFit {
    /**
     * Whether a picture is shown whole, on black, rather than filling the screen: when filling it would leave
     * less than two thirds of the picture to see. A camera's 4:3 and 3:2 fill; squares, upright photos and
     * panoramas are shown whole.
     */
    fun whole(width: Int, height: Int, screenWidth: Int, screenHeight: Int): Boolean {
        if (width <= 0 || height <= 0) return false
        val picture = width.toFloat() / height
        val screen = screenWidth.toFloat() / screenHeight
        return minOf(picture / screen, screen / picture) < 2f / 3f
    }

    /** How far to shrink a picture while reading it (1, 2, 4…) so it still has a pixel for each of the screen's. */
    fun sample(width: Int, height: Int, screenWidth: Int, screenHeight: Int): Int {
        val whole = whole(width, height, screenWidth, screenHeight)
        fun enough(by: Int): Boolean {
            val across = width / by >= screenWidth
            val down = height / by >= screenHeight
            // Shown whole, only the side that reaches the screen's edge counts.
            return if (whole) across || down else across && down
        }
        var sample = 1
        while (enough(sample * 2)) sample *= 2
        return sample
    }
}
