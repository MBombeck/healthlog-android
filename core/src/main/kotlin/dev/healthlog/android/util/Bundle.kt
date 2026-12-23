package dev.healthlog.android.util

/**
 * What the app knows about its own build, `Bundle.main` on iOS. `:app` fills
 * [main] at start; [infoDictionary] holds the same keys as the Info.plist.
 */
class Bundle(
    val bundleIdentifier: String? = null,
    val infoDictionary: Map<String, Any> = emptyMap(),
    /** `#if DEBUG` */
    val isDebug: Boolean = false,
) {
    fun strings(forKey: String): List<String>? = (infoDictionary[forKey] as? List<*>)?.filterIsInstance<String>()

    companion object {
        @Volatile
        var main: Bundle = Bundle()
    }
}
