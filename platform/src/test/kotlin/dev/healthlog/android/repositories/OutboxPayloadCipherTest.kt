package dev.healthlog.android.repositories

import dev.healthlog.android.services.InMemoryKeychain
import dev.healthlog.android.services.KeychainRead
import dev.healthlog.android.services.KeychainStoring
import okio.ByteString
import okio.ByteString.Companion.encodeUtf8
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

class OutboxPayloadCipherTest {
    private val keychain = InMemoryKeychain()
    private val text = """{"id":"med-1"}""".encodeUtf8()

    @Test
    fun `a payload is sealed and opened with the key of the Keychain`() {
        val sealed = OutboxPayloadCipher(keychain).encrypt(text)
        assertTrue(OutboxPayloadCipher.isCiphertext(sealed))
        assertFalse(sealed.toString().contains("med-1") || sealed.utf8().contains("med-1"))
        assertEquals(text, OutboxPayloadCipher(keychain).decrypt(sealed))
        assertFalse("twice the same text", sealed == OutboxPayloadCipher(keychain).encrypt(text))
    }

    @Test
    fun `without its key a payload stays shut, and no new key is made for it`() {
        val sealed = OutboxPayloadCipher(keychain).encrypt(text)
        keychain.removeAll()
        assertThrows(OutboxPayloadCiphering.CipherError.KeyMissing::class.java) { OutboxPayloadCipher(keychain).decrypt(sealed) }
        assertEquals(emptySet<String>(), keychain.keys)
    }

    @Test
    fun `no answer about the key is no missing key`() {
        val silent = object : KeychainStoring by keychain {
            override fun readData(forKey: String): KeychainRead = KeychainRead.Unavailable("busy")
        }
        assertThrows(OutboxPayloadCiphering.CipherError.KeyUnavailable::class.java) { OutboxPayloadCipher(silent).encrypt(text) }
        assertEquals(emptySet<String>(), keychain.keys)
    }

    @Test
    fun `something else is not opened`() {
        assertThrows(OutboxPayloadCiphering.CipherError.UnrecognizedFormat::class.java) { OutboxPayloadCipher(keychain).decrypt(text) }
        assertThrows(OutboxPayloadCiphering.CipherError.UnrecognizedFormat::class.java) {
            OutboxPayloadCipher(keychain).decrypt(ByteString.EMPTY)
        }
    }
}
