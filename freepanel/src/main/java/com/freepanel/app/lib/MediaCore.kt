package com.freepanel.app.lib

import android.app.Activity
import android.content.Context
import android.content.Context.MEDIA_PROJECTION_SERVICE
import android.content.Intent
import android.hardware.display.DisplayManager
import android.hardware.display.VirtualDisplay
import android.media.projection.MediaProjection
import android.media.projection.MediaProjectionManager
import android.view.Surface
import androidx.appcompat.app.AppCompatActivity
import com.freepanel.app.Prefs
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit

/**
 * Creates and manages one [VirtualDisplay] per captured app, rendered
 * onto the surface of a freeform popup window.
 *
 * @author legendsayantan
 */
open class MediaCore {
    private val scheduler = Executors.newSingleThreadScheduledExecutor()

    var projection: MediaProjection? = null
    var virtualDisplays: HashMap<String, VirtualDisplay> = hashMapOf()

    private fun init(mediaProjection: MediaProjection) {
        projection = mediaProjection
        mediaProjectionReady()
    }

    open fun mediaProjectionReady() {}

    fun setupVirtualDisplay(
        context: Context,
        packageName: String,
        surface: Surface,
        width: Int,
        height: Int
    ) {
        val metrics = context.resources.displayMetrics
        val prefs = Prefs(context)

        val density = if (prefs.densityAuto) {
            (width * height * metrics.densityDpi * prefs.densityScale) / (metrics.heightPixels * metrics.widthPixels)
        } else (metrics.densityDpi * prefs.densityScale)

        if (virtualDisplays.contains(packageName)) {
            virtualDisplays[packageName]!!.resize(
                width,
                height,
                density.toInt()
            )
            updateSurface(packageName, surface)
            return
        }
        projection?.createVirtualDisplay(
            packageName,
            width,
            height,
            density.toInt(),
            DisplayManager.VIRTUAL_DISPLAY_FLAG_PUBLIC or
                    DisplayManager.VIRTUAL_DISPLAY_FLAG_OWN_CONTENT_ONLY,
            surface,
            null,
            null
        )?.let {
            virtualDisplays[packageName] = it
            virtualDisplayReady(
                packageName, it.display.displayId
            )
        }
    }

    fun fullScreen(packageName: String) {
        virtualDisplays[packageName]?.let {
            it.release()
            virtualDisplays.remove(packageName)
        }
    }

    fun stopVirtualDisplay(packageName: String) {
        appTaskToClear(packageName)
        scheduler.schedule({
            fullScreen(packageName)
        }, 250, TimeUnit.MILLISECONDS)
    }

    fun updateSurface(packageName: String, surface: Surface) {
        virtualDisplays[packageName]?.let {
            it.surface = surface
        } ?: throw RuntimeException("Virtual display for $packageName not found")
    }

    open fun virtualDisplayReady(packageName: String, displayID: Int) {}
    open fun appTaskToClear(packageName: String) {}

    companion object {
        const val REQUEST_CODE = 23
        var proceedWithRequest = false
        var mInstance: MediaCore? = null
        var projectionManager: MediaProjectionManager? = null
        fun onMediaProjectionResult(requestCode: Int, resultCode: Int, data: Intent?) {
            if (requestCode == REQUEST_CODE && resultCode == Activity.RESULT_OK && data != null) {
                projectionManager?.getMediaProjection(
                    resultCode, data
                )?.let {
                    mInstance?.init(
                        it
                    )
                }
            } else {
                throw RuntimeException("Permission denied")
            }
        }

        fun AppCompatActivity.requestMediaProjection() {
            Thread {
                while (!proceedWithRequest && !isDestroyed) {
                    Thread.sleep(500)
                }
                if (isDestroyed) return@Thread
                projectionManager =
                    getSystemService(MEDIA_PROJECTION_SERVICE) as MediaProjectionManager

                val captureIntent = projectionManager!!.createScreenCaptureIntent()
                startActivityForResult(captureIntent, REQUEST_CODE)
            }.start()
        }
    }
}
