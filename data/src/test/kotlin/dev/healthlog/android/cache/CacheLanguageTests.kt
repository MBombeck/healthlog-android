package dev.healthlog.android.cache

import dev.healthlog.android.context
import dev.healthlog.android.services.ReachabilityProviding
import dev.healthlog.android.util.AppLanguage
import dev.healthlog.android.util.HLError
import java.util.Locale
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** The server words its answers in the interface language, so a stored answer belongs to one. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class CacheLanguageTests {
    private class Connection(private val online: Boolean) : ReachabilityProviding {
        override val isOnlineStream: Flow<Boolean> = MutableStateFlow(online)
        override suspend fun isCurrentlyOnline(): Boolean = online
    }

    private val before = Locale.getDefault()
    private val key = CacheKey.DerivedBatch(token = "READINESS", day = "2026-12-25")
    private val shelf = SWRCache.makeInMemory(context)

    @Before
    fun german() = Locale.setDefault(Locale.GERMANY)

    @After
    fun giveBack() = Locale.setDefault(before)

    private suspend fun store(label: String, key: CacheKey = this.key) = shelf.write(key, "[\"$label\"]".encodeToByteArray())

    private suspend fun row(key: CacheKey = this.key): Cached<ByteArray>? = shelf.readPayload(key)

    private val Cached<ByteArray>?.label get() = this?.value?.decodeToString()

    @Test
    fun `every key has its own row per language`() {
        for (key in listOf(CacheKey.MedicationsList, CacheKey.UserProfile, CacheKey.Biomarkers, key, CacheKey.SideEffectTaxonomy("m", "de"))) {
            val hashes = AppLanguage.entries.map { key.persistentHash(it) } + key.persistentHash(null)
            assertEquals(key.canonicalString, hashes.size, hashes.toSet().size)
            assertEquals(key.persistentHash(AppLanguage.de), key.persistentHash)
            assertEquals(hashes.toSet() - key.persistentHash, key.hashesInOtherLanguages.toSet())
        }
    }

    @Test
    fun `after a change of language the old answer is stale, the new one replaces it, and one row is left`() = runBlocking {
        store("Schlafschuld")
        assertFalse("fresh in its own language", checkNotNull(row()).isStale(per = key))
        Locale.setDefault(Locale.US)
        assertEquals("[\"Schlafschuld\"]", row().label)
        assertTrue(checkNotNull(row()).isStale(per = key))

        val swr = SWRCoordinator(shelf, Connection(online = true))
        val seen = swr.observe<List<String>>(key) { listOf("Sleep debt") }.toList()
        assertEquals(listOf("Schlafschuld"), (seen.first() as SWRState.Cached).value)
        assertEquals(SWRState.Fresh(listOf("Sleep debt")), seen.last())
        swr.drainPendingWrites()
        assertEquals(1, shelf.rowCount())
        assertEquals("[\"Sleep debt\"]", row().label)
        assertFalse(checkNotNull(row()).isStale(per = key))
    }

    @Test
    fun `offline the old answer stands`() = runBlocking {
        store("Schlafschuld")
        Locale.setDefault(Locale.US)
        val swr = SWRCoordinator(shelf, Connection(online = false))
        assertEquals(listOf("Schlafschuld"), swr.fetchCachingFirst<List<String>>(key) { throw HLError.Offline })
    }

    @Test
    fun `what is deleted for good does not come back in another language`() = runBlocking {
        store("Schlafschuld")
        store("bleibt", CacheKey.UserProfile)
        Locale.setDefault(Locale.US)
        shelf.remove(listOf(key))
        assertNull(row())
        assertEquals("[\"bleibt\"]", row(CacheKey.UserProfile).label)
    }
}
