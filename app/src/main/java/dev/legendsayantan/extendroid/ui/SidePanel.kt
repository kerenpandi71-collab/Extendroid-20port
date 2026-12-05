package dev.legendsayantan.extendroid.ui

import android.annotation.SuppressLint
import android.content.Context
import android.content.res.Configuration
import android.graphics.PixelFormat
import android.os.Handler
import android.view.ContextThemeWrapper
import android.view.Gravity
import android.view.LayoutInflater
import android.view.MotionEvent
import android.view.View
import android.view.WindowManager
import android.view.animation.DecelerateInterpolator
import android.widget.FrameLayout
import android.widget.ImageView
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import dev.legendsayantan.extendroid.Prefs
import dev.legendsayantan.extendroid.R
import dev.legendsayantan.extendroid.Utils.Companion.dpToPx
import dev.legendsayantan.extendroid.adapters.SideAppAdapter
import dev.legendsayantan.extendroid.lib.PackageManagerHelper
import dev.legendsayantan.extendroid.model.AppItem
import java.util.concurrent.Executors
import kotlin.math.abs

/**
 * HyperOS style edge sidebar : a slim handle rests on the screen edge,
 * swiping or tapping it reveals a vertical app strip. Selecting an app
 * launches it straight into a freeform window.
 *
 * @author legendsayantan
 */
@SuppressLint("ClickableViewAccessibility")
class SidePanel(val ctx: Context) : FrameLayout(ctx) {

    private val wm = ctx.getSystemService(Context.WINDOW_SERVICE) as WindowManager
    private val handler = Handler(ctx.mainLooper)
    private val backgroundExecutor = Executors.newSingleThreadExecutor()
    private val prefs by lazy { Prefs(ctx) }

    var launchApp: (String) -> Unit = {}
    var restoreApp: (String) -> Unit = {}
    var hasFreeform: (String) -> Boolean = { false }
    var openMainMenu: () -> Unit = {}

    private val themedCtx by lazy { ContextThemeWrapper(ctx, R.style.Base_Theme_Extendroid) }
    private val layoutInflater by lazy { LayoutInflater.from(themedCtx) }

    private val handleView by lazy {
        layoutInflater.inflate(R.layout.layout_side_handle, this, false)
    }
    private val panelView by lazy {
        layoutInflater.inflate(R.layout.layout_side_panel, this, false)
    }
    private val recyclerView by lazy {
        panelView.findViewById<RecyclerView>(R.id.sidePanelList)
    }

    var installedApps = listOf<AppItem>()
    private var runningPackages = listOf<String>()
    private var adapter: SideAppAdapter? = null

    private var handleParams = WindowManager.LayoutParams().apply {
        width = WindowManager.LayoutParams.WRAP_CONTENT
        height = WindowManager.LayoutParams.WRAP_CONTENT
        type = WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY
        flags = WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS or
                WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL
        format = PixelFormat.TRANSLUCENT
        gravity = Gravity.TOP or Gravity.START
        x = Int.MAX_VALUE
        y = 0
    }

    private var panelParams = WindowManager.LayoutParams().apply {
        width = WindowManager.LayoutParams.WRAP_CONTENT
        height = WindowManager.LayoutParams.MATCH_PARENT
        type = WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY
        flags = WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS
        format = PixelFormat.TRANSLUCENT
        gravity = Gravity.TOP or Gravity.END
    }

    init {
        setupHandle()
        setupPanel()
        loadApps()
    }

    private val handleY
        get() = (ctx.resources.displayMetrics.heightPixels / 2 - handleView.height / 2)
            .coerceAtLeast(0)

    private var touchDownY = 0

    private fun setupHandle() {
        handleView.setOnTouchListener { _, ev ->
            when (ev.action) {
                MotionEvent.ACTION_DOWN -> {
                    touchDownY = ev.rawY.toInt()
                    true
                }

                MotionEvent.ACTION_MOVE -> {
                    handleParams.y = (touchDownY + (ev.rawY - touchDownY).toInt())
                        .coerceIn(0, ctx.resources.displayMetrics.heightPixels - handleView.height)
                    wm.updateViewLayout(handleView, handleParams)
                    true
                }

                MotionEvent.ACTION_UP -> {
                    if (abs(ev.rawY - touchDownY) < ctx.dpToPx(12f)) showPanel()
                    true
                }

                else -> false
            }
        }
    }

    private fun setupPanel() {
        panelView.findViewById<ImageView>(R.id.sidePanelMenu).setOnClickListener {
            hidePanel()
            openMainMenu()
        }
        panelView.findViewById<ImageView>(R.id.sidePanelClose).setOnClickListener {
            hidePanel()
        }
        panelView.setOnClickListener { hidePanel() }
    }

    private fun loadApps() {
        if (!backgroundExecutor.isShutdown) {
            backgroundExecutor.execute {
                installedApps = PackageManagerHelper.getLaunchableApps(ctx.packageManager)
                    .filter { it.packageName != ctx.packageName }
                    .sortedBy { it.appName.lowercase() }
                handler.post { refreshList() }
            }
        }
    }

    fun setRunningPackages(packages: List<String>) {
        runningPackages = packages
        adapter?.notifyDataSetChanged()
    }

    private fun refreshList() {
        if (adapter == null) {
            adapter = SideAppAdapter(
                themedCtx,
                getItems = {
                    val pinned = prefs.pinnedApps
                    val running = installedApps.filter { runningPackages.contains(it.packageName) }
                    val rest = installedApps.filter { !runningPackages.contains(it.packageName) }
                        .sortedByDescending { pinned.contains(it.packageName) }
                    running + rest
                },
                isRunning = { hasFreeform(it) || runningPackages.contains(it) },
                onAppClick = { pkg ->
                    hidePanel()
                    if (hasFreeform(pkg)) restoreApp(pkg) else launchApp(pkg)
                },
                onAppLongClick = { pkg ->
                    if (prefs.pinnedApps.contains(pkg)) prefs.pinnedApps -= pkg
                    else prefs.pinnedApps += pkg
                    adapter?.notifyDataSetChanged()
                }
            )
            recyclerView.layoutManager = LinearLayoutManager(ctx, RecyclerView.VERTICAL, false)
            recyclerView.adapter = adapter
        } else {
            adapter?.notifyDataSetChanged()
        }
    }

    fun show() {
        try {
            if (handleView.parent == null) {
                handleView.post {
                    handleParams.x = ctx.resources.displayMetrics.widthPixels - handleView.width
                    handleParams.y = handleY
                    try {
                        wm.updateViewLayout(handleView, handleParams)
                    } catch (_: Exception) {
                    }
                }
                handleParams.x = (ctx.resources.displayMetrics.widthPixels - ctx.dpToPx(20f)).toInt()
                handleParams.y = handleY
                wm.addView(handleView, handleParams)
            }
        } catch (e: Exception) {
            e.printStackTrace()
        }
    }

    fun openPanel() {
        showPanel()
    }

    private fun showPanel() {
        try {
            loadApps()
            refreshList()
            panelParams.width = if (ctx.resources.configuration.orientation ==
                Configuration.ORIENTATION_PORTRAIT
            ) ctx.dpToPx(72f).toInt() else ctx.dpToPx(96f).toInt()
            if (panelView.parent == null) {
                panelView.translationX = panelParams.width.toFloat()
                wm.addView(panelView, panelParams)
            }
            panelView.animate().translationX(0f).setDuration(220)
                .setInterpolator(DecelerateInterpolator()).start()
        } catch (e: Exception) {
            e.printStackTrace()
        }
    }

    fun hidePanel() {
        try {
            if (panelView.parent != null) {
                panelView.animate().translationX(panelParams.width.toFloat())
                    .setDuration(180).withEndAction {
                        try {
                            wm.removeView(panelView)
                        } catch (_: Exception) {
                        }
                    }.start()
            }
        } catch (e: Exception) {
            e.printStackTrace()
        }
    }

    fun hide() {
        hidePanel()
        try {
            if (handleView.parent != null) wm.removeView(handleView)
        } catch (_: Exception) {
        }
    }

    override fun onDetachedFromWindow() {
        super.onDetachedFromWindow()
        backgroundExecutor.shutdownNow()
    }
}
