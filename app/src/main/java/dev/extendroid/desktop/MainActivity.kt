package dev.extendroid.desktop

import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Bundle
import android.view.View
import android.widget.AdapterView
import android.widget.ArrayAdapter
import android.widget.Button
import android.widget.EditText
import android.widget.RadioGroup
import android.widget.RadioButton
import android.widget.Spinner
import android.widget.TextView
import android.widget.Toast
import androidx.appcompat.app.AppCompatActivity
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import com.google.android.material.materialswitch.MaterialSwitch
import com.google.android.material.slider.Slider
import rikka.shizuku.Shizuku

class MainActivity : AppCompatActivity() {

    private lateinit var prefs: Prefs
    private lateinit var shizukuStatus: TextView
    private lateinit var shizukuButton: Button
    private lateinit var desktopModeStatus: TextView
    private lateinit var startButton: Button
    private val homes = mutableListOf<Pair<String, String>>() // label, component

    private val binderListener = Shizuku.OnBinderReceivedListener { runOnUiThread { refresh() } }
    private val binderDeadListener = Shizuku.OnBinderDeadListener { runOnUiThread { refresh() } }
    private val permissionListener =
        Shizuku.OnRequestPermissionResultListener { _, _ -> runOnUiThread { refresh() } }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_main)
        prefs = Prefs(this)

        shizukuStatus = findViewById(R.id.shizukuStatus)
        shizukuButton = findViewById(R.id.shizukuButton)
        desktopModeStatus = findViewById(R.id.desktopModeStatus)
        startButton = findViewById(R.id.startButton)

        Shizuku.addBinderReceivedListenerSticky(binderListener)
        Shizuku.addBinderDeadListener(binderDeadListener)
        Shizuku.addRequestPermissionResultListener(permissionListener)

        setupResolution()
        setupLauncher()

        shizukuButton.setOnClickListener { onShizukuButton() }
        findViewById<Button>(R.id.desktopModeButton).setOnClickListener { enableDesktopMode() }
        startButton.setOnClickListener { startDesktop() }
    }

    override fun onResume() {
        super.onResume()
        refresh()
    }

    override fun onDestroy() {
        Shizuku.removeBinderReceivedListener(binderListener)
        Shizuku.removeBinderDeadListener(binderDeadListener)
        Shizuku.removeRequestPermissionResultListener(permissionListener)
        super.onDestroy()
    }

    // ---------------------------------------------------------- Shizuku

    private fun refresh() {
        val running = Privileged.shizukuRunning()
        val granted = Privileged.shizukuGranted()
        when {
            !running -> {
                shizukuStatus.setText(R.string.shizuku_not_running)
                shizukuButton.setText(R.string.open_shizuku)
                shizukuButton.visibility = View.VISIBLE
            }
            !granted -> {
                shizukuStatus.setText(R.string.shizuku_not_granted)
                shizukuButton.setText(R.string.grant_shizuku)
                shizukuButton.visibility = View.VISIBLE
            }
            else -> {
                shizukuStatus.setText(R.string.shizuku_ready)
                shizukuButton.visibility = View.GONE
            }
        }
        startButton.isEnabled = granted
        startButton.setText(
            if (DesktopSession.displayId >= 0) R.string.resume_desktop else R.string.start_desktop
        )
        if (granted) readDesktopMode()
    }

    private fun onShizukuButton() {
        if (!Privileged.shizukuRunning()) {
            val launch = packageManager.getLaunchIntentForPackage(SHIZUKU_PACKAGE)
            startActivity(launch ?: Intent(Intent.ACTION_VIEW, Uri.parse(SHIZUKU_URL)))
            return
        }
        try {
            if (Shizuku.shouldShowRequestPermissionRationale()) {
                Toast.makeText(this, R.string.shizuku_denied_forever, Toast.LENGTH_LONG).show()
            } else {
                Shizuku.requestPermission(1)
            }
        } catch (t: Throwable) {
            Toast.makeText(this, t.message, Toast.LENGTH_LONG).show()
        }
    }

    // ------------------------------------------------------- resolution

    private fun setupResolution() {
        val group = findViewById<RadioGroup>(R.id.resolutionGroup)
        val native = Prefs.nativeLandscape(this)
        findViewById<RadioButton>(R.id.resNative).text =
            getString(R.string.res_native, native.first, native.second)
        val customRow = findViewById<View>(R.id.customRow)
        val customW = findViewById<EditText>(R.id.customWidth)
        val customH = findViewById<EditText>(R.id.customHeight)
        customW.setText(prefs.customWidth.toString())
        customH.setText(prefs.customHeight.toString())

        val idFor = mapOf(
            Prefs.PROFILE_NATIVE to R.id.resNative,
            Prefs.PROFILE_1080 to R.id.res1080,
            Prefs.PROFILE_900 to R.id.res900,
            Prefs.PROFILE_720 to R.id.res720,
            Prefs.PROFILE_CUSTOM to R.id.resCustom
        )
        group.check(idFor[prefs.profile] ?: R.id.resNative)
        customRow.visibility = if (prefs.profile == Prefs.PROFILE_CUSTOM) View.VISIBLE else View.GONE
        group.setOnCheckedChangeListener { _, checkedId ->
            prefs.profile = idFor.entries.firstOrNull { it.value == checkedId }?.key ?: Prefs.PROFILE_NATIVE
            customRow.visibility = if (checkedId == R.id.resCustom) View.VISIBLE else View.GONE
        }

        val dpiLabel = findViewById<TextView>(R.id.dpiLabel)
        val slider = findViewById<Slider>(R.id.dpiSlider)
        val dpi = prefs.effectiveDpi(this).coerceIn(120, 480)
        slider.value = (dpi - dpi % 10).toFloat()
        dpiLabel.text = getString(R.string.dpi_value, slider.value.toInt())
        slider.addOnChangeListener { _, value, _ ->
            prefs.dpi = value.toInt()
            dpiLabel.text = getString(R.string.dpi_value, value.toInt())
        }
    }

    private fun saveCustom() {
        val w = findViewById<EditText>(R.id.customWidth).text.toString().toIntOrNull()
        val h = findViewById<EditText>(R.id.customHeight).text.toString().toIntOrNull()
        if (w != null) prefs.customWidth = w
        if (h != null) prefs.customHeight = h
    }

    // --------------------------------------------------------- launcher

    private fun setupLauncher() {
        if (prefs.homeComponent == "$packageName/dev.extendroid.desktop.DeXHomeActivity") {
            // The bundled DeX home launcher was removed; fall back to the system.
            prefs.homeComponent = ""
        }
        homes.clear()
        homes.add(getString(R.string.launcher_auto) to "")
        val intent = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_SECONDARY_HOME)
        packageManager.queryIntentActivities(intent, PackageManager.MATCH_ALL).forEach {
            val comp = "${it.activityInfo.packageName}/${it.activityInfo.name}"
            homes.add("${it.loadLabel(packageManager)} (${it.activityInfo.packageName})" to comp)
        }
        val info = findViewById<TextView>(R.id.launcherInfo)
        info.text = if (homes.size > 1) getString(R.string.launcher_found, homes.size - 1)
        else getString(R.string.launcher_none)

        val spinner = findViewById<Spinner>(R.id.launcherSpinner)
        spinner.adapter = ArrayAdapter(
            this, android.R.layout.simple_spinner_dropdown_item, homes.map { it.first }
        )
        spinner.setSelection(homes.indexOfFirst { it.second == prefs.homeComponent }.coerceAtLeast(0))
        spinner.onItemSelectedListener = object : AdapterView.OnItemSelectedListener {
            override fun onItemSelected(p: AdapterView<*>?, v: View?, pos: Int, id: Long) {
                prefs.homeComponent = homes[pos].second
            }

            override fun onNothingSelected(p: AdapterView<*>?) {}
        }

        val overlay = findViewById<MaterialSwitch>(R.id.overlaySwitch)
        overlay.isEnabled = android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.R
        overlay.isChecked = prefs.useOverlay && overlay.isEnabled
        overlay.setOnCheckedChangeListener { _, checked -> prefs.useOverlay = checked }

        val decor = findViewById<MaterialSwitch>(R.id.decorSwitch)
        decor.isChecked = prefs.systemDecorations
        decor.setOnCheckedChangeListener { _, checked -> prefs.systemDecorations = checked }

        val bb = findViewById<MaterialSwitch>(R.id.bbSwitch)
        bb.isChecked = prefs.bbMode
        bb.setOnCheckedChangeListener { _, checked -> prefs.bbMode = checked }

        val bbHd = findViewById<MaterialSwitch>(R.id.bbHdSwitch)
        bbHd.isEnabled = prefs.bbMode
        bbHd.isChecked = prefs.bbRes1080
        bbHd.setOnCheckedChangeListener { _, checked -> prefs.bbRes1080 = checked }
        bb.setOnCheckedChangeListener { _, checked ->
            prefs.bbMode = checked
            bbHd.isEnabled = checked
        }
    }

    // ------------------------------------------------------ desktop mode

    private fun readDesktopMode() {
        Privileged.withService { s ->
            Thread {
                val out = try {
                    s.exec(
                        "echo $(settings get global enable_freeform_support) " +
                                "$(settings get global force_desktop_mode_on_external_displays) " +
                                "$(settings get global force_resizable_activities)"
                    )
                } catch (_: Throwable) {
                    ""
                }
                val on = out.split(" ").map { it.trim() == "1" }
                runOnUiThread {
                    desktopModeStatus.text = if (on.size == 3 && on.all { it })
                        getString(R.string.desktop_mode_on) else getString(R.string.desktop_mode_off)
                }
            }.start()
        }
    }

    private fun enableDesktopMode() {
        val ok = Privileged.withService { s ->
            Thread {
                try {
                    s.exec(
                        "settings put global enable_freeform_support 1; " +
                                "settings put global force_desktop_mode_on_external_displays 1; " +
                                "settings put global force_resizable_activities 1"
                    )
                } catch (_: Throwable) {
                }
                runOnUiThread {
                    readDesktopMode()
                    MaterialAlertDialogBuilder(this)
                        .setTitle(R.string.desktop_mode_title)
                        .setMessage(R.string.desktop_mode_reboot)
                        .setPositiveButton(android.R.string.ok, null)
                        .show()
                }
            }.start()
        }
        if (!ok) Toast.makeText(this, R.string.shizuku_needed, Toast.LENGTH_LONG).show()
    }

    // ------------------------------------------------------------ start

    private fun startDesktop() {
        saveCustom()
        if (!Privileged.shizukuGranted()) {
            Toast.makeText(this, R.string.shizuku_needed, Toast.LENGTH_LONG).show()
            return
        }
        if (prefs.useOverlay && android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.R) {
            startOverlayDesktop()
        } else {
            startActivity(Intent(this, DesktopActivity::class.java))
        }
    }

    private fun startOverlayDesktop() {
        Privileged.withService { s ->
            Thread {
                if (DesktopOverlayService.instance == null) {
                    try {
                        s.exec(DesktopOverlayService.enableCommand(this))
                    } catch (_: Throwable) {
                    }
                    for (i in 0 until 50) {
                        if (DesktopOverlayService.instance != null) break
                        android.os.SystemClock.sleep(100)
                    }
                }
                runOnUiThread {
                    val svc = DesktopOverlayService.instance
                    if (svc == null) {
                        Toast.makeText(this, R.string.a11y_failed, Toast.LENGTH_LONG).show()
                    } else {
                        svc.showDesktop()
                    }
                }
            }.start()
        }
    }

    companion object {
        const val SHIZUKU_PACKAGE = "moe.shizuku.privileged.api"
        const val SHIZUKU_URL = "https://shizuku.rikka.app/download/"
    }
}
