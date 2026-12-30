/*
 * MODUL: Tones.kt   LOKASI: audio/
 * APA INI: nada pendek di TWS saat rider terputus atau tersambung, supaya tidak perlu melihat layar.
 */
package id.asep.interkom.audio

import android.media.AudioManager
import android.media.ToneGenerator

private const val VOLUME = 80 // percent of the stream volume
private const val DURATION_MS = 400

class Tones {
    private var generator: ToneGenerator? = null
    private var stream = 0

    /** media = the headset is in music mode because this rider's mic is off. */
    fun connected(media: Boolean) = play(ToneGenerator.TONE_PROP_BEEP2, media)

    fun lost(media: Boolean) = play(ToneGenerator.TONE_PROP_NACK, media)

    private fun play(tone: Int, media: Boolean) {
        val wanted = if (media) AudioManager.STREAM_MUSIC else AudioManager.STREAM_VOICE_CALL
        if (generator == null || wanted != stream) {
            release()
            stream = wanted
            // The constructor throws when the audio system has no free track.
            generator = runCatching { ToneGenerator(wanted, VOLUME) }.getOrNull()
        }
        generator?.startTone(tone, DURATION_MS)
    }

    fun release() {
        generator?.release()
        generator = null
    }
}
