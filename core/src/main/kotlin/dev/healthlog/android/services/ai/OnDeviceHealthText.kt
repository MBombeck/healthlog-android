package dev.healthlog.android.services.ai

/**
 * No model on the phone writes free text about somebody's health. On iOS the
 * one of the system made up readings and gave wrong doses in the safety
 * check; Android has none that would be safer. One switch for every place
 * that asks.
 */
object OnDeviceHealthText {
    const val isEnabled = false
}
