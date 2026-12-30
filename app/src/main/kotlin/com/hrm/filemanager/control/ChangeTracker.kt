package com.hrm.filemanager.control

/** Counts screen changes, so callers can wait for one instead of sleeping. */
class ChangeTracker {

    private val lock = Object()
    private var changes = 0
    private var cancels = 0
    private var lastChangeNanos = System.nanoTime()

    val count: Int get() = synchronized(lock) { changes }

    fun changed() = synchronized(lock) {
        changes++
        lastChangeNanos = System.nanoTime()
        lock.notifyAll()
    }

    fun cancelWaits() = synchronized(lock) {
        cancels++
        lock.notifyAll()
    }

    /** True once the count differs from [since], false if that takes longer than [timeoutMs]. */
    fun awaitChange(since: Int, timeoutMs: Long): Boolean = synchronized(lock) {
        val deadline = System.nanoTime() + timeoutMs * 1_000_000
        val cancelsBefore = cancels
        while (changes == since) {
            if (System.nanoTime() >= deadline || cancels != cancelsBefore) return false
            waitUntil(deadline)
        }
        return true
    }

    /** True once nothing has changed for [quietMs], false if that takes longer than [timeoutMs]. */
    fun awaitIdle(quietMs: Long, timeoutMs: Long): Boolean = synchronized(lock) {
        val deadline = System.nanoTime() + timeoutMs * 1_000_000
        val cancelsBefore = cancels
        while (true) {
            val quietAt = lastChangeNanos + quietMs * 1_000_000
            if (System.nanoTime() >= quietAt) return true
            if (System.nanoTime() >= deadline || cancels != cancelsBefore) return false
            waitUntil(minOf(quietAt, deadline))
        }
        @Suppress("UNREACHABLE_CODE")
        false
    }

    private fun waitUntil(nanos: Long) {
        val left = nanos - System.nanoTime()
        if (left > 0) lock.wait(left / 1_000_000, (left % 1_000_000).toInt())
    }
}
