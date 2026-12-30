/*
 * MODUL: RecordTest.kt   LOKASI: audio/
 * APA INI: Tahap 1 - rekam mic TWS ke file WAV (dengan/tanpa peredam noise) lalu putar ulang.
 * CARA KERJA: tombol Rekam -> berkendara -> tombol Stop -> dengarkan dan bandingkan dua file.
 */
package id.asep.interkom.audio

import android.content.Context
import java.io.File
import java.io.RandomAccessFile
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.concurrent.thread

private const val WAV_HEADER = 44
private const val MAX_BYTES = MIC_RATE * 2 * 120 // stop after 2 minutes

class RecordTest(private val context: Context) {
    @Volatile private var running = false
    private var worker: Thread? = null

    fun file(noiseSuppression: Boolean) =
        File(context.getExternalFilesDir(null), if (noiseSuppression) "uji_peredam.wav" else "uji_tanpa_peredam.wav")

    fun record(noiseSuppression: Boolean, onStatus: (String) -> Unit) {
        stop()
        running = true
        worker = thread {
            try {
                val headset = routeToHeadset(context)
                Thread.sleep(1500) // Bluetooth voice link needs a moment before the mic delivers audio
                RandomAccessFile(file(noiseSuppression), "rw").use { out ->
                    out.setLength(0)
                    out.write(ByteArray(WAV_HEADER))
                    var total = 0
                    Mic(noiseSuppression).use { mic ->
                        val missing = if (noiseSuppression && !mic.hasSuppressor) " (HP ini tidak punya peredam noise)" else ""
                        onStatus("Merekam dari ${if (headset) "TWS" else "mic HP, TWS tidak terdeteksi"}$missing")
                        val frame = ByteArray(FRAME_BYTES)
                        while (running && total < MAX_BYTES && mic.read(frame)) {
                            out.write(frame)
                            total += frame.size
                        }
                    }
                    out.seek(0)
                    out.write(wavHeader(total))
                    onStatus("Tersimpan: ${total / (MIC_RATE * 2)} detik")
                }
            } catch (e: Exception) {
                onStatus("Gagal merekam: ${e.message}")
            } finally {
                releaseHeadset(context)
            }
        }
    }

    fun play(noiseSuppression: Boolean, onStatus: (String) -> Unit) {
        stop()
        val source = file(noiseSuppression)
        if (source.length() <= WAV_HEADER) return onStatus("Belum ada rekaman")
        running = true
        worker = thread {
            try {
                routeToHeadset(context)
                Thread.sleep(1500)
                val track = speaker(MIC_RATE)
                source.inputStream().use { input ->
                    input.skip(WAV_HEADER.toLong())
                    val frame = ByteArray(FRAME_BYTES)
                    onStatus("Memutar ${source.name}")
                    while (running) {
                        val n = input.read(frame)
                        if (n <= 0) break
                        track.write(frame, 0, n)
                    }
                }
                track.stop()
                track.release()
                onStatus("Selesai")
            } catch (e: Exception) {
                onStatus("Gagal memutar: ${e.message}")
            } finally {
                releaseHeadset(context)
            }
        }
    }

    fun stop() {
        running = false
        worker?.join(3000)
        worker = null
    }

    private fun wavHeader(dataBytes: Int): ByteArray = ByteBuffer.allocate(WAV_HEADER).order(ByteOrder.LITTLE_ENDIAN)
        .put("RIFF".toByteArray()).putInt(dataBytes + WAV_HEADER - 8).put("WAVEfmt ".toByteArray())
        .putInt(16).putShort(1).putShort(1).putInt(MIC_RATE).putInt(MIC_RATE * 2).putShort(2).putShort(16)
        .put("data".toByteArray()).putInt(dataBytes).array()
}
