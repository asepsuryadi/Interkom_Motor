/*
 * MODUL: Mesh.kt   LOKASI: core/
 * APA INI: meneruskan paket antar-rider, supaya yang jauh terjangkau lewat rider di tengah.
 * CARA KERJA: paket baru -> dipakai sendiri, lalu disiarkan ke semua link lain dengan TTL-1.
 *             Paket yang sudah pernah dilihat dibuang, jadi jaringan yang melingkar tidak berputar.
 */
package id.asep.interkom.core

const val MAX_TTL = 4 // up to 4 radio hops
private const val SEEN_LIMIT = 4096
private const val MEMBER_TIMEOUT_MS = 3000L

/** One direct radio connection to a neighbour (a BLE channel or a Wi-Fi address). */
class MeshLink(val id: String, val isWifi: Boolean, val send: (data: ByteArray, isAudio: Boolean) -> Unit) {
    /** Node id of the neighbour, learned from its first un-relayed packet. */
    @Volatile var neighbor: Int? = null
}

class Mesh(val selfId: Int, private val crypto: Crypto) {
    private val links = HashMap<String, MeshLink>()
    private val seen = LinkedHashSet<Long>()
    private val heard = HashMap<Int, Long>()
    private val wifi = HashMap<Int, LinkSelector>()
    private val sequence = IntArray(8)

    @Synchronized fun addLink(link: MeshLink) { links.putIfAbsent(link.id, link) }
    @Synchronized fun removeLink(id: String) { links.remove(id) }
    @Synchronized fun hasLink(id: String) = id in links

    /** Riders heard within the last 3 seconds, directly or through relays. */
    @Synchronized fun members(now: Long): Set<Int> = heard.filterValues { now - it <= MEMBER_TIMEOUT_MS }.keys.toSet()

    @Synchronized fun directNeighbors(now: Long): Int =
        links.values.mapNotNull { it.neighbor }.toSet().count { it in members(now) }

    @Synchronized fun wifiNeighbors(now: Long): Int = wifi.values.count { it.route(now) != Route.BLE }

    /** How a rider is reached right now. */
    @Synchronized fun via(source: Int, now: Long): Via = when {
        wifi[source]?.route(now)?.let { it != Route.BLE } == true -> Via.WIFI
        links.values.any { !it.isWifi && it.neighbor == source } -> Via.BLE
        else -> Via.RELAY
    }

    @Synchronized fun neighborOn(linkId: String): Int? = links[linkId]?.neighbor

    /** Creates a packet from this phone and sends it to every neighbour. */
    fun originate(type: Byte, payload: ByteArray, now: Long, ttl: Int = MAX_TTL, wifiOnly: Boolean = false) {
        val targets: List<MeshLink>
        val packet: Packet
        synchronized(this) {
            val index = type.toInt() and 7
            packet = Packet(type, selfId, sequence[index], now.toInt(), payload, ttl)
            sequence[index] = (sequence[index] + 1) and 0xFFFF
            targets = targetsFor(packet, from = null, now).filter { !wifiOnly || it.isWifi }
        }
        transmit(packet, targets)
    }

    /** Returns the packet when it is new and authentic, and relays it on the way. */
    fun receive(linkId: String, sealed: ByteArray, now: Long): Packet? {
        val packet = crypto.open(sealed)?.let(Packet::decode) ?: return null
        val targets: List<MeshLink>
        synchronized(this) {
            if (packet.source == selfId) return null
            val link = links[linkId]
            // Only an un-relayed packet tells who is on the other end of this link.
            if (link != null && packet.ttl == MAX_TTL) {
                link.neighbor = packet.source
                if (link.isWifi) wifi.getOrPut(packet.source) { LinkSelector() }.onWifiReceived(now)
            }
            val key = (packet.source.toLong() shl 24) or ((packet.type.toLong() and 0xFF) shl 16) or packet.seq.toLong()
            if (!seen.add(key)) return null
            if (seen.size > SEEN_LIMIT) seen.iterator().run { next(); remove() }
            heard[packet.source] = now
            targets = if (packet.ttl > 1) targetsFor(packet, from = linkId, now) else emptyList()
        }
        transmit(packet.relayed(), targets)
        return packet
    }

    private fun targetsFor(packet: Packet, from: String?, now: Long) = links.values.filter { link ->
        if (link.id == from || (link.neighbor != null && link.neighbor == packet.source)) return@filter false
        // Audio skips BLE to a neighbour that Wi-Fi already reaches reliably, to save radio time.
        link.isWifi || packet.type != Packet.AUDIO || wifi[link.neighbor]?.route(now) != Route.WIFI
    }

    private fun transmit(packet: Packet, targets: List<MeshLink>) {
        if (targets.isEmpty()) return
        val sealed = crypto.seal(packet.encode())
        targets.forEach { it.send(sealed, packet.type == Packet.AUDIO) }
    }
}
