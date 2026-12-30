package com.hrm.filemanager.server

import android.content.Context
import android.database.ContentObserver
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.os.Handler
import android.os.HandlerThread
import android.provider.MediaStore
import java.io.File

/** Finds new screenshots while Web Manager runs. */
class ScreenshotSync(private val context: Context, private val onScreenshot: (File) -> Unit) {

    private val thread = HandlerThread("HrmScreenshots").apply { start() }
    private val handler = Handler(thread.looper)
    private val handledIds = HashSet<Long>()
    private val sentPaths = HashSet<String>()
    private var newestAtStart = 0L
    private var retriesLeft = 0
    private val scan = Runnable { scan() }

    @Volatile
    private var stopped = false

    private val observer = object : ContentObserver(handler) {
        override fun onChange(selfChange: Boolean, uri: Uri?) {
            retriesLeft = MAX_RETRIES
            handler.removeCallbacks(scan)
            handler.postDelayed(scan, 100) // One screenshot causes several changes in a row.
        }
    }

    fun start() {
        handler.post {
            newestAtStart = newestId()
            context.contentResolver.registerContentObserver(IMAGES, true, observer)
        }
    }

    /** On the same thread as [start], which may still be running and would register the observer afterwards. */
    fun stop() {
        stopped = true
        handler.removeCallbacksAndMessages(null)
        handler.post { context.contentResolver.unregisterContentObserver(observer) }
        thread.quitSafely()
    }

    private fun newestId(): Long = try {
        context.contentResolver.query(IMAGES, arrayOf(MediaStore.Images.Media._ID), null, null, "${MediaStore.Images.Media._ID} DESC")
            ?.use { if (it.moveToFirst()) it.getLong(0) else 0L } ?: 0L
    } catch (_: Exception) {
        0L
    }

    /** Images that are still being written are marked "pending", and Android leaves those out by itself. */
    @Suppress("DEPRECATION") // DATA is the only way to the real file, which this app may read.
    private fun scan() {
        val hasOwner = Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q
        val columns = listOfNotNull(
            MediaStore.Images.Media._ID,
            MediaStore.Images.Media.DATA,
            if (hasOwner) MediaStore.Images.Media.OWNER_PACKAGE_NAME else null
        )
        val tenMinutesAgo = System.currentTimeMillis() / 1000 - 600
        var unfinished = false
        try {
            context.contentResolver.query(
                IMAGES, columns.toTypedArray(),
                "${MediaStore.Images.Media._ID} > ? AND ${MediaStore.Images.Media.DATE_ADDED} > ?",
                arrayOf(newestAtStart.toString(), tenMinutesAgo.toString()),
                MediaStore.Images.Media._ID
            )?.use { row ->
                while (row.moveToNext()) {
                    if (stopped) return // The next share may have other visitors.
                    val id = row.getLong(0)
                    val file = File(row.getString(1) ?: continue)
                    if (id in handledIds) continue
                    // A picture this app saved, such as an upload from the laptop, must not be sent back.
                    val isOurs = hasOwner && row.getString(2) == context.packageName
                    if (isOurs || !isScreenshot(file.path)) {
                        handledIds.add(id)
                    } else if (!isComplete(file)) {
                        unfinished = true
                    } else {
                        handledIds.add(id)
                        // Some phones list the same file twice.
                        if (sentPaths.add("${file.path}|${file.lastModified()}") && !stopped) onScreenshot(file)
                    }
                }
            }
        } catch (_: Exception) {
            return // No permission to see images, or the media list is busy. The next change tries again.
        }
        if (unfinished && retriesLeft-- > 0) handler.postDelayed(scan, 250)
    }

    private fun isComplete(file: File): Boolean {
        val size = file.length()
        if (size == 0L) return false
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) return true
        Thread.sleep(200) // Before Android 10 there is no "pending" mark, so see whether it still grows.
        return file.length() == size
    }

    companion object {
        private val IMAGES: Uri get() = MediaStore.Images.Media.EXTERNAL_CONTENT_URI
        private const val MAX_RETRIES = 20
        private const val PREFS = "sharing"
        private const val KEY_ON = "send_screenshots"

        /** DCIM/Screenshots, Pictures/Screenshots, a folder per app below them, or only the file name. */
        internal fun isScreenshot(path: String): Boolean {
            val folder = path.substringBeforeLast('/').lowercase()
            val name = path.substringAfterLast('/').lowercase()
            if (name.startsWith(".")) return false
            if (listOf("screenshot", "screen_shot", "screencapture", "截屏", "截图").any { it in folder }) return true
            return name.startsWith("screenshot") && ("/dcim" in folder || "/pictures" in folder)
        }

        /**
         * On by default when the laptop has full access to the phone's main storage, where it could
         * open the screenshots anyway. In every other case the user has to turn it on.
         */
        fun isOn(context: Context, accessMode: AccessMode, rootPath: String): Boolean {
            val storage = Environment.getExternalStorageDirectory().path
            val byDefault = accessMode == AccessMode.FULL_ACCESS && (storage == rootPath || storage.startsWith("${rootPath.trimEnd('/')}/"))
            return context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getBoolean(KEY_ON, byDefault)
        }

        fun setOn(context: Context, on: Boolean) {
            context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().putBoolean(KEY_ON, on).apply()
        }
    }
}
