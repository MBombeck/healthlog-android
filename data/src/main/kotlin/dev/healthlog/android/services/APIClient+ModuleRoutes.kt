package dev.healthlog.android.services

import dev.healthlog.android.models.ModuleKey
import dev.healthlog.android.util.HLError

/** Before anything goes out: the hold of the second factor, then the areas that are off. */
internal fun APIClient.refuseBeforeSending(path: String, method: HTTPMethod, body: ByteArray?) {
    refuseWhileMfaEnrollmentHeld(path, method, body)
    refuseWhileModuleOff(path)
}

/** What the 403 of the server would have become. [dev.healthlog.android.stores.ModuleGate] is not told: it is where the map came from. */
internal fun APIClient.refuseWhileModuleOff(path: String) {
    val module = moduleRoutes.blockingModule(`for` = path) ?: return
    throw HLError.ModuleDisabled(module.wireKey)
}

/** The area a 403 calls off, or null for any other refusal. The one of the cycle names no area and is always the cycle. */
internal fun APIClient.Companion.disabledModule(errorCode: String?, module: String?): String? = when (errorCode) {
    "module.disabled", "illness.disabled", "seizures.disabled" -> module?.ifEmpty { null }
    "cycle.disabled" -> module?.ifEmpty { null } ?: ModuleKey.cycle.wireKey
    else -> null
}
