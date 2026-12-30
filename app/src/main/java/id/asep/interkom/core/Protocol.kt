/*
 * MODUL: Protocol.kt   LOKASI: core/
 * APA INI: format paket, enkripsi, dan pembatas frame untuk kedua link (BLE & Wi-Fi).
 * CARA KERJA: Packet -> encode() -> Crypto.seal() -> (BLE: diberi panjang 2 byte | UDP: apa adanya).
 * KETERGANTUNGAN: hanya java/javax, supaya bisa di-unit-test tanpa HP.
 */
package id.asep.interkom.core

import java.io.DataInputStream
import java.io.DataOutputStream
import java.io.IOException
import java.nio.ByteBuffer
import java.security.GeneralSecurityException
import java.security.SecureRandom
import javax.crypto.Cipher
import javax.crypto.SecretKeyFactory
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.PBEKeySpec
import javax.crypto.spec.SecretKeySpec

const val HEADER_BYTES = 12

/** source + seq identify a packet across the mesh; ttl limits how many times it is relayed. */
class Packet(
    val type: Byte,
    val source: Int,
    val seq: Int,
    val timestampMs: Int,
    val payload: ByteArray = ByteArray(0),
    val ttl: Int = 1,
) {
    fun encode(): ByteArray = ByteBuffer.allocate(HEADER_BYTES + payload.size)
        .put(type).put(ttl.toByte()).putInt(source).putShort(seq.toShort()).putInt(timestampMs).put(payload).array()

    fun relayed() = Packet(type, source, seq, timestampMs, payload, ttl - 1)

    companion object {
        const val AUDIO: Byte = 1
        const val HEARTBEAT: Byte = 2
        const val WIFI_INFO: Byte = 3
        const val UPDATE_OFFER: Byte = 4

        fun decode(data: ByteArray): Packet? {
            if (data.size < HEADER_BYTES) return null
            val b = ByteBuffer.wrap(data)
            val type = b.get()
            val ttl = b.get().toInt() and 0xFF
            val source = b.int
            val seq = b.short.toInt() and 0xFFFF
            val time = b.int
            return Packet(type, source, seq, time, data.copyOfRange(HEADER_BYTES, data.size), ttl)
        }
    }
}

/**
 * AES-GCM with a key derived from the 6-digit pairing code shown on the host.
 * Limitation: someone who records the traffic can brute-force a 6-digit code offline.
 */
class Crypto(pairingCode: String) {
    private val key: SecretKeySpec
    private val random = SecureRandom()

    init {
        val spec = PBEKeySpec(pairingCode.toCharArray(), SALT.toByteArray(), ITERATIONS, KEY_BITS)
        val factory = SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256")
        key = SecretKeySpec(factory.generateSecret(spec).encoded, "AES")
    }

    fun seal(plain: ByteArray): ByteArray {
        val iv = ByteArray(IV_BYTES).also(random::nextBytes)
        return iv + cipher(Cipher.ENCRYPT_MODE, iv).doFinal(plain)
    }

    /**
     * Wi-Fi Direct "name\npassphrase" derived from the code, so a rider can join the host's
     * Wi-Fi without waiting for BLE to deliver it.
     */
    fun wifiInfo(): String {
        fun pick(label: String, n: Int): String {
            val hash = java.security.MessageDigest.getInstance("SHA-256").digest(key.encoded + label.toByteArray())
            return String(CharArray(n) { WIFI_ALPHABET[(hash[it].toInt() and 0xFF) % WIFI_ALPHABET.length] })
        }
        return "DIRECT-${pick("name", 2)}-Interkom\n${pick("pass", 16)}"
    }

    /** Short public value so phones of other groups are not even connected to. */
    fun groupTag(): ByteArray = java.security.MessageDigest.getInstance("SHA-256").digest(key.encoded).copyOf(4)

    /** Returns null when the data was tampered with or the pairing code differs. */
    fun open(sealed: ByteArray): ByteArray? {
        if (sealed.size <= IV_BYTES) return null
        return try {
            cipher(Cipher.DECRYPT_MODE, sealed.copyOf(IV_BYTES))
                .doFinal(sealed, IV_BYTES, sealed.size - IV_BYTES)
        } catch (e: GeneralSecurityException) {
            null
        }
    }

    private fun cipher(mode: Int, iv: ByteArray) = Cipher.getInstance("AES/GCM/NoPadding")
        .apply { init(mode, key, GCMParameterSpec(TAG_BITS, iv)) }

    private companion object {
        const val SALT = "interkom-motor-v1"
        const val ITERATIONS = 100_000
        const val KEY_BITS = 128
        const val TAG_BITS = 128
        const val IV_BYTES = 12
        const val WIFI_ALPHABET = "abcdefghjkmnpqrstuvwxyz23456789"
    }
}

/** L2CAP is a byte stream, so every message carries a 2-byte length prefix. */
object Framing {
    const val MAX_FRAME = 4096

    fun write(out: DataOutputStream, data: ByteArray) {
        require(data.size in 1..MAX_FRAME) { "Frame ${data.size} byte di luar batas 1..$MAX_FRAME" }
        // One write per frame: on L2CAP each write() is sent as a separate radio packet.
        val frame = ByteBuffer.allocate(2 + data.size).putShort(data.size.toShort()).put(data).array()
        out.write(frame)
        out.flush()
    }

    fun read(input: DataInputStream): ByteArray {
        val size = input.readUnsignedShort()
        if (size !in 1..MAX_FRAME) throw IOException("Panjang frame $size tidak sah, stream rusak")
        return ByteArray(size).also(input::readFully)
    }
}
