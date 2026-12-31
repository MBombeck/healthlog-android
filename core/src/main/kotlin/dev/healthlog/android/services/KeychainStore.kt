package dev.healthlog.android.services

import dev.healthlog.android.util.tryOrNull
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap
import okio.ByteString
import okio.ByteString.Companion.encodeUtf8

/** Secrets of this install. On Android they lie encrypted with a key of the Android Keystore. */
interface KeychainStoring {
    fun setString(value: String, forKey: String)
    fun getString(forKey: String): String?
    fun setData(data: ByteString, forKey: String)
    fun getData(forKey: String): ByteString?
    fun remove(forKey: String)
    fun removeAll()

    /**
     * Like [getData], but tells "there is no such item" from "no answer right
     * now". Whoever would create or discard something asks this way.
     */
    fun readData(forKey: String): KeychainRead = getData(forKey)?.let { KeychainRead.Found(it) } ?: KeychainRead.Missing

    /** The stable id of this install, sent as `X-Device-Id`. Made on first use. */
    fun deviceID(): String {
        getString(KeychainKey.deviceID)?.let { return it }
        val fresh = UUID.randomUUID().toString()
        setString(fresh, KeychainKey.deviceID)
        return fresh
    }
}

sealed interface KeychainRead {
    data class Found(val data: ByteString) : KeychainRead
    data object Missing : KeychainRead

    /** Says nothing about whether the item exists. */
    data class Unavailable(val reason: String) : KeychainRead
}

sealed class KeychainError : Exception() {
    data object Encoding : KeychainError() { private fun readResolve(): Any = Encoding }

    /** iOS: a status of the Security framework. Here: what the Keystore said. */
    data class OsStatus(val status: String) : KeychainError()
}

object KeychainKey {
    const val authToken = "auth.bearer"
    const val refreshToken = "auth.refresh"

    /** ISO 8601. When the refresh token runs out. */
    const val refreshTokenExpiresAt = "auth.refresh.expiresAt"

    /** The expiry a rotation handed back unchanged: the end of the session is in sight. */
    const val refreshTokenExpiryStalled = "auth.refreshTokenExpiryStalled"
    const val accessTokenExpiresAt = "auth.bearer.expiresAt"

    /** The origin that issued the tokens. The bearer never goes to another. */
    const val credentialHostFingerprint = "auth.credentialHostFingerprint"
    const val serverURL = "auth.serverURL"

    /** Written only after the user confirmed an address. */
    const val serverURLExplicitHostFingerprint = "auth.serverURL.explicitHostFingerprint"
    const val serverAccessHeaders = "auth.serverAccessHeaders"
    const val userID = "auth.userID"

    /** The account the last sign-out left, for rows in the outbox without an owner. */
    const val lastSessionUserID = "auth.lastSessionUserID"

    /** A name for the picture of the account before the profile has loaded. */
    const val userDisplayName = "auth.userDisplayName"
    const val deviceID = "auth.deviceID"

    /** The key of the outbox payloads, wiped with the session. */
    const val outboxPayloadKey = "outbox.payload.key"

    /** The key of the files on their way to the server and of the journals the phone keeps. Goes with a deleted account. */
    const val localFilesKey = "local.files.key"

    /** The key of the stored answers. Goes with every session. */
    const val storedAnswersKey = "stored.answers.key"
}

/** Everything in memory. For tests and captures. */
class InMemoryKeychain(initial: Map<String, String> = emptyMap()) : KeychainStoring {
    private val values = ConcurrentHashMap<String, ByteString>()

    init {
        initial.forEach { (key, value) -> setString(value, key) }
    }

    val keys: Set<String>
        get() = values.keys.toSet()

    override fun setString(value: String, forKey: String) = setData(value.encodeUtf8(), forKey)
    override fun getString(forKey: String): String? = getData(forKey)?.utf8()
    override fun setData(data: ByteString, forKey: String) {
        values[forKey] = data
    }

    override fun getData(forKey: String): ByteString? = values[forKey]
    override fun remove(forKey: String) {
        values.remove(forKey)
    }

    override fun removeAll() = values.clear()
}

/** `try? keychain.setString(…)` */
fun KeychainStoring.setStringOrNull(value: String, forKey: String) = tryOrNull { setString(value, forKey) }

// omitted: KeychainStore, appService, service, accessGroup: the store itself is AndroidKeychainStore in :platform
// omitted: hkAnchor: anchors of HealthKit
