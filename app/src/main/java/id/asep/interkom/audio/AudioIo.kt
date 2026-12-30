/*
 * MODUL: AudioIo.kt   LOKASI: audio/
 * APA INI: mengarahkan suara ke TWS dan membuka mic/speaker untuk percakapan.
 * CARA KERJA: mode komunikasi -> pilih perangkat Bluetooth -> AudioRecord 16 kHz + peredam noise bawaan HP.
 * CATATAN: izin RECORD_AUDIO sudah diminta MainActivity sebelum kelas ini dipakai.
 */
package id.asep.interkom.audio

import android.annotation.SuppressLint
import android.content.Context
import android.media.*
import android.media.audiofx.AcousticEchoCanceler
import android.media.audiofx.NoiseSuppressor
import android.os.Build

const val MIC_RATE = 16_000
const val FRAME_MS = 20
const val FRAME_BYTES = MIC_RATE / 1000 * FRAME_MS * 2 // 16-bit mono

/** Routes call audio to the TWS. Returns false when no Bluetooth headset is available. */
@Suppress("DEPRECATION")
fun routeToHeadset(context: Context): Boolean {
    val am = context.getSystemService(AudioManager::class.java)
    am.mode = AudioManager.MODE_IN_COMMUNICATION
    if (Build.VERSION.SDK_INT >= 31) {
        val device = am.availableCommunicationDevices.firstOrNull {
            it.type == AudioDeviceInfo.TYPE_BLE_HEADSET || it.type == AudioDeviceInfo.TYPE_BLUETOOTH_SCO
        } ?: return false
        return am.setCommunicationDevice(device)
    }
    if (!am.isBluetoothScoAvailableOffCall) return false
    am.startBluetoothSco()
    am.isBluetoothScoOn = true
    return am.getDevices(AudioManager.GET_DEVICES_OUTPUTS).any { it.type == AudioDeviceInfo.TYPE_BLUETOOTH_SCO }
}

@Suppress("DEPRECATION")
fun releaseHeadset(context: Context) {
    val am = context.getSystemService(AudioManager::class.java)
    if (Build.VERSION.SDK_INT >= 31) am.clearCommunicationDevice() else am.stopBluetoothSco()
    am.mode = AudioManager.MODE_NORMAL
}

class Mic(noiseSuppression: Boolean) : AutoCloseable {
    @SuppressLint("MissingPermission")
    private val record = AudioRecord(
        MediaRecorder.AudioSource.VOICE_COMMUNICATION, MIC_RATE, AudioFormat.CHANNEL_IN_MONO,
        AudioFormat.ENCODING_PCM_16BIT, maxOf(
            AudioRecord.getMinBufferSize(MIC_RATE, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT),
            FRAME_BYTES * 4,
        ),
    )
    // The VOICE_COMMUNICATION source may already filter noise, so set the effect explicitly both ways.
    private val suppressor = if (NoiseSuppressor.isAvailable())
        NoiseSuppressor.create(record.audioSessionId)?.apply { enabled = noiseSuppression } else null
    private val echo = if (AcousticEchoCanceler.isAvailable())
        AcousticEchoCanceler.create(record.audioSessionId)?.apply { enabled = true } else null

    val hasSuppressor get() = suppressor != null

    init {
        check(record.state == AudioRecord.STATE_INITIALIZED) { "Mic tidak bisa dibuka; tutup aplikasi lain yang memakai mic" }
        record.startRecording()
    }

    /** Blocks until one full 20 ms frame is read. false = mic stopped. */
    fun read(frame: ByteArray): Boolean {
        var filled = 0
        while (filled < frame.size) {
            val n = record.read(frame, filled, frame.size - filled)
            if (n <= 0) return false
            filled += n
        }
        return true
    }

    override fun close() {
        suppressor?.release()
        echo?.release()
        record.release()
    }
}

fun speaker(sampleRate: Int): AudioTrack = AudioTrack.Builder()
    .setAudioAttributes(
        AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_VOICE_COMMUNICATION)
            .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH).build(),
    )
    .setAudioFormat(
        AudioFormat.Builder().setSampleRate(sampleRate).setEncoding(AudioFormat.ENCODING_PCM_16BIT)
            .setChannelMask(AudioFormat.CHANNEL_OUT_MONO).build(),
    )
    .setBufferSizeInBytes(
        maxOf(
            AudioTrack.getMinBufferSize(sampleRate, AudioFormat.CHANNEL_OUT_MONO, AudioFormat.ENCODING_PCM_16BIT),
            sampleRate / 1000 * FRAME_MS * 2 * 2,
        ),
    )
    .build()
    .apply { play() }
