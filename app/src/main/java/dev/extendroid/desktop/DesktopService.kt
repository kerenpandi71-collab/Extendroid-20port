package dev.extendroid.desktop

import android.annotation.SuppressLint
import android.app.ActivityOptions
import android.content.Context
import android.content.Intent
import android.hardware.display.DisplayManager
import android.hardware.display.VirtualDisplay
import android.os.Build
import android.os.IBinder
import android.os.SystemClock
import android.view.InputEvent
import android.view.KeyEvent
import android.view.MotionEvent
import android.view.Surface
import org.lsposed.hiddenapibypass.HiddenApiBypass
import java.lang.reflect.Method
import kotlin.system.exitProcess

/**
 * Runs inside the Shizuku user-service process (shell uid).
 * Owns the virtual display and injects input into it.
 */
@SuppressLint("PrivateApi", "BlockedPrivateApi", "DiscouragedPrivateApi")
class DesktopService : IDesktopService.Stub {

    private var context: Context? = null
    private var display: VirtualDisplay? = null
    private var lastErr: String = ""

    private var inputManager: Any? = null
    private var injectMethod: Method? = null
    private var setDisplayIdMethod: Method? = null

    constructor() : super() {
        init()
    }

    constructor(context: Context) : super() {
        this.context = context
        init()
    }

    private fun init() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            try {
                HiddenApiBypass.addHiddenApiExemptions("L")
            } catch (_: Throwable) {
            }
        }
    }

    override fun destroy() {
        releaseDisplay()
        exitProcess(0)
    }

    override fun exit() {
        destroy()
    }

    // ---------------------------------------------------------------- display

    override fun createDisplay(
        name: String?,
        width: Int,
        height: Int,
        dpi: Int,
        surface: Surface?,
        systemDecorations: Boolean
    ): Int {
        display?.let {
            try {
                it.resize(width, height, dpi)
                it.surface = surface
                return it.display.displayId
            } catch (t: Throwable) {
                lastErr = t.stackTraceToString()
            }
        }
        val dm = try {
            createDisplayManager()
        } catch (t: Throwable) {
            lastErr = "DisplayManager: " + t.stackTraceToString()
            return -1
        }
        val errors = StringBuilder()
        for (flags in flagCandidates(systemDecorations)) {
            try {
                val vd = dm.createVirtualDisplay(
                    name ?: "Extendroid Desktop", width, height, dpi, surface, flags
                )
                if (vd != null) {
                    display = vd
                    val id = vd.display.displayId
                    applyImePolicy(id)
                    lastErr = ""
                    return id
                }
                errors.append("flags=$flags -> null\n")
            } catch (t: Throwable) {
                errors.append("flags=$flags -> ${t.javaClass.simpleName}: ${t.message}\n")
            }
        }
        lastErr = errors.toString()
        return -1
    }

    override fun setSurface(surface: Surface?) {
        try {
            display?.surface = surface
        } catch (t: Throwable) {
            lastErr = t.stackTraceToString()
        }
    }

    override fun releaseDisplay() {
        val id = display?.display?.displayId ?: return
        // Remove the tasks and decorations hosted on the display before the display
        // itself disappears, otherwise WM Shell can relayout a caption window for a
        // task whose display is already gone (SystemUI NPE on the wmshell thread).
        evacuateDisplay(id)
        try {
            display?.release()
        } catch (t: Throwable) {
            lastErr = t.stackTraceToString()
        }
        display = null
    }

    override fun evacuateDisplay(id: Int) {
        try {
            val atm = serviceInterface("activity_task", "android.app.IActivityTaskManager\$Stub")
            atm.javaClass.getMethod(
                "removeRootTasksWithDisplayIds", IntArray::class.java
            ).invoke(atm, intArrayOf(id))
        } catch (_: Throwable) {
        }
        try {
            val wm = serviceInterface("window", "android.view.IWindowManager\$Stub")
            wm.javaClass.getMethod(
                "setShouldShowSystemDecors", Int::class.javaPrimitiveType, Boolean::class.javaPrimitiveType
            ).invoke(wm, id, false)
        } catch (_: Throwable) {
        }
        SystemClock.sleep(300)
    }

    override fun getDisplayId(): Int = display?.display?.displayId ?: -1

    override fun lastError(): String = lastErr

    private fun createDisplayManager(): DisplayManager {
        val base = context ?: systemContext()
        val ctor = DisplayManager::class.java.getDeclaredConstructor(Context::class.java)
        ctor.isAccessible = true
        return ctor.newInstance(ShellContext(base))
    }

    private fun systemContext(): Context {
        val at = Class.forName("android.app.ActivityThread")
        val thread = at.getMethod("systemMain").invoke(null)
        return at.getMethod("getSystemContext").invoke(thread) as Context
    }

    /** Most capable flag set first, then progressively safer fallbacks. */
    private fun flagCandidates(systemDecorations: Boolean): List<Int> {
        var base = FLAG_PUBLIC or FLAG_OWN_CONTENT_ONLY or FLAG_SUPPORTS_TOUCH or
                FLAG_ROTATES_WITH_CONTENT or FLAG_DESTROY_CONTENT_ON_REMOVAL
        if (systemDecorations) base = base or FLAG_SHOULD_SHOW_SYSTEM_DECORATIONS

        val list = mutableListOf<Int>()
        if (Build.VERSION.SDK_INT >= 33) {
            var full = base or FLAG_TRUSTED or FLAG_OWN_DISPLAY_GROUP or
                    FLAG_ALWAYS_UNLOCKED or FLAG_TOUCH_FEEDBACK_DISABLED
            if (Build.VERSION.SDK_INT >= 34) {
                list.add(full or FLAG_OWN_FOCUS or FLAG_DEVICE_DISPLAY_GROUP)
            }
            list.add(full)
            list.add(base or FLAG_TRUSTED)
        } else {
            list.add(base or FLAG_TRUSTED)
        }
        list.add(base)
        list.add(FLAG_PUBLIC or FLAG_OWN_CONTENT_ONLY or FLAG_PRESENTATION)
        return list.distinct()
    }

    /** Ask the system to show the soft keyboard on the virtual display itself. */
    private fun applyImePolicy(displayId: Int) {
        try {
            val wm = serviceInterface("window", "android.view.IWindowManager\$Stub")
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                wm.javaClass.getMethod(
                    "setDisplayImePolicy", Int::class.javaPrimitiveType, Int::class.javaPrimitiveType
                ).invoke(wm, displayId, 0 /* DISPLAY_IME_POLICY_LOCAL */)
            } else {
                wm.javaClass.getMethod(
                    "setShouldShowIme", Int::class.javaPrimitiveType, Boolean::class.javaPrimitiveType
                ).invoke(wm, displayId, true)
            }
        } catch (_: Throwable) {
        }
        try {
            val wm = serviceInterface("window", "android.view.IWindowManager\$Stub")
            wm.javaClass.getMethod(
                "setShouldShowSystemDecors", Int::class.javaPrimitiveType, Boolean::class.javaPrimitiveType
            ).invoke(wm, displayId, true)
        } catch (_: Throwable) {
        }
    }

    // ------------------------------------------------------------------ input

    override fun injectMotion(event: MotionEvent?, displayId: Int) {
        event ?: return
        try {
            inject(event, displayId)
        } catch (t: Throwable) {
            lastErr = t.stackTraceToString()
        } finally {
            event.recycle()
        }
    }

    override fun injectKey(event: KeyEvent?, displayId: Int) {
        event ?: return
        try {
            inject(event, displayId)
        } catch (t: Throwable) {
            lastErr = t.stackTraceToString()
        }
    }

    private fun inject(event: InputEvent, displayId: Int) {
        if (setDisplayIdMethod == null) {
            setDisplayIdMethod = InputEvent::class.java.getMethod(
                "setDisplayId", Int::class.javaPrimitiveType
            )
        }
        setDisplayIdMethod!!.invoke(event, displayId)
        if (inputManager == null || injectMethod == null) {
            val im = serviceInterface("input", "android.hardware.input.IInputManager\$Stub")
            inputManager = im
            injectMethod = im.javaClass.getMethod(
                "injectInputEvent", InputEvent::class.java, Int::class.javaPrimitiveType
            )
        }
        injectMethod!!.invoke(inputManager, event, 0 /* ASYNC */)
    }

    // ------------------------------------------------------------ shell / apps

    override fun exec(command: String?): String {
        if (command.isNullOrBlank()) return ""
        return try {
            val p = ProcessBuilder("sh", "-c", command).redirectErrorStream(true).start()
            val out = p.inputStream.bufferedReader().readText()
            p.waitFor()
            out.trim()
        } catch (t: Throwable) {
            "Error: ${t.message}"
        }
    }

    override fun startHome(displayId: Int, component: String?): String {
        val target = if (component.isNullOrBlank()) "" else " -n $component"
        return exec(
            "am start --display $displayId -a android.intent.action.MAIN " +
                    "-c android.intent.category.SECONDARY_HOME -f 0x10000000$target"
        )
    }

    override fun launchApp(component: String?, displayId: Int): String {
        if (component.isNullOrBlank()) return "Error: no component"
        // DeX-style launch: open the app as a freeform window on the virtual
        // display, with the system caption providing move/maximize/close.
        val parts = component.split("/", limit = 2)
        if (parts.size == 2) {
            try {
                val ctx = context ?: return exec("am start --display $displayId -n $component -f 0x10000000")
                val intent = Intent(Intent.ACTION_MAIN)
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_RESET_TASK_IF_NEEDED)
                    .setClassName(parts[0], parts[1])
                val opts = ActivityOptions.makeBasic()
                opts.launchDisplayId = displayId
                runCatching {
                    ActivityOptions::class.java.getMethod(
                        "setLaunchWindowingMode", Int::class.javaPrimitiveType
                    ).invoke(opts, 5 /* WindowConfiguration.WINDOWING_MODE_FREEFORM */)
                }
                ctx.startActivity(intent, opts.toBundle())
                return "ok"
            } catch (t: Throwable) {
                lastErr = t.stackTraceToString()
            }
        }
        return exec("am start --display $displayId -n $component -f 0x10000000")
    }

    // ---------------------------------------------------------------- helpers

    private fun serviceInterface(service: String, stubClass: String): Any {
        val sm = Class.forName("android.os.ServiceManager")
        val binder = sm.getMethod("getService", String::class.java).invoke(null, service) as IBinder
        val stub = Class.forName(stubClass)
        return stub.getMethod("asInterface", IBinder::class.java).invoke(null, binder)!!
    }

    companion object {
        const val FLAG_PUBLIC = 1
        const val FLAG_PRESENTATION = 1 shl 1
        const val FLAG_OWN_CONTENT_ONLY = 1 shl 3
        const val FLAG_SUPPORTS_TOUCH = 1 shl 6
        const val FLAG_ROTATES_WITH_CONTENT = 1 shl 7
        const val FLAG_DESTROY_CONTENT_ON_REMOVAL = 1 shl 8
        const val FLAG_SHOULD_SHOW_SYSTEM_DECORATIONS = 1 shl 9
        const val FLAG_TRUSTED = 1 shl 10
        const val FLAG_OWN_DISPLAY_GROUP = 1 shl 11
        const val FLAG_ALWAYS_UNLOCKED = 1 shl 12
        const val FLAG_TOUCH_FEEDBACK_DISABLED = 1 shl 13
        const val FLAG_OWN_FOCUS = 1 shl 14
        const val FLAG_DEVICE_DISPLAY_GROUP = 1 shl 15
    }
}
