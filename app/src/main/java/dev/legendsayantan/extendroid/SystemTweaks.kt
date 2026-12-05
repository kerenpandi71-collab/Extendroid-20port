package dev.legendsayantan.extendroid

import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.provider.Settings

/** Android settings and shell commands that turn a virtual display into a desktop. */
object SystemTweaks {
    /** Same overrides Dextop relies on for AOSP/Pixel style desktop windowing. */
    private val DESKTOP_GLOBALS = linkedMapOf(
        "force_desktop_mode_on_external_displays" to "1",
        "enable_freeform_support" to "1",
        "force_resizable_activities" to "1",
    )

    fun applyGlobals(context: Context, prefs: Prefs): List<String> {
        if (!prefs.desktopMode) return listOf("Mode desktop dimatikan, pengaturan sistem tidak diubah")
        return DESKTOP_GLOBALS.map { (key, value) ->
            val previous = runCatching { Settings.Global.getString(context.contentResolver, key) }.getOrNull()
            prefs.rememberGlobal(key, previous)
            val r = Privileged.exec("settings", "put", "global", key, value)
            "$key=$value: ${r.describe()}"
        }
    }

    fun restoreGlobals(prefs: Prefs): List<String> {
        val saved = prefs.savedGlobals()
        val log = saved.map { (key, previous) ->
            val r = if (previous == null) Privileged.exec("settings", "delete", "global", key)
            else Privileged.exec("settings", "put", "global", key, previous)
            "pulihkan $key -> ${previous ?: "(default)"}: ${r.describe()}"
        }
        prefs.clearSavedGlobals()
        return log
    }

    fun configureDisplay(displayId: Int, prefs: Prefs): List<String> {
        val log = mutableListOf<String>()
        val id = displayId.toString()
        if (prefs.desktopMode) {
            // 5 = WINDOWING_MODE_FREEFORM. The command name differs between releases.
            val attempts = listOf(
                arrayOf("wm", "set-display-windowing-mode", "-d", id, "5"),
                arrayOf("cmd", "window", "set-display-windowing-mode", "-d", id, "5"),
                arrayOf("cmd", "activity_task", "set-display-windowing-mode", id, "5"),
            )
            for (cmd in attempts) {
                val r = Privileged.exec(*cmd)
                log += "${cmd.take(3).joinToString(" ")}: ${r.describe()}"
                if (r.ok && !r.out.contains("Unknown", ignoreCase = true)) break
            }
        }
        if (prefs.imeOnDesktop) {
            val r = Privileged.exec("wm", "set-display-ime-policy", id, "local")
            log += "ime policy local: ${r.describe()}"
        }
        return log
    }

    data class LauncherOption(val component: ComponentName?, val label: String)

    fun secondaryHomes(context: Context): List<LauncherOption> {
        val pm = context.packageManager
        val intent = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_SECONDARY_HOME)
        return pm.queryIntentActivities(intent, 0).map {
            LauncherOption(
                ComponentName(it.activityInfo.packageName, it.activityInfo.name),
                "${it.loadLabel(pm)} (${it.activityInfo.packageName})"
            )
        }.distinctBy { it.component }
    }

    fun defaultHomePackage(context: Context): String? =
        context.packageManager.resolveActivity(
            Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_HOME),
            PackageManager.MATCH_DEFAULT_ONLY
        )?.activityInfo?.packageName

    /** The user's pick, else the SECONDARY_HOME that belongs to the phone's own launcher. */
    fun resolveLauncher(context: Context, prefs: Prefs): ComponentName? {
        prefs.launcher.takeIf { it.isNotBlank() }
            ?.let { ComponentName.unflattenFromString(it) }
            ?.let { return it }
        val homes = secondaryHomes(context)
        val homePkg = defaultHomePackage(context)
        return (homes.firstOrNull { it.component?.packageName == homePkg }
            ?: homes.firstOrNull { it.component?.packageName?.contains("launcher", true) == true }
            ?: homes.firstOrNull())?.component
    }

    fun startLauncher(context: Context, displayId: Int, prefs: Prefs): String {
        val component = resolveLauncher(context, prefs)
            ?: return "Tidak ada launcher SECONDARY_HOME terpasang, memakai bawaan sistem"
        val r = Privileged.exec(
            "am", "start", "--display", displayId.toString(),
            "-a", Intent.ACTION_MAIN, "-c", Intent.CATEGORY_SECONDARY_HOME,
            "-f", (Intent.FLAG_ACTIVITY_NEW_TASK).toString(),
            "-n", component.flattenToShortString()
        )
        return "launcher ${component.flattenToShortString()}: ${r.describe()}"
    }
}
