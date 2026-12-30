/*
 * MODUL: Transfer.kt   LOKASI: core/
 * APA INI: kirim/terima file APK lewat stream TCP, per potongan terenkripsi.
 * CARA KERJA: pengirim memberi "tawaran" (ukuran, versi, SHA-256) lewat link suara, lalu
 *             penerima mengunduh potongan demi potongan dan mencocokkan SHA-256.
 */
package id.asep.interkom.core

import java.io.DataInputStream
import java.io.DataOutputStream
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream
import java.nio.ByteBuffer
import java.security.MessageDigest

private const val CHUNK_BYTES = 4000 // plus 28 bytes of AES-GCM overhead fits Framing.MAX_FRAME
private const val HASH_BYTES = 32
const val MAX_UPDATE_BYTES = 50 * 1024 * 1024

class Offer(val size: Int, val versionCode: Int, val sha256: ByteArray) {
    fun encode(): ByteArray = ByteBuffer.allocate(8 + HASH_BYTES).putInt(size).putInt(versionCode).put(sha256).array()

    companion object {
        fun decode(data: ByteArray): Offer? {
            if (data.size != 8 + HASH_BYTES) return null
            val b = ByteBuffer.wrap(data)
            val size = b.int
            val version = b.int
            val hash = ByteArray(HASH_BYTES).also { b.get(it) }
            return if (size in 1..MAX_UPDATE_BYTES) Offer(size, version, hash) else null
        }

        fun of(input: InputStream, versionCode: Int): Offer {
            val digest = MessageDigest.getInstance("SHA-256")
            val buffer = ByteArray(CHUNK_BYTES)
            var size = 0
            while (true) {
                val n = input.read(buffer)
                if (n < 0) break
                digest.update(buffer, 0, n)
                size += n
            }
            return Offer(size, versionCode, digest.digest())
        }
    }
}

object Transfer {
    fun send(source: InputStream, out: DataOutputStream, crypto: Crypto) {
        val buffer = ByteArray(CHUNK_BYTES)
        while (true) {
            val n = source.read(buffer)
            if (n < 0) return
            if (n > 0) Framing.write(out, crypto.seal(buffer.copyOf(n)))
        }
    }

    fun receive(input: DataInputStream, out: OutputStream, crypto: Crypto, offer: Offer) {
        val digest = MessageDigest.getInstance("SHA-256")
        var received = 0
        while (received < offer.size) {
            val chunk = crypto.open(Framing.read(input)) ?: throw IOException("Potongan file tidak sah")
            received += chunk.size
            if (received > offer.size) throw IOException("File lebih besar dari tawaran")
            digest.update(chunk)
            out.write(chunk)
        }
        if (!digest.digest().contentEquals(offer.sha256)) throw IOException("SHA-256 tidak cocok, kirim ulang")
    }
}
