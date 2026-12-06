package dev.extendroid.desktop

import android.content.Context
import android.content.Intent
import android.content.pm.ResolveInfo
import android.graphics.Color
import android.graphics.drawable.Drawable
import android.os.Handler
import android.os.Looper
import android.view.Gravity
import android.view.View
import android.widget.GridLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView

/**
 * DeX-style taskbar: start menu, home, back, and a row of app shortcuts. Apps are
 * launched through the Shizuku desktop service so they open as freeform windows
 * on the virtual display.
 */
object DexTaskbar {

    fun wire(
        host: View,
        context: Context,
        goHome: () -> Unit,
        goBack: () -> Unit,
        launch: (ResolveInfo) -> Unit,
    ) {
        val startMenu = host.findViewById<ScrollView>(R.id.startMenu)
        val startGrid = host.findViewById<GridLayout>(R.id.startGrid)
        val appRow = host.findViewById<LinearLayout>(R.id.taskbarApps)
        host.findViewById<View>(R.id.btnStart).setOnClickListener {
            startMenu.visibility = if (startMenu.visibility == View.VISIBLE) View.GONE else View.VISIBLE
        }
        host.findViewById<View>(R.id.btnTaskHome).setOnClickListener { goHome() }
        host.findViewById<View>(R.id.btnTaskBack).setOnClickListener { goBack() }

        val main = Handler(Looper.getMainLooper())
        Thread {
            val pm = context.packageManager
            val apps = pm.queryIntentActivities(
                Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER), 0
            )
                .distinctBy { it.activityInfo.packageName }
                .sortedBy { it.loadLabel(pm).toString().lowercase() }
                .map { Triple(it, it.loadLabel(pm).toString(), it.loadIcon(pm)) }
            main.post {
                if (!host.isAttachedToWindow) return@post
                appRow.removeAllViews()
                startGrid.removeAllViews()
                apps.take(10).forEach { (ri, _, icon) ->
                    appRow.addView(appIconView(context, ri, icon, launch))
                }
                apps.forEach { (ri, label, icon) ->
                    startGrid.addView(appCellView(context, ri, label, icon, launch))
                }
            }
        }.start()
    }

    private fun dp(context: Context, value: Int) =
        (value * context.resources.displayMetrics.density).toInt()

    private fun appIconView(
        context: Context,
        ri: ResolveInfo,
        icon: Drawable,
        launch: (ResolveInfo) -> Unit,
    ): View {
        return ImageView(context).apply {
            setImageDrawable(icon)
            setPadding(dp(context, 6), dp(context, 4), dp(context, 6), dp(context, 4))
            setOnClickListener { launch(ri) }
        }
    }

    private fun appCellView(
        context: Context,
        ri: ResolveInfo,
        label: String,
        icon: Drawable,
        launch: (ResolveInfo) -> Unit,
    ): View {
        val cell = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER_HORIZONTAL
            setPadding(dp(context, 8), dp(context, 10), dp(context, 8), dp(context, 10))
            isClickable = true
            isFocusable = true
            setBackgroundResource(android.R.drawable.list_selector_background)
        }
        val image = ImageView(context).apply {
            setImageDrawable(icon)
            layoutParams = LinearLayout.LayoutParams(dp(context, 40), dp(context, 40))
        }
        val text = TextView(context).apply {
            text = label
            textSize = 11f
            setTextColor(Color.WHITE)
            maxLines = 1
            gravity = Gravity.CENTER_HORIZONTAL
        }
        cell.addView(image)
        cell.addView(text)
        cell.setOnClickListener { launch(ri) }
        cell.layoutParams = null
        return cell
    }
}
