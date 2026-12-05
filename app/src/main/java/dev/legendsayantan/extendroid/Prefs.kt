package dev.legendsayantan.extendroid

import android.content.Context

class Prefs(context: Context) {
    private val sp = context.getSharedPreferences("desktop", Context.MODE_PRIVATE)
    private val saved = context.getSharedPreferences("saved_globals", Context.MODE_PRIVATE)

    var scalePercent: Int
        get() = sp.getInt("scale", 100)
        set(v) = sp.edit().putInt("scale", v).apply()

    var dpi: Int
        get() = sp.getInt("dpi", 240)
        set(v) = sp.edit().putInt("dpi", v).apply()

    /** Flattened ComponentName of the SECONDARY_HOME activity, or "" for the system default. */
    var launcher: String
        get() = sp.getString("launcher", "") ?: ""
        set(v) = sp.edit().putString("launcher", v).apply()

    var desktopMode: Boolean
        get() = sp.getBoolean("desktop_mode", true)
        set(v) = sp.edit().putBoolean("desktop_mode", v).apply()

    var imeOnDesktop: Boolean
        get() = sp.getBoolean("ime_on_desktop", true)
        set(v) = sp.edit().putBoolean("ime_on_desktop", v).apply()

    var restoreOnExit: Boolean
        get() = sp.getBoolean("restore_on_exit", true)
        set(v) = sp.edit().putBoolean("restore_on_exit", v).apply()

    /** Remembers the user's original value once, so repeated sessions never overwrite it. */
    fun rememberGlobal(key: String, value: String?) {
        if (!saved.contains(key)) saved.edit().putString(key, value ?: NULL).apply()
    }

    fun savedGlobals(): Map<String, String?> =
        saved.all.mapValues { (_, v) -> (v as? String)?.takeIf { it != NULL } }

    fun clearSavedGlobals() = saved.edit().clear().apply()

    private companion object {
        const val NULL = "\u0000null"
    }
}
