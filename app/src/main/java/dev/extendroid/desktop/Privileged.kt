package dev.extendroid.desktop

import android.content.ComponentName
import android.content.ServiceConnection
import android.content.pm.PackageManager
import android.os.IBinder
import rikka.shizuku.Shizuku

/** Binds the Shizuku user service that owns the virtual display. */
object Privileged {
    @Volatile
    var service: IDesktopService? = null
        private set

    private val waiters = mutableListOf<(IDesktopService) -> Unit>()
    private var binding = false

    private val args by lazy {
        Shizuku.UserServiceArgs(
            ComponentName(BuildConfig.APPLICATION_ID, DesktopService::class.java.name)
        )
            .daemon(false)
            .processNameSuffix("desktop")
            .debuggable(BuildConfig.DEBUG)
            .version(BuildConfig.VERSION_CODE)
    }

    private val connection = object : ServiceConnection {
        override fun onServiceConnected(name: ComponentName?, binder: IBinder?) {
            binding = false
            if (binder == null || !binder.pingBinder()) return
            val s = IDesktopService.Stub.asInterface(binder)
            service = s
            val pending = synchronized(waiters) { waiters.toList().also { waiters.clear() } }
            pending.forEach { it(s) }
        }

        override fun onServiceDisconnected(name: ComponentName?) {
            binding = false
            service = null
        }
    }

    fun shizukuRunning(): Boolean = try {
        Shizuku.pingBinder()
    } catch (_: Throwable) {
        false
    }

    fun shizukuGranted(): Boolean = try {
        shizukuRunning() && !Shizuku.isPreV11() &&
                Shizuku.checkSelfPermission() == PackageManager.PERMISSION_GRANTED
    } catch (_: Throwable) {
        false
    }

    fun isAlive(): Boolean = service?.asBinder()?.pingBinder() == true

    /** Runs [block] on the main thread once the service is connected. */
    fun withService(block: (IDesktopService) -> Unit): Boolean {
        val current = service
        if (current != null && current.asBinder().pingBinder()) {
            block(current)
            return true
        }
        if (!shizukuGranted()) return false
        synchronized(waiters) { waiters.add(block) }
        if (!binding) {
            binding = true
            try {
                Shizuku.bindUserService(args, connection)
            } catch (t: Throwable) {
                binding = false
                return false
            }
        }
        return true
    }
}
