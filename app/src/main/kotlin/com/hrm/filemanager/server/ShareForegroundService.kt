package com.hrm.filemanager.server

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.net.ConnectivityManager
import android.net.LinkProperties
import android.net.Network
import android.net.NetworkRequest
import android.net.wifi.WifiManager
import android.os.Build
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.os.PowerManager
import android.widget.Toast
import androidx.core.app.NotificationCompat
import com.hrm.filemanager.HrmApplication
import com.hrm.filemanager.data.model.ClipboardItem
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.launch
import org.json.JSONObject

class ShareForegroundService : Service() {

    private var server: HrmHttpServer? = null
    private var wakeLock: PowerManager.WakeLock? = null
    private var wifiLock: WifiManager.WifiLock? = null
    private var autoStopJob: Job? = null
    private var newsJob: Job? = null
    private var screenshotSync: ScreenshotSync? = null
    private val serviceScope = CoroutineScope(Dispatchers.Default)
    private var clipboardListener: ClipboardManager.OnPrimaryClipChangedListener? = null
    private var lastCapturedClip: String? = null

    private val networkCallback = object : ConnectivityManager.NetworkCallback() {
        override fun onLinkPropertiesChanged(network: Network, linkProperties: LinkProperties) = refreshAddress()
    }

    companion object {
        const val CHANNEL_ID = "hrm_share_service_channel"
        const val NOTIFICATION_ID = 2026
        const val ACTION_START = "com.hrm.filemanager.START_SHARE"
        const val ACTION_STOP = "com.hrm.filemanager.STOP_SHARE"

        const val EXTRA_MODE = "extra_mode"
        const val EXTRA_ACCESS_MODE = "extra_access_mode"
        const val EXTRA_ROOT_PATH = "extra_root_path"
        const val EXTRA_PORT = "extra_port"
        const val EXTRA_PIN = "extra_pin"
        const val EXTRA_AUTO_STOP = "extra_auto_stop"

        private val _shareStatus = MutableStateFlow(ShareStatus())
        val shareStatus: StateFlow<ShareStatus> = _shareStatus.asStateFlow()

        fun start(
            context: Context,
            mode: ShareMode,
            accessMode: AccessMode,
            rootPath: String,
            port: Int = if (mode == ShareMode.QUICK_SHARE) 2026 else 2027,
            pin: String? = null,
            autoStopMinutes: Int = 0
        ) {
            val intent = Intent(context, ShareForegroundService::class.java).apply {
                action = ACTION_START
                putExtra(EXTRA_MODE, mode.name)
                putExtra(EXTRA_ACCESS_MODE, accessMode.name)
                putExtra(EXTRA_ROOT_PATH, rootPath)
                putExtra(EXTRA_PORT, port)
                putExtra(EXTRA_PIN, pin)
                putExtra(EXTRA_AUTO_STOP, autoStopMinutes)
            }
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                context.startForegroundService(intent)
            } else {
                context.startService(intent)
            }
        }

        private var running: ShareForegroundService? = null

        /**
         * Android only lets an app read the clipboard while it is on screen, so text copied in
         * another app is picked up when the user comes back to this one.
         */
        fun onAppFocused() {
            running?.refreshAddress() // Android does not report the phone's own hotspot.
            running?.takeIf { it.server?.config?.mode == ShareMode.WEB_MANAGER }?.captureClipboard()
        }

        /** For text the user has already sent by hand, so it is not captured a second time. */
        fun markCaptured(text: String) {
            running?.lastCapturedClip = text
        }

        fun stop(context: Context) {
            val intent = Intent(context, ShareForegroundService::class.java).apply {
                action = ACTION_STOP
            }
            context.startService(intent)
        }
    }

    override fun onCreate() {
        super.onCreate()
        createNotificationChannel()
        running = this
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            ACTION_START -> {
                // Must happen before anything that can fail: Android kills the app if a started
                // foreground service never calls startForeground().
                try {
                    startForeground(NOTIFICATION_ID, buildNotification("Starting to share", ""))
                } catch (e: Exception) {
                    reportFailure(e)
                    return START_NOT_STICKY
                }
                val modeStr = intent.getStringExtra(EXTRA_MODE) ?: ShareMode.QUICK_SHARE.name
                val accessStr = intent.getStringExtra(EXTRA_ACCESS_MODE) ?: AccessMode.READ_ONLY.name
                val rootPath = intent.getStringExtra(EXTRA_ROOT_PATH) ?: ""
                val defaultPort = if (modeStr == ShareMode.QUICK_SHARE.name) 2026 else 2027
                val port = intent.getIntExtra(EXTRA_PORT, defaultPort)
                val pin = intent.getStringExtra(EXTRA_PIN)
                val autoStop = intent.getIntExtra(EXTRA_AUTO_STOP, 0)

                val config = ShareConfig(
                    mode = ShareMode.valueOf(modeStr),
                    accessMode = AccessMode.valueOf(accessStr),
                    rootPath = rootPath,
                    port = port,
                    pin = pin,
                    autoStopMinutes = autoStop
                )
                startServer(config)
            }
            ACTION_STOP -> {
                stopServer()
                stopForeground(STOP_FOREGROUND_REMOVE)
                stopSelf()
            }
        }
        return START_NOT_STICKY
    }

    private fun startServer(config: ShareConfig) {
        stopServer() // ensure any previous server is stopped

        try {
            val ip = NetworkUtils.getLocalIpAddress(this)
            val url = "http://$ip:${config.port}"
            // Not notify(): Android may show that before the "Starting to share" of just now, which then stays.
            startForeground(NOTIFICATION_ID, addressNotification(config, url))

            server = HrmHttpServer(applicationContext, config, HrmApplication.agentAccess) { event ->
                // Activity event callback
            }.apply {
                start(HrmHttpServer.SOCKET_TIMEOUT_MS, false)
            }

            acquireLocks()
            startClipboardListener()
            if (config.mode == ShareMode.WEB_MANAGER) startNews(config)

            _shareStatus.value = ShareStatus(
                isRunning = true,
                mode = config.mode,
                accessMode = config.accessMode,
                port = config.port,
                rootPath = config.rootPath,
                ipAddress = ip,
                url = url,
                pin = config.pin,
                startTime = System.currentTimeMillis()
            )
            watchNetwork()

            // Handle auto-stop timer if set
            if (config.autoStopMinutes > 0) {
                autoStopJob?.cancel()
                autoStopJob = serviceScope.launch {
                    delay(config.autoStopMinutes * 60 * 1000L)
                    stopServer()
                    stopForeground(STOP_FOREGROUND_REMOVE)
                    stopSelf()
                }
            }
        } catch (e: Exception) {
            reportFailure(e)
        }
    }

    private fun addressNotification(config: ShareConfig, url: String): Notification {
        val title = if (config.mode == ShareMode.QUICK_SHARE) "📡 HRM Quick Share Active" else "🌐 HRM Web Manager Active"
        val access = if (config.accessMode == AccessMode.FULL_ACCESS) "Full Access" else "Read-Only"
        return buildNotification(title, "$url ($access)")
    }

    private fun watchNetwork() {
        try {
            getSystemService(ConnectivityManager::class.java)
                .registerNetworkCallback(NetworkRequest.Builder().build(), networkCallback, Handler(Looper.getMainLooper()))
        } catch (e: Exception) {
            e.printStackTrace() // Sharing works without it; the address is then checked when the app is opened.
        }
    }

    /** The server listens on every network, but the phone gets another address when it changes Wi-Fi. */
    private fun refreshAddress() {
        val config = server?.config ?: return
        val status = _shareStatus.value
        val ip = NetworkUtils.getLocalIpAddress(this)
        if (!status.isRunning || ip == status.ipAddress) return
        val url = "http://$ip:${config.port}"
        _shareStatus.value = status.copy(ipAddress = ip, url = url)
        getSystemService(NotificationManager::class.java).notify(NOTIFICATION_ID, addressNotification(config, url))
    }

    private fun reportFailure(e: Exception) {
        e.printStackTrace()
        stopServer()
        stopForeground(STOP_FOREGROUND_REMOVE)
        stopSelf()
        Toast.makeText(this, "Could not start sharing: ${e.message}", Toast.LENGTH_LONG).show()
    }

    /** Tells open laptop pages at once about new clips, activity and screenshots. */
    private fun startNews(config: ShareConfig) {
        newsJob = serviceScope.launch {
            launch {
                HrmApplication.clipboardRepository.clipboardHistory.drop(1).collect { EventHub.publish("clipboard") }
            }
            launch {
                // Copying many files logs a lot, and only the latest state matters.
                HrmApplication.actionLogRepository.logs.drop(1).collect {
                    EventHub.publish("activity")
                    delay(1000)
                }
            }
        }
        screenshotSync = ScreenshotSync(this) { file ->
            if (ScreenshotSync.isOn(this, config.accessMode, config.rootPath)) {
                val data = JSONObject().put("id", OfferedFiles.offer(file)).put("name", file.name).put("size", file.length())
                EventHub.publish("screenshot", data)
            }
        }.apply { start() }
    }

    private fun stopServer() {
        stopClipboardListener()
        try {
            getSystemService(ConnectivityManager::class.java).unregisterNetworkCallback(networkCallback)
        } catch (_: IllegalArgumentException) {} // Not registered
        newsJob?.cancel()
        newsJob = null
        screenshotSync?.stop()
        screenshotSync = null
        autoStopJob?.cancel()
        autoStopJob = null
        try {
            server?.stop()
        } catch (_: Exception) {}
        server = null
        releaseLocks()
        _shareStatus.value = ShareStatus(isRunning = false)
    }

    private fun startClipboardListener() {
        Handler(Looper.getMainLooper()).post {
            try {
                val cm = getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager ?: return@post
                lastCapturedClip = cm.primaryClip?.getItemAt(0)?.text?.toString()
                clipboardListener = ClipboardManager.OnPrimaryClipChangedListener { captureClipboard() }
                cm.addPrimaryClipChangedListener(clipboardListener)
            } catch (_: Exception) {}
        }
    }

    /** Adds the phone's current clipboard text to the shared history, once. */
    private fun captureClipboard() {
        val cm = getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager ?: return
        val clip = try { cm.primaryClip } catch (_: Exception) { null } ?: return
        if (clip.itemCount == 0 || clip.description.label == HrmHttpServer.WEB_CLIP_LABEL) return
        // Password managers mark what they copy as sensitive; never broadcast that.
        if (clip.description.extras?.getBoolean("android.content.extra.IS_SENSITIVE") == true) return
        val text = clip.getItemAt(0)?.text?.toString()
        if (text.isNullOrBlank() || text == lastCapturedClip) return
        lastCapturedClip = text
        serviceScope.launch {
            HrmApplication.clipboardRepository.addItem(ClipboardItem.fromDeviceText(text))
            HrmApplication.actionLogRepository.logAction(
                type = "CLIPBOARD_SYNC",
                description = "Captured clip from Android Phone",
                details = text.take(60)
            )
        }
    }

    private fun stopClipboardListener() {
        Handler(Looper.getMainLooper()).post {
            try {
                val cm = getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
                clipboardListener?.let { cm?.removePrimaryClipChangedListener(it) }
                clipboardListener = null
            } catch (_: Exception) {}
        }
    }

    private fun acquireLocks() {
        val powerManager = getSystemService(Context.POWER_SERVICE) as? PowerManager
        wakeLock = powerManager?.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "HRM::ShareWakeLock")?.apply {
            acquire() // No time limit: it is released when sharing stops, however long that takes.
        }

        val wifiManager = applicationContext.getSystemService(Context.WIFI_SERVICE) as? WifiManager
        // LOW_LATENCY only works while the app is on screen, and sharing mostly runs with the screen
        // off, so the older mode is better where it still exists. Android 14 replaced it.
        @Suppress("DEPRECATION")
        val wifiMode = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) WifiManager.WIFI_MODE_FULL_LOW_LATENCY
        else WifiManager.WIFI_MODE_FULL_HIGH_PERF
        wifiLock = wifiManager?.createWifiLock(wifiMode, "HRM::ShareWifiLock")?.apply {
            acquire()
        }
    }

    private fun releaseLocks() {
        try {
            if (wakeLock?.isHeld == true) wakeLock?.release()
        } catch (_: Exception) {}
        try {
            if (wifiLock?.isHeld == true) wifiLock?.release()
        } catch (_: Exception) {}
        wakeLock = null
        wifiLock = null
    }

    private fun buildNotification(title: String, contentText: String): Notification {
        val stopIntent = Intent(this, ShareForegroundService::class.java).apply {
            action = ACTION_STOP
        }
        val stopPendingIntent = PendingIntent.getService(
            this,
            0,
            stopIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        return NotificationCompat.Builder(this, CHANNEL_ID)
            .setContentTitle(title)
            .setContentText(contentText)
            // A group of its own: otherwise Android bundles the app's notifications and hides Stop.
            .setGroup(CHANNEL_ID)
            .setSmallIcon(android.R.drawable.stat_notify_sync)
            .setOngoing(true)
            .addAction(android.R.drawable.ic_menu_close_clear_cancel, "Stop Share", stopPendingIntent)
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .build()
    }

    private fun createNotificationChannel() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val channel = NotificationChannel(
                CHANNEL_ID,
                "HRM LAN Share Service",
                NotificationManager.IMPORTANCE_LOW
            ).apply {
                description = "Keeps HRM File Manager HTTP server running in LAN"
            }
            val manager = getSystemService(NotificationManager::class.java)
            manager?.createNotificationChannel(channel)
        }
    }

    override fun onDestroy() {
        running = null
        stopServer()
        super.onDestroy()
    }

    override fun onBind(intent: Intent?): IBinder? = null
}

