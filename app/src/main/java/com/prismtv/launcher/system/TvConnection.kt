package com.prismtv.launcher.system

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.media.AudioManager
import android.os.Handler
import android.os.Looper
import android.util.Log
import androidx.core.content.ContextCompat

/**
 * Whether a TV is showing this box's picture, from Android's HDMI plug broadcast
 * ([AudioManager.ACTION_HDMI_AUDIO_PLUG], sticky). It reads unplugged while the TV is off or an HDMI switch is on
 * another box, and plugged again when the picture is back. A box that never sends it counts as connected.
 *
 * Why: Trung's AM9 Pro shares an HDMI switch with his SHIELD (23 Dec 2026). Switched away, the box stayed awake and
 * the screensaver played 4K aerials to no TV for 11 hours ("Receive null buffer" from the display service 30 times
 * a second); its display service then ran out of file handles and the picture glitched when he switched back.
 * The aerials now stop while there's no TV ([com.prismtv.launcher.aerial.AerialFrame], Home's aerial wallpaper,
 * Start After).
 */
object TvConnection {
    /** How long unplugged must last before it counts: a change of picture mode can drop HDMI for a moment. */
    const val UNPLUG_GRACE_MS = 10_000L

    private const val TAG = "PrismAerial"

    private fun filter() = IntentFilter(AudioManager.ACTION_HDMI_AUDIO_PLUG)

    private fun plugged(intent: Intent?): Boolean = intent?.getIntExtra(AudioManager.EXTRA_AUDIO_PLUG_STATE, 1) != 0

    /** A TV is there now, as far as the last broadcast says (a system broadcast: no receiver flag needed to read it). */
    fun connected(context: Context): Boolean =
        plugged(runCatching { context.applicationContext.registerReceiver(null, filter()) }.getOrNull())

    /**
     * Calls [onChange] on the main thread when a TV comes back (at once) or goes (once it has been gone
     * [UNPLUG_GRACE_MS]), starting from [connected] now. The returned function stops watching.
     */
    fun watch(context: Context, onChange: (Boolean) -> Unit): () -> Unit {
        val app = context.applicationContext
        val main = Handler(Looper.getMainLooper())
        var said = connected(app)
        var leaving = false
        var stopped = false
        val gone = Runnable {
            leaving = false
            if (!stopped && said) {
                said = false
                Log.i(TAG, "TV: none for ${UNPLUG_GRACE_MS / 1000} s (HDMI unplugged), aerials stop")
                onChange(false)
            }
        }
        val receiver = object : BroadcastReceiver() {
            override fun onReceive(c: Context?, intent: Intent?) {
                if (stopped) return
                if (plugged(intent)) {
                    main.removeCallbacks(gone)
                    leaving = false
                    if (!said) {
                        said = true
                        Log.i(TAG, "TV: back (HDMI plugged)")
                        onChange(true)
                    }
                } else if (said && !leaving) {
                    leaving = true
                    main.postDelayed(gone, UNPLUG_GRACE_MS)
                }
            }
        }
        val registered = runCatching {
            ContextCompat.registerReceiver(app, receiver, filter(), ContextCompat.RECEIVER_NOT_EXPORTED)
        }.isSuccess
        return {
            stopped = true
            main.removeCallbacks(gone)
            if (registered) runCatching { app.unregisterReceiver(receiver) }
        }
    }
}
