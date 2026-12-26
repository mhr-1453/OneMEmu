package com.onememu.app

import android.app.Application

class OneMEmuApplication : Application() {
    override fun onCreate() {
        super.onCreate()
        CrashReport.install(this)
    }
}
