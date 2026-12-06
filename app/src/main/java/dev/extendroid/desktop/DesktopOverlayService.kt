package dev.extendroid.desktop

import android.accessibilityservice.AccessibilityService
import android.content.Context
import android.content.Intent
import android.content.pm.ActivityInfo
import android.graphics.Color
import android.graphics.Matrix
import android.graphics.PixelFormat
import android.hardware.display.DisplayManager
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.view.ContextThemeWrapper
import android.view.Display
import android.view.KeyEvent
import android.view.LayoutInflater
import android.view.MotionEvent
import android.view.Surface
import android.view.SurfaceControl
import android.view.SurfaceHolder
import android.view.View
import android.view.ViewGroup
import android.view.WindowManager
import android.view.accessibility.AccessibilityEvent
import android.widget.TextView
import org.lsposed.hiddenapibypass.HiddenApiBypass

/**
 * Dextop-style desktop, NarYuki's exact mechanism: a fullscreen accessibility
 * overlay is added first, then the system creates an overlay display
 * (Settings.Global.overlay_display_devices) whose frames are mirrored into the
 * host SurfaceView. The system's own "Overlay #N" mini window stays hidden
 * underneath the accessibility overlay. If the firmware refuses to create the
 * overlay display, the service falls back to a trusted virtual display owned by
 * the Shizuku desktop service, which never shows a system window at all.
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
    private var surfaceView: DesktopSurfaceView? = null
    private var status: TextView? = null
    private var layer: SurfaceControl? = null
    private var displayId = -1
    private var legacyDisplay = false
    private var creating = false
    private var lastSurface: Surface? = null
    private var bbDeck: BbDeck? = null
    private var mouse: VirtualMouse? = null
    private var gestures: TouchpadGestures? = null
    private var cursorView: CursorView? = null
    private var mouseMode = false
    private var bbMode = false
    private var bbAreaH = 0
    private var perfSaved: Array<String?>? = null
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
        bbMode = prefs.bbMode
        val res = prefs.resolution(this)
        val portrait = resources.configuration.orientation ==
                android.content.res.Configuration.ORIENTATION_PORTRAIT
        if (bbMode) {
            // BB mode: the screen takes the top ~47% of the phone, inside an 8dp
            // bezel, and the display resolution follows that exact shape.
            val wm = getSystemService(WINDOW_SERVICE) as WindowManager
            val b = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) wm.maximumWindowMetrics.bounds
            else android.graphics.Rect(0, 0, resources.displayMetrics.widthPixels, resources.displayMetrics.heightPixels)
            val margin = (8 * resources.displayMetrics.density).toInt()
            val areaW = b.width() - 2 * margin
            bbAreaH = (b.height() * 0.47f).toInt()
            val screenH = bbAreaH - 2 * margin
            val baseW = res.first.coerceIn(960, 1600)
            dw = baseW - baseW % 2
            val h = (dw.toLong() * screenH / areaW.coerceAtLeast(1)).toInt()
            dh = h - h % 2
        } else {
            // Portrait phones get a portrait virtual display so the desktop fills the screen.
            dw = if (portrait) res.second else res.first
            dh = if (portrait) res.first else res.second
        }
        dpi = prefs.effectiveDpi(this)

        val ctx = ContextThemeWrapper(this, R.style.Theme_ExtendroidDesktop_Desktop)
        val v = LayoutInflater.from(ctx).inflate(R.layout.activity_desktop, null)
        val sv = v.findViewById<DesktopSurfaceView>(R.id.desktopSurface)
        status = v.findViewById(R.id.desktopStatus)
        v.findViewById<View>(R.id.btnApps).visibility = View.GONE
        val items = v.findViewById<View>(R.id.toolbarItems)
        v.findViewById<View>(R.id.btnCollapse).setOnClickListener {
            items.visibility = if (items.visibility == View.VISIBLE) View.GONE else View.VISIBLE
        }
        v.findViewById<View>(R.id.btnBack).setOnClickListener { tapKey(KeyEvent.KEYCODE_BACK) }
        v.findViewById<View>(R.id.btnHome).setOnClickListener { goHome(prefs.homeComponent) }
        v.findViewById<View>(R.id.btnExit).setOnClickListener { stopDesktop() }

        sv.setDisplaySize(dw, dh)
        // The mirrored display content is fully opaque; an opaque surface lets
        // SurfaceFlinger skip per-frame blending, which costs frames in games.
        sv.holder.setFormat(PixelFormat.OPAQUE)
        sv.holder.addCallback(this)
        surfaceView = sv
        setupMouse(v, sv, prefs)
        setupBb(v, sv, prefs)
        sv.onInput = { ev ->
            val g = gestures
            if (mouseMode && g != null && ev.isFromSource(android.view.InputDevice.SOURCE_TOUCHSCREEN)) {
                g.onTouch(ev, sv)
            } else forwardMotion(ev)
        }
        applyPerfProfile()

        // Dextop's exact host-window recipe: TRANSLUCENT format over a black
        // background plus zero inset fitting, so the window always covers the
        // full screen (and the system's overlay window under it) on OEM ROMs.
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
            // Opaque window: lets SurfaceFlinger/HWC treat the host as a solid
            // layer, skip compositing the hidden Overlay #N window under it and
            // promote the mirror stack to hardware overlay planes.
            PixelFormat.OPAQUE
        )
        lp.screenOrientation = ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            lp.fitInsetsTypes = 0
            lp.setFitInsetsIgnoringVisibility(true)
            lp.layoutInDisplayCutoutMode = WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_ALWAYS
        } else {
            lp.layoutInDisplayCutoutMode = WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES
        }
        hostWindowParams = lp
        (getSystemService(WINDOW_SERVICE) as WindowManager).addView(v, lp)
        root = v
    }

    /**
     * Re-add the accessibility host after Android creates its TYPE_OVERLAY window.
     * This moves the host to the top of the accessibility-overlay window order on
     * ROMs that otherwise leave the newly-created mini display window visible.
     */
    private fun bringHostToFront() {
        val host = root ?: return
        val params = hostWindowParams ?: return
        val wm = getSystemService(WINDOW_SERVICE) as WindowManager
        try {
            wm.removeViewImmediate(host)
        } catch (_: Throwable) {
        }
        try {
            wm.addView(host, params)
        } catch (_: Throwable) {
            // If the view was already attached, keep the existing host alive.
        }
    }

    fun stopDesktop() {
        DisplayMirror.release(layer)
        layer = null
        root?.let {
            try {
                (getSystemService(WINDOW_SERVICE) as WindowManager).removeView(it)
            } catch (_: Throwable) {
            }
        }
        root = null
        hostWindowParams = null
        surfaceView = null
        mouse?.releaseAll()
        bbDeck = null
        mouse = null
        gestures = null
        cursorView = null
        val hadDisplay = displayId >= 0
        val goneId = displayId
        val legacy = legacyDisplay
        displayId = -1
        legacyDisplay = false
        creating = false
        DesktopSession.overlayDisplayId = -1
        restorePerfProfile()
        val s = Privileged.service
        if (hadDisplay && s != null) Thread {
            try {
                if (legacy) {
                    // Evacuate tasks and window decorations before the overlay
                    // display disappears, otherwise WM Shell relayouts a caption
                    // for a task whose display is already gone (SystemUI NPE on
                    // the wmshell thread).
                    try {
                        s.evacuateDisplay(goneId)
                    } catch (_: Throwable) {
                    }
                    s.exec("settings delete global overlay_display_devices")
                } else s.releaseDisplay()
            } catch (_: Throwable) {
            }
        }.start()
    }

    // ------------------------------------------------------------ perf profile

    private fun readSetting(s: IDesktopService, table: String, key: String): String? {
        return try {
            s.exec("settings get $table $key")?.trim()
        } catch (_: Throwable) {
            null
        }
    }

    private fun writeSetting(s: IDesktopService, table: String, key: String, value: String?) {
        try {
            if (value.isNullOrEmpty() || value == "null")
                s.exec("settings delete $table $key")
            else
                s.exec("settings put $table $key $value")
        } catch (_: Throwable) {
        }
    }

    /**
     * Gaming profile for the session: zero animations, so the WM path never
     * spends composition time on window transitions. Panel refresh is left to
     * the system: forcing the highest mode overheats mid-range panels and the
     * resulting thermal throttle costs more frames than it saves. Previous
     * values are restored on stop.
     */
    private fun applyPerfProfile() {
        val s = Privileged.service ?: return
        if (perfSaved != null) return
        Thread {
            try {
                val saved = arrayOf(
                    readSetting(s, "global", "window_animation_scale"),
                    readSetting(s, "global", "transition_animation_scale"),
                    readSetting(s, "global", "animator_duration_scale")
                )
                perfSaved = saved
                s.exec("settings put global window_animation_scale 0")
                s.exec("settings put global transition_animation_scale 0")
                s.exec("settings put global animator_duration_scale 0")
            } catch (_: Throwable) {
            }
        }.start()
    }

    private fun restorePerfProfile() {
        val saved = perfSaved ?: return
        perfSaved = null
        val s = Privileged.service ?: return
        Thread {
            try {
                writeSetting(s, "global", "window_animation_scale", saved[0])
                writeSetting(s, "global", "transition_animation_scale", saved[1])
                writeSetting(s, "global", "animator_duration_scale", saved[2])
            } catch (_: Throwable) {
            }
        }.start()
    }

    private fun setupMouse(host: View, sv: DesktopSurfaceView, prefs: Prefs) {
        val area = host.findViewById<ViewGroup>(R.id.desktopArea)
        val cv = CursorView(host.context)
        cv.target = sv
        // Above the surface, below the status text and toolbar.
        area.addView(cv, 1, ViewGroup.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT
        ))
        val m = VirtualMouse({ ev -> sendMotion(ev) }, cv)
        m.setDisplaySize(dw, dh)
        mouse = m
        cursorView = cv
        // Pointer speed scales with how much bigger the display is than the finger area.
        gestures = TouchpadGestures(m) {
            val w = surfaceView?.width?.takeIf { it > 0 } ?: 1000
            (dw.toFloat() / w).coerceIn(0.8f, 4f) * 1.2f
        }
        sv.addOnLayoutChangeListener { _, _, _, _, _, _, _, _, _ -> cv.invalidate() }
        val btn = host.findViewById<android.widget.ImageButton>(R.id.btnMouse)
        btn.visibility = View.VISIBLE
        btn.setOnClickListener { setMouseMode(!mouseMode, btn) }
        setMouseMode(prefs.virtualMouse, btn)
    }

    private fun setMouseMode(on: Boolean, btn: View) {
        if (!on) mouse?.releaseAll()
        mouseMode = on
        // In BB mode the cursor stays visible: the deck's touchpad drives it.
        cursorView?.visibility = if (on || bbMode) View.VISIBLE else View.GONE
        btn.alpha = if (on) 1f else 0.45f
    }

    private fun setupBb(host: View, sv: DesktopSurfaceView, prefs: Prefs) {
        val kbButton = host.findViewById<View>(R.id.btnKeyboard)
        val container = host.findViewById<ViewGroup>(R.id.bbDeck)
        val area = host.findViewById<ViewGroup>(R.id.desktopArea)
        val g = gestures
        if (!prefs.bbMode || g == null) {
            kbButton.visibility = View.GONE
            return
        }
        val m = (8 * resources.displayMetrics.density).toInt()
        area.setBackgroundColor(BbDeck.BG)
        area.setPadding(m, m, m, m)
        val bezel = BezelView(host.context)
        bezel.target = sv
        area.addView(bezel, 2, ViewGroup.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT
        ))
        sv.addOnLayoutChangeListener { _, _, _, _, _, _, _, _, _ -> bezel.invalidate() }
        val deck = BbDeck(host.context, { ev -> sendKeys(listOf(ev)) }, g)
        container.addView(deck, ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT)
        bbDeck = deck
        fun apply(show: Boolean) {
            container.visibility = if (show) View.VISIBLE else View.GONE
            area.layoutParams = (area.layoutParams as android.widget.LinearLayout.LayoutParams).apply {
                if (show) { height = bbAreaH; weight = 0f }
                else { height = 0; weight = 1f }
            }
        }
        apply(true)
        kbButton.visibility = View.VISIBLE
        kbButton.setOnClickListener { apply(container.visibility != View.VISIBLE) }
    }

    private fun sendKeys(events: List<KeyEvent>) {
        val s = Privileged.service ?: return
        val id = displayId
        if (id < 0) return
        for (ev in events) {
            try {
                s.injectKey(KeyEvent(ev), id)
            } catch (_: Throwable) {
            }
        }
    }

    private fun sendMotion(ev: MotionEvent) {
        val s = Privileged.service
        val id = displayId
        try {
            if (s != null && id >= 0) s.injectMotion(ev, id)
        } catch (_: Throwable) {
        } finally {
            ev.recycle()
        }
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

    /**
     * Fallback: creates the desktop as a trusted virtual display owned by the Shizuku
     * desktop service. Unlike the overlay route, no system mirror window is created
     * on the phone, so there is nothing to hide.
     */
    private fun createDesktopDisplay(surface: Surface) {
        val prefs = Prefs(this)
        val ok = Privileged.withService { s ->
            Thread {
                var id = -1
                var error = ""
                try {
                    id = s.createDisplay(
                        getString(R.string.display_name), dw, dh, dpi, surface, prefs.systemDecorations
                    )
                    if (id < 0) error = s.lastError()
                } catch (t: Throwable) {
                    error = t.toString()
                }
                main.post {
                    if (root == null) return@post
                    if (id < 0) {
                        creating = false
                        status?.text = getString(R.string.overlay_failed) + "\n" + error
                        return@post
                    }
                    creating = false
                    displayId = id
                    DesktopSession.overlayDisplayId = id
                    status?.visibility = View.GONE
                    Thread {
                        SystemClock.sleep(900)
                        try {
                            s.startHome(id, prefs.homeComponent)
                        } catch (_: Throwable) {
                        }
                    }.start()
                }
            }.start()
        }
        if (!ok) status?.setText(R.string.shizuku_needed)
    }

    /**
     * Dextop's route: the system creates an overlay display
     * (Settings.Global.overlay_display_devices), it is mirrored into a SurfaceView, and
     * the system's own "Overlay #N" window is hidden behind this accessibility host.
     */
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
                        // The firmware refused the overlay display; retry with a
                        // direct trusted virtual display, which shows no system window.
                        val surface = lastSurface
                        if (surface != null && surface.isValid) {
                            createDesktopDisplay(surface)
                        } else {
                            creating = false
                            status?.text = getString(R.string.overlay_failed) + "\n" + error
                        }
                        return@post
                    }
                    creating = false
                    legacyDisplay = true
                    displayId = id
                    DesktopSession.overlayDisplayId = id
                    // The system creates its mini-window after the overlay display
                    // setting is applied. Re-add our Accessibility Overlay afterwards
                    // so it is the topmost accessibility window on affected ROMs.
                    main.postDelayed({
                        if (root != null && displayId == id) {
                            bringHostToFront()
                            attachMirror()
                        }
                    }, 250)
                    main.postDelayed({
                        if (root != null && displayId == id) {
                            bringHostToFront()
                        }
                    }, 900)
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
            // The mirror's content rate is the overlay display's rate (usually
            // 60); the hint lets the panel drop to a matching mode instead of
            // compositing at max Hz.
            val refresh = try {
                val dm = getSystemService(DISPLAY_SERVICE) as DisplayManager
                dm.getDisplay(displayId)?.refreshRate
                    ?: dm.getDisplay(Display.DEFAULT_DISPLAY).refreshRate
            } catch (_: Throwable) {
                0f
            }
            layer = DisplayMirror.attach(displayId, sv, dw, dh, refresh)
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
        if (!holder.surface.isValid) return
        lastSurface = holder.surface
        if (displayId < 0) {
            if (!creating) {
                creating = true
                val prefs = Prefs(this)
                createOverlayDisplay(prefs.systemDecorations, prefs.homeComponent)
            }
            return
        }
        if (legacyDisplay) {
            attachMirror()
            return
        }
        val s = Privileged.service ?: return
        Thread {
            try {
                s.setSurface(holder.surface)
            } catch (_: Throwable) {
            }
        }.start()
    }

    override fun surfaceDestroyed(holder: SurfaceHolder) {
        DisplayMirror.release(layer)
        layer = null
        if (!legacyDisplay && displayId >= 0) {
            try {
                Privileged.service?.setSurface(null)
            } catch (_: Throwable) {
            }
        }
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
