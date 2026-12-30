package com.hrm.filemanager.control

import android.app.AppOpsManager
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.ServiceConnection
import android.os.Build
import android.os.IBinder
import android.os.ParcelFileDescriptor
import android.os.Process
import android.provider.Settings
import java.util.concurrent.TimeUnit
import java.util.concurrent.locks.ReentrantLock
import kotlin.concurrent.withLock

/** The way into the accessibility service. Everything else in the app works without it. */
object PhoneControl {

    enum class Status {
        /** Android greys out the accessibility switch of a downloaded app until the user allows it in the app info. */
        RESTRICTED,
        OFF,
        READY
    }

    fun status(context: Context): Status {
        val enabled = Settings.Secure.getString(context.contentResolver, Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES).orEmpty()
        val ours = ComponentName(context, HrmAccessibilityService::class.java)
        return when {
            enabled.split(':').any { ComponentName.unflattenFromString(it) == ours } -> Status.READY
            isRestricted(context) -> Status.RESTRICTED
            else -> Status.OFF
        }
    }

    private fun isRestricted(context: Context): Boolean {
        if (Build.VERSION.SDK_INT < 33) return false
        val mode = try {
            context.getSystemService(AppOpsManager::class.java)
                .unsafeCheckOpNoThrow("android:access_restricted_settings", Process.myUid(), context.packageName)
        } catch (_: Exception) {
            return false // Not told on this phone: the screen explains both steps then.
        }
        return mode == AppOpsManager.MODE_IGNORED || mode == AppOpsManager.MODE_ERRORED
    }

    /** Complete actions and reading the screen; cannot unlock the phone. For programs and AI agents. */
    fun control(context: Context) = Link(context, IControlService.ACTION_CONTROL, IControlService.Stub::asInterface)

    /** Live input from the approved person at the laptop, also on the lock screen. */
    fun live(context: Context) = Link(context, ILiveControl.ACTION_LIVE, ILiveControl.Stub::asInterface)

    /** A connection to [ControlService]. Always [close] it: that releases everything still pressed or kept awake. */
    class Link<T : Any>(context: Context, private val action: String, private val convert: (IBinder) -> T) {

        private val context = context.applicationContext
        private val lock = ReentrantLock()
        private val connected = lock.newCondition()
        private var bound = false

        /** Null while not connected. */
        @Volatile
        var service: T? = null
            private set

        private val connection = object : ServiceConnection {
            override fun onServiceConnected(name: ComponentName, binder: IBinder) = lock.withLock {
                if (bound) service = convert(binder)
                connected.signalAll()
            }

            override fun onServiceDisconnected(name: ComponentName) {
                service = null
            }
        }

        fun open(): Unit = lock.withLock {
            if (bound) return
            bound = true
            context.bindService(Intent(context, ControlService::class.java).setAction(action), connection, Context.BIND_AUTO_CREATE)
        }

        /** Opens the connection if needed and waits for it. Never call it on the main thread. */
        fun await(timeoutMs: Long = 3000): T? {
            service?.let { return it }
            open()
            lock.withLock {
                var left = TimeUnit.MILLISECONDS.toNanos(timeoutMs)
                while (service == null && left > 0) left = connected.awaitNanos(left)
            }
            return service
        }

        fun close(): Unit = lock.withLock {
            service = null
            if (bound) context.unbindService(connection)
            bound = false
        }
    }

    /** Reads everything that readScreen or takeScreenshot sent. */
    fun readAll(pipe: ParcelFileDescriptor): ByteArray = ParcelFileDescriptor.AutoCloseInputStream(pipe).use { it.readBytes() }
}
