package com.freepanel.app.services

import android.Manifest
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.ServiceConnection
import android.content.pm.ServiceInfo
import android.graphics.drawable.Drawable
import android.os.Build
import android.os.Handler
import android.os.IBinder
import android.provider.Settings
import android.view.MotionEvent
import com.freepanel.app.MainActivity
import com.freepanel.app.Prefs
import com.freepanel.app.R
import com.freepanel.app.Utils
import com.freepanel.app.lib.MediaCore
import com.freepanel.app.ui.PopupManager
import com.freepanel.app.ui.SidePanel
import rikka.shizuku.Shizuku

/**
 * Foreground service that owns the side panel, the freeform popup windows
 * and the media projection based virtual displays.
 *
 * @author legendsayantan
 */
class MainService : Service() {
    val prefs by lazy { Prefs(applicationContext) }
    val sidePanel by lazy { SidePanel(this) }
    val popupManager by lazy { PopupManager(this) }
    val minimizedRatios = mutableMapOf<String, Float>()

    val svcArgs by lazy {
        Shizuku.UserServiceArgs(ComponentName(packageName, PanelService::class.java.name))
            .processNameSuffix("panelsvc")
            .debuggable(true)
            .daemon(true)
    }

    var svcConnection = object : ServiceConnection {
        override fun onServiceConnected(name: ComponentName?, binder: IBinder?) {
            svc = IPanelService.Stub.asInterface(binder)
            grantOwnPerms()
            Handler(mainLooper).postDelayed({
                startAsForegroundService()
                setupUI()
                MediaCore.proceedWithRequest = true
            }, 500)
        }

        override fun onServiceDisconnected(name: ComponentName?) {
            svc = null
        }

        override fun onBindingDied(name: ComponentName?) {
            super.onBindingDied(name)
            svc = null
        }
    }

    init {
        MediaCore.mInstance = object : MediaCore() {
            override fun mediaProjectionReady() {}

            override fun virtualDisplayReady(packageName: String, displayID: Int) {
                val result = svc?.launchAppOnDisplay(packageName, displayID)
                if (result != null && result.startsWith("Error")) {
                    android.widget.Toast.makeText(
                        applicationContext,
                        "Launch failed: $result",
                        android.widget.Toast.LENGTH_LONG
                    ).show()
                }
            }

            override fun appTaskToClear(packageName: String) {
                svc?.exitTasks(packageName)
            }
        }
    }

    override fun onBind(intent: Intent?): IBinder? {
        return null
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == ACTION_STOP_PANEL) {
            sidePanel.hide()
            popupManager.removeAll()
            stopSelf()
            return START_NOT_STICKY
        }
        bindPrivilegedService()
        return START_STICKY
    }

    private fun bindPrivilegedService() {
        if (svc != null) return
        Shizuku.bindUserService(svcArgs, svcConnection)
    }

    private fun grantOwnPerms() {
        svc?.grantPermissions(
            listOf(
                "PROJECT_MEDIA",
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU)
                    Manifest.permission.POST_NOTIFICATIONS else "",
                if (!Settings.canDrawOverlays(applicationContext))
                    Manifest.permission.SYSTEM_ALERT_WINDOW else ""
            ).filter { it.isNotBlank() }
        )
    }

    private fun setupUI() {
        if (prefs.panelEnabled) {
            sidePanel.show()
        } else {
            sidePanel.hide()
        }
        sidePanel.launchApp = { pkg ->
            launchFreeform(pkg, 1.5f)
        }
        sidePanel.restoreApp = { pkg ->
            launchFreeform(pkg, minimizedRatios[pkg] ?: 1.5f)
            minimizedRatios.remove(pkg)
        }
        sidePanel.hasFreeform = { popupManager.hasPopup(it) }
        sidePanel.openMainMenu = {}
        popupManager.onPopupMinimize = { pkg, ratio ->
            minimizedRatios[pkg] = ratio
        }
        popupManager.onPopupsChanged = {
            sidePanel.setRunningPackages(popupManager.runningPackages)
        }
        popupManager.onKeyEvent = { pkg, keyCode, action ->
            svc?.dispatchKey(
                keyCode,
                action,
                MediaCore.mInstance?.virtualDisplays?.get(pkg)?.display?.displayId ?: -1, 0
            )
        }
        popupManager.onMotionEvent = { pkg, event ->
            sendEvent(pkg, event)
        }
    }

    fun launchFreeform(pkg: String, ratio: Float, icon: Drawable? = null) {
        val drawable = icon
            ?: sidePanel.installedApps.firstOrNull { it.packageName == pkg }?.image
            ?: return
        val metrics = applicationContext.resources.displayMetrics
        val w = (metrics.widthPixels * 0.45f).toInt()
        val h = (w / ratio).toInt()
        popupManager.createNew(pkg, w, h, Utils.getColorOf(drawable))
    }

    private var injectErrorShown = false

    fun sendEvent(pkg: String, event: MotionEvent) {
        val result = svc?.dispatch(
            event,
            MediaCore.mInstance?.virtualDisplays?.get(pkg)?.display?.displayId ?: -1
        )
        if (!injectErrorShown && result != null && result.startsWith("Error")) {
            injectErrorShown = true
            android.widget.Toast.makeText(
                applicationContext,
                "Touch injection failed: $result",
                android.widget.Toast.LENGTH_LONG
            ).show()
        }
    }

    override fun onDestroy() {
        MediaCore.mInstance?.projection?.stop()
        MediaCore.mInstance = null
        Shizuku.unbindUserService(svcArgs, svcConnection, true)
        svc = null
        sidePanel.hide()
        super.onDestroy()
    }

    companion object {
        var svc: IPanelService? = null

        private const val SERVICE_CHANNEL = "FreePanel_Service"
        const val ACTION_STOP_PANEL = "com.freepanel.app.action.STOP_PANEL"

        fun Context.createNoti(): Notification {
            val pendingIntent = PendingIntent.getActivity(
                this,
                0,
                Intent(this, MainActivity::class.java),
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
            )
            val stopIntent = PendingIntent.getService(
                this,
                1,
                Intent(this, MainService::class.java).setAction(ACTION_STOP_PANEL),
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
            )
            val notiMan = getSystemService(NOTIFICATION_SERVICE) as NotificationManager
            notiMan.createNotificationChannel(
                NotificationChannel(
                    SERVICE_CHANNEL,
                    SERVICE_CHANNEL,
                    NotificationManager.IMPORTANCE_LOW
                ).apply {
                    setSound(null, null)
                }
            )
            return Notification.Builder(this, SERVICE_CHANNEL)
                .setContentTitle("FreePanel is running")
                .setSmallIcon(R.drawable.logo)
                .setContentIntent(pendingIntent)
                .addAction(
                    Notification.Action.Builder(
                        null,
                        "Close panel",
                        stopIntent
                    ).build()
                )
                .build()
        }

        fun Service.startAsForegroundService() {
            startForeground(1, createNoti(), ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PROJECTION)
        }
    }
}
