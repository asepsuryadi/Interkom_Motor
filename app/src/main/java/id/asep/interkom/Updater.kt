/*
 * MODUL: Updater.kt
 * APA INI: update aplikasi dari HP pasangan: kirim APK sendiri, terima, lalu pasang.
 * CARA KERJA: TCP di atas Wi-Fi Direct. Android tetap meminta konfirmasi pengguna, dan hanya
 *             menerima APK yang ditandatangani kunci yang sama dengan aplikasi terpasang.
 */
package id.asep.interkom

import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageInstaller
import android.net.Uri
import android.provider.Settings
import id.asep.interkom.core.Crypto
import id.asep.interkom.core.Offer
import id.asep.interkom.core.Transfer
import java.io.DataInputStream
import java.io.DataOutputStream
import java.io.File
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.ServerSocket
import java.net.Socket

private const val PORT = 47016
private const val TIMEOUT_MS = 20_000
const val INSTALL_ACTION = "id.asep.interkom.INSTALL_STATUS"

object Updater {
    fun versionCode(context: Context): Int =
        context.packageManager.getPackageInfo(context.packageName, 0).longVersionCode.toInt()

    private fun ownApk(context: Context) = File(context.applicationInfo.sourceDir)
    private fun received(context: Context) = File(context.cacheDir, "update.apk")

    /** Blocks until the partner has downloaded our APK. announce() repeats the offer until then. */
    fun serve(context: Context, crypto: Crypto, announce: (Offer) -> Unit) {
        val apk = ownApk(context)
        val offer = apk.inputStream().use { Offer.of(it, versionCode(context)) }
        ServerSocket(PORT).use { server ->
            server.soTimeout = 1000
            var client: Socket? = null
            var attempts = TIMEOUT_MS / 1000
            while (client == null && attempts-- > 0) {
                announce(offer)
                client = runCatching { server.accept() }.getOrNull()
            }
            val socket = client ?: error("HP pasangan tidak mengambil update")
            socket.use {
                val out = DataOutputStream(it.getOutputStream().buffered())
                apk.inputStream().use { input -> Transfer.send(input, out, crypto) }
                out.flush()
            }
        }
    }

    fun download(context: Context, from: InetAddress, crypto: Crypto, offer: Offer) {
        val part = File(context.cacheDir, "update.part")
        Socket().use { socket ->
            socket.connect(InetSocketAddress(from, PORT), TIMEOUT_MS)
            socket.soTimeout = TIMEOUT_MS
            part.outputStream().use { Transfer.receive(DataInputStream(socket.getInputStream()), it, crypto, offer) }
        }
        check(part.renameTo(received(context))) { "File update tidak bisa disimpan" }
    }

    /** Call from the foreground activity. Returns a message for the user. */
    fun install(context: Context): String {
        val apk = received(context)
        if (!apk.exists()) return "Belum ada update yang diterima"
        val info = context.packageManager.getPackageArchiveInfo(apk.path, 0)
        if (info?.packageName != context.packageName) return "File itu bukan aplikasi ini"
        if (info.longVersionCode <= versionCode(context)) return "Versi yang diterima tidak lebih baru"
        if (!context.packageManager.canRequestPackageInstalls()) {
            context.startActivity(
                Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES, Uri.parse("package:${context.packageName}")),
            )
            return "Izinkan 'pasang aplikasi' untuk Interkom Motor, lalu tekan Pasang lagi"
        }
        val installer = context.packageManager.packageInstaller
        val params = PackageInstaller.SessionParams(PackageInstaller.SessionParams.MODE_FULL_INSTALL)
        val id = installer.createSession(params)
        installer.openSession(id).use { session ->
            session.openWrite("base.apk", 0, apk.length()).use { out ->
                apk.inputStream().use { it.copyTo(out) }
                session.fsync(out)
            }
            // A broadcast is not subject to the background activity start limits that hid failures before.
            val result = Intent(INSTALL_ACTION).setPackage(context.packageName)
            // The system fills in the status extras, so the PendingIntent has to be mutable.
            val flags = PendingIntent.FLAG_UPDATE_CURRENT or
                if (android.os.Build.VERSION.SDK_INT >= 31) PendingIntent.FLAG_MUTABLE else 0
            session.commit(PendingIntent.getBroadcast(context, id, result, flags).intentSender)
        }
        return "Memasang… konfirmasi dialog yang muncul. Aplikasi akan tertutup, buka lagi setelahnya."
    }
}
