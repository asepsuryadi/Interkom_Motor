/*
 * MODUL: OpusCodec.kt   LOKASI: audio/
 * APA INI: encoder/decoder Opus memakai MediaCodec bawaan Android (tanpa NDK).
 * CARA KERJA: PCM 16 kHz -> paket Opus ~60 byte; decoder mengeluarkan PCM 48 kHz.
 * STANDAR: RFC 6716 (Opus), RFC 7845 §5.1 (header "OpusHead" untuk decoder).
 */
package id.asep.interkom.audio

import android.media.MediaCodec
import android.media.MediaFormat
import java.nio.ByteBuffer
import java.nio.ByteOrder

const val PLAYBACK_RATE = 48_000
private const val BITRATE = 24_000
private const val TIMEOUT_US = 10_000L
private const val SEEK_PREROLL_NS = 80_000_000L

class OpusCodec private constructor(private val codec: MediaCodec) : AutoCloseable {
    private val info = MediaCodec.BufferInfo()
    private var timeUs = 0L

    /** Feeds one buffer and returns whatever the codec has finished so far. */
    fun process(input: ByteArray): List<ByteArray> {
        val index = codec.dequeueInputBuffer(TIMEOUT_US)
        if (index >= 0) {
            codec.getInputBuffer(index)!!.apply { clear(); put(input) }
            codec.queueInputBuffer(index, 0, input.size, timeUs, 0)
            timeUs += FRAME_MS * 1000L
        }
        val result = mutableListOf<ByteArray>()
        var wait = TIMEOUT_US
        while (true) {
            val out = codec.dequeueOutputBuffer(info, wait)
            if (out == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED) continue
            if (out < 0) break
            // Codec config buffers are not audio; the decoder gets its own header below.
            if (info.flags and MediaCodec.BUFFER_FLAG_CODEC_CONFIG == 0 && info.size > 0) {
                val bytes = ByteArray(info.size)
                codec.getOutputBuffer(out)!!.apply { position(info.offset); get(bytes) }
                result += bytes
            }
            codec.releaseOutputBuffer(out, false)
            wait = 0
        }
        return result
    }

    override fun close() = codec.release()

    companion object {
        fun encoder(): OpusCodec {
            val format = MediaFormat.createAudioFormat(MediaFormat.MIMETYPE_AUDIO_OPUS, MIC_RATE, 1)
            format.setInteger(MediaFormat.KEY_BIT_RATE, BITRATE)
            val codec = MediaCodec.createEncoderByType(MediaFormat.MIMETYPE_AUDIO_OPUS)
            codec.configure(format, null, null, MediaCodec.CONFIGURE_FLAG_ENCODE)
            codec.start()
            return OpusCodec(codec)
        }

        fun decoder(): OpusCodec {
            val format = MediaFormat.createAudioFormat(MediaFormat.MIMETYPE_AUDIO_OPUS, PLAYBACK_RATE, 1)
            val head = ByteBuffer.allocate(19).order(ByteOrder.LITTLE_ENDIAN)
                .put("OpusHead".toByteArray()).put(1).put(1).putShort(0).putInt(MIC_RATE).putShort(0).put(0)
            format.setByteBuffer("csd-0", head.apply { flip() })
            format.setByteBuffer("csd-1", nanos(0))
            format.setByteBuffer("csd-2", nanos(SEEK_PREROLL_NS))
            val codec = MediaCodec.createDecoderByType(MediaFormat.MIMETYPE_AUDIO_OPUS)
            codec.configure(format, null, null, 0)
            codec.start()
            return OpusCodec(codec)
        }

        private fun nanos(value: Long): ByteBuffer =
            ByteBuffer.allocate(8).order(ByteOrder.nativeOrder()).putLong(value).apply { flip() }
    }
}
