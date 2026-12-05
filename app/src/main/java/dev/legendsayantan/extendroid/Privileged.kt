package dev.legendsayantan.extendroid

import android.content.Context
import android.content.pm.PackageManager
import android.os.IBinder
import android.os.ParcelFileDescriptor
import android.util.Log
import moe.shizuku.server.IShizukuService
import rikka.shizuku.Shizuku
import rikka.shizuku.ShizukuBinderWrapper
import rikka.shizuku.SystemServiceHelper

/** Everything that needs shell-level power goes through Shizuku. */
object Privileged {
    private const val TAG = "ExtDesktop"
    const val SHIZUKU_PACKAGE = "moe.shizuku.privileged.api"

    enum class State { NOT_INSTALLED, NOT_RUNNING, NO_PERMISSION, READY }

    fun state(context: Context): State {
        val running = runCatching { Shizuku.pingBinder() }.getOrDefault(false)
        if (!running) {
            val installed = runCatching {
                context.packageManager.getPackageInfo(SHIZUKU_PACKAGE, 0); true
            }.getOrDefault(false)
            return if (installed) State.NOT_RUNNING else State.NOT_INSTALLED
        }
        val granted = runCatching {
            Shizuku.checkSelfPermission() == PackageManager.PERMISSION_GRANTED
        }.getOrDefault(false)
        return if (granted) State.READY else State.NO_PERMISSION
    }

    fun isReady(context: Context) = state(context) == State.READY

    /** uid of the Shizuku server: 2000 = adb/shell, 0 = root. */
    fun serverUid(): Int = runCatching { Shizuku.getUid() }.getOrDefault(-1)

    /** A system service interface whose calls run with Shizuku's identity. */
    fun service(name: String, interfaceName: String): Any {
        val binder: IBinder = ShizukuBinderWrapper(SystemServiceHelper.getSystemService(name))
        return Class.forName("$interfaceName\$Stub")
            .getMethod("asInterface", IBinder::class.java)
            .invoke(null, binder)
            ?: error("Service $name unavailable")
    }

    data class Result(val code: Int, val out: String, val err: String) {
        val ok: Boolean get() = code == 0
        fun describe(): String = if (ok) "ok${if (out.isNotBlank()) " ($out)" else ""}" else "gagal($code) ${err.ifBlank { out }}"
    }

    fun exec(vararg args: String): Result = runCatching {
        val binder = Shizuku.getBinder() ?: error("Shizuku tidak berjalan")
        val process = IShizukuService.Stub.asInterface(binder).newProcess(arrayOf(*args), null, null)
        runCatching { process.outputStream.close() }
        val out = ParcelFileDescriptor.AutoCloseInputStream(process.inputStream)
            .bufferedReader().use { it.readText() }
        val err = ParcelFileDescriptor.AutoCloseInputStream(process.errorStream)
            .bufferedReader().use { it.readText() }
        Result(process.waitFor(), out.trim(), err.trim())
    }.onFailure {
        Log.e(TAG, "exec failed: ${args.joinToString(" ")}", it)
    }.getOrElse { Result(-1, "", it.message ?: it.toString()) }
}
