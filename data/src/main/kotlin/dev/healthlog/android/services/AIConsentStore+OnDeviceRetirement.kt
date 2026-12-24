package dev.healthlog.android.services

import dev.healthlog.android.services.ai.OnDeviceHealthText

/** Set when an earlier choice of the assistant on the phone was taken back. The settings and the coach explain it. */
const val onDeviceRetiredNoticeKey = "hl.ai.onDeviceRetiredNotice"
const val miniCoachEnabledKey = "hl.minicoach.enabled"

/** Takes a stored choice back once. */
internal fun AIConsentStore.retireOnDeviceModeIfNeeded() {
    if (OnDeviceHealthText.isEnabled || !defaults.bool(forKey = AIConsentStore.onDeviceDefaultsKey)) return
    defaults.set(false, forKey = AIConsentStore.onDeviceDefaultsKey)
    defaults.set(false, forKey = miniCoachEnabledKey)
    defaults.set(true, forKey = onDeviceRetiredNoticeKey)
    bumpRevision()
}

/** Until another assistant is chosen. */
val AIConsentStore.showsOnDeviceRetiredNotice: Boolean
    get() = aiMode == AIMode.none && defaults.bool(forKey = onDeviceRetiredNoticeKey)
