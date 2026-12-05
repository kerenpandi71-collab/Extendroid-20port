package dev.extendroid.desktop

import android.app.Activity
import android.content.ComponentName
import android.content.Intent
import android.graphics.drawable.Drawable
import android.os.Handler
import android.os.Looper
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.BaseAdapter
import android.widget.ImageView
import android.widget.TextView
import com.google.android.material.dialog.MaterialAlertDialogBuilder

/** Lets the user open any installed app directly on the desktop display. */
object AppPicker {
    data class App(val label: String, val component: ComponentName, val icon: Drawable)

    fun show(activity: Activity, onPick: (ComponentName) -> Unit) {
        val main = Handler(Looper.getMainLooper())
        Thread {
            val pm = activity.packageManager
            val intent = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER)
            val apps = pm.queryIntentActivities(intent, 0)
                .filter { it.activityInfo.packageName != activity.packageName }
                .map {
                    App(
                        it.loadLabel(pm).toString(),
                        ComponentName(it.activityInfo.packageName, it.activityInfo.name),
                        it.loadIcon(pm)
                    )
                }
                .sortedBy { it.label.lowercase() }
            main.post {
                if (activity.isFinishing || activity.isDestroyed) return@post
                val adapter = object : BaseAdapter() {
                    override fun getCount() = apps.size
                    override fun getItem(position: Int) = apps[position]
                    override fun getItemId(position: Int) = position.toLong()
                    override fun getView(position: Int, convertView: View?, parent: ViewGroup?): View {
                        val v = convertView ?: LayoutInflater.from(activity)
                            .inflate(R.layout.item_app, parent, false)
                        val app = apps[position]
                        v.findViewById<ImageView>(R.id.appIcon).setImageDrawable(app.icon)
                        v.findViewById<TextView>(R.id.appLabel).text = app.label
                        return v
                    }
                }
                MaterialAlertDialogBuilder(activity)
                    .setTitle(R.string.open_app_on_desktop)
                    .setAdapter(adapter) { _, which -> onPick(apps[which].component) }
                    .setNegativeButton(android.R.string.cancel, null)
                    .show()
            }
        }.start()
    }
}
