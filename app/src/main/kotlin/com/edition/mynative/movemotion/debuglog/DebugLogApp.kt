package com.edition.mynative.movemotion.debuglog

import android.app.Application

class DebugLogApp : Application() {
    override fun onCreate() {
        super.onCreate()
        DebugLog.install(this)
    }
}
