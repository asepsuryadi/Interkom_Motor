/*
 * MODUL: MainActivity.kt
 * APA INI: layar aplikasi: isi nama, awal (gabung/buat grup), ngobrol (daftar rider), dan Alat.
 * CARA KERJA: tiap pergantian layar dibangun ulang; bagian yang berubah saat ngobrol diperbarui
 *             dari IntercomService.state.
 */
package id.asep.interkom

import android.Manifest
import android.annotation.SuppressLint
import android.app.Activity
import android.app.AlertDialog
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.PackageInstaller
import android.content.pm.PackageManager
import android.graphics.Typeface
import android.os.Build
import android.os.Bundle
import android.text.InputFilter
import android.text.InputType
import android.view.Gravity
import android.view.WindowInsets
import android.view.WindowManager
import android.widget.*
import id.asep.interkom.audio.RecordTest
import id.asep.interkom.audio.headsetName
import id.asep.interkom.core.MAX_NAME
import id.asep.interkom.core.Rider
import id.asep.interkom.core.Via
import java.security.SecureRandom

private const val PREF_CODE = "code"
private const val PREF_NAME = "name"
private const val CODE_LENGTH = 6
private val LOCATION = listOf(Manifest.permission.ACCESS_FINE_LOCATION, Manifest.permission.ACCESS_COARSE_LOCATION)

private enum class Screen { NAME, HELP, HOME, TALK, TOOLS }

class MainActivity : Activity() {
    private val prefs by lazy { getSharedPreferences(PREFS, MODE_PRIVATE) }
    private lateinit var recorder: RecordTest
    private lateinit var content: LinearLayout
    private lateinit var nav: LinearLayout
    private var screen = Screen.HOME
    private var toolsOpen = false
    private var helpOpen = false
    private var helpStep = 0
    private var toolMessage = ""
    private var codeField: EditText? = null
    private var live: (() -> Unit)? = null // refreshes the changing parts of the current screen

    private val installStatus = object : BroadcastReceiver() {
        @Suppress("DEPRECATION")
        override fun onReceive(context: Context, intent: Intent) {
            when (val status = intent.getIntExtra(PackageInstaller.EXTRA_STATUS, PackageInstaller.STATUS_FAILURE)) {
                PackageInstaller.STATUS_PENDING_USER_ACTION ->
                    intent.getParcelableExtra<Intent>(Intent.EXTRA_INTENT)?.let(::startActivity)
                PackageInstaller.STATUS_SUCCESS -> toolStatus("Update terpasang")
                else -> toolStatus(
                    "Pemasangan GAGAL ($status): ${intent.getStringExtra(PackageInstaller.EXTRA_STATUS_MESSAGE)}. " +
                        "Tekan Pasang update lagi dan setujui semua dialog.",
                )
            }
        }
    }

    @SuppressLint("UnspecifiedRegisterReceiverFlag") // the flag only exists from Android 13
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        recorder = RecordTest(applicationContext)
        EventLog.init(applicationContext)
        val filter = IntentFilter(INSTALL_ACTION)
        if (Build.VERSION.SDK_INT >= 33) registerReceiver(installStatus, filter, RECEIVER_NOT_EXPORTED)
        else registerReceiver(installStatus, filter)

        content = column().apply { setPadding(dp(18), dp(14), dp(18), dp(18)) }
        nav = LinearLayout(this)
        val root = column().apply {
            setBackgroundColor(Palette.BACKGROUND)
            add(ScrollView(context).apply { isFillViewport = true; addView(content) }, 0, height = 0, weight = 1f)
            add(nav, 0)
            // Android 15 draws apps behind the system bars, so keep clear of them.
            setOnApplyWindowInsetsListener { view, insets ->
                if (Build.VERSION.SDK_INT >= 30) {
                    val bars = insets.getInsets(WindowInsets.Type.systemBars() or WindowInsets.Type.ime())
                    view.setPadding(bars.left, bars.top, bars.right, bars.bottom)
                } else {
                    @Suppress("DEPRECATION")
                    view.setPadding(0, insets.systemWindowInsetTop, 0, insets.systemWindowInsetBottom)
                }
                insets
            }
        }
        setContentView(root)
        show()
        requestMissing()
    }

    private fun name() = prefs.getString(PREF_NAME, "").orEmpty()

    private fun wantedScreen() = when {
        name().isEmpty() -> Screen.NAME
        helpOpen -> Screen.HELP
        toolsOpen -> Screen.TOOLS
        IntercomService.state.active -> Screen.TALK
        else -> Screen.HOME
    }

    private fun show() {
        screen = wantedScreen()
        content.removeAllViews()
        codeField = null
        live = null
        when (screen) {
            Screen.NAME -> nameScreen()
            Screen.HELP -> helpScreen()
            Screen.HOME -> homeScreen()
            Screen.TALK -> talkScreen()
            Screen.TOOLS -> toolsScreen()
        }
        buildNav()
        live?.invoke()
    }

    private fun refresh() {
        if (wantedScreen() != screen) show() else live?.invoke()
    }

    private fun buildNav() {
        nav.removeAllViews()
        if (screen == Screen.NAME || screen == Screen.HELP) return
        fun tab(title: String, tools: Boolean) {
            val color = if (toolsOpen == tools) Palette.AMBER else Palette.MUTED
            nav.addView(
                label(title, 16f, color, bold = true).apply {
                    gravity = Gravity.CENTER
                    minHeight = dp(56)
                    setOnClickListener {
                        toolsOpen = tools
                        show()
                    }
                },
                LinearLayout.LayoutParams(0, dp(56), 1f),
            )
        }
        tab("Interkom", false)
        tab("Alat", true)
    }

    private fun nameInput(value: String) = EditText(this).apply {
        setText(value)
        setSelectAllOnFocus(true)
        textSize = 22f
        setTextColor(Palette.TEXT)
        inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_CAP_WORDS
        filters = arrayOf(InputFilter.LengthFilter(MAX_NAME))
    }

    private fun saveName(value: String) {
        prefs.edit().putString(PREF_NAME, value.trim().ifEmpty { Build.MODEL.take(MAX_NAME) }).apply()
    }

    private fun nameScreen() {
        content.add(label("Siapa namamu?", 26f, bold = true), 40)
        content.add(label("Nama ini yang dilihat rider lain.", 15f, Palette.MUTED))
        val input = nameInput(Build.MODEL.take(MAX_NAME))
        content.add(input, 20)
        content.add(action("Simpan", Palette.AMBER, Palette.ON_AMBER) {
            saveName(input.text.toString())
            openHelp(true)
        }, 24)
    }

    private fun editName() {
        val input = nameInput(name())
        AlertDialog.Builder(this).setTitle("Nama kamu").setView(input)
            .setPositiveButton("Simpan") { _, _ ->
                saveName(input.text.toString())
                show()
                if (IntercomService.state.active) toast("Nama baru dipakai setelah Berhenti lalu gabung lagi")
            }
            .setNegativeButton("Batal", null).show()
    }

    private fun toast(message: String) = Toast.makeText(this, message, Toast.LENGTH_LONG).show()

    private fun homeScreen() {
        content.add(LinearLayout(this).apply {
            gravity = Gravity.CENTER_VERTICAL
            addView(label("Interkom Motor", 24f, bold = true), LinearLayout.LayoutParams(0, -2, 1f))
            addView(label("Cara pakai", 15f, Palette.AMBER, bold = true).apply {
                gravity = Gravity.CENTER
                minHeight = dp(48)
                setPadding(dp(12), 0, 0, 0)
                setOnClickListener { openHelp(true) }
            })
        }, 0)
        val headset = headsetName(this)
        content.add(
            row(headset ?: "TWS belum tersambung", "", if (headset != null) "TWS siap" else "sambungkan dulu",
                if (headset != null) Palette.GREEN else Palette.LOST),
            16,
        )
        val card = column().apply {
            background = box(Palette.CARD)
            gravity = Gravity.CENTER_HORIZONTAL
            setPadding(dp(14), dp(16), dp(14), dp(10))
        }
        card.add(label("Kode grup", 13f, Palette.MUTED).apply { gravity = Gravity.CENTER }, 0)
        codeField = EditText(this).apply {
            setText(prefs.getString(PREF_CODE, ""))
            hint = "000000"
            setHintTextColor(Palette.OUTLINE)
            textSize = 40f
            setTextColor(Palette.TEXT)
            typeface = Typeface.MONOSPACE
            letterSpacing = 0.15f
            gravity = Gravity.CENTER
            inputType = InputType.TYPE_CLASS_NUMBER
            filters = arrayOf(InputFilter.LengthFilter(CODE_LENGTH))
        }.also { card.add(it, 0) }
        card.add(
            label("Kode baru", 14f, Palette.AMBER).apply {
                gravity = Gravity.CENTER
                minHeight = dp(44)
                setOnClickListener { newCode() }
            },
            0,
        )
        content.add(card, 12)
        content.add(action("Gabung", Palette.AMBER, Palette.ON_AMBER) {
            val code = codeField?.text.toString()
            if (code.length == CODE_LENGTH) talk(host = false, code) else toast("Isi 6 digit kode dari pembuat grup")
        }, 16)
        content.add(action("Buat grup", Palette.BACKGROUND, Palette.TEXT, Palette.OUTLINE) {
            // Reuses the saved (or typed) code, so members do not have to retype it every ride.
            talk(host = true, codeField?.text.toString().takeIf { it.length == CODE_LENGTH } ?: newCode())
        }, 10)
        content.add(label("Kamu: ${name()}  ·  ubah", 15f, Palette.MUTED).apply {
            gravity = Gravity.CENTER
            minHeight = dp(48)
            setOnClickListener { editName() }
        }, 10)
        val message = label("", 14f, Palette.LOST).also { content.add(it, 4) }
        live = { message.text = IntercomService.lastStatus }
    }

    private fun newCode(): String {
        val code = (100_000 + SecureRandom().nextInt(900_000)).toString()
        codeField?.setText(code)
        prefs.edit().putString(PREF_CODE, code).apply()
        return code
    }

    private fun talk(host: Boolean, code: String) {
        if (!ready()) return
        recorder.stop()
        prefs.edit().putString(PREF_CODE, code).apply()
        IntercomService.start(this, host, code, name())
    }

    private fun talkScreen() {
        val headset = headsetName(this) ?: "tanpa TWS"
        content.add(label("Kode ${IntercomService.state.code}  ·  $headset", 14f, Palette.MUTED), 0)
        content.add(
            label(if (IntercomService.state.host) "Kamu HOST" else "Kamu RIDER", 15f, Palette.ON_AMBER, bold = true).apply {
                background = box(Palette.AMBER, radius = 8)
                setPadding(dp(10), dp(4), dp(10), dp(4))
            },
            8, width = -2,
        )
        val count = label("0", 48f, Palette.GREEN, bold = true)
        val caption = label("", 18f)
        content.add(LinearLayout(this).apply {
            gravity = Gravity.BOTTOM
            addView(count)
            addView(caption.apply { setPadding(dp(10), 0, 0, dp(10)) })
        }, 4)
        val list = column().also { content.add(it, 0) }
        val mode = toggle("", false) {}.also { content.add(it, 10) }
        val notice = label("", 14f, Palette.LOST).also { content.add(it, 0) }
        val voice = label("", 15f, Palette.MUTED).also { content.add(it, 8) }
        val message = label("", 14f, Palette.AMBER).also { content.add(it, 6) }
        val gps = label("", 13f, Palette.MUTED).also { content.add(it, 4) }
        content.add(Space(this), 0, height = 0, weight = 1f)
        content.add(action("Berhenti", Palette.RED, Palette.TEXT, height = 88) { IntercomService.stop(this) }, 14)

        var shown: List<Rider>? = null
        live = {
            val state = IntercomService.state
            val connected = state.riders.count { it.lostSeconds == 0 }
            count.text = connected.toString()
            count.setTextColor(if (connected > 0) Palette.GREEN else Palette.MUTED)
            caption.text = if (connected > 0) "rider terhubung" else "mencari rider lain"
            voice.text = if (state.sending) "● Suaramu sedang terkirim (${name()})" else "○ Kamu diam (${name()})"
            if (state.muted) voice.text = "Mic mati (${name()})"
            voice.setTextColor(if (state.sending) Palette.AMBER else Palette.MUTED)
            val forced = !state.host && state.broadcast
            mode.show(
                if (state.host) "Siaran host (hanya kamu yang bicara)" else "Mode dengar (dengar host saja, mic mati)",
                if (state.host) state.broadcast else state.listenOnly || forced,
            ) { on -> IntercomService.setAudience(this, state.host, on) }
            // Without a host there is nobody to listen to; switching off stays possible.
            mode.isEnabled = !forced && (state.host || state.hostReachable || state.listenOnly)
            notice.text = when {
                forced -> "Host sedang siaran, mic kamu dimatikan"
                !state.host && !state.hostReachable ->
                    "Belum ada host yang terhubung. Salah satu harus menekan Buat grup." +
                        if (state.muted) " Selama mode dengar aktif, tidak ada suara." else ""
                else -> ""
            }
            message.text = IntercomService.lastStatus
            gps.text = state.gps
            if (state.riders != shown) {
                shown = state.riders
                list.removeAllViews()
                state.riders.forEach { list.add(riderRow(it), 8) }
            }
        }
    }

    private fun riderRow(rider: Rider): LinearLayout {
        val path = listOfNotNull(
            if (rider.host) "host" else null,
            when (rider.via) {
                Via.WIFI -> "langsung, Wi-Fi"
                Via.BLE -> "langsung, BLE"
                Via.RELAY -> "lewat perantara"
            },
            if (rider.listening) "hanya mendengar" else null,
        ).joinToString("  ·  ")
        val distance = rider.distance.orEmpty()
        return when {
            rider.lostSeconds > 0 -> row(
                rider.name, "terputus ${rider.lostSeconds} detik lalu",
                if (distance.isEmpty()) "terputus" else "terakhir $distance",
                Palette.LOST, Palette.BACKGROUND, Palette.OUTLINE,
            )
            rider.speaking -> row(rider.name, "$path  ·  bicara", distance, Palette.AMBER, stroke = Palette.AMBER)
            else -> row(rider.name, path, distance, Palette.TEXT)
        }
    }

    private fun openHelp(open: Boolean) {
        helpOpen = open
        helpStep = 0
        show()
    }

    private fun goToStep(step: Int) {
        helpStep = step
        show()
    }

    /** One tutorial step per page: Lanjut / Kembali, or Lewati to leave at any time. */
    private fun helpScreen() {
        val section = TUTORIAL[helpStep]
        val last = helpStep == TUTORIAL.lastIndex
        content.add(LinearLayout(this).apply {
            gravity = Gravity.CENTER_VERTICAL
            addView(label("Langkah ${helpStep + 1} dari ${TUTORIAL.size}", 14f, Palette.MUTED),
                LinearLayout.LayoutParams(0, -2, 1f))
            addView(label(if (last) "" else "Lewati", 16f, Palette.AMBER, bold = true).apply {
                gravity = Gravity.CENTER
                minWidth = dp(64)
                minHeight = dp(48)
                setOnClickListener { openHelp(false) }
            })
        }, 0)
        val progress = LinearLayout(this)
        TUTORIAL.indices.forEach { i ->
            val bar = android.view.View(this).apply {
                background = box(if (i <= helpStep) Palette.AMBER else Palette.CARD, radius = 3)
            }
            progress.addView(bar, LinearLayout.LayoutParams(0, dp(6), 1f).apply { marginEnd = dp(4) })
        }
        content.add(progress, 4)
        content.add(label(section.title, 26f, bold = true), 24)
        section.lines.forEach { content.add(label("•  $it", 18f), 14) }
        content.add(Space(this), 0, height = 0, weight = 1f)
        content.add(action(if (last) "Mengerti" else "Lanjut", Palette.AMBER, Palette.ON_AMBER) {
            if (last) openHelp(false) else goToStep(helpStep + 1)
        }, 20)
        if (helpStep > 0) {
            content.add(action("Kembali", Palette.BACKGROUND, Palette.TEXT, Palette.OUTLINE) { goToStep(helpStep - 1) }, 10)
        }
    }

    @Deprecated("Deprecated in Java")
    override fun onBackPressed() {
        when {
            helpOpen && helpStep > 0 -> goToStep(helpStep - 1)
            helpOpen -> openHelp(false)
            toolsOpen -> {
                toolsOpen = false
                show()
            }
            // Keep the screen and the ride as they are; the launcher or notification brings it back.
            IntercomService.state.active -> moveTaskToBack(true)
            else -> @Suppress("DEPRECATION") super.onBackPressed()
        }
    }

    private fun toolsScreen() {
        content.add(label("Alat", 24f, bold = true), 4)
        content.add(action("Cara pakai", Palette.BACKGROUND, Palette.TEXT, Palette.OUTLINE) { openHelp(true) }, 10)
        content.add(label("Update aplikasi (versi ${Updater.versionCode(this)})", 18f, bold = true), 18)
        val status = label("", 14f, Palette.AMBER).also { content.add(it, 6) }
        content.add(action("Kirim update ke rider terdekat", Palette.CARD, Palette.TEXT) {
            toolMessage = ""
            if (IntercomService.state.active) IntercomService.sendUpdate(this) else toolStatus("Sambungkan ke grup dulu")
        }, 10)
        content.add(action("Pasang update", Palette.CARD, Palette.TEXT) {
            toolStatus(runCatching { Updater.install(this) }.getOrElse { "Gagal memasang: ${it.message}" })
        }, 10)

        content.add(toggle("Bagikan lokasiku ke grup (untuk jarak antar rider)", prefs.getBoolean(PREF_SHARE_LOCATION, false)) { on ->
            prefs.edit().putBoolean(PREF_SHARE_LOCATION, on).apply()
            if (on && !hasLocationPermission(this)) requestLocation()
        }, 20)

        content.add(action("Bagikan log", Palette.CARD, Palette.TEXT) { shareLog() }, 10)

        content.add(label("Uji mic TWS (rekam sebelum jalan)", 18f, bold = true), 24)
        fun test(title: String, run: () -> Unit) = content.add(action(title, Palette.CARD, Palette.TEXT) {
            if (IntercomService.state.active) toolStatus("Berhenti ngobrol dulu sebelum uji rekam")
            else if (ready()) run()
        }, 10)
        test("Rekam dengan peredam noise") { recorder.record(true, ::toolStatus) }
        test("Rekam tanpa peredam") { recorder.record(false, ::toolStatus) }
        test("Putar hasil dengan peredam") { recorder.play(true, ::toolStatus) }
        test("Putar hasil tanpa peredam") { recorder.play(false, ::toolStatus) }
        content.add(action("Stop rekam / putar", Palette.BACKGROUND, Palette.TEXT, Palette.OUTLINE) { recorder.stop() }, 10)
        live = { status.text = toolMessage.ifEmpty { IntercomService.lastStatus } }
    }

    private fun shareLog() {
        val uri = runCatching { EventLog.export(this) }.getOrNull()
            ?: return toast("Belum ada log. Mulai satu percakapan dulu.")
        val send = Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_STREAM, uri)
            .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        startActivity(Intent.createChooser(send, "Bagikan log"))
        toolStatus("Log juga tersimpan di folder Download")
    }

    /** Messages for the Alat screen; safe to call from any thread. */
    private fun toolStatus(message: String) = runOnUiThread {
        toolMessage = message
        refresh()
    }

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
        // Location and notification permissions are optional: talking works without them.
        if (prefs.getBoolean(PREF_SHARE_LOCATION, false) && !hasLocationPermission(this)) ask += LOCATION
        if (Build.VERSION.SDK_INT >= 33) ask += Manifest.permission.POST_NOTIFICATIONS
        if (ask.isNotEmpty()) requestPermissions(ask.toTypedArray(), 1)
    }

    private fun requestLocation() = requestPermissions(LOCATION.toTypedArray(), 2)

    private fun ready(): Boolean {
        if (missing().isEmpty()) return true
        toast("Izinkan mic, perangkat sekitar, dan lokasi dulu (atau lewat Setelan aplikasi)")
        requestMissing()
        return false
    }

    override fun onResume() {
        super.onResume()
        IntercomService.listener = { runOnUiThread { refresh() } }
        if (screen == Screen.HOME) show() else refresh() // the headset may have changed
    }

    override fun onPause() {
        IntercomService.listener = null
        super.onPause()
    }

    override fun onDestroy() {
        unregisterReceiver(installStatus)
        recorder.stop()
        super.onDestroy()
    }
}
