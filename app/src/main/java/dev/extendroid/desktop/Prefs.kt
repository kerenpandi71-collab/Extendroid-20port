package dev.extendroid.desktop

import android.content.Context
import android.graphics.Rect
import android.os.Build
import android.util.DisplayMetrics
import android.view.WindowManager
import kotlin.math.max
import kotlin.math.min

class Prefs(context: Context) {
    private val sp = context.getSharedPreferences("desktop", Context.MODE_PRIVATE)

    var profile: String
        get() = sp.getString("profile", PROFILE_NATIVE) ?: PROFILE_NATIVE
        set(v) = sp.edit().putString("profile", v).apply()

    var customWidth: Int
        get() = sp.getInt("custom_w", 1920)
        set(v) = sp.edit().putInt("custom_w", v).apply()

    var customHeight: Int
        get() = sp.getInt("custom_h", 1080)
        set(v) = sp.edit().putInt("custom_h", v).apply()

    var dpi: Int
        get() = sp.getInt("dpi", -1)
        set(v) = sp.edit().putInt("dpi", v).apply()

    var homeComponent: String
        get() = sp.getString("home", "") ?: ""
        set(v) = sp.edit().putString("home", v).apply()

    var systemDecorations: Boolean
        get() = sp.getBoolean("decor", true)
        set(v) = sp.edit().putBoolean("decor", v).apply()

    var useOverlay: Boolean
        get() = sp.getBoolean("overlay", Build.VERSION.SDK_INT >= Build.VERSION_CODES.R)
        set(v) = sp.edit().putBoolean("overlay", v).apply()

    var laptopMode: Boolean
        get() = sp.getBoolean("laptop", false)
        set(v) = sp.edit().putBoolean("laptop", v).apply()

    var virtualMouse: Boolean
        get() = sp.getBoolean("vmouse", false)
        set(v) = sp.edit().putBoolean("vmouse", v).apply()

    fun resolution(context: Context): Pair<Int, Int> = when (profile) {
        PROFILE_1080 -> 1920 to 1080
        PROFILE_900 -> 1600 to 900
        PROFILE_720 -> 1280 to 720
        PROFILE_CUSTOM -> even(customWidth.coerceIn(320, 7680)) to even(customHeight.coerceIn(240, 4320))
        else -> nativeLandscape(context)
    }

    fun effectiveDpi(context: Context): Int {
        val d = dpi
        return if (d in 72..800) d else defaultDpi(context)
    }

    companion object {
        const val PROFILE_NATIVE = "native"
        const val PROFILE_1080 = "1080"
        const val PROFILE_900 = "900"
        const val PROFILE_720 = "720"
        const val PROFILE_CUSTOM = "custom"

        private fun even(v: Int) = v - (v % 2)

        fun nativeLandscape(context: Context): Pair<Int, Int> {
            val wm = context.getSystemService(Context.WINDOW_SERVICE) as WindowManager
            val bounds: Rect = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                wm.maximumWindowMetrics.bounds
            } else {
                val dm = DisplayMetrics()
                @Suppress("DEPRECATION")
                wm.defaultDisplay.getRealMetrics(dm)
                Rect(0, 0, dm.widthPixels, dm.heightPixels)
            }
            val w = max(bounds.width(), bounds.height())
            val h = min(bounds.width(), bounds.height())
            return even(w) to even(h)
        }

        fun defaultDpi(context: Context): Int {
            val native = context.resources.displayMetrics.densityDpi
            val v = (native * 0.6f).toInt()
            return (v - v % 10).coerceIn(120, 480)
        }
    }
}
