package dev.extendroid.desktop

import android.annotation.SuppressLint
import android.os.IBinder
import android.view.SurfaceControl
import android.view.SurfaceView
import rikka.shizuku.ShizukuBinderWrapper
import rikka.shizuku.SystemServiceHelper
import kotlin.math.min

/**
 * Mirrors a display into a SurfaceView, like Dextop: IWindowManager.mirrorDisplay
 * (called with shell rights through Shizuku) returns a layer that is reparented
 * under the SurfaceView's SurfaceControl and scaled to fit.
 */
@SuppressLint("PrivateApi", "BlockedPrivateApi")
object DisplayMirror {

    fun attach(
        displayId: Int, host: SurfaceView, contentW: Int, contentH: Int,
        refreshRate: Float = 0f
    ): SurfaceControl? {
        val binder = ShizukuBinderWrapper(SystemServiceHelper.getSystemService("window"))
        val wm = Class.forName("android.view.IWindowManager\$Stub")
            .getMethod("asInterface", IBinder::class.java).invoke(null, binder)
        val layer = SurfaceControl::class.java.getConstructor().newInstance()
        val ok = Class.forName("android.view.IWindowManager")
            .getMethod("mirrorDisplay", Int::class.javaPrimitiveType, SurfaceControl::class.java)
            .invoke(wm, displayId, layer) as Boolean
        if (!ok || !layer.isValid) return null

        val scale = min(host.width.toFloat() / contentW, host.height.toFloat() / contentH)
        val t = SurfaceControl.Transaction()
        t.reparent(layer, host.surfaceControl)
        t.setLayer(layer, 1)
        val tc = SurfaceControl.Transaction::class.java
        val f = Float::class.javaPrimitiveType
        tc.getMethod("setMatrix", SurfaceControl::class.java, f, f, f, f)
            .invoke(t, layer, scale, 0f, 0f, scale)
        try {
            tc.getMethod(
                "setWindowCrop", SurfaceControl::class.java,
                Int::class.javaPrimitiveType, Int::class.javaPrimitiveType
            ).invoke(t, layer, contentW, contentH)
        } catch (_: Throwable) {
        }
        t.setVisibility(layer, true)
        if (refreshRate > 0f && android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.R) {
            // Pin the mirrored stream to the panel's refresh rate so SF does not
            // switch modes or resample mid-game.
            try {
                t.setFrameRate(
                    layer, refreshRate,
                    android.view.Surface.FRAME_RATE_COMPATIBILITY_FIXED_SOURCE
                )
            } catch (_: Throwable) {
            }
        }
        t.apply()
        return layer
    }

    fun release(layer: SurfaceControl?) {
        layer ?: return
        try {
            SurfaceControl.Transaction().reparent(layer, null).apply()
        } catch (_: Throwable) {
        }
        try {
            layer.release()
        } catch (_: Throwable) {
        }
    }
}
