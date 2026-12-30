package com.hrm.filemanager.server

import com.hrm.filemanager.data.ZipTools
import org.json.JSONObject
import java.io.File
import java.util.UUID
import java.util.concurrent.CancellationException
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.Executors

/** Long file work started from a browser. It runs in the background; the browser polls for progress. */
class FileJobs {
    private class Job(val id: String = UUID.randomUUID().toString()) {
        @Volatile var done = 0L
        @Volatile var total = 0L
        @Volatile var current = ""
        @Volatile var state = "running" // running, done, failed, cancelled
        @Volatile var message = ""
        @Volatile var cancelled = false
        @Volatile var finishedAt = 0L
    }

    private val jobs = ConcurrentHashMap<String, Job>()
    private val workers = Executors.newFixedThreadPool(2) { Thread(it, "HrmFileJob").apply { isDaemon = true } }

    fun start(onDone: (File) -> Unit, work: (ZipTools.Progress) -> List<File>): String {
        val now = System.currentTimeMillis()
        jobs.values.removeAll { it.finishedAt != 0L && now - it.finishedAt > 10 * 60_000L }
        val job = Job()
        jobs[job.id] = job
        workers.execute {
            try {
                val result = work { done, total, current ->
                    job.done = done
                    job.total = total
                    job.current = current
                    !job.cancelled
                }
                job.message = result.first().name
                job.state = "done"
                result.forEach(onDone)
            } catch (_: CancellationException) {
                job.state = "cancelled"
            } catch (e: Throwable) {
                job.message = e.message ?: "Something went wrong"
                job.state = "failed"
            }
            job.finishedAt = System.currentTimeMillis()
        }
        return job.id
    }

    fun status(id: String): JSONObject? = jobs[id]?.let {
        JSONObject().put("id", it.id).put("state", it.state).put("done", it.done).put("total", it.total)
            .put("current", it.current).put("message", it.message)
    }

    fun cancel(id: String): Boolean = jobs[id]?.let { it.cancelled = true; true } ?: false

    fun shutdown() {
        jobs.values.forEach { it.cancelled = true }
        workers.shutdown()
    }
}
