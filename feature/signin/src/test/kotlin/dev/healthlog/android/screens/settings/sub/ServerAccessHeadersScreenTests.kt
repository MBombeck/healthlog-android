package dev.healthlog.android.screens.settings.sub

import dev.healthlog.android.stores.ServerAddressDraft
import dev.healthlog.android.util.ServerAccessHeader
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** When leaving the headers asks first. */
class ServerAccessHeadersScreenTests {
    private val stored = listOf(ServerAccessHeader("X-Access", "one"))

    private fun isChanged(vararg rows: Pair<String, String>) =
        ServerAccessHeadersScreen.isChanged(rows.map { (name, value) -> ServerAddressDraft.Row(name, value) }, stored)

    @Test
    fun `what the keychain holds is no change, nor is a row without a name and a value`() {
        assertFalse(isChanged("X-Access" to "one"))
        assertFalse(isChanged("X-Access" to "one", "" to ""))
    }

    @Test
    fun `another value, a half filled row and a removed one are`() {
        assertTrue(isChanged("X-Access" to "two"))
        assertTrue(isChanged("X-Access" to "one", "X-Other" to ""))
        assertTrue(isChanged("X-Access" to "one", "" to "typed"))
        assertTrue(isChanged())
    }
}
