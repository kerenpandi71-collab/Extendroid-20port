package dev.extendroid.desktop

import android.graphics.Matrix
import android.os.Build
import android.os.Bundle
import android.os.SystemClock
import android.view.KeyEvent
import android.view.MotionEvent
import android.view.SurfaceHolder
import android.view.View
import android.view.WindowManager
import android.view.inputmethod.InputMethodManager
import android.widget.TextView
import android.widget.Toast
import androidx.activity.OnBackPressedCallback
import androidx.appcompat.app.AppCompatActivity
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import com.google.android.material.dialog.MaterialAlertDialogBuilder

/**
 * Shows the virtual desktop full screen. The system's own secondary-display launcher
 * runs on that display; this screen only draws it and forwards touch, mouse and keys.
 */
class DesktopActivity : AppCompatActivity(), SurfaceHolder.Callback {

    private lateinit var surfaceView: DesktopSurfaceView
    private lateinit var keyView: KeyForwardView
    private lateinit var toolbar: View
    private lateinit var toolbarItems: View
    private lateinit var status: TextView
    private lateinit var prefs: Prefs

    private var dw = 1920
    private var dh = 1080
    private var dpi = 240
    private var keyboardShown = false
    private val matrix = Matrix()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            window.attributes.layoutInDisplayCutoutMode =
                WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_ALWAYS
        } else {
            window.attributes.layoutInDisplayCutoutMode =
                WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES
        }
        WindowCompat.setDecorFitsSystemWindows(window, false)
        setContentView(R.layout.activity_desktop)
        hideSystemBars()

        prefs = Prefs(this)
        val res = prefs.resolution(this)
        dw = res.first
        dh = res.second
        dpi = prefs.effectiveDpi(this)

        surfaceView = findViewById(R.id.desktopSurface)
        keyView = findViewById(R.id.keyForward)
        toolbar = findViewById(R.id.toolbar)
        toolbarItems = findViewById(R.id.toolbarItems)
        status = findViewById(R.id.desktopStatus)

        surfaceView.setDisplaySize(dw, dh)
        surfaceView.holder.setFixedSize(dw, dh)
        surfaceView.holder.addCallback(this)
        surfaceView.onInput = { forwardMotion(it) }
        keyView.onKey = { forwardKey(it) }

        findViewById<View>(R.id.btnBack).setOnClickListener { tapKey(KeyEvent.KEYCODE_BACK) }
        findViewById<View>(R.id.btnHome).setOnClickListener { goHome() }
        findViewById<View>(R.id.btnApps).setOnClickListener { pickApp() }
        findViewById<View>(R.id.btnKeyboard).setOnClickListener { toggleKeyboard() }
        findViewById<View>(R.id.btnExit).setOnClickListener { confirmExit() }
        findViewById<View>(R.id.btnCollapse).setOnClickListener {
            toolbarItems.visibility =
                if (toolbarItems.visibility == View.VISIBLE) View.GONE else View.VISIBLE
        }

        DexTaskbar.wire(
            window.decorView, this,
            { goHome() }, { tapKey(KeyEvent.KEYCODE_BACK) }, { launchOnDesktop(it) }
        )

        onBackPressedDispatcher.addCallback(this, object : OnBackPressedCallback(true) {
            override fun handleOnBackPressed() {
                tapKey(KeyEvent.KEYCODE_BACK)
            }
        })
    }

    override fun onWindowFocusChanged(hasFocus: Boolean) {
        super.onWindowFocusChanged(hasFocus)
        if (hasFocus) hideSystemBars()
    }

    private fun hideSystemBars() {
        val c = WindowInsetsControllerCompat(window, window.decorView)
        c.hide(WindowInsetsCompat.Type.systemBars())
        c.systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
    }

    // ------------------------------------------------------------- surface

    override fun surfaceCreated(holder: SurfaceHolder) {
        status.text = getString(R.string.connecting)
        status.visibility = View.VISIBLE
        val ok = Privileged.withService { s -> attach(s, holder) }
        if (!ok) {
            Toast.makeText(this, R.string.shizuku_needed, Toast.LENGTH_LONG).show()
            finish()
        }
    }

    private fun attach(s: IDesktopService, holder: SurfaceHolder) {
        if (isFinishing || !holder.surface.isValid) return
        try {
            val existing = s.displayId
            val id = s.createDisplay(
                getString(R.string.display_name), dw, dh, dpi, holder.surface, prefs.systemDecorations
            )
            if (id < 0) {
                showError(s.lastError())
                return
            }
            DesktopSession.displayId = id
            status.visibility = View.GONE
            if (existing < 0) {
                // The system usually opens the secondary launcher by itself on a display
                // with system decorations; this makes sure it is there.
                Thread {
                    SystemClock.sleep(900)
                    try {
                        s.startHome(id, prefs.homeComponent)
                    } catch (_: Throwable) {
                    }
                }.start()
            }
        } catch (t: Throwable) {
            showError(t.toString())
        }
    }

    override fun surfaceChanged(holder: SurfaceHolder, format: Int, width: Int, height: Int) {}

    override fun surfaceDestroyed(holder: SurfaceHolder) {
        // Keep the display (and the apps on it) alive while this screen is hidden.
        try {
            Privileged.service?.setSurface(null)
        } catch (_: Throwable) {
        }
    }

    private fun showError(detail: String) {
        status.visibility = View.GONE
        MaterialAlertDialogBuilder(this)
            .setTitle(R.string.display_failed)
            .setMessage(getString(R.string.display_failed_body) + "\n\n" + detail)
            .setPositiveButton(android.R.string.ok) { _, _ -> finish() }
            .setCancelable(false)
            .show()
    }

    // --------------------------------------------------------------- input

    private fun forwardMotion(ev: MotionEvent) {
        val id = DesktopSession.displayId
        val s = Privileged.service ?: return
        if (id < 0 || surfaceView.width == 0 || surfaceView.height == 0) return
        matrix.setScale(dw.toFloat() / surfaceView.width, dh.toFloat() / surfaceView.height)
        val copy = MotionEvent.obtain(ev)
        copy.transform(matrix)
        try {
            s.injectMotion(copy, id)
        } catch (_: Throwable) {
        }
        copy.recycle()
    }

    private fun forwardKey(ev: KeyEvent) {
        val id = DesktopSession.displayId
        val s = Privileged.service ?: return
        if (id < 0) return
        try {
            s.injectKey(KeyEvent(ev), id)
        } catch (_: Throwable) {
        }
    }

    private fun tapKey(code: Int) {
        val now = SystemClock.uptimeMillis()
        forwardKey(KeyEvent(now, now, KeyEvent.ACTION_DOWN, code, 0))
        forwardKey(KeyEvent(now, now, KeyEvent.ACTION_UP, code, 0))
    }

    override fun dispatchKeyEvent(event: KeyEvent): Boolean {
        when (event.keyCode) {
            KeyEvent.KEYCODE_BACK,
            KeyEvent.KEYCODE_VOLUME_UP,
            KeyEvent.KEYCODE_VOLUME_DOWN,
            KeyEvent.KEYCODE_VOLUME_MUTE,
            KeyEvent.KEYCODE_POWER -> return super.dispatchKeyEvent(event)
        }
        if (DesktopSession.displayId >= 0) {
            forwardKey(event)
            return true
        }
        return super.dispatchKeyEvent(event)
    }

    // ------------------------------------------------------------- toolbar

    private fun goHome() {
        val id = DesktopSession.displayId
        val s = Privileged.service ?: return
        if (id < 0) return
        Thread {
            try {
                s.startHome(id, prefs.homeComponent)
            } catch (_: Throwable) {
            }
        }.start()
    }

    private fun launchOnDesktop(ri: android.content.pm.ResolveInfo) {
        val s = Privileged.service ?: return
        val id = DesktopSession.displayId
        if (id < 0) return
        val comp = android.content.ComponentName(ri.activityInfo.packageName, ri.activityInfo.name)
            .flattenToString()
        Thread {
            try {
                s.launchApp(comp, id)
            } catch (_: Throwable) {
            }
        }.start()
    }

    private fun pickApp() {
        val id = DesktopSession.displayId
        val s = Privileged.service ?: return
        if (id < 0) return
        AppPicker.show(this) { component ->
            Thread {
                try {
                    s.launchApp(component.flattenToString(), id)
                } catch (_: Throwable) {
                }
            }.start()
        }
    }

    private fun toggleKeyboard() {
        val imm = getSystemService(INPUT_METHOD_SERVICE) as InputMethodManager
        if (keyboardShown) {
            imm.hideSoftInputFromWindow(keyView.windowToken, 0)
            keyboardShown = false
        } else {
            keyView.requestFocus()
            imm.showSoftInput(keyView, InputMethodManager.SHOW_IMPLICIT)
            keyboardShown = true
        }
    }

    private fun confirmExit() {
        MaterialAlertDialogBuilder(this)
            .setTitle(R.string.exit_title)
            .setMessage(R.string.exit_body)
            .setPositiveButton(R.string.exit_confirm) { _, _ -> exitDesktop() }
            .setNegativeButton(android.R.string.cancel, null)
            .show()
    }

    private fun exitDesktop() {
        try {
            Privileged.service?.releaseDisplay()
        } catch (_: Throwable) {
        }
        DesktopSession.displayId = -1
        finish()
    }

    override fun onDestroy() {
        if (isFinishing && DesktopSession.displayId >= 0) {
            try {
                Privileged.service?.releaseDisplay()
            } catch (_: Throwable) {
            }
            DesktopSession.displayId = -1
        }
        super.onDestroy()
    }
}

object DesktopSession {
    @Volatile
    var displayId: Int = -1

    @Volatile
    var overlayDisplayId: Int = -1
}
