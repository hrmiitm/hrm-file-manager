package com.hrm.filemanager.remote

import org.json.JSONObject
import org.webrtc.DataChannel
import org.webrtc.IceCandidate
import org.webrtc.MediaConstraints
import org.webrtc.MediaStream
import org.webrtc.MediaStreamTrack
import org.webrtc.PeerConnection
import org.webrtc.PeerConnectionFactory
import org.webrtc.RtpSender
import org.webrtc.RtpTransceiver
import org.webrtc.SdpObserver
import org.webrtc.SessionDescription
import org.webrtc.VideoTrack
import java.nio.ByteBuffer
import java.util.concurrent.CompletableFuture
import java.util.concurrent.TimeUnit
import java.util.concurrent.TimeoutException

/** The connection to one browser: the video, and the channels for messages, moves and pictures. */
class Viewer(
    val id: Int,
    val browser: ApprovedBrowser,
    private val factory: PeerConnectionFactory,
    private val events: Events
) {
    interface Events {
        fun onMessage(viewer: Viewer, message: JSONObject)
        fun onMove(viewer: Viewer, message: String)
        fun onReady(viewer: Viewer)
        fun onConnectionChanged(viewer: Viewer)
    }

    val createdAt = System.nanoTime()

    @Volatile
    var connection = PeerConnection.PeerConnectionState.NEW
        private set

    private val firstAddress = CompletableFuture<Unit>()
    private val channels = HashMap<String, DataChannel>()
    private val peer: PeerConnection
    private var sender: RtpSender? = null

    init {
        // Only addresses of the local network: no helper servers, nothing goes to the internet.
        val config = PeerConnection.RTCConfiguration(emptyList()).apply {
            sdpSemantics = PeerConnection.SdpSemantics.UNIFIED_PLAN
            bundlePolicy = PeerConnection.BundlePolicy.MAXBUNDLE
            // WebRTC may start before it knows the Wi-Fi. "Once" would then end without any address.
            continualGatheringPolicy = PeerConnection.ContinualGatheringPolicy.GATHER_CONTINUALLY
            enableCpuOveruseDetection = false
        }
        peer = checkNotNull(factory.createPeerConnection(config, observer())) { "WebRTC could not start" }
    }

    /** Answers the browser's offer. Blocks for a moment, until the phone's own addresses are known. */
    fun answer(offer: String, track: VideoTrack, quality: Quality): String {
        await { peer.setRemoteDescription(it, SessionDescription(SessionDescription.Type.OFFER, offer)) }
        peer.addTrack(track, listOf("phone"))
        // Asked only once: every call makes the objects of the call before unusable.
        val video = peer.transceivers.find { it.sender.track() != null } ?: error("The browser does not accept video")
        preferH264(video)
        sender = video.sender
        val created = CompletableFuture<SessionDescription>()
        peer.createAnswer(object : Sdp() {
            override fun onCreateSuccess(description: SessionDescription) {
                created.complete(description)
            }

            override fun onCreateFailure(error: String?) {
                created.completeExceptionally(IllegalStateException(error))
            }
        }, MediaConstraints())
        val answer = created.get(SDP_TIMEOUT_S, TimeUnit.SECONDS)
        await { peer.setLocalDescription(it, answer) }
        apply(quality)
        try {
            firstAddress.get(4, TimeUnit.SECONDS)
        } catch (_: TimeoutException) {
            error("The phone is not in a network")
        }
        Thread.sleep(150) // The other addresses, such as IPv6, come right after the first.
        return peer.localDescription.description
    }

    /** H.264 first: it is what phones encode in hardware. Without that it is not offered, and VP8 is used. */
    private fun preferH264(transceiver: RtpTransceiver) {
        val codecs = factory.getRtpSenderCapabilities(MediaStreamTrack.MediaType.MEDIA_TYPE_VIDEO).codecs
        val order = listOf("H264", "VP8")
        val main = codecs.filter { it.name.uppercase() in order }.sortedBy { order.indexOf(it.name.uppercase()) }
        transceiver.setCodecPreferences(main + codecs.filter { it.name.lowercase() == "rtx" })
    }

    fun apply(quality: Quality) {
        val sender = sender ?: return
        val parameters = sender.parameters
        parameters.degradationPreference = quality.degradation
        for (encoding in parameters.encodings) {
            encoding.maxBitrateBps = quality.maxKbps * 1000
            encoding.maxFramerate = MAX_FPS
        }
        sender.parameters = parameters
        // A local network is fast, so start near the top instead of feeling the way up from 300 kbit/s.
        peer.setBitrate(500_000, quality.startKbps * 1000, quality.maxKbps * 1000)
    }

    fun send(message: JSONObject) {
        try {
            channel(CONTROL)?.send(DataChannel.Buffer(ByteBuffer.wrap(message.toString().toByteArray()), false))
        } catch (_: IllegalStateException) {
            // Closed at this moment by the other thread.
        }
    }

    /** Sends a JPEG in pieces, unless the one before is still on its way. */
    fun sendPicture(jpeg: ByteArray) {
        val channel = channel(PICTURES)?.takeIf { it.bufferedAmount() == 0L } ?: return
        channel.send(DataChannel.Buffer(ByteBuffer.wrap("${jpeg.size}".toByteArray()), false))
        for (start in jpeg.indices step PIECE) {
            channel.send(DataChannel.Buffer(ByteBuffer.wrap(jpeg, start, minOf(PIECE, jpeg.size - start)).slice(), true))
        }
    }

    /** How long the encoder needs for a frame, for the delay shown on the page. */
    fun measure() {
        peer.getStats { report ->
            val stats = report.statsMap.values.find { it.type == "outbound-rtp" && it.members["kind"] == "video" }?.members ?: return@getStats
            val frames = (stats["framesEncoded"] as? Number)?.toLong() ?: 0
            val seconds = (stats["totalEncodeTime"] as? Number)?.toDouble() ?: 0.0
            send(
                JSONObject().put("t", "stats").put("frames", frames).put("encodeMs", seconds * 1000)
                    .put("encoder", stats["encoderImplementation"]?.toString() ?: "")
            )
        }
    }

    private fun channel(label: String): DataChannel? =
        try {
            synchronized(channels) { channels[label] }?.takeIf { it.state() == DataChannel.State.OPEN }
        } catch (_: IllegalStateException) {
            null // Closed at this moment by the other thread.
        }

    fun close() {
        // Not disposed while holding the lock: WebRTC's own thread may be waiting for it in onChannel.
        val open = synchronized(channels) { channels.values.toList().also { channels.clear() } }
        open.forEach {
            it.unregisterObserver()
            it.dispose()
        }
        peer.dispose()
    }

    private fun onChannel(channel: DataChannel) {
        val label = channel.label()
        if (label !in setOf(CONTROL, MOVES, PICTURES)) return
        synchronized(channels) { channels[label] = channel }
        channel.registerObserver(object : DataChannel.Observer {
            override fun onBufferedAmountChange(previous: Long) = Unit

            override fun onStateChange() {
                if (label == CONTROL && channel.state() == DataChannel.State.OPEN) events.onReady(this@Viewer)
            }

            override fun onMessage(buffer: DataChannel.Buffer) {
                if (buffer.binary || buffer.data.remaining() > MAX_MESSAGE) return
                val text = ByteArray(buffer.data.remaining()).also { buffer.data.get(it) }.decodeToString()
                try {
                    if (label == MOVES) events.onMove(this@Viewer, text)
                    else if (label == CONTROL) events.onMessage(this@Viewer, JSONObject(text))
                } catch (_: org.json.JSONException) {
                    // Not one of our messages.
                }
            }
        })
        if (label == CONTROL && channel.state() == DataChannel.State.OPEN) events.onReady(this)
    }

    private fun observer() = object : PeerConnection.Observer {
        override fun onDataChannel(channel: DataChannel) = onChannel(channel)
        override fun onConnectionChange(state: PeerConnection.PeerConnectionState) {
            connection = state
            events.onConnectionChanged(this@Viewer)
        }

        override fun onIceCandidate(candidate: IceCandidate) {
            firstAddress.complete(Unit)
        }

        override fun onIceGatheringChange(state: PeerConnection.IceGatheringState) = Unit
        override fun onSignalingChange(state: PeerConnection.SignalingState) = Unit
        override fun onIceConnectionChange(state: PeerConnection.IceConnectionState) = Unit
        override fun onIceConnectionReceivingChange(receiving: Boolean) = Unit
        override fun onIceCandidatesRemoved(candidates: Array<IceCandidate>) = Unit
        override fun onAddStream(stream: MediaStream) = Unit
        override fun onRemoveStream(stream: MediaStream) = Unit
        override fun onRenegotiationNeeded() = Unit
    }

    private open class Sdp : SdpObserver {
        override fun onCreateSuccess(description: SessionDescription) = Unit
        override fun onSetSuccess() = Unit
        override fun onCreateFailure(error: String?) = Unit
        override fun onSetFailure(error: String?) = Unit
    }

    private fun await(set: (SdpObserver) -> Unit) {
        val done = CompletableFuture<Unit>()
        set(object : Sdp() {
            override fun onSetSuccess() {
                done.complete(Unit)
            }

            override fun onSetFailure(error: String?) {
                done.completeExceptionally(IllegalStateException(error))
            }
        })
        done.get(SDP_TIMEOUT_S, TimeUnit.SECONDS)
    }

    companion object {
        /** Names of the data channels the page opens. */
        const val CONTROL = "control"
        const val MOVES = "moves"
        const val PICTURES = "pictures"

        const val MAX_FPS = 60
        private const val SDP_TIMEOUT_S = 5L
        private const val MAX_MESSAGE = 200_000
        private const val PIECE = 60_000
    }
}
