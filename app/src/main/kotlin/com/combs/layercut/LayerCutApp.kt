package com.combs.layercut

import android.app.Application

/** Application entry point. Sets up crash reporting before any screen starts. */
class LayerCutApp : Application() {
    override fun onCreate() {
        super.onCreate()
        CrashReporter.install(this)
    }
}
