package com.freepanel.app

import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Bundle
import android.provider.Settings
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast
import androidx.appcompat.app.AppCompatActivity
import com.freepanel.app.lib.MediaCore
import com.freepanel.app.lib.MediaCore.Companion.requestMediaProjection
import com.freepanel.app.services.MainService
import com.google.android.material.button.MaterialButton
import rikka.shizuku.Shizuku

/**
 * Setup entry point: Shizuku access, overlay permission and media
 * projection, then hands over to [MainService].
 *
 * @author legendsayantan
 */
class MainActivity : AppCompatActivity() {

    private lateinit var shizukuStatus: TextView
    private lateinit var overlayStatus: TextView
    private lateinit var projectionStatus: TextView
    private lateinit var startBtn: MaterialButton

    private val permissionResultListener =
        Shizuku.OnRequestPermissionResultListener { requestCode, grantResult ->
            if (requestCode == SHIZUKU_REQUEST) {
                updateStatuses()
                if (grantResult == PackageManager.PERMISSION_GRANTED) {
                    startPanel()
                }
            }
        }

    private val binderReceivedListener = Shizuku.OnBinderReceivedListener {
        updateStatuses()
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(48, 96, 48, 48)
        }
        val title = TextView(this).apply {
            text = getString(R.string.app_name)
            textSize = 28f
            setPadding(0, 0, 0, 48)
        }
        shizukuStatus = TextView(this).apply { textSize = 18f; setPadding(0, 0, 0, 24) }
        overlayStatus = TextView(this).apply { textSize = 18f; setPadding(0, 0, 0, 24) }
        projectionStatus = TextView(this).apply { textSize = 18f; setPadding(0, 0, 0, 48) }

        val shizukuBtn = MaterialButton(this).apply {
            text = getString(R.string.setup_shizuku_btn)
        }
        val overlayBtn = MaterialButton(this).apply {
            text = getString(R.string.setup_overlay_btn)
        }
        startBtn = MaterialButton(this).apply {
            text = getString(R.string.start_panel)
        }

        root.addView(title)
        root.addView(shizukuStatus)
        root.addView(overlayStatus)
        root.addView(projectionStatus)
        root.addView(shizukuBtn)
        root.addView(overlayBtn)
        root.addView(startBtn)
        setContentView(root)

        shizukuBtn.setOnClickListener {
            if (!Shizuku.pingBinder()) {
                try {
                    startActivity(
                        Intent(
                            Intent.ACTION_VIEW,
                            Uri.parse("market://details?id=moe.shizuku.privileged.api")
                        )
                    )
                } catch (e: Exception) {
                    Toast.makeText(this, R.string.install_shizuku_first, Toast.LENGTH_LONG).show()
                }
            } else {
                Shizuku.requestPermission(SHIZUKU_REQUEST)
            }
        }

        overlayBtn.setOnClickListener {
            startActivity(
                Intent(
                    Settings.ACTION_MANAGE_OVERLAY_PERMISSION,
                    Uri.parse("package:$packageName")
                )
            )
        }

        startBtn.setOnClickListener {
            if (!Utils.isSafeForUI(this)) {
                Toast.makeText(this, R.string.complete_setup_first, Toast.LENGTH_LONG).show()
                return@setOnClickListener
            }
            startPanel()
            MediaCore.proceedWithRequest = true
            requestMediaProjection()
        }
    }

    private fun startPanel() {
        startForegroundService(Intent(this, MainService::class.java))
    }

    override fun onStart() {
        super.onStart()
        Shizuku.addRequestPermissionResultListener(permissionResultListener)
        Shizuku.addBinderReceivedListener(binderReceivedListener)
        updateStatuses()
    }

    override fun onStop() {
        super.onStop()
        Shizuku.removeRequestPermissionResultListener(permissionResultListener)
        Shizuku.removeBinderReceivedListener(binderReceivedListener)
    }

    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        if (requestCode == MediaCore.REQUEST_CODE) {
            try {
                MediaCore.onMediaProjectionResult(requestCode, resultCode, data)
                projectionStatus.text = getString(R.string.status_projection_ok)
            } catch (e: Exception) {
                projectionStatus.text = getString(R.string.status_projection_denied)
            }
        }
    }

    private fun updateStatuses() {
        val shizukuOk = Utils.isShizukuSetup() && Utils.isShizukuAllowed()
        shizukuStatus.text = getString(
            if (shizukuOk) R.string.status_shizuku_ok else R.string.status_shizuku_missing
        )
        val overlayOk = Settings.canDrawOverlays(this)
        overlayStatus.text = getString(
            if (overlayOk) R.string.status_overlay_ok else R.string.status_overlay_missing
        )
        projectionStatus.text = getString(
            if (MediaCore.mInstance?.projection != null) R.string.status_projection_ok
            else R.string.status_projection_missing
        )
    }

    companion object {
        const val SHIZUKU_REQUEST = 1001
    }
}
