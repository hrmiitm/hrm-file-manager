package com.hrm.filemanager.server

import org.json.JSONArray
import org.json.JSONObject
import java.io.InputStream
import java.util.concurrent.LinkedBlockingQueue
import java.util.concurrent.TimeUnit

/**
 * Pushes news to every open Web Manager page over Server-Sent Events. Each page keeps one connection
 * open, which costs one waiting server thread, so their number is limited.
 */
object EventHub {
    const val MAX_STREAMS = 24

    /** A browser opens 6 connections to the phone for all its windows, and must keep some for everything else. */
    const val MAX_STREAMS_PER_CLIENT = 3
    private const val HEARTBEAT_MS = 15_000L
    private const val MAX_WAITING = 100
    private const val MAX_RECENT = 50

    /** A named event, not a comment, so the page can notice a connection that died silently. */
    private val HEARTBEAT = "event: ping\ndata: {}\n\n".toByteArray()
    private val END = ByteArray(0)

    private class Event(val id: Long, val type: String, val data: JSONObject) {
        val bytes = "id: $id\nevent: $type\ndata: $data\n\n".toByteArray()
    }

    private val streams = LinkedHashSet<EventStream>()
    private val recent = ArrayDeque<Event>()

    /** Based on the clock, so ids keep growing after the app restarts and a page can say what it saw last. */
    private var lastId = System.currentTimeMillis()

    /** How many pages are connected right now. */
    val listeners: Int
        @Synchronized get() = streams.size

    @Synchronized
    fun publish(type: String, data: JSONObject = JSONObject()) {
        lastId = maxOf(lastId + 1, System.currentTimeMillis())
        val event = Event(lastId, type, data)
        recent.addLast(event)
        if (recent.size > MAX_RECENT) recent.removeFirst()
        // A page that stopped reading is dropped. It connects again and asks for what it missed.
        streams.removeAll { !it.offer(event.bytes) }
    }

    /** A stream that starts with everything after [since], or null when too many are open. */
    @Synchronized
    fun open(since: Long?, client: String): InputStream? {
        val sameClient = streams.filter { it.client == client }
        if (streams.size >= MAX_STREAMS || sameClient.size >= MAX_STREAMS_PER_CLIENT) {
            // Writing shows which pages are gone, so their places are free when this page asks again.
            sameClient.forEach { it.offer(HEARTBEAT) }
            return null
        }
        val stream = EventStream(client)
        if (since != null) recent.filter { it.id > since }.forEach { stream.offer(it.bytes) }
        stream.offer("retry: 3000\nid: $lastId\nevent: hello\ndata: {}\n\n".toByteArray())
        streams.add(stream)
        return stream
    }

    /** The same news as plain JSON, for a page whose stream does not work. */
    @Synchronized
    fun poll(since: Long?): JSONObject {
        val events = JSONArray()
        if (since != null) recent.filter { it.id > since }.forEach {
            events.put(JSONObject().put("type", it.type).put("data", it.data))
        }
        return JSONObject().put("last", lastId).put("events", events)
    }

    /** Ends every stream. The next share may have other visitors, so they must not get old news. */
    @Synchronized
    fun closeAll() {
        streams.forEach { it.end() }
        streams.clear()
        recent.clear()
    }

    @Synchronized
    private fun forget(stream: EventStream) {
        streams.remove(stream)
    }

    /** Blocks its reader until there is news. Returns whole events at once, so nothing is held back. */
    private class EventStream(val client: String) : InputStream() {
        private val queue = LinkedBlockingQueue<ByteArray>(MAX_WAITING)
        private var current = END
        private var position = 0

        @Volatile
        private var ended = false

        fun offer(bytes: ByteArray): Boolean {
            if (!ended && queue.offer(bytes)) return true
            end()
            return false
        }

        fun end() {
            ended = true
            queue.offer(END) // Wakes the reader. If the queue is full, it is not waiting.
        }

        override fun read(buffer: ByteArray, offset: Int, length: Int): Int {
            if (position == current.size) {
                if (ended && queue.isEmpty()) return -1
                val next = queue.poll(HEARTBEAT_MS, TimeUnit.MILLISECONDS) ?: HEARTBEAT
                if (next === END) return -1
                current = next
                position = 0
            }
            val count = minOf(length, current.size - position)
            current.copyInto(buffer, offset, position, position + count)
            position += count
            return count
        }

        override fun read(): Int {
            val one = ByteArray(1)
            return if (read(one, 0, 1) < 0) -1 else one[0].toInt() and 0xff
        }

        override fun close() {
            end()
            forget(this)
        }
    }
}
