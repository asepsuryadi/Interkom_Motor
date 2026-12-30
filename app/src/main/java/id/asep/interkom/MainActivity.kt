/*
 * MODUL: MainActivity.kt
 * APA INI: satu layar: interkom (buat grup/gabung/stop) dan uji rekam mic TWS.
 */
package id.asep.interkom

import android.Manifest
import android.app.Activity
import android.content.Intent
import android.content.pm.PackageInstaller
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import android.text.InputType
import android.view.WindowManager
import android.widget.*
import id.asep.interkom.audio.RecordTest
import java.security.SecureRandom

private const val PREF_CODE = "code"
private const val CODE_LENGTH = 6

class MainActivity : Activity() {
    private lateinit var status: TextView
    private lateinit var codeField: EditText
    private lateinit var recorder: RecordTest
    private val prefs by lazy { getSharedPreferences("interkom", MODE_PRIVATE) }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        recorder = RecordTest(applicationContext)

        val pad = (20 * resources.displayMetrics.density).toInt()
        val layout = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(pad, pad * 2, pad, pad)
        }
        fun text(value: String, size: Float) = TextView(this).apply {
            text = value
            textSize = size
            setPadding(0, pad / 2, 0, pad / 2)
        }.also(layout::addView)
        fun button(label: String, action: () -> Unit) = Button(this).apply {
            text = label
            textSize = 18f
            minHeight = pad * 3
            setOnClickListener { if (ready()) action() }
        }.also(layout::addView)

        text("Interkom Motor", 26f)
        status = text(IntercomService.lastStatus, 18f)
        codeField = EditText(this).apply {
            hint = "Kode 6 digit grup"
            setText(prefs.getString(PREF_CODE, ""))
            inputType = InputType.TYPE_CLASS_NUMBER
            textSize = 22f
        }.also(layout::addView)

        button("Buat grup") {
            // Reuses the saved (or typed) code, so members do not have to retype it every ride.
            val code = codeField.text.toString().takeIf { it.length == CODE_LENGTH } ?: newCode()
            talk(host = true, code)
        }
        button("Gabung") {
            val code = codeField.text.toString()
            if (code.length == CODE_LENGTH) talk(host = false, code) else show("Isi 6 digit kode dari pembuat grup")
        }
        button("Kode baru") {
            if (IntercomService.active) show("Tekan Stop dulu")
            else show("Kode baru ${newCode()}, beri tahu semua anggota")
        }
        button("Stop") {
            recorder.stop()
            IntercomService.stop(this)
        }

        text("Update aplikasi (versi ${Updater.versionCode(this)})", 20f)
        button("Kirim update ke rider terdekat") {
            if (IntercomService.active) IntercomService.sendUpdate(this) else show("Sambungkan ke grup dulu")
        }
        button("Pasang update") {
            show(runCatching { Updater.install(this) }.getOrElse { "Gagal memasang: ${it.message}" })
        }

        text("Uji mic TWS (rekam sebelum jalan)", 20f)
        button("Rekam dengan peredam noise") { test { recorder.record(true, ::show) } }
        button("Rekam tanpa peredam") { test { recorder.record(false, ::show) } }
        button("Putar hasil dengan peredam") { test { recorder.play(true, ::show) } }
        button("Putar hasil tanpa peredam") { test { recorder.play(false, ::show) } }

        setContentView(ScrollView(this).apply { addView(layout) })
        requestMissing()
    }

    @Suppress("DEPRECATION")
    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        if (intent.action != INSTALL_ACTION) return
        when (val status = intent.getIntExtra(PackageInstaller.EXTRA_STATUS, PackageInstaller.STATUS_FAILURE)) {
            PackageInstaller.STATUS_PENDING_USER_ACTION ->
                intent.getParcelableExtra<Intent>(Intent.EXTRA_INTENT)?.let(::startActivity)
            PackageInstaller.STATUS_SUCCESS -> show("Update terpasang")
            else -> show("Gagal memasang ($status): ${intent.getStringExtra(PackageInstaller.EXTRA_STATUS_MESSAGE)}")
        }
    }

    private fun newCode(): String {
        val code = (100_000 + SecureRandom().nextInt(900_000)).toString()
        codeField.setText(code)
        prefs.edit().putString(PREF_CODE, code).apply()
        return code
    }

    private fun talk(host: Boolean, code: String) {
        if (IntercomService.active) return show("Tekan Stop dulu")
        codeField.setText(code)
        prefs.edit().putString(PREF_CODE, code).apply()
        recorder.stop()
        IntercomService.start(this, host, code)
    }

    private fun test(action: () -> Unit) {
        if (IntercomService.active) show("Tekan Stop dulu sebelum uji rekam") else action()
    }

    private fun show(message: String) = runOnUiThread { status.text = message }

    private fun needed() = buildList {
        add(Manifest.permission.RECORD_AUDIO)
        if (Build.VERSION.SDK_INT >= 31) {
            add(Manifest.permission.BLUETOOTH_CONNECT)
            add(Manifest.permission.BLUETOOTH_SCAN)
            add(Manifest.permission.BLUETOOTH_ADVERTISE)
        }
        if (Build.VERSION.SDK_INT >= 33) {
            add(Manifest.permission.NEARBY_WIFI_DEVICES)
        } else {
            add(Manifest.permission.ACCESS_FINE_LOCATION)
            add(Manifest.permission.ACCESS_COARSE_LOCATION)
        }
    }

    private fun missing() = needed().filter { checkSelfPermission(it) != PackageManager.PERMISSION_GRANTED }

    private fun requestMissing() {
        val ask = missing().toMutableList()
        // Notification permission is optional: the service runs without it.
        if (Build.VERSION.SDK_INT >= 33) ask += Manifest.permission.POST_NOTIFICATIONS
        if (ask.isNotEmpty()) requestPermissions(ask.toTypedArray(), 1)
    }

    private fun ready(): Boolean {
        if (missing().isEmpty()) return true
        show("Izinkan mic, perangkat sekitar, dan lokasi dulu (atau lewat Setelan aplikasi)")
        requestMissing()
        return false
    }

    override fun onResume() {
        super.onResume()
        IntercomService.listener = ::show
        status.text = IntercomService.lastStatus
    }

    override fun onPause() {
        IntercomService.listener = null
        super.onPause()
    }

    override fun onDestroy() {
        recorder.stop()
        super.onDestroy()
    }
}
