package com.prismtv.launcher

import android.app.Application
import com.prismtv.launcher.i18n.I18n

/** Set up before any of Prism TV's screens, services or the keyboard: the language (i18n/I18n.kt). */
class PrismApplication : Application() {
    override fun onCreate() {
        super.onCreate()
        runCatching { I18n.init(this) }
    }
}
