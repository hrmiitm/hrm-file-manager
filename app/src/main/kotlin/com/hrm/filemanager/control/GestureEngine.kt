package com.hrm.filemanager.control

import android.accessibilityservice.AccessibilityService
import android.accessibilityservice.GestureDescription
import android.accessibilityservice.GestureDescription.StrokeDescription
import android.graphics.Path
import android.os.Handler
import android.view.ViewConfiguration
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit

/**
 * Live touches. Each pointer event becomes a 1 ms piece of a stroke that "will continue", so the
 * app on screen sees it at once, like a real finger, and not only when the gesture is complete.
 * Everything except [perform] runs on the input thread.
 */
class GestureEngine(private val service: HrmAccessibilityService, private val handler: Handler) {

    private class Finger(var x: Float, var y: Float, var stroke: StrokeDescription? = null)

    private val fingers = LinkedHashMap<Int, Finger>()

    @Volatile
    private var screen = service.display()

    private var wheel: WheelFinger? = null
    private var pinch: PinchFingers? = null
    private val wheelFrame = Runnable { onWheelFrame() }
    private val endPinch = Runnable { finishWheel() }
    private var idleFrames = 0

    // Android reports a cancelled gesture when someone touches the phone itself. The rest of the
    // stroke would be refused, so drop it until the next press.
    private val onResult = object : AccessibilityService.GestureResultCallback() {
        override fun onCancelled(gesture: GestureDescription) {
            fingers.clear()
        }
    }

    fun touch(action: Int, id: Int, x: Float, y: Float) {
        finishWheel()
        when (action) {
            ILiveControl.TOUCH_DOWN -> {
                if (fingers.isEmpty()) screen = service.display()
                if (fingers.size < GestureDescription.getMaxStrokeCount() && id !in fingers) down(id, x, y)
            }
            ILiveControl.TOUCH_MOVE -> if (id in fingers) dispatch(mapOf(id to Point(x, y)))
            ILiveControl.TOUCH_UP -> up(id, x, y)
            ILiveControl.TOUCH_CANCEL -> cancel()
        }
    }

    fun releaseAll() {
        finishWheel()
        cancel()
    }

    fun scroll(x: Float, y: Float, dx: Float, dy: Float) {
        if (pinch != null) finishWheel()
        val current = wheel
        if (current != null) {
            current.move(dx, dy)
        } else {
            if (fingers.isNotEmpty()) return // A real press is going on.
            screen = service.display()
            wheel = WheelFinger(screen.width, screen.height, touchSlop()).also {
                it.start(x, y, dx, dy)
                down(WHEEL_FINGER, it.x, it.y)
            }
        }
        idleFrames = 0
        handler.removeCallbacks(wheelFrame)
        handler.post(wheelFrame)
    }

    private fun onWheelFrame() {
        val finger = wheel ?: return
        if (WHEEL_FINGER !in fingers) { // Cancelled by a touch on the phone.
            wheel = null
            return
        }
        if (finger.step()) {
            idleFrames = 0
            dispatch(mapOf(WHEEL_FINGER to Point(finger.x, finger.y)))
        } else {
            val rest = finger.leftOver()
            if (rest != null) {
                finishWheel()
                scroll(finger.x, screen.height * (if (rest.y > 0) 0.8f else 0.2f), rest.x, rest.y)
                return
            }
            idleFrames++
        }
        // Lifting a finger that rested for a moment does not fling the list.
        if (idleFrames > WHEEL_REST_FRAMES) finishWheel() else handler.postDelayed(wheelFrame, FRAME_MS)
    }

    fun zoom(x: Float, y: Float, factor: Float) {
        if (factor <= 0f) return
        if (wheel != null) finishWheel()
        if (pinch != null && PINCH_FINGER_A !in fingers) pinch = null // Cancelled by a touch on the phone.
        if (pinch == null && fingers.isNotEmpty()) return // A real press is going on.
        var current = pinch ?: startPinch(x, y, factor)
        if (!current.zoom(factor)) {
            finishWheel()
            current = startPinch(x, y, factor).also { it.zoom(factor) }
        }
        val (a, b) = current.points()
        dispatch(mapOf(PINCH_FINGER_A to a, PINCH_FINGER_B to b))
        handler.removeCallbacks(endPinch)
        handler.postDelayed(endPinch, 150)
    }

    private fun startPinch(x: Float, y: Float, factor: Float): PinchFingers {
        screen = service.display()
        val fingers = PinchFingers(screen.height, x, y, factor > 1f)
        val (a, b) = fingers.points()
        down(PINCH_FINGER_A, a.x, a.y)
        down(PINCH_FINGER_B, b.x, b.y)
        pinch = fingers
        return fingers
    }

    private fun finishWheel() {
        if (wheel == null && pinch == null) return
        handler.removeCallbacks(wheelFrame)
        handler.removeCallbacks(endPinch)
        wheel = null
        pinch = null
        for (id in listOf(WHEEL_FINGER, PINCH_FINGER_A, PINCH_FINGER_B)) fingers[id]?.let { up(id, it.x, it.y) }
    }

    private fun down(id: Int, x: Float, y: Float) {
        fingers[id] = Finger(clampX(x), clampY(y))
        dispatch(emptyMap())
    }

    private fun up(id: Int, x: Float, y: Float) {
        if (id !in fingers) return
        dispatch(mapOf(id to Point(x, y)), lifted = id)
        fingers.remove(id)
    }

    /** Android has no "cancel": a piece that continues an unknown stroke makes it drop all it was doing. */
    private fun cancel() {
        if (fingers.isEmpty()) return
        cancelAll()
    }

    fun cancelAll() {
        wheel = null
        pinch = null
        fingers.clear()
        val stroke = StrokeDescription(line(0f, 0f, 0f, 0f), 0, 1, true).continueStroke(line(0f, 0f, 0f, 0f), 0, 1, false)
        service.dispatchGesture(GestureDescription.Builder().addStroke(stroke).build(), null, null)
    }

    /** Sends the next piece of every finger that is down; Android needs all of them each time. */
    private fun dispatch(targets: Map<Int, Point>, lifted: Int? = null) {
        val gesture = GestureDescription.Builder()
        for ((id, finger) in fingers) {
            val target = targets[id]
            val x = clampX(target?.x ?: finger.x)
            val y = clampY(target?.y ?: finger.y)
            val path = line(finger.x, finger.y, x, y)
            val goesOn = id != lifted
            val stroke = finger.stroke?.continueStroke(path, 0, 1, goesOn) ?: StrokeDescription(path, 0, 1, goesOn)
            finger.x = x
            finger.y = y
            finger.stroke = stroke
            gesture.addStroke(stroke)
        }
        if (!service.dispatchGesture(gesture.build(), onResult, handler)) fingers.clear()
    }

    /** Runs a complete gesture and waits for its end. Must not be called on the input thread. */
    fun perform(type: Int, points: FloatArray, durationMs: Int): Int {
        screen = service.display()
        val gestures = build(type, points, durationMs.toLong().coerceIn(0, 30_000))
        if (gestures.isEmpty()) return IControlService.RESULT_FAILED
        val done = CountDownLatch(1)
        var result = IControlService.RESULT_FAILED
        val callback = object : AccessibilityService.GestureResultCallback() {
            override fun onCompleted(gesture: GestureDescription) {
                result = IControlService.RESULT_OK
                done.countDown()
            }

            override fun onCancelled(gesture: GestureDescription) = done.countDown()
        }
        handler.post {
            releaseAll()
            // Android queues a piece that continues the one before.
            gestures.dropLast(1).forEach { service.dispatchGesture(it, null, null) }
            if (!service.dispatchGesture(gestures.last(), callback, handler)) done.countDown()
        }
        return if (done.await(40, TimeUnit.SECONDS)) result else IControlService.RESULT_TIMEOUT
    }

    private fun build(type: Int, p: FloatArray, wantedMs: Long): List<GestureDescription> {
        if (p.size < (if (type >= IControlService.GESTURE_SWIPE) 4 else 2) || p.any { !it.isFinite() }) return emptyList()
        val gesture = GestureDescription.Builder()
        fun ms(standard: Long) = if (wantedMs > 0) wantedMs else standard
        when (type) {
            IControlService.GESTURE_TAP -> gesture.addStroke(StrokeDescription(line(p[0], p[1], p[0], p[1]), 0, ms(50)))
            IControlService.GESTURE_DOUBLE_TAP -> {
                gesture.addStroke(StrokeDescription(line(p[0], p[1], p[0], p[1]), 0, 40))
                gesture.addStroke(StrokeDescription(line(p[0], p[1], p[0], p[1]), 140, 40))
            }
            IControlService.GESTURE_LONG_PRESS -> gesture.addStroke(
                StrokeDescription(line(p[0], p[1], p[0], p[1]), 0, ms(ViewConfiguration.getLongPressTimeout() + 250L))
            )
            IControlService.GESTURE_SWIPE -> gesture.addStroke(StrokeDescription(path(p), 0, ms(300)))
            IControlService.GESTURE_DRAG -> {
                val hold = StrokeDescription(line(p[0], p[1], p[0], p[1]), 0, ViewConfiguration.getLongPressTimeout() + 150L, true)
                gesture.addStroke(hold)
                val move = GestureDescription.Builder().addStroke(hold.continueStroke(path(p), 0, ms(600), false))
                return listOf(gesture.build(), move.build())
            }
            IControlService.GESTURE_PINCH -> {
                val from = p[2] / 2
                val to = p[3] / 2
                gesture.addStroke(StrokeDescription(line(p[0], p[1] - from, p[0], p[1] - to), 0, ms(400)))
                gesture.addStroke(StrokeDescription(line(p[0], p[1] + from, p[0], p[1] + to), 0, ms(400)))
            }
            else -> return emptyList()
        }
        return listOf(gesture.build())
    }

    private fun path(p: FloatArray) = line(p[0], p[1], p[2], p[3]).apply {
        for (i in 4 until p.size - 1 step 2) lineTo(clampX(p[i]), clampY(p[i + 1]))
    }

    private fun line(x1: Float, y1: Float, x2: Float, y2: Float) = Path().apply {
        moveTo(clampX(x1), clampY(y1))
        if (x1 != x2 || y1 != y2) lineTo(clampX(x2), clampY(y2))
    }

    private fun clampX(x: Float) = x.coerceIn(0f, screen.width - 1f)
    private fun clampY(y: Float) = y.coerceIn(0f, screen.height - 1f)

    private fun touchSlop() = ViewConfiguration.get(service).scaledTouchSlop.toFloat()

    private companion object {
        const val WHEEL_FINGER = -1
        const val PINCH_FINGER_A = -2
        const val PINCH_FINGER_B = -3
        const val FRAME_MS = 8L
        const val WHEEL_REST_FRAMES = 12
    }
}
