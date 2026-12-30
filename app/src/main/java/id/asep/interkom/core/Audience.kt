/*
 * MODUL: Audience.kt   LOKASI: core/
 * APA INI: aturan siapa yang mic-nya mati dan siapa yang didengar.
 * CARA KERJA: "mode dengar" dipilih rider sendiri; "siaran host" diumumkan host lewat heartbeat.
 *             Keduanya: mic mati dan hanya host yang didengar.
 */
package id.asep.interkom.core

private const val HOST_LOST_MS = 3000L

class Audience(private val isHost: Boolean) {
    /** Set by this rider; ignored on the host's phone. */
    @Volatile var listenOnly = false
    /** Set on the host's phone to silence everyone else. */
    @Volatile var broadcast = false

    @Volatile private var hostId: Int? = null
    @Volatile private var hostBroadcasts = false
    @Volatile private var hostSeen = 0L

    fun hostHello(id: Int, broadcasting: Boolean, now: Long) {
        hostId = id
        hostBroadcasts = broadcasting
        hostSeen = now
    }

    fun hostReachable(now: Long) = isHost || (hostId != null && now - hostSeen <= HOST_LOST_MS)

    /** A broadcast ends when the host is out of reach, so riders are never left unable to talk. */
    fun hostIsBroadcasting(now: Long) = !isHost && hostBroadcasts && hostReachable(now)

    fun muted(now: Long) = !isHost && (listenOnly || hostIsBroadcasting(now))

    fun hears(source: Int, now: Long) = !muted(now) || source == hostId
}
