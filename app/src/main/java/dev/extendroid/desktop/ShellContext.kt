package dev.extendroid.desktop

import android.content.AttributionSource
import android.content.Context
import android.content.ContextWrapper
import android.os.Build

/**
 * Context that identifies itself as the shell package, so system services accept
 * calls made from the Shizuku (uid 2000) process.
 */
class ShellContext(base: Context) : ContextWrapper(base) {
    override fun getPackageName(): String = SHELL_PACKAGE
    override fun getOpPackageName(): String = SHELL_PACKAGE
    override fun getApplicationContext(): Context = this

    override fun getAttributionSource(): AttributionSource {
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            AttributionSource.Builder(SHELL_UID).setPackageName(SHELL_PACKAGE).build()
        } else super.getAttributionSource()
    }

    companion object {
        const val SHELL_PACKAGE = "com.android.shell"
        const val SHELL_UID = 2000
    }
}
