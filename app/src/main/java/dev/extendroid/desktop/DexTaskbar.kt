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
import android.view.ViewGroup
import android.widget.BaseAdapter
import android.widget.GridView
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * Secondary-display home bar: start menu, home, back, a row of app shortcuts and a
 * clock, like a DeX taskbar. Apps are launched through the Shizuku desktop service
 * so they open as freeform windows on the virtual display.
 */
object DexTaskbar {

    fun wire(
        host: View,
        context: Context,
        goHome: () -> Unit,
        goBack: () -> Unit,
        launch: (ResolveInfo) -> Unit,
    ) {
        val startMenu = host.findViewById<GridView>(R.id.startMenu)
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
                startMenu.adapter = AppGridAdapter(context, apps, launch)
            }
        }.start()

        val clock = host.findViewById<TextView>(R.id.taskbarClock)
        val format = SimpleDateFormat("HH:mm", Locale.getDefault())
        val tick = object : Runnable {
            override fun run() {
                if (!host.isAttachedToWindow) return
                clock.text = format.format(Date())
                main.postDelayed(this, 30_000L)
            }
        }
        main.post(tick)
    }

    private fun dp(context: Context, value: Int) =
        (value * context.resources.displayMetrics.density).toInt()

    private class AppGridAdapter(
        private val context: Context,
        private val apps: List<Triple<ResolveInfo, String, Drawable>>,
        private val launch: (ResolveInfo) -> Unit,
    ) : BaseAdapter() {
        override fun getCount() = apps.size
        override fun getItem(position: Int) = apps[position]
        override fun getItemId(position: Int) = position.toLong()

        override fun getView(position: Int, convertView: View?, parent: ViewGroup): View {
            val (ri, label, icon) = apps[position]
            val cell = (convertView as? LinearLayout) ?: LinearLayout(context).apply {
                orientation = LinearLayout.VERTICAL
                gravity = Gravity.CENTER_HORIZONTAL
                setPadding(dp(context, 6), dp(context, 10), dp(context, 6), dp(context, 10))
                isClickable = true
                isFocusable = true
                setBackgroundResource(android.R.drawable.list_selector_background)
                addView(ImageView(context).apply {
                    layoutParams = LinearLayout.LayoutParams(dp(context, 44), dp(context, 44))
                })
                addView(TextView(context).apply {
                    textSize = 11f
                    setTextColor(Color.WHITE)
                    maxLines = 1
                    gravity = Gravity.CENTER_HORIZONTAL
                })
            }
            (cell.getChildAt(0) as ImageView).setImageDrawable(icon)
            (cell.getChildAt(1) as TextView).text = label
            cell.setOnClickListener { launch(ri) }
            return cell
        }
    }
}
