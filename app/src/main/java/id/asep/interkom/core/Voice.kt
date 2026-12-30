/*
 * MODUL: Voice.kt   LOKASI: core/
 * APA INI: dua alat bantu suara untuk rombongan.
 * CARA KERJA: VoiceGate hanya meneruskan suara saat ada yang bicara (menghemat radio);
 *             mix() menjumlahkan suara beberapa rider dengan batas supaya tidak pecah.
 */
package id.asep.interkom.core

private const val HANGOVER_FRAMES = 30 // keep sending 600 ms after speech to not clip word endings
private const val MIN_LEVEL = 120.0
private const val OVER_NOISE = 2.5

class VoiceGate {
    private var noise = MIN_LEVEL
    private var hold = 0

    /** pcm16 is little-endian 16-bit mono. */
    fun isSpeech(pcm16: ByteArray): Boolean {
        var sum = 0.0
        for (i in 0 until pcm16.size - 1 step 2) {
            val v = ((pcm16[i + 1].toInt() shl 8) or (pcm16[i].toInt() and 0xFF)).toDouble()
            sum += v * v
        }
        val level = kotlin.math.sqrt(sum / (pcm16.size / 2))
        // Noise floor follows quiet parts quickly and loud parts very slowly.
        noise = if (level < noise) level else noise * 1.002
        noise = noise.coerceAtLeast(1.0)
        if (level > MIN_LEVEL && level > noise * OVER_NOISE) hold = HANGOVER_FRAMES else if (hold > 0) hold--
        return hold > 0
    }
}

fun mix(into: ShortArray, source: ShortArray) {
    for (i in into.indices) {
        into[i] = (into[i] + source[i]).coerceIn(Short.MIN_VALUE.toInt(), Short.MAX_VALUE.toInt()).toShort()
    }
}
