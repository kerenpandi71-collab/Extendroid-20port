package dev.legendsayantan.extendroid

import android.annotation.SuppressLint
import android.graphics.Matrix
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.view.KeyEvent
import android.view.MotionEvent
import android.view.Surface
import android.view.SurfaceHolder
import android.view.SurfaceView
import android.view.View
import android.view.WindowManager
import android.widget.TextView
import android.widget.Toast
import androidx.appcompat.app.AppCompatActivity
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import java.util.concurrent.Executors

/**
 * Full-screen host for the virtual desktop. The phone screen becomes a "monitor":
 * the virtual display renders into the SurfaceView, and touch / mouse / keyboard
 * are forwarded into that display.
 */
class DesktopActivity : AppCompatActivity(), SurfaceHolder.Callback {

    private lateinit var prefs: Prefs
    private lateinit var surfaceView: SurfaceView
    private lateinit var statusView: TextView
    private lateinit var controls: View
    private lateinit var handle: View

    private val worker = Executors.newSingleThreadExecutor()
    private val inputWorker = Executors.newSingleThreadExecutor()
    private val main = Handler(Looper.getMainLooper())

    @Volatile
    private var desktop: VirtualDesktopDisplay? = null
    private var creating = false
    private var displayW = 0
    private var displayH = 0
    private val logLines = ArrayDeque<String>()

    private val hideControls = Runnable {
        controls.visibility = View.GONE
        handle.visibility = View.VISIBLE
    }

    @SuppressLint("ClickableViewAccessibility")
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        prefs = Prefs(this)
        if (!Privileged.isReady(this)) {
            Toast.makeText(this, "Shizuku belum siap", Toast.LENGTH_LONG).show()
            finish()
            return
        }
        setContentView(R.layout.activity_desktop)
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        enterImmersive()

        surfaceView = findViewById(R.id.surface)
        statusView = findViewById(R.id.status)
        controls = findViewById(R.id.controls)
        handle = findViewById(R.id.handle)

        surfaceView.holder.addCallback(this)
        surfaceView.setOnTouchListener { v, ev -> forward(ev, v); true }
        surfaceView.setOnHoverListener { v, ev -> forward(ev, v); true }
        surfaceView.setOnGenericMotionListener { v, ev -> forward(ev, v); true }

        findViewById<View>(R.id.btnBack).setOnClickListener { sendKey(KeyEvent.KEYCODE_BACK) }
        findViewById<View>(R.id.btnHome).setOnClickListener { sendKey(KeyEvent.KEYCODE_HOME) }
        findViewById<View>(R.id.btnLauncher).setOnClickListener { relaunchLauncher() }
        findViewById<View>(R.id.btnHide).setOnClickListener { hideControls.run() }
        findViewById<View>(R.id.btnExit).setOnClickListener { finish() }
        handle.setOnClickListener { showControls() }

        log("Menyiapkan desktop…")
    }

    private fun enterImmersive() {
        WindowCompat.setDecorFitsSystemWindows(window, false)
        WindowCompat.getInsetsController(window, window.decorView).apply {
            hide(WindowInsetsCompat.Type.systemBars())
            systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
        }
    }

    override fun onWindowFocusChanged(hasFocus: Boolean) {
        super.onWindowFocusChanged(hasFocus)
        if (hasFocus) enterImmersive()
    }

    // ---- Surface lifecycle -------------------------------------------------

    override fun surfaceCreated(holder: SurfaceHolder) {
        val d = desktop ?: return
        val surface = holder.surface
        worker.execute { d.setSurface(surface) }
    }

    override fun surfaceChanged(holder: SurfaceHolder, format: Int, width: Int, height: Int) {
        if (desktop != null || creating) return
        val viewW = surfaceView.width
        val viewH = surfaceView.height
        if (viewW <= 0 || viewH <= 0) return
        val scale = prefs.scalePercent.coerceIn(30, 100) / 100f
        val targetW = ((viewW * scale).toInt() / 2) * 2
        val targetH = ((viewH * scale).toInt() / 2) * 2
        if (width != targetW || height != targetH) {
            // Render at the chosen resolution; SurfaceFlinger scales it to the screen.
            holder.setFixedSize(targetW, targetH)
            return
        }
        displayW = targetW
        displayH = targetH
        creating = true
        startDesktop(holder.surface)
    }

    override fun surfaceDestroyed(holder: SurfaceHolder) {
        // Keep the desktop alive in the background; just detach its output.
        desktop?.setSurface(null)
    }

    private fun startDesktop(surface: Surface) {
        val dpi = prefs.dpi
        val refresh = surfaceView.display?.refreshRate
        worker.execute {
            try {
                SystemTweaks.applyGlobals(this, prefs).forEach(::log)
                val d = VirtualDesktopDisplay.create(surface, displayW, displayH, dpi, refresh, ::log)
                desktop = d
                if (!VirtualDesktopDisplay.hasDecorations(d.flags)) {
                    log("Peringatan: sistem menolak system decorations, launcher dibuka manual")
                }
                SystemTweaks.configureDisplay(d.displayId, prefs).forEach(::log)
                Thread.sleep(500)
                log(SystemTweaks.startLauncher(this, d.displayId, prefs))
                main.post {
                    statusView.visibility = View.GONE
                    showControls()
                }
            } catch (t: Throwable) {
                log("Gagal: ${t.message}${t.cause?.let { " / ${it.message}" } ?: ""}")
                if (prefs.restoreOnExit) SystemTweaks.restoreGlobals(prefs).forEach(::log)
                main.post { creating = false }
            }
        }
    }

    private fun relaunchLauncher() {
        val d = desktop ?: return
        showControls()
        worker.execute { log(SystemTweaks.startLauncher(this, d.displayId, prefs)) }
    }

    // ---- Input forwarding ----------------------------------------------------

    private fun forward(event: MotionEvent, view: View) {
        val d = desktop ?: return
        if (view.width == 0 || view.height == 0) return
        val copy = MotionEvent.obtain(event)
        val matrix = Matrix().apply {
            setScale(displayW.toFloat() / view.width, displayH.toFloat() / view.height)
        }
        copy.transform(matrix)
        inputWorker.execute {
            try {
                InputInjector.inject(copy, d.displayId)
            } finally {
                copy.recycle()
            }
        }
    }

    private fun sendKey(keyCode: Int) {
        val d = desktop ?: return
        showControls()
        inputWorker.execute { InputInjector.key(keyCode, d.displayId) }
    }

    override fun dispatchKeyEvent(event: KeyEvent): Boolean {
        val d = desktop ?: return super.dispatchKeyEvent(event)
        when (event.keyCode) {
            KeyEvent.KEYCODE_VOLUME_UP, KeyEvent.KEYCODE_VOLUME_DOWN,
            KeyEvent.KEYCODE_VOLUME_MUTE, KeyEvent.KEYCODE_POWER -> return super.dispatchKeyEvent(event)
        }
        // Back gestures, hardware keyboards and shortcuts all go to the desktop.
        val copy = KeyEvent(event)
        inputWorker.execute { InputInjector.inject(copy, d.displayId) }
        return true
    }

    // ---- Controls & status ---------------------------------------------------

    private fun showControls() {
        main.removeCallbacks(hideControls)
        controls.visibility = View.VISIBLE
        handle.visibility = View.GONE
        main.postDelayed(hideControls, 4000)
    }

    private fun log(line: String) {
        android.util.Log.i("ExtDesktop", line)
        main.post {
            logLines.addLast(line)
            while (logLines.size > 14) logLines.removeFirst()
            if (::statusView.isInitialized) statusView.text = logLines.joinToString("\n")
        }
    }

    override fun onDestroy() {
        main.removeCallbacksAndMessages(null)
        val d = desktop
        desktop = null
        val restore = ::prefs.isInitialized && prefs.restoreOnExit
        worker.execute {
            d?.release()
            if (restore) SystemTweaks.restoreGlobals(prefs)
        }
        worker.shutdown()
        inputWorker.shutdown()
        super.onDestroy()
    }
}
