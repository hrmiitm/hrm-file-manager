package com.hrm.filemanager.server.sftp

import android.annotation.SuppressLint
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
import android.media.MediaScannerConnection
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.net.nsd.NsdManager
import android.net.nsd.NsdServiceInfo
import android.net.wifi.WifiManager
import android.os.Build
import android.os.Environment
import android.os.IBinder
import android.os.PowerManager
import android.util.Log
import androidx.core.app.NotificationCompat
import androidx.core.app.ServiceCompat
import androidx.core.content.ContextCompat
import com.hrm.filemanager.data.repository.FileManagerRepositoryImpl
import com.hrm.filemanager.server.NetworkUtils
import com.hrm.filemanager.ui.MainActivity
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import java.io.File
import java.net.BindException
import java.net.InetAddress

data class SftpStatus(
    val isRunning: Boolean = false,
    val ipAddress: String = "",
    val port: Int = SftpServer.DEFAULT_PORT,
    /** Signed-in connections; one computer often uses several. */
    val connections: Int = 0,
    val error: String? = null
) {
    val hasNetwork: Boolean get() = ipAddress.isNotEmpty() && !ipAddress.startsWith("127.")
    val url: String get() = "sftp://${SftpServer.USER}@$ipAddress:$port/"
}

/** Keeps the [SftpServer] running while the app is in the background. Independent of the web share. */
class SftpShareService : Service() {

    /** One task at a time, so starting and stopping cannot overlap. */
    @OptIn(ExperimentalCoroutinesApi::class)
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO.limitedParallelism(1))
    private val jobs = mutableListOf<Job>()

    private var server: SftpServer? = null
    private var wakeLock: PowerManager.WakeLock? = null
    private var wifiLock: WifiManager.WifiLock? = null
    private var announcement: NsdManager.RegistrationListener? = null
    private var volumeReceiver: BroadcastReceiver? = null
    private val changedFiles = Channel<File>(Channel.UNLIMITED)

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            ACTION_START -> {
                // Must happen before anything that can fail: Android kills the app if a started
                // foreground service never calls startForeground().
                showNotification("Starting…")
                scope.launch { start(startId) }
            }
            else -> {
                ServiceCompat.stopForeground(this, ServiceCompat.STOP_FOREGROUND_REMOVE)
                scope.launch {
                    stop()
                    stopSelf(startId)
                }
            }
        }
        return START_NOT_STICKY
    }

    override fun onDestroy() {
        scope.launch { stop() }
        super.onDestroy()
    }

    override fun onBind(intent: Intent?): IBinder? = null

    private fun start(startId: Int) {
        stop()
        val store = settings(this)
        val port = store.settings.value.port
        try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R && !Environment.isExternalStorageManager()) {
                throw IllegalStateException("Allow this app to access all files first")
            }
            server = SftpServer(
                port = port,
                hostKey = store.hostKey,
                settings = store.settings.value,
                volumes = volumes(),
                acceptsOn = ::isNotMobileData,
                onChanged = { changedFiles.trySend(it.toFile()) },
                onConnected = { count -> _status.update { it.copy(connections = count) } }
            )
            server?.start()
        } catch (e: Exception) {
            Log.e(TAG, "Could not start", e)
            stop()
            _status.value = SftpStatus(
                error = if (e is BindException) "Port $port is already in use. Choose another one." else e.message ?: e.toString()
            )
            ServiceCompat.stopForeground(this, ServiceCompat.STOP_FOREGROUND_REMOVE)
            stopSelf(startId)
            return
        }
        _status.value = SftpStatus(isRunning = true, ipAddress = address(), port = port)
        showNotification(notificationText())
        acquireLocks()
        followSettings(store)
        followVolumes()
        jobs += scope.launch { followAddress() }
        jobs += scope.launch { scanChangedFiles() }
        announce(port)
    }

    private fun stop() {
        val running = server ?: return
        jobs.forEach { it.cancel() }
        jobs.clear()
        announcement?.let { ignoreErrors { nsd().unregisterService(it) } }
        announcement = null
        volumeReceiver?.let { ignoreErrors { unregisterReceiver(it) } }
        volumeReceiver = null
        ignoreErrors { running.stop() }
        server = null
        scan(takeChangedFiles())
        ignoreErrors { wakeLock?.release() }
        ignoreErrors { wifiLock?.release() }
        wakeLock = null
        wifiLock = null
        _status.value = SftpStatus()
    }

    /** A changed password, key list or access mode works at once, without a restart. */
    private fun followSettings(store: SftpSettingsStore) {
        jobs += scope.launch {
            store.settings.collect { new ->
                val running = server ?: return@collect
                val old = running.settings
                running.settings = new
                if (old.password != new.password || !new.keys.containsAll(old.keys)) running.disconnectAll()
                if (old.readOnly != new.readOnly) showNotification(notificationText())
            }
        }
    }

    private fun volumes(): List<SftpVolume> = FileManagerRepositoryImpl().getStorageVolumes(this).mapIndexed { index, volume ->
        SftpVolume(if (index == 0) "Internal storage" else volume.name, File(volume.path))
    }

    /** An SD card or USB drive appears and disappears for the computer as well. */
    private fun followVolumes() {
        volumeReceiver = object : BroadcastReceiver() {
            override fun onReceive(context: Context, intent: Intent) {
                scope.launch { server?.volumes = volumes() }
            }
        }
        val filter = IntentFilter().apply {
            addAction(Intent.ACTION_MEDIA_MOUNTED)
            addAction(Intent.ACTION_MEDIA_UNMOUNTED)
            addAction(Intent.ACTION_MEDIA_EJECT)
            addAction(Intent.ACTION_MEDIA_REMOVED)
            addAction(Intent.ACTION_MEDIA_BAD_REMOVAL)
            addDataScheme("file")
        }
        ContextCompat.registerReceiver(this, volumeReceiver, filter, ContextCompat.RECEIVER_NOT_EXPORTED)
    }

    /**
     * Keeps the shown address right. Android has no event for its own hotspot, and none for a Wi-Fi without
     * internet while mobile data stays the default network, so this looks every few seconds.
     */
    private suspend fun followAddress() {
        while (true) {
            delay(5000)
            val ip = address()
            if (ip == _status.value.ipAddress) continue
            _status.update { it.copy(ipAddress = ip) }
            showNotification(notificationText())
        }
    }

    private fun address(): String =
        NetworkUtils.getLocalIpAddress(this)
            // 192.0.0.x exists only inside the phone, on mobile networks that use IPv6 (464XLAT).
            .takeIf { !it.startsWith("192.0.0.") && isNotMobileData(InetAddress.getByName(it)) } ?: ""

    /** The server listens on every address of the phone, but nobody should reach it over the mobile network. */
    @Suppress("DEPRECATION")
    private fun isNotMobileData(local: InetAddress): Boolean {
        val manager = connectivity()
        return manager.allNetworks.none { network ->
            manager.getNetworkCapabilities(network)?.hasTransport(NetworkCapabilities.TRANSPORT_CELLULAR) == true &&
                manager.getLinkProperties(network)?.linkAddresses?.any { it.address == local } == true
        }
    }

    /** Makes the phone show up under Network in Dolphin and GNOME Files. */
    private fun announce(port: Int) {
        val service = NsdServiceInfo().apply {
            serviceName = Build.MODEL
            serviceType = "_sftp-ssh._tcp"
            this.port = port
            setAttribute("u", SftpServer.USER)
            setAttribute("path", "/")
        }
        val listener = object : NsdManager.RegistrationListener {
            override fun onServiceRegistered(info: NsdServiceInfo) = Unit
            override fun onServiceUnregistered(info: NsdServiceInfo) = Unit
            override fun onUnregistrationFailed(info: NsdServiceInfo, errorCode: Int) = Unit
            override fun onRegistrationFailed(info: NsdServiceInfo, errorCode: Int) {
                Log.w(TAG, "Could not announce the share: error $errorCode")
            }
        }
        ignoreErrors {
            nsd().registerService(service, NsdManager.PROTOCOL_DNS_SD, listener)
            announcement = listener
        }
    }

    /** Tells the gallery about new and deleted files, a few seconds later and many at a time. */
    private suspend fun scanChangedFiles() {
        while (true) {
            val first = changedFiles.receive()
            try {
                delay(2000)
            } finally { // also when sharing stops meanwhile
                scan(takeChangedFiles() + first)
            }
        }
    }

    private fun takeChangedFiles() = generateSequence { changedFiles.tryReceive().getOrNull() }.toSet()

    private fun scan(files: Set<File>) {
        val paths = files
            .flatMap { file -> if (file.isDirectory) file.walkTopDown().filter { it.isFile }.take(2000).toList() else listOf(file) }
            .map { it.path }
            .filterNot { it.endsWith(".part") } // half a file; it is renamed when it is complete
        paths.chunked(500).forEach { MediaScannerConnection.scanFile(applicationContext, it.toTypedArray(), null, null) }
    }

    @SuppressLint("WakelockTimeout") // the user ends it, with Stop in the app or the notification
    private fun acquireLocks() {
        wakeLock = (getSystemService(Context.POWER_SERVICE) as? PowerManager)
            ?.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "HRM::SftpWakeLock")?.apply { acquire() }
        @Suppress("DEPRECATION")
        wifiLock = (applicationContext.getSystemService(Context.WIFI_SERVICE) as? WifiManager)
            ?.createWifiLock(WifiManager.WIFI_MODE_FULL_HIGH_PERF, "HRM::SftpWifiLock")?.apply { acquire() }
    }

    private fun notificationText(): String {
        val status = _status.value
        val mode = if (settings(this).settings.value.readOnly) "Read-Only" else "Full Access"
        return if (status.hasNetwork) "${status.url} ($mode)" else "Waiting for Wi-Fi ($mode)"
    }

    private fun showNotification(text: String) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val channel = NotificationChannel(CHANNEL_ID, "HRM SFTP Share", NotificationManager.IMPORTANCE_LOW).apply {
                description = "Shown while computers can open the phone's storage"
            }
            getSystemService(NotificationManager::class.java)?.createNotificationChannel(channel)
        }
        val stop = PendingIntent.getService(
            this, 0, Intent(this, SftpShareService::class.java).setAction(ACTION_STOP),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        val open = PendingIntent.getActivity(
            this, 0, Intent(this, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        val notification: Notification = NotificationCompat.Builder(this, CHANNEL_ID)
            .setContentTitle("🖥️ HRM SFTP Share Active")
            .setContentText(text)
            // A group of its own: otherwise Android bundles the app's notifications and hides Stop.
            .setGroup(CHANNEL_ID)
            .setSmallIcon(android.R.drawable.stat_notify_sync)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setContentIntent(open)
            .addAction(android.R.drawable.ic_menu_close_clear_cancel, "Stop Share", stop)
            .build()
        val type = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) ServiceInfo.FOREGROUND_SERVICE_TYPE_CONNECTED_DEVICE else 0
        ServiceCompat.startForeground(this, NOTIFICATION_ID, notification, type)
    }

    private fun nsd() = getSystemService(Context.NSD_SERVICE) as NsdManager
    private fun connectivity() = getSystemService(Context.CONNECTIVITY_SERVICE) as ConnectivityManager

    private inline fun ignoreErrors(action: () -> Unit) {
        try {
            action()
        } catch (e: Exception) {
            Log.w(TAG, e)
        }
    }

    companion object {
        private const val TAG = "SftpShareService"
        private const val CHANNEL_ID = "hrm_sftp_service_channel"
        private const val NOTIFICATION_ID = 8022
        private const val ACTION_START = "com.hrm.filemanager.START_SFTP"
        private const val ACTION_STOP = "com.hrm.filemanager.STOP_SFTP"

        private val _status = MutableStateFlow(SftpStatus())
        val status: StateFlow<SftpStatus> = _status.asStateFlow()

        private var store: SftpSettingsStore? = null

        /** Kept out of cloud backups, because it holds the password and the private host key. */
        @Synchronized
        fun settings(context: Context): SftpSettingsStore =
            store ?: SftpSettingsStore(context.applicationContext.noBackupFilesDir).also { store = it }

        fun start(context: Context) {
            _status.update { it.copy(error = null) }
            ContextCompat.startForegroundService(context, Intent(context, SftpShareService::class.java).setAction(ACTION_START))
        }

        fun stop(context: Context) {
            context.startService(Intent(context, SftpShareService::class.java).setAction(ACTION_STOP))
        }
    }
}
