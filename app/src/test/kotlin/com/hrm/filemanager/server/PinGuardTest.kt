package com.hrm.filemanager.server

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class PinGuardTest {
    private var now = -5_000L
    private val guard = PinGuard("4821") { now }

    private fun seconds(count: Int) { now += count * 1000L }

    @Test
    fun waitsGrowAndEndAtFifteenMinutes() {
        repeat(4) { assertEquals(0, guard.check("a", "0000").waitSeconds) }
        for (expected in listOf(30, 60, 120, 240, 480, 900, 900)) {
            assertEquals(expected, guard.check("a", "0000").waitSeconds)
            seconds(expected - 1)
            assertFalse("the right PIN must wait too", guard.check("a", "4821").accepted)
            seconds(1)
        }
        assertTrue(guard.check("a", "4821").accepted)
        assertEquals("signing in clears the count", 0, guard.check("a", "0000").waitSeconds)
    }

    @Test
    fun waitingTriesDoNotMakeItLonger() {
        repeat(5) { guard.check("a", "0000") }
        repeat(100) { guard.check("a", "0000") }
        seconds(30)
        assertTrue(guard.check("a", "4821").accepted)
    }

    @Test
    fun manyAddressesShareOneLimit() {
        var guesses = 0
        for (i in 1..1000) if (guard.check("10.0.0.$i", "0000").waitSeconds == 0) guesses++
        assertTrue("$guesses guesses got through", guesses < PinGuard.MAX_FAILURES_WITH_NEWCOMERS)
        assertFalse(guard.check("someone else", "4821").accepted)
        seconds(3600)
        assertTrue(guard.check("someone else", "4821").accepted)
    }

    @Test
    fun usingUpTheSharedLimitDoesNotLockOutTheOwner() {
        assertTrue(guard.check("192.168.1.5", "4821").accepted)
        for (i in 1..20) repeat(5) { guard.check("10.0.0.$i", "0000") }
        assertFalse("addresses that keep failing wait", guard.check("10.0.0.1", "4821").accepted)
        assertFalse("everybody new waits after the highest limit", guard.check("192.168.1.6", "4821").accepted)
        assertTrue("signed in before", guard.check("192.168.1.5", "4821").accepted)
    }

    @Test
    fun aNewAddressMayStillTryAfterTheSharedLimit() {
        for (i in 1..6) repeat(5) { guard.check("10.0.0.$i", "0000") }
        repeat(2) { assertEquals(0, guard.check("192.168.1.6", "0000").waitSeconds) }
        assertTrue(guard.check("192.168.1.6", "4821").accepted)
        repeat(2) { assertEquals(0, guard.check("192.168.1.7", "0000").waitSeconds) }
        assertTrue("the third wrong try ends it", guard.check("192.168.1.7", "0000").waitSeconds > 3000)
    }

    @Test
    fun oneIpv6NetworkCountsAsOneAddress() {
        repeat(4) { assertEquals(0, guard.check("2001:db8:0:1::$it", "0000").waitSeconds) }
        assertEquals(30, guard.check("2001:db8:0:1:a:b:c:d%wlan0", "0000").waitSeconds)
        assertEquals(0, guard.check("2001:db8:0:2::1", "0000").waitSeconds)
    }
}
