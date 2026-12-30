package com.hrm.filemanager.remote

import android.content.Context
import org.webrtc.RtpParameters.DegradationPreference

enum class Quality(
    val label: String,
    val explanation: String,
    /** Longer side of the video in pixels; 0 is the full screen. */
    val longSide: Int,
    val startKbps: Int,
    val maxKbps: Int,
    /** What gives way when the network or the phone cannot keep up. */
    val degradation: DegradationPreference
) {
    SHARP("Sharp", "Every pixel, best for reading", 0, 12_000, 30_000, DegradationPreference.MAINTAIN_RESOLUTION),
    BALANCED("Balanced", "Good for most Wi-Fi networks", 1600, 8_000, 14_000, DegradationPreference.BALANCED),
    FAST("Fast", "Smoothest, for weak Wi-Fi", 1088, 4_000, 6_000, DegradationPreference.MAINTAIN_FRAMERATE)
}

class RemoteSettings(context: Context) {

    private val store = context.getSharedPreferences("remote", Context.MODE_PRIVATE)

    var quality: Quality
        get() = Quality.entries.find { it.name == store.getString("quality", null) } ?: Quality.SHARP
        set(value) = store.edit().putString("quality", value.name).apply()

    /** Darkens the phone's own screen while someone is watching. */
    var dim: Boolean
        get() = store.getBoolean("dim", false)
        set(value) = store.edit().putBoolean("dim", value).apply()
}
