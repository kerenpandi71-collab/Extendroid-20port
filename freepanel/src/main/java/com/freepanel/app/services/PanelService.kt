package com.freepanel.app.services

import android.content.Context
import android.view.MotionEvent
import com.freepanel.app.lib.ActivityHelper
import com.freepanel.app.lib.DisplayHelper
import com.freepanel.app.lib.PackageManagerHelper

/**
 * Shizuku user service. Runs inside the Shizuku (shell/root) process and
 * performs the privileged operations the panel needs: launching apps on
 * virtual displays, injecting input events into them, clearing tasks and
 * granting permissions.
 *
 * @author legendsayantan
 */
class PanelService() : IPanelService.Stub() {
    var context: Context? = null

    constructor(context: Context) : this() {
        this.context = context
    }

    private val TAG = this::class.simpleName

    override fun executeCommand(cmd: String?): String? {
        return try {
            val p = Runtime.getRuntime().exec(cmd)
            val r = p.inputStream.bufferedReader()
            val out = StringBuilder()
            var line: String?
            while (r.readLine().also { line = it } != null) {
                out.append(line).append('\n')
            }
            out.toString()
        } catch (e: Exception) {
            "Error: " + e.message
        }
    }

    override fun isRunningAsShell(): Boolean {
        return android.os.Process.myUid() == android.os.Process.SHELL_UID
    }

    override fun launchAppOnDisplay(packageName: String, displayId: Int): String {
        val cmpNm = ActivityHelper.getLauncherActivityComponentName(context!!, packageName)
        return if (cmpNm != null) ActivityHelper.launchActivityOnDisplayID(cmpNm, displayId)
        else "Error: No launcher activity found for package $packageName"
    }

    override fun grantPermissions(perms: List<String>): String {
        return PackageManagerHelper.grantPermissions(
            context?.packageName ?: "com.freepanel.app", perms, context!!.packageManager
        )
    }

    override fun exitTasks(packageName: String): String {
        return try {
            ActivityHelper.removePackageTask(context!!, packageName)
            "success"
        } catch (e: Exception) {
            "Error: ${e.message}"
        }
    }

    override fun dispatchKey(keyCode: Int, action: Int, displayID: Int, metaState: Int): String {
        return try {
            DisplayHelper.injectKeyEventToDisplay(displayID, action, keyCode, metaState)
            "success"
        } catch (e: Exception) {
            e.stackTraceToString()
        }
    }

    override fun dispatch(event: MotionEvent, displayID: Int): String {
        return try {
            DisplayHelper.injectMotionEvent(event, displayID)
            "success"
        } catch (e: Exception) {
            e.stackTraceToString()
        }
    }

    override fun setBuiltInDisplayPowerMode(mode: Int): String {
        return try {
            DisplayHelper.setDisplayPowerMode(mode)
            "success"
        } catch (e: Exception) {
            e.stackTraceToString()
        }
    }

    override fun goToSleep(): Boolean {
        return DisplayHelper.goToSleepRobust(context ?: return false)
    }

    override fun isDisplayActive(): Boolean {
        return DisplayHelper.isInteractive(context ?: return false)
    }

    override fun wakeUp(): Boolean {
        return DisplayHelper.wakeUpRobust(context ?: return false)
    }
}
