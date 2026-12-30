/*
 * MODUL: JitterBuffer.kt   LOKASI: core/
 * APA INI: antrean kecil yang meratakan kedatangan paket suara yang tidak teratur.
 * CARA KERJA: kumpulkan beberapa frame dulu, keluarkan satu tiap 20 ms sesuai nomor urut,
 *             buang yang telat/dobel, dan pangkas kalau antrean kepanjangan (mencegah delay menumpuk).
 */
package id.asep.interkom.core

import java.util.TreeMap

class JitterBuffer(private val startDepth: Int = 3, private val maxDepth: Int = 6) {
    private val frames = TreeMap<Long, ByteArray>()
    private var highest: Long? = null
    private var next: Long? = null
    private var buffering = true

    /** Returns false for late or duplicate frames (the same audio may arrive over BLE and Wi-Fi). */
    @Synchronized
    fun push(seq: Int, frame: ByteArray): Boolean {
        // Unwrap the 16-bit sequence number into an ever-increasing Long.
        val top = highest
        val ext = if (top == null) seq.toLong() else top + (seq - top.toInt()).toShort()
        if (next?.let { ext < it } == true || frames.containsKey(ext)) return false
        frames[ext] = frame
        highest = maxOf(top ?: ext, ext)
        while (frames.size > maxDepth) next = frames.pollFirstEntry()!!.key + 1
        return true
    }

    /** Call once per frame period. null means "play silence". */
    @Synchronized
    fun pop(): ByteArray? {
        if (buffering) {
            if (frames.size < startDepth) return null
            buffering = false
            next = frames.firstKey()
        }
        if (frames.isEmpty()) {
            buffering = true
            return null
        }
        val wanted = next!!
        next = wanted + 1
        return frames.remove(wanted)
    }
}
