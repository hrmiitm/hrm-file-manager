package com.hrm.filemanager.control

import android.accessibilityservice.AccessibilityService
import android.content.Context
import android.content.Intent
import android.graphics.PixelFormat
import android.hardware.display.DisplayManager
import android.os.Handler
import android.os.HandlerThread
import android.util.DisplayMetrics
import android.view.Display
import android.view.Gravity
import android.view.View
import android.view.WindowManager
import android.view.accessibility.AccessibilityEvent

/** The part Android switches on in the accessibility settings. It does nothing until [ControlService] asks. */
class HrmAccessibilityService : AccessibilityService() {

    companion object {
        /** Set while the user has the service switched on. */
        @Volatile
        var instance: HrmAccessibilityService? = null
            private set

        /** True while remote control or an agent is connected; only then are screen changes followed. */
        @Volatile
        var inUse = false
            set(value) {
                field = value
                instance?.followChanges(value)
            }

        val changes = ChangeTracker()

        private const val CHANGE_EVENTS = AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED or
            AccessibilityEvent.TYPE_WINDOWS_CHANGED or
            AccessibilityEvent.TYPE_WINDOW_CONTENT_CHANGED or
            AccessibilityEvent.TYPE_VIEW_SCROLLED or
            AccessibilityEvent.TYPE_VIEW_TEXT_CHANGED or
            AccessibilityEvent.TYPE_VIEW_SELECTED
    }

    private val inputThread = HandlerThread("input").apply { start() }

    /** All input runs here, so it stays in order and never waits for the main thread. */
    val inputHandler = Handler(inputThread.looper)
    lateinit var gestures: GestureEngine
        private set
    val typing = TextInput(this)
    val reader = ScreenReader(this)
    val screenshots = Screenshots(this)
    val unlock = UnlockPad(this)

    @Volatile
    var currentActivity: String? = null
        private set
    private var awakeView: View? = null

    override fun onServiceConnected() {
        gestures = GestureEngine(this, inputHandler)
        instance = this
        followChanges(inUse)
    }

    override fun onAccessibilityEvent(event: AccessibilityEvent) {
        if (event.eventType == AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED) {
            // Dialogs and menus send plain view class names here; keep the last real activity.
            val name = event.className?.toString()
            if (name != null && !name.startsWith("android.") && !name.startsWith("androidx.")) currentActivity = name
        }
        changes.changed()
    }

    override fun onInterrupt() = Unit

    override fun onUnbind(intent: Intent?): Boolean {
        instance = null
        setKeepAwake(on = false, dim = false)
        inputThread.quitSafely()
        return super.onUnbind(intent)
    }

    private fun followChanges(on: Boolean) {
        val info = serviceInfo ?: return
        info.eventTypes = if (on) CHANGE_EVENTS else AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED
        serviceInfo = info
    }

    /** Real size of the main display in its current rotation. */
    fun display(): ScreenSize {
        val display = getSystemService(DisplayManager::class.java).getDisplay(Display.DEFAULT_DISPLAY)
        val metrics = DisplayMetrics()
        @Suppress("DEPRECATION")
        display.getRealMetrics(metrics)
        return ScreenSize(metrics.widthPixels, metrics.heightPixels, display.rotation)
    }

    /**
     * An invisible 1-pixel window keeps the screen on. Its brightness setting darkens the lamp only,
     * so the captured picture stays as bright as before. Must run on the main thread.
     */
    fun setKeepAwake(on: Boolean, dim: Boolean) {
        val windowManager = getSystemService(Context.WINDOW_SERVICE) as WindowManager
        awakeView?.let { runCatching { windowManager.removeViewImmediate(it) } }
        awakeView = null
        if (!on) return
        val params = WindowManager.LayoutParams(
            1, 1,
            WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE or
                WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON,
            PixelFormat.TRANSLUCENT
        ).apply {
            gravity = Gravity.TOP or Gravity.START
            screenBrightness = if (dim) 0f else WindowManager.LayoutParams.BRIGHTNESS_OVERRIDE_NONE
        }
        val view = View(this)
        if (runCatching { windowManager.addView(view, params) }.isSuccess) awakeView = view
    }
}

class ScreenSize(val width: Int, val height: Int, val rotation: Int)
