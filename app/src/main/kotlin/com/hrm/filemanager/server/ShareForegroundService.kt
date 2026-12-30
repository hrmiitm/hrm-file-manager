package com.hrm.filemanager.server

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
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
import com.hrm.filemanager.data.model.ClipboardType
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

class ShareForegroundService : Service() {

    private var server: HrmHttpServer? = null
    private var wakeLock: PowerManager.WakeLock? = null
    private var wifiLock: WifiManager.WifiLock? = null
    private var autoStopJob: Job? = null
    private val serviceScope = CoroutineScope(Dispatchers.Default)
    private var clipboardListener: ClipboardManager.OnPrimaryClipChangedListener? = null
    private var lastCapturedClip: String? = null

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
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            ACTION_START -> {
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

            // Must happen before anything that can fail: Android kills the app if a started
            // foreground service never calls startForeground().
            startForeground(NOTIFICATION_ID, buildNotification(url, config))

            server = HrmHttpServer(applicationContext, config) { event ->
                // Activity event callback
            }.apply {
                start()
            }

            acquireLocks()
            startClipboardListener()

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
            e.printStackTrace()
            stopServer()
            stopForeground(STOP_FOREGROUND_REMOVE)
            stopSelf()
            Toast.makeText(this, "Could not start sharing on port ${config.port}: ${e.message}", Toast.LENGTH_LONG).show()
        }
    }

    private fun stopServer() {
        stopClipboardListener()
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
                clipboardListener = ClipboardManager.OnPrimaryClipChangedListener {
                    val clip = cm.primaryClip ?: return@OnPrimaryClipChangedListener
                    if (clip.description.label == HrmHttpServer.WEB_CLIP_LABEL) return@OnPrimaryClipChangedListener
                    if (clip.itemCount > 0) {
                        val text = clip.getItemAt(0)?.text?.toString()
                        if (!text.isNullOrEmpty() && text != lastCapturedClip) {
                            lastCapturedClip = text
                            serviceScope.launch {
                                val isUrl = text.startsWith("http://") || text.startsWith("https://")
                                val item = ClipboardItem(
                                    type = if (isUrl) ClipboardType.URL else ClipboardType.TEXT,
                                    content = text,
                                    sizeBytes = text.toByteArray(Charsets.UTF_8).size.toLong(),
                                    source = "device"
                                )
                                HrmApplication.clipboardRepository.addItem(item)
                                HrmApplication.actionLogRepository.logAction(
                                    type = "CLIPBOARD_SYNC",
                                    description = "Captured clip from Android Phone",
                                    details = text.take(60)
                                )
                            }
                        }
                    }
                }
                cm.addPrimaryClipChangedListener(clipboardListener)
            } catch (_: Exception) {}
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
            acquire(3 * 3600 * 1000L) // max 3 hours safe timeout
        }

        val wifiManager = applicationContext.getSystemService(Context.WIFI_SERVICE) as? WifiManager
        wifiLock = wifiManager?.createWifiLock(WifiManager.WIFI_MODE_FULL_HIGH_PERF, "HRM::ShareWifiLock")?.apply {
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

    private fun buildNotification(url: String, config: ShareConfig): Notification {
        val stopIntent = Intent(this, ShareForegroundService::class.java).apply {
            action = ACTION_STOP
        }
        val stopPendingIntent = PendingIntent.getService(
            this,
            0,
            stopIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val title = if (config.mode == ShareMode.QUICK_SHARE) "📡 HRM Quick Share Active" else "🌐 HRM Web Manager Active"
        val modeDesc = if (config.accessMode == AccessMode.FULL_ACCESS) "Full Access" else "Read-Only"
        val contentText = "$url ($modeDesc)"

        return NotificationCompat.Builder(this, CHANNEL_ID)
            .setContentTitle(title)
            .setContentText(contentText)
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

    /** Android 15 limits dataSync services to 6 hours a day and crashes apps that do not stop in time. */
    override fun onTimeout(startId: Int, fgsType: Int) {
        stopServer()
        stopForeground(STOP_FOREGROUND_REMOVE)
        stopSelf()
    }

    override fun onDestroy() {
        stopServer()
        super.onDestroy()
    }

    override fun onBind(intent: Intent?): IBinder? = null
}

