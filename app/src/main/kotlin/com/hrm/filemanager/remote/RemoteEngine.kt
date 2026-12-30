package com.hrm.filemanager.remote

import android.app.KeyguardManager
import android.content.Context
import android.hardware.display.DisplayManager
import android.media.projection.MediaProjection
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.HandlerThread
import android.os.PowerManager
import android.os.SystemClock
import android.util.DisplayMetrics
import android.view.Display
import com.hrm.filemanager.control.IControlService
import com.hrm.filemanager.control.HrmAccessibilityService
import com.hrm.filemanager.control.ILiveControl
import com.hrm.filemanager.control.PhoneControl
import org.json.JSONObject
import org.webrtc.DefaultVideoEncoderFactory
import org.webrtc.EglBase
import org.webrtc.PeerConnection
import org.webrtc.PeerConnectionFactory
import org.webrtc.VideoSource
import org.webrtc.VideoTrack
import java.util.concurrent.CompletableFuture
import java.util.concurrent.ExecutionException
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import kotlin.concurrent.thread

/**
 * Runs remote control: the captured screen, the browsers watching it, and who of them is in control.
 * Everything that changes state runs on one thread; input goes straight through to keep it fast.
 */
class RemoteEngine(
    private val context: Context,
    private val settings: RemoteSettings,
    private val onChanged: (Snapshot) -> Unit,
    private val onExpired: () -> Unit,
    private val onConsentNeeded: () -> Unit
) : Viewer.Events {

    data class ViewerInfo(val id: Int, val browserId: String, val name: String, val controls: Boolean)
    data class Snapshot(val capturing: Boolean, val locked: Boolean, val viewers: List<ViewerInfo>)

    private val worker = HandlerThread("remote").apply { start() }
    private val handler = Handler(worker.looper)
    private val slow = Executors.newSingleThreadExecutor()

    private val egl: EglBase
    private val factory: PeerConnectionFactory
    private val source: VideoSource
    private val track: VideoTrack

    private var projection: MediaProjection? = null
    private var capture: ScreenCapture? = null

    @Volatile
    private var geometry: ScreenGeometry
    private val viewers = LinkedHashMap<Int, Viewer>()
    private var lastId = 0

    @Volatile
    private var controller: Viewer? = null

    @Volatile
    private var pictures: Thread? = null
    private var consentShowing = false
    private var controlStatus = readControlStatus()
    private var lastWatched = SystemClock.elapsedRealtime()

    @Volatile
    private var lastInput = SystemClock.elapsedRealtime()

    private val live = PhoneControl.live(context)
    private val control = PhoneControl.control(context)
    private val router = InputRouter { live.service }

    private val keyguard = context.getSystemService(KeyguardManager::class.java)
    private val displays = context.getSystemService(DisplayManager::class.java)
    private val power = context.getSystemService(PowerManager::class.java)
    private var awake: PowerManager.WakeLock? = null

    private val displayListener = object : DisplayManager.DisplayListener {
        override fun onDisplayAdded(id: Int) = Unit
        override fun onDisplayRemoved(id: Int) = Unit
        override fun onDisplayChanged(id: Int) {
            if (id == Display.DEFAULT_DISPLAY) updateGeometry()
        }
    }

    private val tick = object : Runnable {
        override fun run() {
            onTick()
            handler.postDelayed(this, TICK_MS)
        }
    }

    init {
        initializeWebRtc(context)
        egl = EglBase.create()
        factory = PeerConnectionFactory.builder()
            .setOptions(PeerConnectionFactory.Options().apply {
                networkIgnoreMask = PeerConnectionFactory.Options.ADAPTER_TYPE_CELLULAR or
                    PeerConnectionFactory.Options.ADAPTER_TYPE_LOOPBACK
            })
            // Baseline H.264 only: every encoder has it, and its frames never wait for later ones.
            .setVideoEncoderFactory(DefaultVideoEncoderFactory(egl.eglBaseContext, false, false))
            .createPeerConnectionFactory()
        source = factory.createVideoSource(true)
        track = factory.createVideoTrack("screen", source)
        geometry = readGeometry()
        live.open()
        control.open()
        displays.registerDisplayListener(displayListener, handler)
        handler.postDelayed(tick, TICK_MS)
    }

    // ---- Called by the service ----

    fun startCapture(projection: MediaProjection) = handler.post {
        stopCapture()
        this.projection = projection
        projection.registerCallback(object : MediaProjection.Callback() {
            override fun onStop() {
                if (this@RemoteEngine.projection === projection) onCaptureEnded()
            }

            override fun onCapturedContentResize(width: Int, height: Int) = updateGeometry()
        }, handler)
        geometry = readGeometry()
        try {
            capture = ScreenCapture(projection, egl, context.resources.displayMetrics.densityDpi, geometry, source.capturerObserver)
        } catch (e: Exception) {
            e.printStackTrace()
            stopCapture()
        }
        capture?.setActive(viewers.isNotEmpty())
        updatePictures()
        tellEveryone()
    }

    /**
     * Newer Android versions end the capture when the lock screen shows. When it ends without that,
     * the user stopped it on the phone, and that means everything.
     */
    private fun onCaptureEnded() {
        stopCapture()
        handler.postDelayed({
            if (capture != null) return@postDelayed
            if (!keyguard.isKeyguardLocked) onExpired()
            updatePictures()
            tellEveryone()
        }, 400)
    }

    private fun stopCapture() {
        capture?.stop()
        capture = null
        val old = projection
        projection = null
        old?.stop()
    }

    /** The user unlocked the phone: the video needs a new permission from Android. */
    fun onUnlocked() = handler.post {
        if (capture == null && viewers.isNotEmpty()) onConsentNeeded()
        tellEveryone()
    }

    fun onScreenChanged() = handler.post { tellEveryone() }

    /** Android's question must not be covered by any window of ours, or its button does not work. */
    fun setConsentShowing(showing: Boolean) = handler.post {
        consentShowing = showing
        updateAwake()
    }

    fun applySettings() = handler.post {
        updateGeometry()
        viewers.values.forEach { it.apply(settings.quality) }
        updateAwake()
        tellEveryone()
    }

    fun disconnectBrowser(browserId: String) = handler.post {
        viewers.values.filter { it.browser.id == browserId }.forEach(::remove)
        tellEveryone()
    }

    fun close() {
        val done = CompletableFuture<Unit>()
        handler.post {
            handler.removeCallbacksAndMessages(null)
            displays.unregisterDisplayListener(displayListener)
            viewers.values.toList().forEach {
                it.send(JSONObject().put("t", "bye"))
                remove(it)
            }
            pictures = null
            stopCapture()
            awake?.release()
            awake = null
            live.close()
            control.close()
            track.dispose()
            source.dispose()
            factory.dispose()
            egl.release()
            slow.shutdown()
            worker.quitSafely()
            done.complete(Unit)
        }
        runCatching { done.get(5, TimeUnit.SECONDS) }
    }

    // ---- Called by the web server ----

    /** Connects a browser that was approved before. Returns the answer to its offer. */
    fun connect(browser: ApprovedBrowser, offer: String): String {
        val result = CompletableFuture<String>()
        handler.post {
            if (RemoteService.browsers(context).browsers.value.none { it.id == browser.id }) { // Removed just now
                result.completeExceptionally(IllegalStateException("This browser is not allowed any more"))
                return@post
            }
            // A page that was reloaded replaces itself instead of leaving a dead viewer behind.
            val before = viewers.values.filter { it.browser.id == browser.id }
            val hadControl = before.any { it === controller }
            before.forEach(::remove)
            if (viewers.size >= MAX_VIEWERS) {
                result.completeExceptionally(IllegalStateException("$MAX_VIEWERS browsers are already watching"))
                return@post
            }
            val viewer = Viewer(++lastId, browser, factory, this)
            viewers[viewer.id] = viewer
            if (controller == null || hadControl) giveControl(viewer)
            try {
                val answer = viewer.answer(offer, track, settings.quality)
                capture?.setActive(true)
                updateAwake()
                updatePictures()
                result.complete(answer)
            } catch (e: Exception) {
                remove(viewer)
                result.completeExceptionally(e)
            }
            tellEveryone()
        }
        try {
            return result.get(15, TimeUnit.SECONDS)
        } catch (e: ExecutionException) {
            throw e.cause ?: e
        }
    }

    // ---- Messages of the page ----

    override fun onReady(viewer: Viewer) {
        handler.post {
            capture?.refresh()
            tell(viewer)
        }
    }

    override fun onMove(viewer: Viewer, message: String) {
        synchronized(router) { if (viewer === controller) router.handleMove(message) }
    }

    override fun onMessage(viewer: Viewer, message: JSONObject) {
        lastInput = SystemClock.elapsedRealtime()
        when (message.optString("t")) {
            "ping" -> return viewer.send(JSONObject().put("t", "pong").put("c", message.opt("c")))
            "bye" -> {
                handler.post {
                    remove(viewer)
                    tellEveryone()
                }
                return
            }
            "take" -> {
                handler.post {
                    if (controller == null && viewers[viewer.id] === viewer) giveControl(viewer)
                    tellEveryone()
                }
                return
            }
        }
        synchronized(router) {
            if (viewer !== controller || router.handle(message)) return
        }
        when (message.optString("t")) {
            "leave" -> handler.post {
                if (controller === viewer) giveControl(null)
                tellEveryone()
            }
            "set" -> {
                Quality.entries.find { it.name == message.optString("quality") }?.let { settings.quality = it }
                if (message.has("dim")) settings.dim = message.getBoolean("dim")
                applySettings()
            }
            "wake" -> slowly(viewer) { control.service?.wakeUp() }
            "consent" -> handler.post { if (capture == null && !keyguard.isKeyguardLocked) onConsentNeeded() }
            "unlock" -> slowly(viewer) { showUnlock(viewer) }
            "pin" -> {
                val key = message.getInt("k")
                slowly(viewer) { pressUnlockKey(viewer, key) }
            }
        }
    }

    /** Input is checked under the same lock, so no press can slip in behind the release and stay down. */
    private fun giveControl(viewer: Viewer?) = synchronized(router) {
        router.cancel()
        controller = viewer
    }

    /**
     * Work that takes a while, for the browser in control. Skipped when it lost the control meanwhile.
     * It uses the links as they are: await() would open them again after the end.
     */
    private fun slowly(viewer: Viewer, work: () -> Unit) = slow.execute { if (viewer === controller) work() }

    /** Switches the screen on and brings up the PIN screen, then tells the page what it asks for. */
    private fun showUnlock(viewer: Viewer) {
        val input = live.service ?: return
        control.service?.wakeUp()
        Thread.sleep(400)
        if (viewer !== controller) return
        if (input.unlock.getString("kind") == "none" && keyguard.isKeyguardLocked) {
            input.showUnlock()
            Thread.sleep(900)
        }
        tellUnlock(viewer, input)
    }

    /** The digits come over the encrypted channel, go straight to the phone's keys and are not kept. */
    private fun pressUnlockKey(viewer: Viewer, key: Int) {
        val input = live.service ?: return
        if (keyguard.isKeyguardLocked && input.pressUnlockKey(key) != IControlService.RESULT_OK) tellUnlock(viewer, input)
    }

    private fun tellUnlock(viewer: Viewer, input: ILiveControl) {
        val unlock = input.unlock
        val message = JSONObject().put("t", "unlock").put("kind", unlock.getString("kind"))
        for (side in listOf("left", "top", "right", "bottom")) if (unlock.containsKey(side)) message.put(side, unlock.getInt(side))
        viewer.send(message)
    }

    override fun onConnectionChanged(viewer: Viewer) {
        val state = viewer.connection
        if (state == PeerConnection.PeerConnectionState.DISCONNECTED) {
            handler.post {
                if (viewer !== controller) return@post
                if (viewers.size > 1) giveControl(null) else router.cancel() // Somebody else may go on.
                tellEveryone()
            }
        }
        if (state == PeerConnection.PeerConnectionState.FAILED || state == PeerConnection.PeerConnectionState.CLOSED) {
            handler.post {
                remove(viewer)
                tellEveryone()
            }
        }
    }

    private fun remove(viewer: Viewer) {
        if (viewers.remove(viewer.id) == null) return
        if (controller === viewer) giveControl(null)
        viewer.close()
        lastWatched = SystemClock.elapsedRealtime()
        if (viewers.isEmpty()) capture?.setActive(false)
        updateAwake()
        updatePictures()
    }

    private fun onTick() {
        val now = SystemClock.elapsedRealtime()
        val unconnected = System.nanoTime() - TimeUnit.SECONDS.toNanos(20)
        viewers.values.filter { it.connection != PeerConnection.PeerConnectionState.CONNECTED && it.createdAt < unconnected }
            .filter { it.connection != PeerConnection.PeerConnectionState.DISCONNECTED }
            .forEach(::remove)
        viewers.values.forEach { it.measure() }
        val status = readControlStatus()
        if (status != controlStatus) {
            controlStatus = status
            updateAwake()
            updatePictures()
            tellEveryone()
        }
        val nobody = viewers.isEmpty() && now - lastWatched > NOBODY_MS
        val asleep = viewers.isNotEmpty() && now - lastInput > NO_INPUT_MS
        if (nobody || asleep) onExpired()
    }

    // ---- What the phone shows ----

    @Suppress("DEPRECATION")
    private fun readGeometry(): ScreenGeometry {
        val display = displays.getDisplay(Display.DEFAULT_DISPLAY)
        val metrics = DisplayMetrics().also { display.getRealMetrics(it) }
        return ScreenGeometry.of(metrics.widthPixels, metrics.heightPixels, display.rotation, settings.quality.longSide)
    }

    private fun updateGeometry() {
        val now = readGeometry()
        if (now == geometry) return
        geometry = now
        capture?.resize(now)
        router.cancel()
        tellEveryone()
    }

    /** Android's setting is there a moment before the service is, and asking it to keep the screen on would be lost. */
    private fun readControlStatus(): PhoneControl.Status {
        val status = PhoneControl.status(context)
        return if (status == PhoneControl.Status.READY && HrmAccessibilityService.instance == null) PhoneControl.Status.OFF else status
    }

    private fun updateAwake() {
        val wanted = viewers.isNotEmpty()
        val byControl = wanted && !consentShowing && controlStatus == PhoneControl.Status.READY
        live.service?.setKeepAwake(byControl, settings.dim)
        awake?.release()
        awake = null
        if (!wanted || byControl) return
        @Suppress("DEPRECATION")
        val level = if (settings.dim) PowerManager.SCREEN_DIM_WAKE_LOCK else PowerManager.SCREEN_BRIGHT_WAKE_LOCK
        awake = power.newWakeLock(level, "HRM::RemoteControl").apply { acquire() }
    }

    /** While Android gives no video, single pictures still show the lock screen, about 3 a second. */
    private fun updatePictures() {
        val wanted = capture == null && viewers.isNotEmpty() && picturesPossible()
        if (!wanted) {
            pictures = null
        } else if (pictures == null) {
            // Set before it starts, because it ends as soon as it is not the current one.
            val sending = thread(name = "remote-pictures", start = false) { sendPictures() }
            pictures = sending
            sending.start()
        }
    }

    private fun picturesPossible() = Build.VERSION.SDK_INT >= 30 && controlStatus == PhoneControl.Status.READY

    private fun sendPictures() {
        while (pictures === Thread.currentThread()) {
            val info = Bundle()
            val pipe = control.service?.takeScreenshot(PICTURE_SIDE, IControlService.FORMAT_JPEG, 75, info)
            if (pipe == null) {
                Thread.sleep(500)
                continue
            }
            val picture = PhoneControl.readAll(pipe)
            handler.post { viewers.values.forEach { it.sendPicture(picture) } }
        }
    }

    // ---- Telling the pages and the phone's screen ----

    private fun tellEveryone() {
        viewers.values.forEach(::tell)
        onChanged(Snapshot(capture != null, keyguard.isKeyguardLocked, viewers.values.map {
            ViewerInfo(it.id, it.browser.id, it.browser.name, it === controller)
        }))
    }

    private fun tell(viewer: Viewer) {
        val shape = geometry
        viewer.send(
            JSONObject().put("t", "state")
                .put("video", capture != null)
                .put("pictures", pictures != null)
                .put("locked", keyguard.isKeyguardLocked)
                .put("secured", keyguard.isDeviceLocked)
                .put("awake", power.isInteractive)
                .put("control", when (controller) {
                    viewer -> "you"
                    null -> "nobody"
                    else -> "other"
                })
                .put("input", controlStatus.name)
                .put("quality", settings.quality.name)
                .put("dim", settings.dim)
                .put("screen", JSONObject()
                    .put("w", shape.screenWidth).put("h", shape.screenHeight).put("rotation", shape.rotation)
                    .put("frameW", shape.frameWidth).put("frameH", shape.frameHeight)
                    .put("left", shape.contentLeft.toDouble()).put("top", shape.contentTop.toDouble())
                    .put("width", shape.contentWidth.toDouble()).put("height", shape.contentHeight.toDouble()))
        )
    }

    companion object {
        const val MAX_VIEWERS = 3
        private const val TICK_MS = 1000L
        private const val NOBODY_MS = 15 * 60_000L
        private const val NO_INPUT_MS = 2 * 60 * 60_000L
        private const val PICTURE_SIDE = 1280

        private var initialized = false

        @Synchronized
        private fun initializeWebRtc(context: Context) {
            if (initialized) return
            // Show frames at once instead of smoothing them, and send a big frame in one burst.
            val trials = "WebRTC-ForceSendPlayoutDelay/min_ms:0,max_ms:0/WebRTC-ProbingScreenshareBwe/4.0,300,80,40,-60,3/"
            PeerConnectionFactory.initialize(
                PeerConnectionFactory.InitializationOptions.builder(context.applicationContext)
                    .setFieldTrials(trials).createInitializationOptions()
            )
            initialized = true
        }
    }
}
