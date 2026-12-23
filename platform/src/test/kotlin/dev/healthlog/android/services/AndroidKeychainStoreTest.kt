package dev.healthlog.android.services

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import java.security.ProviderException
import javax.crypto.SecretKey
import javax.crypto.spec.SecretKeySpec
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** With a key of the test: the Keystore itself only exists on a device. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [28, 36])
class AndroidKeychainStoreTest {
    private val context: Context = ApplicationProvider.getApplicationContext()
    private val key = SecretKeySpec(ByteArray(32) { it.toByte() }, "AES")
    private val file = context.getSharedPreferences("dev.healthlog.keychain", Context.MODE_PRIVATE)

    private fun store(key: SecretKey? = this.key) = AndroidKeychainStore(context, key = { key })

    @Test
    fun `a value comes back, and nothing readable lies in the file`() {
        store().setString("bearer-1", "token")
        assertEquals("bearer-1", store().getString("token"))
        assertFalse("${file.all}", "bearer" in file.all.toString())
        store().setString("bearer-2", "token")
        assertEquals("bearer-2", store().getString("token"))
    }

    @Test
    fun `the same value is sealed differently each time`() {
        store().setString("bearer-1", "token")
        val first = file.getString("token", null)
        store().setString("bearer-1", "token")
        assertFalse(first == file.getString("token", null))
    }

    @Test
    fun `a value cannot be put in the place of another`() {
        store().setString("somebody", "userID")
        file.edit().putString("token", file.getString("userID", null)).commit()
        assertNull(store().getString("token"))
        assertEquals("somebody", store().getString("userID"))
    }

    @Test
    fun `what another key sealed is gone, not unavailable`() {
        store().setString("bearer-1", "token")
        val other = SecretKeySpec(ByteArray(32) { 7 }, "AES")
        assertEquals(KeychainRead.Missing, store(other).readData("token"))
        assertEquals(KeychainRead.Missing, store(null).readData("token"))
    }

    @Test
    fun `a Keystore that does not answer is no empty Keychain`() {
        store().setString("bearer-1", "token")
        val silent = AndroidKeychainStore(context, key = { throw ProviderException("busy") })
        assertTrue(silent.readData("token") is KeychainRead.Unavailable)
        assertEquals("nothing stored is nothing stored", KeychainRead.Missing, silent.readData("other"))
    }

    @Test
    fun `removing takes one or all`() {
        store().setString("a", "one")
        store().setString("b", "two")
        store().remove("one")
        assertNull(store().getString("one"))
        assertEquals("b", store().getString("two"))
        store().removeAll()
        assertEquals(emptyMap<String, Any>(), file.all)
    }

    @Test
    fun `the device keeps its id`() {
        val id = store().deviceID()
        assertEquals(id, store().deviceID())
    }
}
