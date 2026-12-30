package com.hrm.filemanager.control

import android.app.KeyguardManager
import android.app.Service
import android.content.Intent
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.os.ParcelFileDescriptor
import android.os.PowerManager
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit

/** Hands the accessibility service to the rest of the app. Not exported: other apps cannot reach it. */
class ControlService : Service() {

    private val mainHandler = Handler(Looper.getMainLooper())
    private val pipes = Executors.newCachedThreadPool()
    private val connected: MutableSet<String> = ConcurrentHashMap.newKeySet()

    override fun onBind(intent: Intent): IBinder? {
        val binder = when (intent.action) {
            IControlService.ACTION_CONTROL -> control
            ILiveControl.ACTION_LIVE -> live
            else -> return null
        }
        onConnected(intent)
        return binder
    }

    override fun onRebind(intent: Intent) = onConnected(intent)

    private fun onConnected(intent: Intent) {
        connected.add(intent.action.orEmpty())
        HrmAccessibilityService.inUse = true
    }

    /** Runs when the last user of an interface is gone: leave nothing pressed or lit. */
    override fun onUnbind(intent: Intent): Boolean {
        connected.remove(intent.action.orEmpty())
        if (connected.isEmpty()) HrmAccessibilityService.inUse = false
        val service = HrmAccessibilityService.instance ?: return true
        if (intent.action == ILiveControl.ACTION_LIVE) {
            mainHandler.post { service.setKeepAwake(on = false, dim = false) }
            service.inputHandler.post { service.gestures.releaseAll() }
        } else {
            service.reader.forget()
        }
        service.inputHandler.post { service.typing.forgetSecret() }
        return true
    }

    override fun onDestroy() {
        pipes.shutdown()
        super.onDestroy()
    }

    private val live = object : ILiveControl.Stub() {

        override fun touch(action: Int, pointer: Int, x: Float, y: Float) {
            if (x.isFinite() && y.isFinite() && pointer >= 0) input { it.gestures.touch(action, pointer, x, y) }
        }

        override fun scroll(x: Float, y: Float, dx: Float, dy: Float) {
            if (x.isFinite() && y.isFinite() && dx.isFinite() && dy.isFinite()) input { it.gestures.scroll(x, y, dx, dy) }
        }

        override fun zoom(x: Float, y: Float, factor: Float) {
            if (x.isFinite() && y.isFinite() && factor.isFinite()) input { it.gestures.zoom(x, y, factor) }
        }

        override fun text(text: String) = input { it.typing.type(text) }
        override fun key(keyCode: Int, metaState: Int) = input { it.typing.key(keyCode, metaState) }
        override fun global(action: Int) = input { it.typing.global(action) }

        override fun setKeepAwake(on: Boolean, dim: Boolean) {
            mainHandler.post { HrmAccessibilityService.instance?.setKeepAwake(on, dim) }
        }

        override fun showUnlock() {
            val service = HrmAccessibilityService.instance ?: return
            pipes.execute {
                val screen = service.display()
                val x = screen.width / 2f
                service.gestures.perform(
                    IControlService.GESTURE_SWIPE, floatArrayOf(x, screen.height * 0.8f, x, screen.height * 0.25f), 200
                )
            }
        }

        override fun getUnlock(): Bundle =
            HrmAccessibilityService.instance?.unlock?.describe() ?: Bundle().apply { putString("kind", "none") }

        override fun pressUnlockKey(key: Int): Int {
            val service = HrmAccessibilityService.instance ?: return IControlService.RESULT_NOT_ENABLED
            return service.unlock.press(key)
        }
    }

    private val control = object : IControlService.Stub() {

        override fun getVersion() = IControlService.VERSION

        override fun getState(): Bundle = state()

        override fun readScreen(): ParcelFileDescriptor? =
            HrmAccessibilityService.instance?.let { send(it.reader.read(state())) }

        override fun performNodeAction(node: Int, action: Int, text: String?) =
            unlocked { it.reader.act(node, action, text) }

        override fun performGesture(type: Int, points: FloatArray, durationMs: Int) =
            unlocked { it.gestures.perform(type, points, durationMs) }

        override fun typeText(text: String) = unlocked { onInputThread(it) { it.typing.type(text) } }

        override fun pressKey(keyCode: Int, metaState: Int) =
            unlocked { onInputThread(it) { it.typing.key(keyCode, metaState) } }

        override fun performGlobal(action: Int): Int {
            val service = HrmAccessibilityService.instance ?: return IControlService.RESULT_NOT_ENABLED
            return onInputThread(service) { service.typing.global(action) }
        }

        override fun openApp(packageName: String): Int {
            val intent = packageManager.getLaunchIntentForPackage(packageName) ?: return IControlService.RESULT_FAILED
            return openIntent(intent)
        }

        override fun openIntent(intent: Intent) = unlocked { service ->
            // From the accessibility service: Android lets it open screens from the background.
            try {
                service.startActivity(intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
                IControlService.RESULT_OK
            } catch (_: Exception) {
                IControlService.RESULT_FAILED
            }
        }

        override fun waitForChange(sinceChanges: Int, timeoutMs: Int) =
            waited { HrmAccessibilityService.changes.awaitChange(sinceChanges, limit(timeoutMs)) }

        override fun waitForIdle(quietMs: Int, timeoutMs: Int) =
            waited { HrmAccessibilityService.changes.awaitIdle(limit(quietMs), limit(timeoutMs)) }

        override fun takeScreenshot(maxSide: Int, format: Int, quality: Int, info: Bundle): ParcelFileDescriptor? {
            val service = HrmAccessibilityService.instance
            val supported = Build.VERSION.SDK_INT >= 30
            val picture = if (supported) service?.screenshots?.take(maxSide, format, quality, info) else null
            info.putInt(
                "result",
                when {
                    service == null -> IControlService.RESULT_NOT_ENABLED
                    !supported -> IControlService.RESULT_UNSUPPORTED
                    picture == null -> IControlService.RESULT_FAILED
                    else -> IControlService.RESULT_OK
                }
            )
            return picture?.let { send(it) }
        }

        override fun wakeUp() {
            @Suppress("DEPRECATION")
            getSystemService(PowerManager::class.java)
                .newWakeLock(PowerManager.SCREEN_BRIGHT_WAKE_LOCK or PowerManager.ACQUIRE_CAUSES_WAKEUP, "HRM::WakeUp")
                .acquire(5000)
        }

        override fun cancelAll() {
            HrmAccessibilityService.changes.cancelWaits()
            input { it.gestures.cancelAll() }
        }
    }

    private fun state(): Bundle {
        val service = HrmAccessibilityService.instance
        val keyguard = getSystemService(KeyguardManager::class.java)
        return Bundle().apply {
            putBoolean("enabled", service != null)
            putBoolean("locked", keyguard.isKeyguardLocked)
            putBoolean("secured", keyguard.isDeviceLocked)
            putBoolean("interactive", getSystemService(PowerManager::class.java).isInteractive)
            putInt("changes", HrmAccessibilityService.changes.count)
            if (service != null) {
                val screen = service.display()
                putInt("width", screen.width)
                putInt("height", screen.height)
                putInt("rotation", screen.rotation)
                putString("package", service.rootInActiveWindow?.packageName?.toString())
                putString("activity", service.currentActivity)
                putBoolean("editing", service.typing.isEditing())
            }
        }
    }

    private fun input(action: (HrmAccessibilityService) -> Unit) {
        val service = HrmAccessibilityService.instance ?: return
        service.inputHandler.post {
            try {
                action(service)
            } catch (e: RuntimeException) {
                e.printStackTrace()
            }
        }
    }

    private fun unlocked(action: (HrmAccessibilityService) -> Int): Int {
        val service = HrmAccessibilityService.instance ?: return IControlService.RESULT_NOT_ENABLED
        if (getSystemService(KeyguardManager::class.java).isDeviceLocked) return IControlService.RESULT_LOCKED
        return action(service)
    }

    private fun onInputThread(service: HrmAccessibilityService, action: () -> Int): Int {
        var result = IControlService.RESULT_FAILED
        val done = CountDownLatch(1)
        service.inputHandler.post {
            try {
                result = action()
            } catch (e: RuntimeException) {
                e.printStackTrace() // Such as a text too long for the clipboard. It must not end the app.
            } finally {
                done.countDown()
            }
        }
        return if (done.await(10, TimeUnit.SECONDS)) result else IControlService.RESULT_TIMEOUT
    }

    private fun waited(wait: () -> Boolean): Int = when {
        HrmAccessibilityService.instance == null -> IControlService.RESULT_NOT_ENABLED
        wait() -> IControlService.RESULT_OK
        else -> IControlService.RESULT_TIMEOUT
    }

    private fun limit(ms: Int) = ms.coerceIn(0, 60_000).toLong()

    private fun send(bytes: ByteArray): ParcelFileDescriptor {
        val (read, write) = ParcelFileDescriptor.createPipe()
        pipes.execute {
            // Fails when the caller stops reading; that is its choice.
            runCatching { ParcelFileDescriptor.AutoCloseOutputStream(write).use { it.write(bytes) } }
        }
        return read
    }
}
