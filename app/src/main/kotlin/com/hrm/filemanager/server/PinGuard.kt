package com.hrm.filemanager.server

import java.net.InetAddress
import java.security.MessageDigest

/**
 * Checks PIN guesses and slows guessing down. Every way of sending a PIN must go through [check].
 *
 * An address gets [FREE_TRIES] wrong tries, then a wait that doubles with each further one. All
 * addresses together get [MAX_FAILURES_PER_HOUR], so using many of them does not help.
 *
 * Somebody who uses up that shared number must not lock out the owner. So an address that has signed
 * in before only has its own limit, and one with fewer than [NEWCOMER_TRIES] wrong tries may go on
 * until [MAX_FAILURES_WITH_NEWCOMERS]. That is the most an attacker with any number of addresses gets.
 */
class PinGuard(pin: String, private val now: () -> Long = { System.nanoTime() / 1_000_000 }) {

    /** [waitSeconds] is above zero when no further guess is accepted for that long. */
    data class Result(val accepted: Boolean, val waitSeconds: Int = 0)

    private class Address(var lastFailure: Long) {
        var failures = 0
        var blockedUntil = lastFailure
    }

    private val expected = digest(pin)
    private val addresses = HashMap<String, Address>()
    private val recentFailures = ArrayDeque<Long>()
    private val signedIn = HashSet<String>()

    /** While an address has to wait, even the right PIN is refused: otherwise guessing could go on. */
    @Synchronized
    fun check(ip: String, attempt: String): Result {
        val address = client(ip)
        val time = now()
        while (recentFailures.isNotEmpty() && time - recentFailures.first() >= HOUR_MS) recentFailures.removeFirst()
        addresses.values.removeAll { time - it.lastFailure >= HOUR_MS && time >= it.blockedUntil }

        val wait = waitMillis(address, time)
        if (wait > 0) return Result(false, seconds(wait))
        if (MessageDigest.isEqual(digest(attempt), expected)) {
            addresses.remove(address)
            signedIn.add(address)
            return Result(true)
        }

        recentFailures.addLast(time)
        val entry = addresses.getOrPut(address) { Address(time) }
        entry.failures++
        entry.lastFailure = time
        if (entry.failures >= FREE_TRIES) {
            val doublings = minOf(entry.failures - FREE_TRIES, 10)
            entry.blockedUntil = time + minOf(FIRST_WAIT_MS shl doublings, LONGEST_WAIT_MS)
        }
        return Result(false, seconds(waitMillis(address, time)))
    }

    private fun waitMillis(address: String, time: Long): Long {
        val own = addresses[address]?.let { it.blockedUntil - time } ?: 0L
        if (address in signedIn) return maxOf(own, 0L)
        val limit = if ((addresses[address]?.failures ?: 0) < NEWCOMER_TRIES) MAX_FAILURES_WITH_NEWCOMERS else MAX_FAILURES_PER_HOUR
        val excess = recentFailures.size - limit
        val everyone = if (excess < 0) 0L else recentFailures[excess] + HOUR_MS - time
        return maxOf(own, everyone, 0L)
    }

    /** One device can give itself billions of IPv6 addresses, so its whole network counts as one. */
    private fun client(ip: String): String =
        if (':' !in ip) ip else InetAddress.getByName(ip.substringBefore('%')).address.take(8).joinToString(":")

    private fun seconds(millis: Long) = ((millis + 999) / 1000).toInt()

    /** Hashing first makes both sides equally long, so the comparison does not reveal the PIN's length. */
    private fun digest(text: String) = MessageDigest.getInstance("SHA-256").digest(text.toByteArray())

    companion object {
        const val FREE_TRIES = 5
        const val MAX_FAILURES_PER_HOUR = 30
        const val NEWCOMER_TRIES = 3
        const val MAX_FAILURES_WITH_NEWCOMERS = 60
        private const val FIRST_WAIT_MS = 30_000L
        private const val LONGEST_WAIT_MS = 15 * 60_000L
        private const val HOUR_MS = 60 * 60_000L

        fun describeWait(seconds: Int): String =
            if (seconds < 60) "$seconds second${if (seconds == 1) "" else "s"}"
            else ((seconds + 59) / 60).let { "$it minute${if (it == 1) "" else "s"}" }
    }
}
