package dev.extendroid.desktop

import android.accessibilityservice.AccessibilityService
import android.content.Context
import android.content.pm.ActivityInfo
import android.graphics.Color
import android.graphics.Matrix
import android.graphics.PixelFormat
import android.graphics.Point
import android.hardware.display.DisplayManager
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.view.ContextThemeWrapper
import android.view.KeyEvent
import android.view.LayoutInflater
import android.view.MotionEvent
import android.view.SurfaceControl
import android.view.SurfaceControlViewHost
import android.view.SurfaceHolder
import android.view.View
import android.view.WindowManager
import android.view.accessibility.AccessibilityEvent
import android.widget.TextView
import org.lsposed.hiddenapibypass.HiddenApiBypass

/**
 * Dextop-style desktop: the system creates an overlay display
 * (Settings.Global.overlay_display_devices), it is mirrored into a SurfaceView, and
 * that SurfaceView lives in a full-screen accessibility overlay that sits above
 * (and so hides) the system's own "Overlay #1" window.
 */
class DesktopOverlayService : AccessibilityService(), SurfaceHolder.Callback {

    companion object {
        @Volatile
        var instance: DesktopOverlayService? = null
            private set

        fun enableCommand(context: Context): String {
            val comp = "${context.packageName}/${DesktopOverlayService::class.java.name}"
            return "cur=\$(settings get secure enabled_accessibility_services); " +
                    "case \"\$cur\" in *\"$comp\"*) ;; " +
                    "null|\"\") settings put secure enabled_accessibility_services $comp ;; " +
                    "*) settings put secure enabled_accessibility_services \"\$cur:$comp\" ;; esac; " +
                    "settings put secure accessibility_enabled 1"
        }
    }

    private val main = Handler(Looper.getMainLooper())
    private var root: View? = null
    private var hostWindowParams: WindowManager.LayoutParams? = null
    private data class HostedAccessibilityOverlay(
        val host: SurfaceControlViewHost,
        val surface: SurfaceControlViewHost.SurfacePackage,
        var placed: Boolean = false
    )
    private var hostedOverlay: HostedAccessibilityOverlay? = null
    private val attachHandler = Handler(Looper.getMainLooper())
    private val attachWithResult by lazy {
        AccessibilityService::class.java.methods.firstOrNull {
            it.name == "attachAccessibilityOverlayToDisplay" && it.parameterTypes.size == 4
        }
    }
    private var surfaceView: DesktopSurfaceView? = null
    private var status: TextView? = null
    private var layer: SurfaceControl? = null
    private var displayId = -1
    private var dw = 1920
    private var dh = 1080
    private var dpi = 240
    private val matrix = Matrix()

    override fun onServiceConnected() {
        super.onServiceConnected()
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            try {
                HiddenApiBypass.addHiddenApiExemptions("L")
            } catch (_: Throwable) {
            }
        }
        instance = this
    }

    override fun onAccessibilityEvent(event: AccessibilityEvent?) {}
    override fun onInterrupt() {}

    override fun onDestroy() {
        stopDesktop()
        instance = null
        super.onDestroy()
    }

    fun isShowing() = root != null

    // -------------------------------------------------------------- window

    fun showDesktop() {
        if (root != null) return
        val prefs = Prefs(this)
        val res = prefs.resolution(this)
        dw = res.first
        dh = res.second
        dpi = prefs.effectiveDpi(this)

        val ctx = ContextThemeWrapper(this, R.style.Theme_ExtendroidDesktop_Desktop)
        val v = LayoutInflater.from(ctx).inflate(R.layout.activity_desktop, null)
        val sv = v.findViewById<DesktopSurfaceView>(R.id.desktopSurface)
        status = v.findViewById(R.id.desktopStatus)
        v.findViewById<View>(R.id.btnApps).visibility = View.GONE
        v.findViewById<View>(R.id.btnKeyboard).visibility = View.GONE
        val items = v.findViewById<View>(R.id.toolbarItems)
        v.findViewById<View>(R.id.btnCollapse).setOnClickListener {
            items.visibility = if (items.visibility == View.VISIBLE) View.GONE else View.VISIBLE
        }
        v.findViewById<View>(R.id.btnBack).setOnClickListener { tapKey(KeyEvent.KEYCODE_BACK) }
        v.findViewById<View>(R.id.btnHome).setOnClickListener { goHome(prefs.homeComponent) }
        v.findViewById<View>(R.id.btnExit).setOnClickListener { stopDesktop() }

        sv.setDisplaySize(dw, dh)
        sv.holder.addCallback(this)
        sv.onInput = { forwardMotion(it) }
        surfaceView = sv

        val lp = WindowManager.LayoutParams(
            WindowManager.LayoutParams.MATCH_PARENT,
            WindowManager.LayoutParams.MATCH_PARENT,
            WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY,
            WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN or
                    WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS or
                    WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                    WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL or
                    WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON or
                    WindowManager.LayoutParams.FLAG_HARDWARE_ACCELERATED,
            PixelFormat.OPAQUE
        )
        lp.screenOrientation = ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE
        lp.layoutInDisplayCutoutMode = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R)
            WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_ALWAYS
        else WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES
        root = v
        if (Build.VERSION.SDK_INT >= 34) {
            // Use the same display-level Accessibility Overlay container as Dextop.
            // WindowManager.addView(TYPE_ACCESSIBILITY_OVERLAY) can remain below
            // Android's OverlayDisplayWindow/system-decoration layer on some ROMs.
            attachToAccessibilityDisplay(v)
        } else {
            hostWindowParams = lp
            (getSystemService(WINDOW_SERVICE) as WindowManager).addView(v, lp)
        }
        createOverlayDisplay(prefs.systemDecorations, prefs.homeComponent)
    }

    /**
     * Attach the host SurfacePackage to Android's dedicated accessibility-overlay
     * container on the built-in display. This container is above system decorations,
     * unlike a normal WindowManager TYPE_ACCESSIBILITY_OVERLAY window on some ROMs.
     */
    private fun attachToAccessibilityDisplay(view: View) {
        val dm = getSystemService(DisplayManager::class.java)
        val display = dm.getDisplay(android.view.Display.DEFAULT_DISPLAY) ?: run {
            status?.text = "Built-in display unavailable"
            return
        }
        val size = Point()
        display.getRealSize(size)
        val width = size.x.coerceAtLeast(1)
        val height = size.y.coerceAtLeast(1)
        val host = SurfaceControlViewHost(this, display, android.os.Binder())
        try {
            host.setView(view, width, height)
            val surface = requireNotNull(host.surfacePackage) { "Accessibility host surface unavailable" }
            val overlay = HostedAccessibilityOverlay(host, surface)
            hostedOverlay = overlay
            attachHostedOverlay(overlay, 0)
        } catch (failure: Throwable) {
            hostedOverlay = null
            runCatching { host.release() }
            status?.text = "Accessibility overlay attach failed: ${failure.message}"
        }
    }

    private fun attachHostedOverlay(overlay: HostedAccessibilityOverlay, attempt: Int) {
        if (hostedOverlay !== overlay || overlay.placed || !overlay.surface.surfaceControl.isValid) return
        val answered = java.util.concurrent.atomic.AtomicBoolean(false)

        fun finish(result: Int?) {
            if (!answered.compareAndSet(false, true) || hostedOverlay !== overlay) return
            if (result == 0) {
                overlay.placed = true
                root?.invalidate()
                return
            }
            if (attempt < 7) {
                attachHandler.postDelayed(
                    { attachHostedOverlay(overlay, attempt + 1) },
                    (50L shl attempt).coerceAtMost(1_000L)
                )
            } else if (result != null) {
                status?.text = "Accessibility overlay attach rejected: $result"
            }
        }

        try {
            val callbackMethod = attachWithResult
            if (callbackMethod != null) {
                callbackMethod.invoke(
                    this,
                    android.view.Display.DEFAULT_DISPLAY,
                    overlay.surface.surfaceControl,
                    java.util.concurrent.Executor { attachHandler.post(it) },
                    java.util.function.IntConsumer { result -> finish(result) }
                )
                attachHandler.postDelayed({ finish(null) }, 750L)
            } else {
                val attachMethod = AccessibilityService::class.java.getMethod(
                    "attachAccessibilityOverlayToDisplay",
                    Int::class.javaPrimitiveType,
                    SurfaceControl::class.java
                )
                attachMethod.invoke(this, android.view.Display.DEFAULT_DISPLAY, overlay.surface.surfaceControl)
                val transaction = SurfaceControl.Transaction()
                transaction.setLayer(overlay.surface.surfaceControl, 1)
                    .setPosition(overlay.surface.surfaceControl, 0f, 0f)
                    .setVisibility(overlay.surface.surfaceControl, true)
                transaction.apply()
                finish(0)
            }
        } catch (failure: Throwable) {
            finish(1)
            if (attempt >= 7) {
                status?.text = "Accessibility overlay attach failed: ${failure.cause?.message ?: failure.message}"
            }
        }
    }

    private fun bringHostToFront() {
        val hosted = hostedOverlay
        if (hosted != null) {
            if (!hosted.placed) attachHostedOverlay(hosted, 0)
            else {
                runCatching {
                    val transaction = SurfaceControl.Transaction()
                    transaction.setLayer(hosted.surface.surfaceControl, 1).apply()
                }
            }
            return
        }
        val host = root ?: return
        val params = hostWindowParams ?: return
        val wm = getSystemService(WINDOW_SERVICE) as WindowManager
        runCatching { wm.removeViewImmediate(host) }
        runCatching { wm.addView(host, params) }
    }

    fun stopDesktop() {
        DisplayMirror.release(layer)
        layer = null
        hostedOverlay?.let { overlay ->
            runCatching {
                val transaction = SurfaceControl.Transaction()
                transaction.reparent(overlay.surface.surfaceControl, null).apply()
            }
            runCatching { overlay.host.release() }
            runCatching { overlay.surface.release() }
        }
        hostedOverlay = null
        if (hostWindowParams != null) {
            root?.let {
                runCatching { (getSystemService(WINDOW_SERVICE) as WindowManager).removeViewImmediate(it) }
            }
        }
        root = null
        hostWindowParams = null
        surfaceView = null
        val hadDisplay = displayId >= 0
        displayId = -1
        DesktopSession.overlayDisplayId = -1
        val s = Privileged.service
        if (hadDisplay && s != null) Thread {
            try {
                s.exec("settings delete global overlay_display_devices")
            } catch (_: Throwable) {
            }
        }.start()
    }

    // ------------------------------------------------------------- display

    private fun overlayIds(): Set<Int> {
        val dm = getSystemService(DISPLAY_SERVICE) as DisplayManager
        return dm.displays.filter {
            try {
                it.javaClass.getMethod("getType").invoke(it) as Int == 4 // TYPE_OVERLAY
            } catch (_: Throwable) {
                false
            }
        }.map { it.displayId }.toSet()
    }

    private fun createOverlayDisplay(decorations: Boolean, home: String) {
        val ok = Privileged.withService { s ->
            Thread {
                var id = -1
                var error = ""
                try {
                    // Clear any previous request first, otherwise the same spec is ignored.
                    s.exec("settings delete global overlay_display_devices")
                    for (i in 0 until 30) {
                        if (overlayIds().isEmpty()) break
                        SystemClock.sleep(100)
                    }
                    val before = overlayIds()
                    val flags = if (decorations) ",should_show_system_decorations" else ""
                    s.exec("settings put global overlay_display_devices '${dw}x${dh}/${dpi}$flags'")
                    for (i in 0 until 60) {
                        val created = overlayIds() - before
                        if (created.isNotEmpty()) {
                            id = created.first(); break
                        }
                        SystemClock.sleep(100)
                    }
                } catch (t: Throwable) {
                    error = t.toString()
                }
                main.post {
                    if (root == null) return@post
                    if (id < 0) {
                        status?.text = getString(R.string.overlay_failed) + "\n" + error
                        return@post
                    }
                    displayId = id
                    DesktopSession.overlayDisplayId = id
                    // The system creates its mini-window after the overlay display
                    // setting is applied. Re-add our Accessibility Overlay afterwards
                    // so it is the topmost accessibility window on affected ROMs.
                    main.postDelayed({
                        if (root != null && displayId == id) {
                            bringHostToFront()
                        }
                    }, 250)
                }
                if (id >= 0) {
                    s.exec("wm set-display-ime-policy $id local")
                    SystemClock.sleep(900)
                    s.startHome(id, home)
                }
            }.start()
        }
        if (!ok) status?.setText(R.string.shizuku_needed)
    }

    private fun attachMirror() {
        val sv = surfaceView ?: return
        if (displayId < 0 || !sv.holder.surface.isValid || sv.width == 0) return
        DisplayMirror.release(layer)
        layer = null
        try {
            layer = DisplayMirror.attach(displayId, sv, dw, dh)
            if (layer == null) status?.setText(R.string.mirror_failed)
            else status?.visibility = View.GONE
        } catch (t: Throwable) {
            status?.text = getString(R.string.mirror_failed) + "\n" + (t.cause ?: t)
        }
    }

    override fun surfaceCreated(holder: SurfaceHolder) {
        try {
            val c = holder.lockCanvas()
            c?.drawColor(Color.BLACK)
            if (c != null) holder.unlockCanvasAndPost(c)
        } catch (_: Throwable) {
        }
    }

    override fun surfaceChanged(holder: SurfaceHolder, format: Int, width: Int, height: Int) {
        attachMirror()
    }

    override fun surfaceDestroyed(holder: SurfaceHolder) {
        DisplayMirror.release(layer)
        layer = null
    }

    // --------------------------------------------------------------- input

    private fun forwardMotion(ev: MotionEvent) {
        val sv = surfaceView ?: return
        val s = Privileged.service ?: return
        if (displayId < 0 || sv.width == 0 || sv.height == 0) return
        matrix.setScale(dw.toFloat() / sv.width, dh.toFloat() / sv.height)
        val copy = MotionEvent.obtain(ev)
        copy.transform(matrix)
        try {
            s.injectMotion(copy, displayId)
        } catch (_: Throwable) {
        }
        copy.recycle()
    }

    private fun forwardKey(ev: KeyEvent) {
        val s = Privileged.service ?: return
        if (displayId < 0) return
        try {
            s.injectKey(KeyEvent(ev), displayId)
        } catch (_: Throwable) {
        }
    }

    private fun tapKey(code: Int) {
        val now = SystemClock.uptimeMillis()
        forwardKey(KeyEvent(now, now, KeyEvent.ACTION_DOWN, code, 0))
        forwardKey(KeyEvent(now, now, KeyEvent.ACTION_UP, code, 0))
    }

    private fun goHome(home: String) {
        val s = Privileged.service ?: return
        val id = displayId
        if (id < 0) return
        Thread {
            try {
                s.startHome(id, home)
            } catch (_: Throwable) {
            }
        }.start()
    }

    override fun onKeyEvent(event: KeyEvent): Boolean {
        if (root == null || displayId < 0) return false
        when (event.keyCode) {
            KeyEvent.KEYCODE_VOLUME_UP, KeyEvent.KEYCODE_VOLUME_DOWN,
            KeyEvent.KEYCODE_VOLUME_MUTE, KeyEvent.KEYCODE_POWER -> return false
        }
        forwardKey(event)
        return true
    }
}
