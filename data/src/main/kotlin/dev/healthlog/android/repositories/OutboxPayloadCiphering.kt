package dev.healthlog.android.repositories

import okio.ByteString

/** Seals what a waiting write holds. The key lies in the Android Keystore, see `OutboxPayloadCipher` in `:platform`. */
interface OutboxPayloadCiphering {
    fun encrypt(plaintext: ByteString): ByteString
    fun decrypt(ciphertext: ByteString): ByteString

    sealed class CipherError : Exception() {
        data object SealFailed : CipherError() { private fun readResolve(): Any = SealFailed }
        data object UnrecognizedFormat : CipherError() { private fun readResolve(): Any = UnrecognizedFormat }

        /** The key is gone, and with it everything it sealed. */
        data object KeyMissing : CipherError() { private fun readResolve(): Any = KeyMissing }

        /** No answer about the key. Nothing may be created or thrown away because of it. */
        data class KeyUnavailable(val reason: String) : CipherError()
    }
}

/** For tests: seals nothing. */
class PlainOutboxPayloads : OutboxPayloadCiphering {
    override fun encrypt(plaintext: ByteString): ByteString = plaintext
    override fun decrypt(ciphertext: ByteString): ByteString = ciphertext
}
