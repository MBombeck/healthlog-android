package dev.healthlog.android.repositories

import dev.healthlog.android.repositories.OutboxPayloadCiphering.CipherError
import dev.healthlog.android.services.KeychainKey
import dev.healthlog.android.services.KeychainRead
import dev.healthlog.android.services.KeychainStoring
import java.security.GeneralSecurityException
import java.security.SecureRandom
import javax.crypto.Cipher
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.SecretKeySpec
import okio.ByteString
import okio.ByteString.Companion.toByteString

/**
 * Seals what waits in the outbox: `0x02`, twelve bytes of nonce, the text and
 * its tag, as on iOS. The key stands in the Keychain and goes with a sign-out
 * that throws the rows away.
 */
class OutboxPayloadCipher(
    private val keychain: KeychainStoring,
    private val keyAccount: String = defaultKeyAccount,
) : OutboxPayloadCiphering {
    override fun encrypt(plaintext: ByteString): ByteString {
        val nonce = ByteArray(NONCE_BYTES).also { SecureRandom().nextBytes(it) }
        val sealed = try {
            cipher(Cipher.ENCRYPT_MODE, fetchOrCreateKey(), nonce).doFinal(plaintext.toByteArray())
        } catch (_: GeneralSecurityException) {
            throw CipherError.SealFailed
        }
        return (byteArrayOf(versionTag) + nonce + sealed).toByteString()
    }

    /** Never makes a key: a new one could not open this, and would replace the one that can. */
    override fun decrypt(ciphertext: ByteString): ByteString {
        if (!isCiphertext(ciphertext) || ciphertext.size <= 1 + NONCE_BYTES) throw CipherError.UnrecognizedFormat
        val key = persistedKey() ?: throw CipherError.KeyMissing
        val blob = ciphertext.toByteArray()
        return cipher(Cipher.DECRYPT_MODE, key, blob.copyOfRange(1, 1 + NONCE_BYTES))
            .doFinal(blob, 1 + NONCE_BYTES, blob.size - 1 - NONCE_BYTES).toByteString()
    }

    private fun cipher(mode: Int, key: ByteString, nonce: ByteArray): Cipher = Cipher.getInstance("AES/GCM/NoPadding").apply {
        init(mode, SecretKeySpec(key.toByteArray(), "AES"), GCMParameterSpec(TAG_BITS, nonce))
    }

    /** Two writers at once make one key. */
    internal fun fetchOrCreateKey(): ByteString = persistedKey() ?: synchronized(firstCallLock) {
        persistedKey() ?: ByteArray(KEY_BYTES).also { SecureRandom().nextBytes(it) }.toByteString().also { keychain.setData(it, keyAccount) }
    }

    private fun persistedKey(): ByteString? = when (val read = keychain.readData(keyAccount)) {
        is KeychainRead.Found -> read.data.takeIf { it.size == KEY_BYTES }
        is KeychainRead.Missing -> null
        // No answer is not "no key".
        is KeychainRead.Unavailable -> throw CipherError.KeyUnavailable(read.reason)
    }

    companion object {
        /** No text of JSON begins with it. */
        const val versionTag: Byte = 0x02
        const val defaultKeyAccount = KeychainKey.outboxPayloadKey
        private const val KEY_BYTES = 32
        private const val NONCE_BYTES = 12
        private const val TAG_BITS = 128
        private val firstCallLock = Any()

        fun isCiphertext(blob: ByteString): Boolean = blob.size > 0 && blob[0] == versionTag
    }
}

// omitted: Reader, reader: the Keystore answers from memory, a pass over many rows needs no help
