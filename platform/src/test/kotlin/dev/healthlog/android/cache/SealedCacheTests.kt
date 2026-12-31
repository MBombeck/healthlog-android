package dev.healthlog.android.cache

import android.content.Context
import android.database.sqlite.SQLiteDatabase
import androidx.test.core.app.ApplicationProvider
import dev.healthlog.android.repositories.OutboxPayloadCipher
import dev.healthlog.android.services.InMemoryKeychain
import dev.healthlog.android.services.KeychainKey
import dev.healthlog.android.services.KeychainRead
import dev.healthlog.android.services.KeychainStoring
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** The stored answers lie on the phone like the outbox: sealed, and shut without their key. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class SealedCacheTests {
    private val context = ApplicationProvider.getApplicationContext<Context>()
    private val keychain = InMemoryKeychain()
    private val key = CacheKey.DashboardSummary("2026-12-24")
    private val answer = """{"metrics":[{"kind":"weight","latestValue":80.25}]}"""

    private fun shelf(keychain: KeychainStoring = this.keychain) =
        SWRCache.makePersistent(context, OutboxPayloadCipher(keychain, keyAccount = KeychainKey.storedAnswersKey))

    private suspend fun SWRCache.text() = readPayload(key)?.value?.decodeToString()

    @After
    fun remove() {
        context.deleteDatabase(SWRCache.storeName)
    }

    @Test
    fun `nothing of an answer can be read in the files, and the next start opens it`() = runBlocking {
        shelf().write(key, answer.encodeToByteArray())
        val folder = checkNotNull(context.getDatabasePath(SWRCache.storeName).parentFile)
        val files = folder.listFiles().orEmpty().filter { it.name.startsWith(SWRCache.storeName) }
        assertTrue("${files.map { it.name }}", files.sumOf { it.length() } > 0)
        for (file in files) for (word in listOf("weight", "latestValue", "80.25")) {
            assertFalse("${file.name} holds $word", word in file.readText(Charsets.ISO_8859_1))
        }
        assertEquals(answer, shelf().text())
    }

    @Test
    fun `without its key a row stays shut and goes`() = runBlocking {
        val shelf = shelf()
        shelf.write(key, answer.encodeToByteArray())
        keychain.remove(KeychainKey.storedAnswersKey)
        assertNull(shelf.text())
        assertEquals(0, shelf.rowCount())
    }

    @Test
    fun `no answer about the key throws no row away`() = runBlocking {
        shelf().write(key, answer.encodeToByteArray())
        val silent = shelf(object : KeychainStoring by keychain {
            override fun readData(forKey: String): KeychainRead = KeychainRead.Unavailable("busy")
        })
        assertNull(silent.text())
        assertEquals(1, silent.rowCount())
        assertEquals(answer, shelf().text())
    }

    /** What the versions before it wrote in the clear goes with the update. */
    @Test
    fun `rows in the clear are dropped`() = runBlocking {
        val file = context.getDatabasePath(SWRCache.storeName).also { it.parentFile?.mkdirs() }
        SQLiteDatabase.openOrCreateDatabase(file, null).use {
            it.execSQL("CREATE TABLE cached_snapshots (keyHash TEXT NOT NULL PRIMARY KEY, payloadData BLOB NOT NULL, updatedAt INTEGER NOT NULL, schemaVersion INTEGER NOT NULL)")
            it.execSQL("INSERT INTO cached_snapshots VALUES (?, ?, 0, 1)", arrayOf(key.persistentHash, answer.encodeToByteArray()))
            it.version = 1
        }
        assertEquals(0, shelf().rowCount())
    }
}
