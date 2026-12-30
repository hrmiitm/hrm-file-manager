package com.hrm.filemanager.remote

import kotlin.math.abs
import kotlin.math.roundToInt

/**
 * How the phone's screen is placed in the video. Hardware encoders need sizes that divide by 16, and
 * most screens have none, so the picture has narrow borders or loses a few border pixels. The page gets
 * the exact place of the screen in the frame, so a click still lands on the right pixel.
 */
data class ScreenGeometry(
    val screenWidth: Int,
    val screenHeight: Int,
    val rotation: Int,
    /** Size Android draws the screen into. */
    val displayWidth: Int,
    val displayHeight: Int,
    /** Size of the video, cut from the middle of the display. */
    val frameWidth: Int,
    val frameHeight: Int
) {
    val contentWidth: Float
    val contentHeight: Float
    val contentLeft: Float
    val contentTop: Float

    init {
        // Android fits the screen into the middle of the display it draws to.
        val scale = minOf(displayWidth.toFloat() / screenWidth, displayHeight.toFloat() / screenHeight)
        contentWidth = screenWidth * scale
        contentHeight = screenHeight * scale
        contentLeft = (frameWidth - contentWidth) / 2
        contentTop = (frameHeight - contentHeight) / 2
    }

    companion object {
        private const val ALIGN = 16

        /** [longSide] 0 keeps every pixel of the screen as it is, which keeps small text sharp. */
        fun of(width: Int, height: Int, rotation: Int, longSide: Int): ScreenGeometry =
            if (longSide <= 0 || longSide >= maxOf(width, height)) exact(width, height, rotation)
            else scaled(width, height, rotation, longSide)

        /** One side must keep its exact size, or Android would stretch the picture and blur it. */
        private fun exact(width: Int, height: Int, rotation: Int): ScreenGeometry {
            if (width % ALIGN == 0) {
                val aligned = roundUp(height)
                return ScreenGeometry(width, height, rotation, width, aligned, width, aligned)
            }
            val aligned = roundUp(width)
            return ScreenGeometry(width, height, rotation, aligned, height, aligned, height - height % ALIGN)
        }

        /** Picks the size close to [longSide] whose shape is closest to the screen's. */
        private fun scaled(width: Int, height: Int, rotation: Int, longSide: Int): ScreenGeometry {
            val screenLong = maxOf(width, height)
            val screenShort = minOf(width, height)
            val ratio = screenShort.toFloat() / screenLong
            var best = 0 to 0
            var bestError = Float.MAX_VALUE
            var long = roundUp(longSide)
            while (long >= longSide * 0.88f) {
                val short = maxOf(ALIGN, (long * ratio / ALIGN).roundToInt() * ALIGN)
                val error = abs(short.toFloat() / long - ratio)
                if (error < bestError - 0.0005f) {
                    best = short to long
                    bestError = error
                }
                long -= ALIGN
            }
            val (w, h) = if (width <= height) best else best.second to best.first
            return ScreenGeometry(width, height, rotation, w, h, w, h)
        }

        private fun roundUp(size: Int) = (size + ALIGN - 1) / ALIGN * ALIGN
    }
}
