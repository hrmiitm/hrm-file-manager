package com.hrm.filemanager.remote

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.ServiceInfo
import android.media.projection.MediaProjectionManager
import android.os.Build
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import androidx.core.app.NotificationCompat
import androidx.core.content.IntentCompat
import com.hrm.filemanager.control.PhoneControl
import com.hrm.filemanager.server.ShareForegroundService
import com.hrm.filemanager.server.ShareMode
import com.hrm.filemanager.ui.MainActivity
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import java.io.File

/** What RemoteControlScreen shows. */
data class RemoteState(
    val on: Boolean = false,
    val capturing: Boolean = false,
    val locked: Boolean = false,
    val viewers: List<RemoteEngine.ViewerInfo> = emptyList(),
    val request: PairRequest? = null
)

/** Keeps remote control running, from the user's switch until the share stops. */
class RemoteService : Service() {

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)
    private lateinit var engine: RemoteEngine
    private var hasProjection = false
    private var wasAllowed = false

    private val screenEvents = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) {
            if (intent.action == Intent.ACTION_USER_PRESENT) engine.onUnlocked() else engine.onScreenChanged()
        }
    }

    override fun onCreate() {
        super.onCreate()
        val manager = getSystemService(NotificationManager::class.java)
        manager.createNotificationChannel(
            NotificationChannel(CHANNEL_ON, "Remote control", NotificationManager.IMPORTANCE_LOW)
        )
        manager.createNotificationChannel(
            NotificationChannel(CHANNEL_ASK, "Remote control questions", NotificationManager.IMPORTANCE_HIGH)
        )
        engine = RemoteEngine(
            this, settings(this),
            onChanged = { now ->
                _state.update { it.copy(capturing = now.capturing, locked = now.locked, viewers = now.viewers) }
                main.post { showRunning() }
            },
            onExpired = { main.post { stopSelf() } },
            onConsentNeeded = { main.post { askForConsent() } }
        )
        running = this
        _state.value = RemoteState(on = true)
        RemoteAvailability.enabled = true
        registerReceiver(screenEvents, IntentFilter(Intent.ACTION_USER_PRESENT).apply {
            addAction(Intent.ACTION_SCREEN_OFF)
            addAction(Intent.ACTION_SCREEN_ON)
        })
        scope.launch {
            ShareForegroundService.shareStatus.collect { if (!it.isRunning || it.mode != ShareMode.WEB_MANAGER) stopSelf() }
        }
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            ACTION_CAPTURE -> {
                hasProjection = true
                wasAllowed = true
                goForeground()
                val data = IntentCompat.getParcelableExtra(intent, EXTRA_DATA, Intent::class.java)
                val projection = data?.let {
                    getSystemService(MediaProjectionManager::class.java).getMediaProjection(intent.getIntExtra(EXTRA_RESULT, 0), it)
                }
                if (projection != null) engine.startCapture(projection)
            }
            ACTION_DENY -> answer(intent.getStringExtra(EXTRA_REQUEST).orEmpty(), allow = false)
            ACTION_STOP -> stopSelf()
            else -> goForeground()
        }
        return START_NOT_STICKY
    }

    private fun goForeground() {
        val notification = runningNotification()
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.Q) return startForeground(NOTIFICATION_ON, notification)
        var type = ServiceInfo.FOREGROUND_SERVICE_TYPE_CONNECTED_DEVICE
        if (hasProjection) type = type or ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PROJECTION
        startForeground(NOTIFICATION_ON, notification, type)
    }

    private fun showRunning() {
        if (running !== this) return
        if (hasProjection && !_state.value.capturing) hasProjection = false
        getSystemService(NotificationManager::class.java).notify(NOTIFICATION_ON, runningNotification())
    }

    private fun runningNotification(): Notification {
        val names = _state.value.viewers.joinToString { it.name }
        return NotificationCompat.Builder(this, CHANNEL_ON)
            .setContentTitle(if (names.isEmpty()) "Remote control is on" else "This screen is being watched")
            .setContentText(names.ifEmpty { "No browser is connected" })
            // A group of its own: otherwise Android bundles the app's notifications and hides Stop.
            .setGroup(CHANNEL_ON)
            .setSmallIcon(android.R.drawable.ic_menu_view)
            .setOngoing(true)
            .setContentIntent(openApp())
            .addAction(0, "Stop", serviceIntent(1, Intent(ACTION_STOP)))
            .build()
    }

    /** Android asks the user itself, every time; nothing here may answer for them. */
    private fun askForConsent() {
        val intent = Intent(this, ConsentActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        scope.launch(Dispatchers.IO) {
            // Only the accessibility service may open a screen while the app is in the background.
            val link = PhoneControl.control(this@RemoteService)
            val opened = link.await()?.openIntent(Intent(intent)) == com.hrm.filemanager.control.IControlService.RESULT_OK
            link.close()
            if (!opened) main.post { showConsentNotification(intent) }
        }
    }

    private fun showConsentNotification(intent: Intent) {
        val open = PendingIntent.getActivity(this, 1, intent, PendingIntent.FLAG_IMMUTABLE)
        getSystemService(NotificationManager::class.java).notify(
            NOTIFICATION_ASK,
            NotificationCompat.Builder(this, CHANNEL_ASK)
                .setContentTitle("Show the screen again?")
                .setGroup(CHANNEL_ASK)
                .setVisibility(NotificationCompat.VISIBILITY_PUBLIC) // Otherwise hidden while the screen is captured.
                .setContentText("Tap to let your laptop see this phone again")
                .setSmallIcon(android.R.drawable.ic_menu_view)
                .setPriority(NotificationCompat.PRIORITY_HIGH)
                .setAutoCancel(true)
                .setContentIntent(open)
                .build()
        )
    }

    /**
     * The code is only shown inside the app. Android 15 takes a notification with one for a sign-in code
     * and then blacks out every window of this app while the screen is captured.
     */
    private fun showRequest(request: PairRequest) {
        val deny = serviceIntent(2, Intent(ACTION_DENY).putExtra(EXTRA_REQUEST, request.id))
        getSystemService(NotificationManager::class.java).notify(
            NOTIFICATION_ASK,
            NotificationCompat.Builder(this, CHANNEL_ASK)
                .setContentTitle("Allow ${request.name} to see and control this phone?")
                .setGroup(CHANNEL_ASK)
                .setVisibility(NotificationCompat.VISIBILITY_PUBLIC) // Otherwise hidden while the screen is captured.
                .setContentText("Tap to compare the code")
                .setSmallIcon(android.R.drawable.ic_menu_view)
                .setPriority(NotificationCompat.PRIORITY_HIGH)
                .setTimeoutAfter(PairingGate.LIFETIME_MS)
                .setContentIntent(openApp())
                .addAction(0, "Deny", deny)
                .build()
        )
    }

    private fun openApp() = PendingIntent.getActivity(
        this, 0, Intent(this, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP), PendingIntent.FLAG_IMMUTABLE
    )

    private fun serviceIntent(code: Int, intent: Intent) = PendingIntent.getService(
        this, code, intent.setClass(this, RemoteService::class.java), PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
    )

    private fun answer(requestId: String, allow: Boolean) {
        gate.answer(requestId, allow)
        _state.update { it.copy(request = null) }
        getSystemService(NotificationManager::class.java).cancel(NOTIFICATION_ASK)
    }

    override fun onDestroy() {
        running = null
        RemoteAvailability.enabled = false
        scope.cancel()
        unregisterReceiver(screenEvents)
        engine.close()
        getSystemService(NotificationManager::class.java).cancel(NOTIFICATION_ASK)
        _state.value = RemoteState()
        super.onDestroy()
    }

    override fun onBind(intent: Intent?): IBinder? = null

    companion object {
        private const val CHANNEL_ON = "remote_control"
        private const val CHANNEL_ASK = "remote_control_questions"
        private const val NOTIFICATION_ON = 2030
        private const val NOTIFICATION_ASK = 2031
        private const val ACTION_ON = "on"
        private const val ACTION_STOP = "stop"
        private const val ACTION_CAPTURE = "capture"
        private const val ACTION_DENY = "deny"
        private const val EXTRA_RESULT = "result"
        private const val EXTRA_DATA = "data"
        private const val EXTRA_REQUEST = "request"

        private val main = Handler(Looper.getMainLooper())
        private val _state = MutableStateFlow(RemoteState())
        val state: StateFlow<RemoteState> = _state.asStateFlow()

        @Volatile
        private var running: RemoteService? = null

        /** Outlives the service, so switching remote control off and on does not reset the limits. */
        private val gate = PairingGate()
        private var browsers: ApprovedBrowsers? = null
        private var settings: RemoteSettings? = null

        @Synchronized
        fun browsers(context: Context): ApprovedBrowsers =
            browsers ?: ApprovedBrowsers(File(context.applicationContext.filesDir, "remote_browsers.json")).also { browsers = it }

        @Synchronized
        fun settings(context: Context): RemoteSettings =
            settings ?: RemoteSettings(context.applicationContext).also { settings = it }

        /** Call it from a screen the user sees; Android then asks whether the screen may be captured. */
        fun turnOn(context: Context) {
            context.startForegroundService(Intent(ACTION_ON).setClass(context, RemoteService::class.java))
            context.startActivity(Intent(context, ConsentActivity::class.java))
        }

        fun turnOff(context: Context) {
            context.stopService(Intent(context, RemoteService::class.java))
        }

        fun engine(): RemoteEngine? = running?.engine

        internal fun startCapture(context: Context, resultCode: Int, data: Intent) {
            if (running == null) return
            context.startForegroundService(
                Intent(ACTION_CAPTURE).setClass(context, RemoteService::class.java)
                    .putExtra(EXTRA_RESULT, resultCode).putExtra(EXTRA_DATA, data)
            )
        }

        /** The user said no to Android's question right after turning it on, so nothing may be shown or controlled. */
        internal fun onConsentRefused() {
            running?.let { if (!it.wasAllowed) it.stopSelf() }
        }

        /** A new browser asks to be let in. */
        fun ask(address: String, name: String): PairingGate.Result {
            val service = running ?: return PairingGate.Result.Refused("Remote control is off on the phone.", 0)
            val result = gate.ask(address, name)
            if (result is PairingGate.Result.Asked) {
                _state.update { it.copy(request = result.request) }
                service.showRequest(result.request)
                main.postDelayed({
                    _state.update { if (it.request == result.request) it.copy(request = null) else it }
                }, PairingGate.LIFETIME_MS)
            }
            return result
        }

        fun poll(id: String) = gate.poll(id)

        fun answer(requestId: String, allow: Boolean) {
            running?.answer(requestId, allow)
        }

        fun removeBrowser(context: Context, id: String) {
            browsers(context).remove(id)
            running?.engine?.disconnectBrowser(id)
        }
    }
}
