package com.prismtv.launcher.aerial

import android.content.Context
import android.graphics.Color
import android.util.Log
import android.widget.FrameLayout
import com.prismtv.launcher.data.AerialSource
import com.prismtv.launcher.data.PrefsStore
import com.prismtv.launcher.system.TvConnection

/**
 * The screensaver's aerials, played only while a TV shows them ([TvConnection]): with the TV off or an HDMI switch on
 * another box, the [AerialView] stops and goes (black, no decoder, no frames sent to the display) and a new one
 * starts when the TV is back. With [AerialSource.Black] chosen there is never an [AerialView]: just this black frame,
 * with nothing on it. Used by [AerialActivity] and [AerialDreamService].
 */
class AerialFrame(context: Context) : FrameLayout(context) {
    private var aerial: AerialView? = null
    private var running = false
    private var tv = true
    private var black = false
    private var unwatch: (() -> Unit)? = null

    /** False lets the TV's own sleep timer run ([AerialActivity], half an hour after Start After). */
    var holdScreen = true
        set(value) {
            field = value
            aerial?.keepScreenOn = value
            if (black) update()
        }

    init {
        setBackgroundColor(Color.BLACK)
    }

    fun start() {
        if (running) return
        running = true
        black = PrefsStore(context).load().aerialSource == AerialSource.Black
        if (black) Log.i("PrismAerial", "Screensaver: black")
        tv = TvConnection.connected(context)
        unwatch = TvConnection.watch(context) { here ->
            tv = here
            update()
        }
        if (!tv) Log.i("PrismAerial", "Screensaver: no TV connected, waiting for one")
        update()
    }

    fun stop() {
        if (!running) return
        running = false
        unwatch?.invoke()
        unwatch = null
        update()
    }

    private fun update() {
        val playing = aerial
        val want = running && tv
        if (black) {
            keepScreenOn = want && holdScreen
            return
        }
        if (want && playing == null) {
            val view = AerialView(context)
            view.keepScreenOn = holdScreen
            aerial = view
            addView(view, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT))
            view.start()
        } else if (!want && playing != null) {
            playing.stop()
            removeView(playing)
            aerial = null
            if (running) Log.i("PrismAerial", "Screensaver: stopped, no TV connected")
        }
    }
}
