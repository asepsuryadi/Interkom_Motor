package id.asep.interkom.core

import org.junit.Assert.*
import org.junit.Test

class RosterTest {
    private val monas = Position(-6.175392, 106.827153, 4)
    private val north = Position(-6.173595, 106.827153, 5) // about 200 m north

    @Test fun helloCarriesNameAndPositionAndAcceptsOldVersions() {
        val back = Hello.decode(Hello(7, "Asep", monas).encode())!!
        assertEquals("Asep", back.name)
        assertEquals(monas.latitude, back.position!!.latitude, 1e-6)
        assertEquals(monas.longitude, back.position!!.longitude, 1e-6)
        assertNull(Hello.decode(Hello(7, "Asep").encode())!!.position)
        assertEquals(FLAG_HOST or FLAG_BROADCAST, Hello.decode(Hello(7, "A", monas, FLAG_HOST or FLAG_BROADCAST).encode())!!.flags)
        assertEquals(Hello(6), Hello.decode(byteArrayOf(0, 0, 0, 6)))
        assertNull(Hello.decode(byteArrayOf(1)))
        assertNull(Hello.decode(byteArrayOf(0, 0, 0, 7, 50)))
        assertEquals(MAX_NAME, Hello.decode(Hello(7, "x".repeat(50)).encode())!!.name.length)
    }

    @Test fun distanceIsNearInsideGpsErrorAndRounded() {
        assertEquals(200.0, distanceMeters(monas, north), 2.0)
        assertEquals("±200 m", distanceText(monas, north))
        assertEquals("dekat", distanceText(monas, monas.copy(latitude = -6.175300)))
        assertEquals("belum akurat", distanceText(monas.copy(accuracyM = 500), north))
        assertEquals("±1,1 km", distanceText(monas, monas.copy(latitude = -6.165392)))
    }

    @Test fun lostRiderKeepsLastDistance() {
        val r = Roster()
        r.heartbeat(1, Hello(7, "Budi", north), 1000)
        assertEquals("±200 m", r.list(1100, monas) { Via.BLE }.single().distance)
        assertEquals("±200 m", r.list(9000, null) { Via.BLE }.single().distance)
        r.heartbeat(1, Hello(7, "Budi"), 10_000) // sharing switched off
        assertEquals(WAITING_LOCATION, r.list(10_100, monas) { Via.BLE }.single().distance)
        assertNull(r.list(30_000, monas) { Via.BLE }.single().distance) // no old figure after that
    }

    @Test fun riderSpeaksThenGoesLostThenIsForgotten() {
        val r = Roster()
        r.heartbeat(1, Hello(7, "Budi"), 1000)
        r.audio(1, 1000)
        var budi = r.list(1100) { Via.WIFI }.single()
        assertTrue(budi.speaking)
        assertEquals(Via.WIFI, budi.via)
        assertFalse(r.list(2000) { Via.WIFI }.single().speaking)
        budi = r.list(21_000) { error("tidak dipanggil untuk rider terputus") }.single()
        assertEquals(20, budi.lostSeconds)
        assertEquals(Via.WIFI, budi.via)
        assertTrue(r.list(62_000) { Via.BLE }.isEmpty())
    }

    @Test fun restartedRiderReplacesTheLostEntry() {
        val r = Roster()
        r.heartbeat(1, Hello(7, "Budi"), 1000)
        r.heartbeat(2, Hello(7, "Budi"), 10_000)
        assertEquals(listOf(2), r.list(10_100) { Via.BLE }.map { it.id })
    }
}
