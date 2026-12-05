package dev.legendsayantan.extendroid

import android.os.Binder
import android.view.Surface
import java.lang.reflect.InvocationHandler
import java.lang.reflect.InvocationTargetException
import java.lang.reflect.Method
import java.lang.reflect.Proxy

/**
 * A virtual display created through IDisplayManager with shell identity.
 *
 * Because it is TRUSTED and asks for SYSTEM_DECORATIONS, WindowManager treats it like
 * a real external monitor: it starts the device's own SECONDARY_HOME launcher (and on
 * newer Android its desktop taskbar) on it. Frames are drawn straight into our Surface.
 */
class VirtualDesktopDisplay private constructor(
    private val manager: Any,
    private val callback: Any,
    val displayId: Int,
    val flags: Int,
    private val releaseOp: Method,
    private val resizeOp: Method?,
    private val surfaceOp: Method?,
) {
    @Volatile
    private var released = false

    fun setSurface(surface: Surface?): Boolean {
        if (released) return false
        val op = surfaceOp ?: return false
        return runCatching { op.invoke(manager, callback, surface) }.isSuccess
    }

    fun resize(width: Int, height: Int, dpi: Int): Boolean {
        if (released) return false
        val op = resizeOp ?: return false
        return runCatching { op.invoke(manager, callback, width, height, dpi) }.isSuccess
    }

    fun release() {
        if (released) return
        released = true
        runCatching { releaseOp.invoke(manager, callback) }
    }

    companion object {
        private const val IFACE = "android.hardware.display.IDisplayManager"

        const val FLAG_PUBLIC = 1
        const val FLAG_PRESENTATION = 1 shl 1
        const val FLAG_OWN_CONTENT_ONLY = 1 shl 3
        const val FLAG_SUPPORTS_TOUCH = 1 shl 6
        const val FLAG_SHOULD_SHOW_SYSTEM_DECORATIONS = 1 shl 9
        const val FLAG_TRUSTED = 1 shl 10

        private const val BASE = FLAG_PUBLIC or FLAG_PRESENTATION or FLAG_OWN_CONTENT_ONLY

        /** Fully capable first, then drop optional flags for firmware that rejects one. */
        private val LADDER = intArrayOf(
            BASE or FLAG_SUPPORTS_TOUCH or FLAG_SHOULD_SHOW_SYSTEM_DECORATIONS or FLAG_TRUSTED,
            BASE or FLAG_SHOULD_SHOW_SYSTEM_DECORATIONS or FLAG_TRUSTED,
            BASE or FLAG_SUPPORTS_TOUCH or FLAG_TRUSTED,
            BASE or FLAG_TRUSTED,
            BASE,
        )

        fun hasDecorations(flags: Int) = flags and FLAG_SHOULD_SHOW_SYSTEM_DECORATIONS != 0

        fun create(
            surface: Surface,
            width: Int,
            height: Int,
            dpi: Int,
            refreshRate: Float?,
            log: (String) -> Unit,
        ): VirtualDesktopDisplay {
            val iface = Class.forName(IFACE)
            val configType = Class.forName("android.hardware.display.VirtualDisplayConfig")
            val builderType = Class.forName("android.hardware.display.VirtualDisplayConfig\$Builder")
            val callbackType = Class.forName("android.hardware.display.IVirtualDisplayCallback")

            val createOp = iface.methods.firstOrNull { m ->
                m.name == "createVirtualDisplay" &&
                    m.returnType == Int::class.javaPrimitiveType &&
                    m.parameterTypes.any { it == configType }
            } ?: error("createVirtualDisplay(VirtualDisplayConfig) tidak ditemukan")
            val releaseOp = iface.methods.first { it.name == "releaseVirtualDisplay" && it.parameterTypes.size == 1 }
            val resizeOp = iface.methods.firstOrNull { it.name == "resizeVirtualDisplay" && it.parameterTypes.size == 4 }
            val surfaceOp = iface.methods.firstOrNull { it.name == "setVirtualDisplaySurface" && it.parameterTypes.size == 2 }

            val manager = Privileged.service("display", IFACE)
            val callerPackage = if (Privileged.serverUid() == 0) "android" else "com.android.shell"
            val ctor = builderType.getConstructor(
                String::class.java,
                Int::class.javaPrimitiveType,
                Int::class.javaPrimitiveType,
                Int::class.javaPrimitiveType,
            )

            var lastError: Throwable? = null
            for (flags in LADDER) {
                try {
                    val builder = ctor.newInstance("Extendroid Desktop", width, height, dpi)
                    builderType.getMethod("setSurface", Surface::class.java).invoke(builder, surface)
                    builderType.getMethod("setFlags", Int::class.javaPrimitiveType).invoke(builder, flags)
                    if (refreshRate != null && refreshRate > 0f) {
                        runCatching {
                            builderType.getMethod("setRequestedRefreshRate", Float::class.javaPrimitiveType)
                                .invoke(builder, refreshRate)
                        }
                    }
                    val config = builderType.getMethod("build").invoke(builder)
                    val callback = newCallback(callbackType)
                    val args = createOp.parameterTypes.map { type ->
                        when {
                            type == configType -> config
                            type.isInstance(callback) -> callback
                            type == String::class.java -> callerPackage
                            type == Int::class.javaPrimitiveType -> 0
                            type == Long::class.javaPrimitiveType -> 0L
                            type == Boolean::class.javaPrimitiveType -> false
                            type == Float::class.javaPrimitiveType -> 0f
                            else -> null
                        }
                    }.toTypedArray()
                    val id = (createOp.invoke(manager, *args) as Number).toInt()
                    if (id >= 0) {
                        log("Display #$id dibuat ${width}x$height @${dpi}dpi (flags 0x${flags.toString(16)})")
                        return VirtualDesktopDisplay(manager, callback, id, flags, releaseOp, resizeOp, surfaceOp)
                    }
                    log("Flags 0x${flags.toString(16)}: sistem mengembalikan id $id")
                } catch (t: Throwable) {
                    val cause = (t as? InvocationTargetException)?.targetException ?: t
                    lastError = cause
                    log("Flags 0x${flags.toString(16)} ditolak: ${cause.javaClass.simpleName}: ${cause.message}")
                }
            }
            throw IllegalStateException("Sistem menolak membuat virtual display", lastError)
        }

        private fun newCallback(type: Class<*>): Any {
            val binder = Binder()
            val handler = InvocationHandler { proxy, method, args ->
                when (method.name) {
                    "asBinder" -> binder
                    "hashCode" -> System.identityHashCode(proxy)
                    "equals" -> proxy === args?.getOrNull(0)
                    "toString" -> "ExtendroidDisplayCallback"
                    else -> null
                }
            }
            return Proxy.newProxyInstance(type.classLoader, arrayOf(type), handler)
        }
    }
}
