package com.edition.mynative.movemotion.debuglog

import android.app.Application

class DebugLogApp : Application() {
    override fun onCreate() {
        super.onCreate()
        DebugLog.install(this)
        // cache dos shaders compilados (o código de compilação some quando o app é atualizado)
        com.edition.mynative.movemotion.engine.ShaderCache.dir = java.io.File(codeCacheDir, "shaders")
    }
}
