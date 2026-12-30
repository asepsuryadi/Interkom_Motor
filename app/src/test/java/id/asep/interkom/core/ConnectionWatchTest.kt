package id.asep.interkom.core

import org.junit.Assert.*
import org.junit.Test

class ConnectionWatchTest {
    private fun rider(id: Int, name: String, lost: Int = 0) = Rider(id, name, Via.WIFI, false, lost)

    @Test fun reportsEachTransitionOnce() {
        val w = ConnectionWatch()
        assertEquals(listOf(1), w.update(listOf(rider(1, "A"))).gained.map { it.id })
        assertTrue(w.update(listOf(rider(1, "A"))).let { it.gained.isEmpty() && it.lost.isEmpty() })
        assertEquals(listOf(1), w.update(listOf(rider(1, "A", lost = 4))).lost.map { it.id })
        assertTrue(w.update(emptyList()).lost.isEmpty())
        assertEquals(1, w.update(listOf(rider(1, "A"))).gained.size)
    }

    @Test fun restartUnderANewIdIsNotALoss() {
        val w = ConnectionWatch()
        w.update(listOf(rider(1, "A")))
        assertTrue(w.update(listOf(rider(2, "A"))).lost.isEmpty())
    }

    @Test fun wifiCredentialsComeFromTheCode() {
        assertEquals(Crypto("123456").wifiInfo(), Crypto("123456").wifiInfo())
        assertNotEquals(Crypto("123456").wifiInfo(), Crypto("654321").wifiInfo())
        assertTrue(Crypto("123456").wifiInfo().matches(Regex("DIRECT-[a-z0-9]{2}-Interkom\n[a-z0-9]{16}")))
    }
}
