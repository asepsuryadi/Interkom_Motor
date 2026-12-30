package id.asep.interkom.core

import org.junit.Assert.*
import org.junit.Test

class AudienceTest {
    @Test fun listenModeMutesAndHearsOnlyTheHost() {
        val a = Audience(isHost = false)
        a.hostHello(1, broadcasting = false, now = 1000)
        assertFalse(a.muted(1100))
        assertTrue(a.hears(2, 1100))
        a.listenOnly = true
        assertTrue(a.muted(1100))
        assertTrue(a.hears(1, 1100))
        assertFalse(a.hears(2, 1100))
    }

    @Test fun broadcastEndsWhenTheHostIsOutOfReach() {
        val a = Audience(isHost = false)
        a.hostHello(1, broadcasting = true, now = 1000)
        assertTrue(a.muted(1100))
        assertFalse(a.hears(2, 1100))
        assertFalse(a.muted(5000))
        assertTrue(a.hears(2, 5000))
    }

    @Test fun hostIsNeverMuted() {
        val a = Audience(isHost = true)
        a.listenOnly = true
        a.broadcast = true
        assertFalse(a.muted(1000))
        assertTrue(a.hears(2, 1000))
    }
}
