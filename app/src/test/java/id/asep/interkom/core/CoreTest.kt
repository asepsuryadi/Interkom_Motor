package id.asep.interkom.core

import org.junit.Assert.*
import org.junit.Test
import java.io.*

class CoreTest {
    private fun f(n: Int) = byteArrayOf(n.toByte())

    @Test fun packetRoundTrip() {
        val p = Packet.decode(Packet(Packet.AUDIO, 42, 65535, 123456, f(9), 4).encode())!!
        assertEquals(42, p.source)
        assertEquals(4, p.ttl)
        assertEquals(65535, p.seq)
        assertEquals(123456, p.timestampMs)
        assertArrayEquals(f(9), p.payload)
        assertNull(Packet.decode(ByteArray(3)))
    }

    @Test fun cryptoRejectsWrongCodeAndTampering() {
        val sealed = Crypto("123456").seal(f(7))
        assertArrayEquals(f(7), Crypto("123456").open(sealed))
        assertNull(Crypto("000000").open(sealed))
        sealed[sealed.size - 1] = (sealed.last() + 1).toByte()
        assertNull(Crypto("123456").open(sealed))
    }

    @Test fun framingKeepsBoundaries() {
        val bytes = ByteArrayOutputStream()
        DataOutputStream(bytes).let { Framing.write(it, f(1)); Framing.write(it, byteArrayOf(2, 3)) }
        val input = DataInputStream(ByteArrayInputStream(bytes.toByteArray()))
        assertArrayEquals(f(1), Framing.read(input))
        assertArrayEquals(byteArrayOf(2, 3), Framing.read(input))
    }

    @Test fun jitterReordersAndDropsDuplicates() {
        val j = JitterBuffer()
        assertTrue(j.push(2, f(2)))
        assertTrue(j.push(1, f(1)))
        assertFalse(j.push(1, f(1)))
        assertNull(j.pop())
        j.push(3, f(3))
        for (n in 1..3) assertArrayEquals(f(n), j.pop())
        assertNull(j.pop())
        assertFalse(j.push(2, f(2)))
    }

    @Test fun jitterSurvivesSequenceWrap() {
        val j = JitterBuffer()
        listOf(65534, 65535, 0, 1).forEach { assertTrue(j.push(it, f(it))) }
        listOf(65534, 65535, 0, 1).forEach { assertArrayEquals(f(it), j.pop()) }
    }

    @Test fun jitterTrimsBacklogAndReportsGaps() {
        val j = JitterBuffer()
        (0..9).forEach { j.push(it, f(it)) }
        assertArrayEquals(f(4), j.pop())
        val g = JitterBuffer()
        listOf(0, 2, 3).forEach { g.push(it, f(it)) }
        assertArrayEquals(f(0), g.pop())
        assertNull(g.pop())
        assertArrayEquals(f(2), g.pop())
    }

    @Test fun updateTransferChecksHash() {
        val crypto = Crypto("123456")
        val apk = ByteArray(10_000) { (it % 251).toByte() }
        val offer = Offer.decode(Offer.of(apk.inputStream(), 3).encode())!!
        assertEquals(apk.size, offer.size)
        assertEquals(3, offer.versionCode)
        val wire = ByteArrayOutputStream()
        Transfer.send(apk.inputStream(), DataOutputStream(wire), crypto)
        fun receive(o: Offer) = ByteArrayOutputStream().also {
            Transfer.receive(DataInputStream(wire.toByteArray().inputStream()), it, crypto, o)
        }.toByteArray()
        assertArrayEquals(apk, receive(offer))
        assertThrows(IOException::class.java) { receive(Offer(apk.size, 3, ByteArray(32))) }
        assertNull(Offer.decode(Offer(MAX_UPDATE_BYTES + 1, 3, ByteArray(32)).encode()))
    }

    @Test fun linkFallsBackAndReturns() {
        val s = LinkSelector()
        assertEquals(Route.BLE, s.route(0))
        s.onWifiReceived(1000)
        assertEquals(Route.BOTH, s.route(1100))
        for (t in 1200L..4200L step 200) s.onWifiReceived(t)
        assertEquals(Route.WIFI, s.route(4300))
        assertEquals(Route.BLE, s.route(5000))
        s.onWifiReceived(6000)
        assertEquals(Route.BOTH, s.route(6100))
    }
}
