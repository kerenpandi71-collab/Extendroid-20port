package dev.legendsayantan.extendroid

import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.view.View
import android.widget.AdapterView
import android.widget.ArrayAdapter
import android.widget.Spinner
import android.widget.TextView
import android.widget.Toast
import androidx.appcompat.app.AppCompatActivity
import com.google.android.material.button.MaterialButton
import com.google.android.material.materialswitch.MaterialSwitch
import com.google.android.material.slider.Slider
import rikka.shizuku.Shizuku
import java.util.concurrent.Executors

class MainActivity : AppCompatActivity() {

    private lateinit var prefs: Prefs
    private lateinit var tvShizuku: TextView
    private lateinit var btnShizuku: MaterialButton
    private lateinit var btnStart: MaterialButton
    private lateinit var tvLauncherHint: TextView
    private val io = Executors.newSingleThreadExecutor()

    private val scales = intArrayOf(100, 85, 75, 60, 50)

    private val binderReceived = Shizuku.OnBinderReceivedListener { runOnUiThread { refresh() } }
    private val binderDead = Shizuku.OnBinderDeadListener { runOnUiThread { refresh() } }
    private val permissionResult = Shizuku.OnRequestPermissionResultListener { _, _ ->
        runOnUiThread { refresh() }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_main)
        prefs = Prefs(this)

        tvShizuku = findViewById(R.id.tvShizuku)
        btnShizuku = findViewById(R.id.btnShizuku)
        btnStart = findViewById(R.id.btnStart)
        tvLauncherHint = findViewById(R.id.tvLauncherHint)

        Shizuku.addBinderReceivedListenerSticky(binderReceived)
        Shizuku.addBinderDeadListener(binderDead)
        Shizuku.addRequestPermissionResultListener(permissionResult)

        setupResolution()
        setupDpi()
        setupLauncher()
        setupSwitches()

        btnStart.setOnClickListener {
            startActivity(Intent(this, DesktopActivity::class.java))
        }
        findViewById<MaterialButton>(R.id.btnRestore).setOnClickListener {
            if (!Privileged.isReady(this)) {
                toast("Shizuku belum siap")
                return@setOnClickListener
            }
            io.execute {
                val log = SystemTweaks.restoreGlobals(prefs)
                runOnUiThread {
                    toast(if (log.isEmpty()) "Tidak ada pengaturan yang perlu dipulihkan" else "Pengaturan sistem dipulihkan")
                }
            }
        }
    }

    override fun onResume() {
        super.onResume()
        refresh()
    }

    override fun onDestroy() {
        Shizuku.removeBinderReceivedListener(binderReceived)
        Shizuku.removeBinderDeadListener(binderDead)
        Shizuku.removeRequestPermissionResultListener(permissionResult)
        io.shutdown()
        super.onDestroy()
    }

    private fun refresh() {
        val state = Privileged.state(this)
        btnStart.isEnabled = state == Privileged.State.READY
        when (state) {
            Privileged.State.NOT_INSTALLED -> {
                tvShizuku.text = "Shizuku belum terpasang. Pasang Shizuku lalu jalankan lewat Wireless debugging."
                btnShizuku.visibility = View.VISIBLE
                btnShizuku.text = "Unduh Shizuku"
                btnShizuku.setOnClickListener {
                    startActivity(Intent(Intent.ACTION_VIEW, Uri.parse("https://shizuku.rikka.app/download/")))
                }
            }
            Privileged.State.NOT_RUNNING -> {
                tvShizuku.text = "Shizuku terpasang tapi belum berjalan. Buka Shizuku dan tekan Start."
                btnShizuku.visibility = View.VISIBLE
                btnShizuku.text = "Buka Shizuku"
                btnShizuku.setOnClickListener {
                    packageManager.getLaunchIntentForPackage(Privileged.SHIZUKU_PACKAGE)?.let { startActivity(it) }
                }
            }
            Privileged.State.NO_PERMISSION -> {
                tvShizuku.text = "Shizuku berjalan. Izinkan Extendroid Desktop memakainya."
                btnShizuku.visibility = View.VISIBLE
                btnShizuku.text = "Beri izin"
                btnShizuku.setOnClickListener { Shizuku.requestPermission(REQUEST_SHIZUKU) }
            }
            Privileged.State.READY -> {
                val mode = when (Privileged.serverUid()) {
                    0 -> "root (jika display ditolak, jalankan Shizuku lewat Wireless debugging)"
                    2000 -> "ADB / shell"
                    else -> "aktif"
                }
                tvShizuku.text = "Siap. Shizuku: $mode"
                btnShizuku.visibility = View.GONE
            }
        }
    }

    private fun setupResolution() {
        val spinner = findViewById<Spinner>(R.id.spScale)
        val labels = scales.map { if (it == 100) "Native layar HP (100%)" else "$it% dari layar HP" }
        spinner.adapter = ArrayAdapter(this, android.R.layout.simple_spinner_dropdown_item, labels)
        spinner.setSelection(scales.indexOf(prefs.scalePercent).coerceAtLeast(0))
        spinner.onItemSelectedListener = simpleListener { prefs.scalePercent = scales[it] }
    }

    private fun setupDpi() {
        val slider = findViewById<Slider>(R.id.sliderDpi)
        val label = findViewById<TextView>(R.id.tvDpi)
        val start = ((prefs.dpi.coerceIn(120, 480) / 10) * 10).toFloat()
        slider.value = start
        label.text = "Kepadatan (DPI): ${start.toInt()}  ·  kecil = lebih luas"
        slider.addOnChangeListener { _, value, _ ->
            prefs.dpi = value.toInt()
            label.text = "Kepadatan (DPI): ${value.toInt()}  ·  kecil = lebih luas"
        }
    }

    private fun setupLauncher() {
        val spinner = findViewById<Spinner>(R.id.spLauncher)
        val homes = SystemTweaks.secondaryHomes(this)
        val defaultPkg = SystemTweaks.defaultHomePackage(this)
        val options = listOf(SystemTweaks.LauncherOption(null, "Bawaan HP (${defaultPkg ?: "otomatis"})")) + homes
        spinner.adapter = ArrayAdapter(this, android.R.layout.simple_spinner_dropdown_item, options.map { it.label })
        val current = options.indexOfFirst { it.component?.flattenToString() == prefs.launcher }
        spinner.setSelection(current.coerceAtLeast(0))
        spinner.onItemSelectedListener = simpleListener {
            prefs.launcher = options[it].component?.flattenToString() ?: ""
            updateLauncherHint()
        }
        updateLauncherHint()
    }

    private fun updateLauncherHint() {
        val resolved = SystemTweaks.resolveLauncher(this, prefs)
        tvLauncherHint.text = if (resolved == null) {
            "Tidak ada launcher dengan dukungan secondary display. Android akan memakai launcher sistemnya."
        } else {
            "Dipakai: ${resolved.flattenToShortString()}"
        }
    }

    private fun setupSwitches() {
        findViewById<MaterialSwitch>(R.id.swDesktopMode).apply {
            isChecked = prefs.desktopMode
            setOnCheckedChangeListener { _, v -> prefs.desktopMode = v }
        }
        findViewById<MaterialSwitch>(R.id.swIme).apply {
            isChecked = prefs.imeOnDesktop
            setOnCheckedChangeListener { _, v -> prefs.imeOnDesktop = v }
        }
        findViewById<MaterialSwitch>(R.id.swRestore).apply {
            isChecked = prefs.restoreOnExit
            setOnCheckedChangeListener { _, v -> prefs.restoreOnExit = v }
        }
    }

    private fun simpleListener(onPick: (Int) -> Unit) = object : AdapterView.OnItemSelectedListener {
        override fun onItemSelected(parent: AdapterView<*>?, view: View?, position: Int, id: Long) = onPick(position)
        override fun onNothingSelected(parent: AdapterView<*>?) = Unit
    }

    private fun toast(msg: String) = Toast.makeText(this, msg, Toast.LENGTH_SHORT).show()

    private companion object {
        const val REQUEST_SHIZUKU = 42
    }
}
