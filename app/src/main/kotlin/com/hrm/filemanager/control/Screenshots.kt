package com.hrm.filemanager.control

import android.accessibilityservice.AccessibilityService
import android.annotation.TargetApi
import android.graphics.Bitmap
import android.os.Bundle
import android.os.SystemClock
import android.view.Display
import java.io.ByteArrayOutputStream
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import kotlin.math.max
import kotlin.math.roundToInt

/** Pictures through the accessibility service. They also work on the lock screen, but Android allows only about 3 a second. */
@TargetApi(30)
class Screenshots(private val service: HrmAccessibilityService) {

    private val callbacks = Executors.newSingleThreadExecutor { Thread(it, "screenshots").apply { isDaemon = true } }
    private var lastTaken = 0L

    @Synchronized
    fun take(maxSide: Int, format: Int, quality: Int, info: Bundle): ByteArray? {
        val deadline = SystemClock.uptimeMillis() + 3000
        while (true) {
            val wait = lastTaken + MIN_INTERVAL_MS - SystemClock.uptimeMillis()
            if (wait > 0) Thread.sleep(wait)
            var error = AccessibilityService.ERROR_TAKE_SCREENSHOT_INTERNAL_ERROR
            var picture: ByteArray? = null
            val done = CountDownLatch(1)
            lastTaken = SystemClock.uptimeMillis()
            service.takeScreenshot(Display.DEFAULT_DISPLAY, callbacks, object : AccessibilityService.TakeScreenshotCallback {
                override fun onSuccess(result: AccessibilityService.ScreenshotResult) {
                    try {
                        picture = runCatching { encode(result, maxSide, format, quality, info) }.getOrNull()
                    } finally {
                        done.countDown()
                    }
                }

                override fun onFailure(errorCode: Int) {
                    error = errorCode
                    done.countDown()
                }
            })
            done.await(3, TimeUnit.SECONDS)
            picture?.let { return it }
            // Android 11 allows only one picture a second, so keep trying for a while.
            if (error != AccessibilityService.ERROR_TAKE_SCREENSHOT_INTERVAL_TIME_SHORT || SystemClock.uptimeMillis() > deadline) return null
        }
    }

    private fun encode(result: AccessibilityService.ScreenshotResult, maxSide: Int, format: Int, quality: Int, info: Bundle): ByteArray? {
        val hardware = result.hardwareBuffer.use { Bitmap.wrapHardwareBuffer(it, result.colorSpace) } ?: return null
        val full = hardware.copy(Bitmap.Config.ARGB_8888, false)
        hardware.recycle()
        info.putInt("screenWidth", full.width)
        info.putInt("screenHeight", full.height)
        val scale = if (maxSide > 0) maxSide.toFloat() / max(full.width, full.height) else 1f
        val picture = if (scale < 1f) {
            Bitmap.createScaledBitmap(full, max(1, (full.width * scale).roundToInt()), max(1, (full.height * scale).roundToInt()), true)
        } else {
            full
        }
        info.putInt("width", picture.width)
        info.putInt("height", picture.height)
        val out = ByteArrayOutputStream(256 * 1024)
        val type = if (format == IControlService.FORMAT_PNG) Bitmap.CompressFormat.PNG else Bitmap.CompressFormat.JPEG
        picture.compress(type, quality.coerceIn(1, 100), out)
        if (picture !== full) picture.recycle()
        full.recycle()
        return out.toByteArray()
    }

    private companion object {
        /** Android refuses pictures closer together than 333 ms. */
        const val MIN_INTERVAL_MS = 350L
    }
}
