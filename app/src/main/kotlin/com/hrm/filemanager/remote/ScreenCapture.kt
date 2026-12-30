package com.hrm.filemanager.remote

import android.hardware.display.DisplayManager
import android.hardware.display.VirtualDisplay
import android.media.projection.MediaProjection
import android.view.Surface
import org.webrtc.CapturerObserver
import org.webrtc.EglBase
import org.webrtc.SurfaceTextureHelper
import org.webrtc.VideoFrame

/**
 * Feeds the screen into WebRTC. Android only delivers a frame when something on the screen changes. The
 * last frame of a movement is often a blurred one, so it is sent a few more times until it is sharp.
 */
class ScreenCapture(
    projection: MediaProjection,
    egl: EglBase,
    private val density: Int,
    geometry: ScreenGeometry,
    private val observer: CapturerObserver
) {
    private val helper = SurfaceTextureHelper.create("screen", egl.eglBaseContext)
    private val surface = Surface(helper.surfaceTexture)
    private val display: VirtualDisplay

    @Volatile
    private var geometry = geometry
    private var lastTimestamp = 0L
    private var lastSent = 0L
    private var repeats = 0
    private val repeat = Runnable { helper.forceFrame() }

    init {
        helper.setTextureSize(geometry.displayWidth, geometry.displayHeight)
        helper.startListening(::onFrame)
        display = try {
            projection.createVirtualDisplay(
                "HRM remote control", geometry.displayWidth, geometry.displayHeight, density,
                DisplayManager.VIRTUAL_DISPLAY_FLAG_AUTO_MIRROR, surface, null, null
            )
        } catch (e: Exception) { // Android took the permission back already. Do not leave the thread behind.
            helper.stopListening()
            helper.dispose()
            surface.release()
            throw e
        }
        observer.onCapturerStarted(true)
    }

    private fun onFrame(frame: VideoFrame) {
        val isNew = frame.timestampNs != lastTimestamp
        lastTimestamp = frame.timestampNs
        repeats = if (isNew) 0 else repeats + 1
        helper.handler.removeCallbacks(repeat)
        helper.handler.postDelayed(repeat, if (repeats < QUICK_REPEATS) QUICK_REPEAT_MS else SLOW_REPEAT_MS)

        val shape = geometry
        val buffer = frame.buffer
        // Frames of the old size still come for a moment after the phone was turned.
        if (buffer.width != shape.displayWidth || buffer.height != shape.displayHeight) return
        val cut = buffer.cropAndScale(
            (shape.displayWidth - shape.frameWidth) / 2, (shape.displayHeight - shape.frameHeight) / 2,
            shape.frameWidth, shape.frameHeight, shape.frameWidth, shape.frameHeight
        )
        // WebRTC drops frames that are not newer than the one before.
        lastSent = maxOf(if (isNew) frame.timestampNs else System.nanoTime(), lastSent + 1_000_000)
        val sent = VideoFrame(cut, 0, lastSent)
        observer.onFrameCaptured(sent)
        sent.release()
    }

    fun resize(to: ScreenGeometry) {
        if (to == geometry) return
        geometry = to
        helper.setTextureSize(to.displayWidth, to.displayHeight)
        display.resize(to.displayWidth, to.displayHeight, density)
    }

    /** Stops the work for the phone while nobody is watching. */
    fun setActive(active: Boolean) {
        display.surface = if (active) surface else null
        if (active) refresh() else helper.handler.removeCallbacks(repeat)
    }

    /** Sends the current picture again, for a viewer that just joined. */
    fun refresh() {
        helper.handler.post {
            if (lastTimestamp == 0L) return@post // The first frame is still on its way.
            repeats = 0
            helper.forceFrame()
        }
    }

    fun stop() {
        observer.onCapturerStopped()
        display.release()
        helper.handler.removeCallbacks(repeat)
        helper.stopListening()
        helper.dispose()
        surface.release()
    }

    private companion object {
        const val QUICK_REPEAT_MS = 100L
        const val QUICK_REPEATS = 10
        const val SLOW_REPEAT_MS = 1000L
    }
}
