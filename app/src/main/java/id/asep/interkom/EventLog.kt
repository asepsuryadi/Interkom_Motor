/*
 * MODUL: EventLog.kt
 * APA INI: catatan sambungan ke file di HP, untuk dibaca setelah uji jalan.
 * CARA KERJA: satu baris per kejadian; kalau file penuh, diganti dan satu file lama disimpan.
 *             Tidak berisi suara, posisi, nama rider, atau kode grup.
 */
package id.asep.interkom

import android.content.ContentValues
import android.content.Context
import android.net.Uri
import android.provider.MediaStore
import java.io.File
import java.io.IOException
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

private const val MAX_BYTES = 1_000_000L // about 7 hours of 2-second statistics

object EventLog {
    private var file: File? = null
    private val time = SimpleDateFormat("MM-dd HH:mm:ss", Locale.US)

    @Synchronized
    fun init(context: Context) {
        file = File(context.filesDir, "interkom-log.txt")
    }

    @Synchronized
    fun add(line: String) {
        val target = file ?: return
        try {
            if (target.length() > MAX_BYTES) target.renameTo(File(target.path + ".1"))
            target.appendText("${time.format(Date())} $line\n")
        } catch (e: IOException) {
            // A full disk must not stop the intercom.
        }
    }

    /** Copies the log to Downloads and returns a URI other apps can read, or null if empty. */
    @Synchronized
    fun export(context: Context): Uri? {
        val current = file ?: return null
        val parts = listOf(File(current.path + ".1"), current).filter { it.exists() }
        if (parts.isEmpty()) return null
        val values = ContentValues().apply {
            put(MediaStore.Downloads.DISPLAY_NAME, "interkom-log-${System.currentTimeMillis() / 1000}.txt")
            put(MediaStore.Downloads.MIME_TYPE, "text/plain")
        }
        val resolver = context.contentResolver
        val uri = resolver.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, values) ?: return null
        resolver.openOutputStream(uri)?.use { out -> parts.forEach { part -> part.inputStream().use { it.copyTo(out) } } }
        return uri
    }
}
