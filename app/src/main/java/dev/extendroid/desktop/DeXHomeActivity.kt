package dev.extendroid.desktop

import android.app.Activity
import android.app.ActivityOptions
import android.content.Intent
import android.content.pm.ResolveInfo
import android.graphics.Color
import android.graphics.drawable.Drawable
import android.graphics.drawable.GradientDrawable
import android.os.Bundle
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.BaseAdapter
import android.widget.FrameLayout
import android.widget.GridView
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView

/**
 * Extendroid's own secondary-display home. It is registered with
 * CATEGORY_SECONDARY_HOME, selectable in the app's launcher spinner, and started
 * on the virtual display by startHome(), so the device's default secondary
 * launcher (e.g. the Infinix home) is no longer needed on the desktop.
 */
class DeXHomeActivity : Activity() {

    private val apps = mutableListOf<Triple<ResolveInfo, String, Drawable>>()
    private lateinit var grid: GridView

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            background = GradientDrawable(
                GradientDrawable.Orientation.TL_BR,
                intArrayOf(0xFF101830.toInt(), 0xFF05070F.toInt())
            )
        }
        val title = TextView(this).apply {
            text = getString(R.string.dex_home_label)
            textSize = 14f
            setTextColor(Color.WHITE)
            setPadding(dp(20), dp(16), dp(20), dp(8))
        }
        grid = GridView(this).apply {
            numColumns = GridView.AUTO_FIT
            columnWidth = dp(110)
            horizontalSpacing = dp(8)
            verticalSpacing = dp(10)
            setPadding(dp(12), 0, dp(12), dp(20))
            clipToPadding = false
            adapter = AppsAdapter()
        }
        root.addView(title)
        root.addView(
            grid,
            LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f
            )
        )
        setContentView(root)
        loadApps()
    }

    private fun loadApps() {
        Thread {
            val pm = packageManager
            val list = pm.queryIntentActivities(
                Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER), 0
            )
                .distinctBy { it.activityInfo.packageName }
                .sortedBy { it.loadLabel(pm).toString().lowercase() }
                .map { Triple(it, it.loadLabel(pm).toString(), it.loadIcon(pm)) }
            runOnUiThread {
                apps.clear()
                apps.addAll(list)
                (grid.adapter as BaseAdapter).notifyDataSetChanged()
            }
        }.start()
    }

    private fun launch(ri: ResolveInfo) {
        val intent = Intent(Intent.ACTION_MAIN)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_RESET_TASK_IF_NEEDED)
            .setClassName(ri.activityInfo.packageName, ri.activityInfo.name)
        val opts = ActivityOptions.makeBasic()
        runCatching {
            ActivityOptions::class.java.getMethod(
                "setLaunchWindowingMode", Int::class.javaPrimitiveType
            ).invoke(opts, 5 /* WindowConfiguration.WINDOWING_MODE_FREEFORM */)
        }
        startActivity(intent, opts.toBundle())
    }

    private fun dp(value: Int) = (value * resources.displayMetrics.density).toInt()

    private inner class AppsAdapter : BaseAdapter() {
        override fun getCount() = apps.size
        override fun getItem(position: Int) = apps[position]
        override fun getItemId(position: Int) = position.toLong()

        override fun getView(position: Int, convertView: View?, parent: ViewGroup): View {
            val (ri, label, icon) = apps[position]
            val cell = (convertView as? LinearLayout) ?: LinearLayout(this@DeXHomeActivity).apply {
                orientation = LinearLayout.VERTICAL
                gravity = Gravity.CENTER_HORIZONTAL
                setPadding(dp(6), dp(10), dp(6), dp(10))
                isClickable = true
                isFocusable = true
                setBackgroundResource(android.R.drawable.list_selector_background)
                addView(ImageView(context).apply {
                    layoutParams = LinearLayout.LayoutParams(dp(44), dp(44))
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
