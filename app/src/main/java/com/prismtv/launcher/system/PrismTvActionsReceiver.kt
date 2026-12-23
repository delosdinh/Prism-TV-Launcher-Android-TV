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
            ACTION_SHOW_PRISM_TV -> {
                showPrismTv(context)
                return
            }
            else -> return
        }
        if (!done) Log.i("PrismKeys", "${intent.action}: the accessibility service is off")
    }

    /**
     * The Prism TV app's phone app needs the TV's screen (Trung, 23 Dec 2026: the phone should work while the box is
     * on its screensaver): the launcher's screensaver ends and Prism TV comes forward. Android lets an app behind
     * others open a screen only in a few cases; the launcher is one (its screensaver on the screen, or its accessibility
     * service on), which is why the app asks it.
     */
    private fun showPrismTv(context: Context) {
        val ended = com.prismtv.launcher.aerial.AerialDreamService.end()
        val pm = context.packageManager
        val open = PRISM_TV.firstNotNullOfOrNull { pkg -> pm.getLeanbackLaunchIntentForPackage(pkg) ?: pm.getLaunchIntentForPackage(pkg) }
        if (open == null) {
            Log.i("PrismKeys", "show Prism TV: it isn't installed")
            return
        }
        val ok = runCatching {
            context.startActivity(open.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_RESET_TASK_IF_NEEDED))
        }
        Log.i("PrismKeys", "show Prism TV for its phone app: screensaver ${if (ended) "ended" else "not ours or off"}, " +
            if (ok.isSuccess) "opened" else "refused (${ok.exceptionOrNull()?.javaClass?.simpleName})")
    }

    companion object {
        const val ACTION_POWER_MENU = "com.prismtv.launcher.action.POWER_MENU"
        const val ACTION_SLEEP = "com.prismtv.launcher.action.SLEEP"
        const val ACTION_SHOW_PRISM_TV = "com.prismtv.launcher.action.SHOW_PRISM_TV"
        private val PRISM_TV = listOf("com.prismtv.tv", "com.prismtv.tv.debug")
    }
}
