package com.hrm.filemanager.control

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.concurrent.thread

class InputLogicTest {

    private fun glide(finger: WheelFinger) {
        var steps = 0
        while (finger.step()) assertTrue("must come to rest", ++steps < 200)
    }

    @Test
    fun wheelMovesTheContentByTheAskedDistancePlusSlop() {
        val finger = WheelFinger(1000, 2000, slop = 20f)
        finger.start(500f, 1000f, 0f, 120f)
        glide(finger)
        assertEquals(500f, finger.x, 0.01f)
        assertEquals(1000f - 120f - 20f, finger.y, 0.01f)
        finger.move(0f, -50f)
        glide(finger)
        assertEquals("slop is only added once", 910f, finger.y, 0.01f)
        assertNull(finger.leftOver())
    }

    @Test
    fun wheelReportsTheDistanceLeftAtTheEdge() {
        val finger = WheelFinger(1000, 2000, slop = 0f)
        finger.start(500f, 500f, 0f, 800f)
        glide(finger)
        assertEquals(0f, finger.y, 0f)
        val rest = finger.leftOver()
        assertNotNull(rest)
        assertEquals(300f, rest!!.y, 0.01f)
    }

    @Test
    fun wheelStaysAwayFromTheEdgesWhereSystemSwipesStart() {
        val finger = WheelFinger(1000, 2000, slop = 0f)
        finger.start(0f, 1999f, 0f, 1f)
        assertEquals(80f, finger.x, 0.01f)
        assertEquals(1840f, finger.y, 0.01f)
    }

    @Test
    fun pinchSpreadsAndStopsAtItsLimits() {
        val pinch = PinchFingers(2000, 500f, 1000f, zoomIn = true)
        val (a, b) = pinch.points()
        assertTrue(pinch.zoom(1.5f))
        val (c, d) = pinch.points()
        assertEquals((b.y - a.y) * 1.5f, d.y - c.y, 0.01f)
        assertFalse(pinch.zoom(100f))
    }

    @Test
    fun typingReplacesTheSelection() {
        assertEquals(TextEdit("aXd", 2, 2), TextEdit.of("abcd", 3, 1).insert("X"))
        assertEquals(TextEdit("abcdX", 5, 5), TextEdit.of("abcd", -1, -1).insert("X"))
    }

    @Test
    fun deletingKeepsEmojiWhole() {
        val edit = TextEdit.of("a😀b", 3, 3)
        assertEquals(TextEdit("ab", 1, 1), edit.backspace())
        assertEquals(TextEdit("a😀", 3, 3), edit.forwardDelete())
        assertEquals(1, edit.left().start)
        assertEquals(TextEdit("", 0, 0), TextEdit.of("abc", 0, 3).backspace())
        assertEquals(TextEdit("abc", 0, 0), TextEdit.of("abc", 0, 0).backspace())
    }

    @Test
    fun waitsForAChangeAndForQuiet() {
        val changes = ChangeTracker()
        assertFalse(changes.awaitChange(0, 20))
        val worker = thread { repeat(5) { Thread.sleep(20); changes.changed() } }
        assertTrue(changes.awaitChange(0, 2000))
        assertFalse("still changing", changes.awaitIdle(1000, 30))
        assertTrue(changes.awaitIdle(60, 2000))
        worker.join()
        assertEquals(5, changes.count)
        assertTrue("an old counter returns at once", changes.awaitChange(1, 0))
    }
}
