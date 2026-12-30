package com.hrm.filemanager.remote

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.abs

class ScreenGeometryTest {

    private val screens = listOf(1080 to 2400, 1080 to 2340, 1440 to 3120, 1008 to 2244, 720 to 1600, 1200 to 2000, 720 to 1280)

    private fun all(longSide: Int) = screens.flatMap { (w, h) ->
        listOf(ScreenGeometry.of(w, h, 0, longSide), ScreenGeometry.of(h, w, 1, longSide))
    }

    @Test
    fun videoSizesSuitHardwareEncoders() {
        for (shape in all(0) + all(1600) + all(1088)) {
            assertEquals("$shape", 0, shape.frameWidth % 16)
            assertEquals("$shape", 0, shape.frameHeight % 16)
            assertTrue("$shape", shape.frameWidth <= shape.displayWidth && shape.frameHeight <= shape.displayHeight)
        }
    }

    @Test
    fun sharpKeepsEveryPixelAndCutsAlmostNothing() {
        for (shape in all(0)) {
            assertEquals("$shape", shape.screenWidth.toFloat(), shape.contentWidth, 0.01f)
            assertEquals("$shape", shape.screenHeight.toFloat(), shape.contentHeight, 0.01f)
            assertTrue("$shape", shape.contentLeft > -8 && shape.contentTop > -8)
        }
    }

    @Test
    fun smallerPicturesKeepTheShape() {
        for (longSide in listOf(1600, 1088)) for (shape in all(longSide)) {
            assertTrue("$shape", maxOf(shape.frameWidth, shape.frameHeight) <= maxOf(longSide, shape.screenWidth, shape.screenHeight))
            assertEquals(
                "$shape", shape.screenWidth.toFloat() / shape.screenHeight, shape.contentWidth / shape.contentHeight, 0.001f
            )
            val border = maxOf(abs(shape.contentLeft), abs(shape.contentTop))
            assertTrue("$shape has a border of $border", border <= 8)
        }
    }
}
