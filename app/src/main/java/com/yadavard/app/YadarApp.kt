package com.yadavard.app

import android.app.Application

/** Loads what every part of the app (alarms, widgets, sync) needs before anything else runs. */
class YadarApp : Application() {
    override fun onCreate() {
        super.onCreate()
        Hijri.adjust = Prefs.hijriAdjust(this)
        Plugins.ensure(this)
    }
}
