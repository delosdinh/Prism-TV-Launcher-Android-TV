package com.prismtv.launcher.aerial

import android.service.dreams.DreamService

/**
 * Prism Aerials as the system screensaver (Settings › Display & Sound › Screen saver). They play only while a TV
 * shows them ([AerialFrame]).
 */
class AerialDreamService : DreamService() {
    private var aerial: AerialFrame? = null

    override fun onAttachedToWindow() {
        super.onAttachedToWindow()
        isInteractive = false
        isFullscreen = true
        isScreenBright = true
        val view = AerialFrame(this)
        aerial = view
        setContentView(view)
    }

    override fun onDreamingStarted() {
        super.onDreamingStarted()
        running = java.lang.ref.WeakReference(this)
        com.prismtv.launcher.system.Foreground.screensaver = true
        aerial?.start()
    }

    override fun onDreamingStopped() {
        if (running?.get() === this) running = null
        com.prismtv.launcher.system.Foreground.screensaver = false
        aerial?.stop()
        super.onDreamingStopped()
    }

    override fun onDetachedFromWindow() {
        aerial?.stop()
        aerial = null
        if (running?.get() === this) running = null
        super.onDetachedFromWindow()
    }

    companion object {
        /** The screensaver on the screen now, if it is this one (main thread). */
        private var running: java.lang.ref.WeakReference<AerialDreamService>? = null

        /** Ends the launcher's screensaver if it is on (the Prism TV app's phone needs the TV). True when it was on. */
        fun end(): Boolean {
            val d = running?.get() ?: return false
            running = null
            d.finish()
            return true
        }
    }
}
