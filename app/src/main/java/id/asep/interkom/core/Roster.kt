/*
 * MODUL: Roster.kt   LOKASI: core/
 * APA INI: daftar rider yang tampil di layar: nama, jalur sambungan, sedang bicara, atau terputus.
 * CARA KERJA: diisi dari heartbeat (nama) dan paket suara; rider yang diam > 3 detik ditandai
 *             terputus, dan dihapus setelah 1 menit.
 */
package id.asep.interkom.core

import java.nio.ByteBuffer

enum class Via { WIFI, BLE, RELAY }

/** distance is null when either phone has no GPS fix or does not share it. */
data class Rider(
    val id: Int,
    val name: String,
    val via: Via,
    val speaking: Boolean,
    val lostSeconds: Int,
    val distance: String? = null,
    val host: Boolean = false,
    val listening: Boolean = false,
)

private const val SPEAKING_MS = 600L
const val WAITING_LOCATION = "menunggu lokasi"
private const val LOST_MS = 3000L
private const val FORGET_MS = 60_000L
private const val POSITION_BYTES = 10
private const val DEGREES_SCALE = 1e7
const val MAX_NAME = 20

const val FLAG_HOST = 1
const val FLAG_LISTENING = 2
const val FLAG_BROADCAST = 4

data class Hello(val version: Int, val name: String = "", val position: Position? = null, val flags: Int = 0) {
    /** version (4) + name length (1) + name + flags (1) + optional latitude, longitude, accuracy (10). */
    fun encode(): ByteArray {
        val bytes = name.take(MAX_NAME).toByteArray()
        val b = ByteBuffer.allocate(6 + bytes.size + if (position == null) 0 else POSITION_BYTES)
        b.putInt(version).put(bytes.size.toByte()).put(bytes).put(flags.toByte())
        position?.let {
            b.putInt((it.latitude * DEGREES_SCALE).toInt()).putInt((it.longitude * DEGREES_SCALE).toInt())
            b.putShort(it.accuracyM.coerceIn(0, Short.MAX_VALUE.toInt()).toShort())
        }
        return b.array()
    }

    companion object {
        /** Versions before 0.4 send only the 4 version bytes. */
        fun decode(data: ByteArray): Hello? {
            if (data.size < 4) return null
            val b = ByteBuffer.wrap(data)
            val version = b.int
            if (!b.hasRemaining()) return Hello(version)
            val length = b.get().toInt() and 0xFF
            if (length > b.remaining()) return null
            val name = String(ByteArray(length).also { b.get(it) }).take(MAX_NAME)
            val flags = if (b.hasRemaining()) b.get().toInt() else 0
            val position = if (b.remaining() < POSITION_BYTES) null
            else Position(b.int / DEGREES_SCALE, b.int / DEGREES_SCALE, b.short.toInt())
            return Hello(version, name, position, flags)
        }
    }
}

class Roster {
    private class Entry(
        var name: String = "",
        var seen: Long = 0,
        var spoke: Long? = null,
        var via: Via = Via.RELAY,
        var position: Position? = null,
        var distance: String? = null,
        var flags: Int = 0,
    )

    private val entries = LinkedHashMap<Int, Entry>()

    @Synchronized
    fun heartbeat(id: Int, hello: Hello, now: Long) {
        entries.getOrPut(id, ::Entry).apply {
            if (hello.name.isNotBlank()) name = hello.name
            position = hello.position
            flags = hello.flags
            seen = now
        }
    }

    @Synchronized
    fun audio(id: Int, now: Long) {
        entries.getOrPut(id, ::Entry).apply {
            seen = now
            spoke = now
        }
    }

    /** via() is asked only for riders that are still connected; own is this phone's position. */
    @Synchronized
    fun list(now: Long, own: Position? = null, via: (Int) -> Via): List<Rider> {
        entries.values.removeAll { now - it.seen > FORGET_MS }
        // A rider who restarts gets a new id; drop the old lost entry with the same name.
        val live = entries.values.filter { now - it.seen <= LOST_MS }.map { it.name }.toSet()
        entries.values.removeAll { now - it.seen > LOST_MS && it.name.isNotBlank() && it.name in live }
        return entries.map { (id, e) ->
            val lost = now - e.seen > LOST_MS
            // A lost rider keeps the last distance measured while still connected.
            if (!lost) {
                e.via = via(id)
                val theirs = e.position
                e.distance = if (own != null && theirs != null) distanceText(own, theirs) else null
            }
            Rider(
                id, e.name.ifBlank { "Rider" }, e.via,
                speaking = !lost && e.spoke?.let { now - it <= SPEAKING_MS } == true,
                lostSeconds = if (lost) ((now - e.seen) / 1000).toInt() else 0,
                // Said only when our own position is known, so the gap is clearly on their side.
                distance = if (!lost && own != null && e.position == null) WAITING_LOCATION else e.distance,
                host = e.flags and FLAG_HOST != 0,
                listening = e.flags and FLAG_LISTENING != 0,
            )
        }
    }
}
