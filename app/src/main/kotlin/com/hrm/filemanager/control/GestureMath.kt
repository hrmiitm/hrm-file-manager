package com.hrm.filemanager.control

import kotlin.math.abs
import kotlin.math.hypot
import kotlin.math.sign

class Point(val x: Float, val y: Float)

/**
 * Turns mouse wheel steps into the path of one finger that drags the content. The finger glides
 * towards its target, since a wheel moves in big steps.
 */
class WheelFinger(private val width: Int, private val height: Int, private val slop: Float) {

    var x = 0f
        private set
    var y = 0f
        private set
    private var targetX = 0f
    private var targetY = 0f

    /** Puts the finger down near the pointer, away from the edges where Android's own swipes start. */
    fun start(px: Float, py: Float, dx: Float, dy: Float) {
        x = px.coerceIn(width * 0.08f, width * 0.92f)
        y = py.coerceIn(height * 0.06f, height * 0.92f)
        // Apps ignore the first few pixels of a drag, so add them back.
        targetX = x - if (abs(dx) > abs(dy)) sign(dx) * slop else 0f
        targetY = y - if (abs(dy) >= abs(dx)) sign(dy) * slop else 0f
        move(dx, dy)
    }

    fun move(dx: Float, dy: Float) {
        targetX -= dx
        targetY -= dy
    }

    /** Advances one frame. Returns false when the finger already is where it should be. */
    fun step(): Boolean {
        if (arrived()) return false
        val restX = targetX - x
        val restY = targetY - y
        val share = if (hypot(restX, restY) < 3f) 1f else 0.45f
        x = (x + restX * share).coerceIn(0f, width - 1f)
        y = (y + restY * share).coerceIn(0f, height - 1f)
        return true
    }

    private fun arrived() = x == targetX.coerceIn(0f, width - 1f) && y == targetY.coerceIn(0f, height - 1f)

    /** The distance that did not fit on the screen: lift the finger and start again with it. */
    fun leftOver(): Point? {
        val rest = Point(x - targetX, y - targetY)
        return rest.takeIf { arrived() && (abs(rest.x) >= 1f || abs(rest.y) >= 1f) }
    }
}

/** Two fingers above and below a point, for zooming with the wheel. */
class PinchFingers(private val height: Int, private val centerX: Float, centerY: Float, zoomIn: Boolean) {

    private val smallest = height * 0.08f
    private val largest = height * 0.7f
    private val centerY = centerY.coerceIn(height * 0.1f, height * 0.9f)
    private var span = height * if (zoomIn) 0.15f else 0.5f

    /** False when the fingers cannot move further and have to start again. */
    fun zoom(factor: Float): Boolean {
        val wanted = span * factor
        span = wanted.coerceIn(smallest, largest)
        return span == wanted
    }

    fun points(): Pair<Point, Point> = Pair(
        Point(centerX, (centerY - span / 2).coerceIn(0f, height - 1f)),
        Point(centerX, (centerY + span / 2).coerceIn(0f, height - 1f))
    )
}
