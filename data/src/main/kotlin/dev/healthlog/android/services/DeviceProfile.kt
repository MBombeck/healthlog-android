package dev.healthlog.android.services

/** A folding phone is a phone. Only a tablet is a pad. */
enum class DeviceIdiom { phone, pad }

/** What this device is, read once at start and handed down. */
data class DeviceProfile(
    val idiom: DeviceIdiom,
    /** The model, never the name its owner gave it. The server lists the device under it. */
    val model: String,
    val systemName: String = "Android",
    val systemVersion: String = "",
) {
    companion object {
        /** For tests and captures. */
        val phone = DeviceProfile(idiom = DeviceIdiom.phone, model = "Android")
    }
}

// omitted: current: reads android.os.Build, stands in AndroidDeviceProfile.kt of :platform
// omitted: deviceProfile: a value of the SwiftUI environment; a page gets it as a parameter
