package com.freepanel.app

import android.content.Context
import androidx.core.content.edit

/**
 * @author legendsayantan
 */
class Prefs(val ctx: Context) {
    private val prefs = ctx.getSharedPreferences("freepanel_prefs", Context.MODE_PRIVATE)

    var densityAuto: Boolean
        get() = prefs.getBoolean("densityAuto", true)
        set(value) = prefs.edit { putBoolean("densityAuto", value) }

    var densityScale: Float
        get() = prefs.getFloat("densityScale", 1f)
        set(value) = prefs.edit { putFloat("densityScale", value) }

    var backgroundDim: Float
        get() = prefs.getFloat("backgroundDim", 0.25f)
        set(value) = prefs.edit { putFloat("backgroundDim", value) }

    var panelEnabled: Boolean
        get() = prefs.getBoolean("panelEnabled", true)
        set(value) = prefs.edit { putBoolean("panelEnabled", value) }

    var pinnedApps: Set<String>
        get() = prefs.getStringSet("pinnedApps", setOf()) ?: setOf()
        set(value) = prefs.edit { putStringSet("pinnedApps", value) }
}
