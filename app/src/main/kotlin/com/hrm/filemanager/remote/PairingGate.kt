package com.hrm.filemanager.remote

import java.security.SecureRandom

/** A browser that asks to see the phone. The user compares [code] on both screens. */
data class PairRequest(val id: String, val code: String, val name: String, val address: String, val askedAt: Long)

/**
 * Lets one new browser ask at a time, and limits how often, so nobody can flood the phone with
 * questions until the user taps the wrong button.
 */
class PairingGate(private val now: () -> Long = { System.nanoTime() / 1_000_000 }) {

    enum class Answer { WAITING, ALLOWED, DENIED, EXPIRED }

    sealed interface Result {
        data class Asked(val request: PairRequest) : Result
        data class Refused(val message: String, val waitSeconds: Int) : Result
    }

    private class Address(var blockedUntil: Long = 0, var denials: Int = 0) {
        val asked = ArrayDeque<Long>()
    }

    private val random = SecureRandom()
    private val addresses = HashMap<String, Address>()
    private var current: PairRequest? = null
    private var answer = Answer.WAITING

    /** The request the user still has to answer. */
    val waiting: PairRequest?
        @Synchronized get() = current?.takeIf { answer == Answer.WAITING && !isOld(it) }

    @Synchronized
    fun ask(address: String, name: String): Result {
        val time = now()
        addresses.values.removeAll { it.blockedUntil < time && (it.asked.lastOrNull() ?: 0) < time - HOUR_MS }
        val entry = addresses.getOrPut(address) { Address() }
        entry.asked.removeAll { it < time - WINDOW_MS }

        if (entry.blockedUntil > time) return refused("This phone said no. Try again later.", entry.blockedUntil - time)
        if (entry.asked.size >= MAX_PER_ADDRESS) {
            return refused("Too many requests. Wait a few minutes.", entry.asked.first() + WINDOW_MS - time)
        }
        // One device can have any number of addresses, above all with IPv6.
        val asked = addresses.values.flatMap { it.asked }.filter { it >= time - WINDOW_MS }
        if (asked.size >= MAX_TOTAL) return refused("Too many requests. Wait a few minutes.", asked.min() + WINDOW_MS - time)
        waiting?.let {
            if (it.address != address) return refused("The phone is answering another browser.", it.askedAt + LIFETIME_MS - time)
        }
        entry.asked.addLast(time)
        val request = PairRequest(ApprovedBrowsers.randomHex(16), "%04d".format(random.nextInt(10_000)), name, address, time)
        current = request
        answer = Answer.WAITING
        return Result.Asked(request)
    }

    /** False when the request is no longer the current one. */
    @Synchronized
    fun answer(id: String, allow: Boolean): Boolean {
        val request = waiting?.takeIf { it.id == id } ?: return false
        answer = if (allow) Answer.ALLOWED else Answer.DENIED
        if (allow) {
            addresses.remove(request.address)
        } else {
            val entry = addresses.getOrPut(request.address) { Address() }
            entry.denials++
            entry.blockedUntil = now() + if (entry.denials == 1) FIRST_BLOCK_MS else LONG_BLOCK_MS
        }
        return true
    }

    /** Tells the asking browser the answer. A yes is given out only once. */
    @Synchronized
    fun poll(id: String): Pair<Answer, PairRequest?> {
        val request = current?.takeIf { it.id == id } ?: return Answer.EXPIRED to null
        if (isOld(request)) return Answer.EXPIRED to null
        val result = answer
        if (result != Answer.WAITING) current = null
        return result to request
    }

    private fun isOld(request: PairRequest) = now() - request.askedAt >= LIFETIME_MS

    private fun refused(message: String, waitMs: Long) = Result.Refused(message, ((waitMs + 999) / 1000).toInt())

    companion object {
        const val LIFETIME_MS = 2 * 60_000L
        const val MAX_PER_ADDRESS = 5
        const val MAX_TOTAL = 10
        private const val WINDOW_MS = 10 * 60_000L
        private const val HOUR_MS = 60 * 60_000L
        private const val FIRST_BLOCK_MS = 60_000L
        private const val LONG_BLOCK_MS = 15 * 60_000L
    }
}
