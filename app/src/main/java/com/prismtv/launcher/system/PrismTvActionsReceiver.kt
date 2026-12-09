package com.prismtv.launcher.system

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.util.Log

/**
 * What the Prism TV app (com.prismtv.tv) asks of the launcher from its own Control Centre, without bringing the
 * launcher forward: Power's menu and the TV to sleep, through the launcher's accessibility service. Only apps signed
 * with Prism TV's key can send these (com.prismtv.permission.ACTIONS, a signature permission both apps declare).
 * The app falls back on its own when the receiver isn't here or the service is off (it says so, or starts the
 * screensaver).
 */
class PrismTvActionsReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val done = when (intent.action) {
            ACTION_POWER_MENU -> PrismAccessibilityService.powerDialog()
            ACTION_SLEEP -> PrismAccessibilityService.sleep()
            else -> return
        }
        if (!done) Log.i("PrismKeys", "${intent.action}: the accessibility service is off")
    }

    companion object {
        const val ACTION_POWER_MENU = "com.prismtv.launcher.action.POWER_MENU"
        const val ACTION_SLEEP = "com.prismtv.launcher.action.SLEEP"
    }
}
