package dev.legendsayantan.extendroid

import android.app.Application
import org.lsposed.hiddenapibypass.HiddenApiBypass

class App : Application() {
    override fun onCreate() {
        super.onCreate()
        // The desktop talks to IDisplayManager / IInputManager, which are hidden APIs.
        runCatching { HiddenApiBypass.addHiddenApiExemptions("L") }
    }
}
