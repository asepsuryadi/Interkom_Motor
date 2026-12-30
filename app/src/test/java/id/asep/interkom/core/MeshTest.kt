package id.asep.interkom.core

import org.junit.Assert.*
import org.junit.Test

class MeshTest {
    private val crypto = Crypto("123456")

    private class Node(val mesh: Mesh) {
        val got = mutableListOf<Packet>()
    }

    private val queue = ArrayDeque<() -> Unit>()
    private var sent = 0
    private var now = 1000L

    private fun node(id: Int) = Node(Mesh(id, crypto))

    private fun connect(a: Node, b: Node, wifi: Boolean = false) {
        fun half(from: Node, to: Node) = from.mesh.addLink(
            MeshLink("to${to.mesh.selfId}", wifi) { data, _ ->
                sent++
                queue.add { to.mesh.receive("to${from.mesh.selfId}", data, now)?.let { to.got += it } }
            },
        )
        half(a, b)
        half(b, a)
    }

    private fun run() { while (queue.isNotEmpty()) queue.removeFirst()() }

    private fun Node.talk(ttl: Int = MAX_TTL) {
        mesh.originate(Packet.AUDIO, byteArrayOf(1), now, ttl)
        run()
    }

    @Test fun farRiderIsReachedThroughTheMiddleOne() {
        val (a, b, c) = listOf(node(1), node(2), node(3))
        connect(a, b)
        connect(b, c)
        a.talk()
        assertEquals(1, b.got.size)
        assertEquals(1, c.got.size)
        assertEquals(1, c.got[0].source)
        assertTrue(a.got.isEmpty())
    }

    @Test fun loopDeliversOnceAndStops() {
        val (a, b, c) = listOf(node(1), node(2), node(3))
        connect(a, b)
        connect(b, c)
        connect(c, a)
        a.talk()
        assertEquals(1, b.got.size)
        assertEquals(1, c.got.size)
        assertTrue("sent=$sent", sent <= 4)
    }

    @Test fun relayStopsAtTtl() {
        val chain = (1..7).map(::node)
        chain.zipWithNext { a, b -> connect(a, b) }
        chain[0].talk()
        assertEquals(1, chain[MAX_TTL].got.size)
        assertTrue(chain[MAX_TTL + 1].got.isEmpty())
    }

    @Test fun membersIncludeRelayedRidersUntilTimeout() {
        val (a, b, c) = listOf(node(1), node(2), node(3))
        connect(a, b)
        connect(b, c)
        a.talk()
        b.talk()
        assertEquals(setOf(1, 2), c.mesh.members(now))
        assertEquals(1, c.mesh.directNeighbors(now))
        assertTrue(c.mesh.members(now + 5000).isEmpty())
    }

    @Test fun audioLeavesBleWhenWifiToSameNeighbourIsStable() {
        val (a, b) = listOf(node(1), node(2))
        var ble = 0
        connect(a, b, wifi = true)
        a.mesh.addLink(MeshLink("ble", false) { _, _ -> ble++ }.apply { neighbor = 2 })
        a.talk()
        assertEquals(1, ble)
        while (now < 6000) {
            b.mesh.originate(Packet.HEARTBEAT, ByteArray(0), now)
            run()
            now += 200
        }
        ble = 0
        a.talk()
        assertEquals(0, ble)
        now += 2000 // Wi-Fi goes silent
        a.talk()
        assertEquals(1, ble)
    }

    @Test fun otherGroupIsRejected() {
        val a = node(1)
        val sealed = Crypto("999999").seal(Packet(Packet.AUDIO, 5, 0, 0, ttl = MAX_TTL).encode())
        assertNull(a.mesh.receive("x", sealed, now))
    }

    @Test fun gatePassesSpeechNotSilence() {
        fun frame(amplitude: Int) = ByteArray(640) { i ->
            val v = if ((i / 2) % 2 == 0) amplitude else -amplitude
            (if (i % 2 == 0) v else v shr 8).toByte()
        }
        val gate = VoiceGate()
        repeat(20) { assertFalse(gate.isSpeech(frame(20))) }
        assertTrue(gate.isSpeech(frame(3000)))
        repeat(10) { assertTrue(gate.isSpeech(frame(20))) }
        repeat(40) { gate.isSpeech(frame(20)) }
        assertFalse(gate.isSpeech(frame(20)))
    }

    @Test fun mixClipsInsteadOfWrapping() {
        val out = shortArrayOf(30000, -30000, 100)
        mix(out, shortArrayOf(10000, -10000, 1))
        assertArrayEquals(shortArrayOf(Short.MAX_VALUE, Short.MIN_VALUE, 101), out)
    }
}
