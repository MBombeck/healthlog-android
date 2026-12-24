package dev.healthlog.android.screens.glp1

import dev.healthlog.android.models.InjectionSite
import dev.healthlog.android.models.PaginatedIntakeEvent
import dev.healthlog.android.stores.StoreTest
import java.time.Instant
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Where the injections went: the sites an older version noted on the phone, and those of the intakes on the server. */
class InjectionSiteStoreTests : StoreTest() {
    private val repo = GLP1LocalRepository(GLP1LocalStore(file = null, cipher = null))
    private fun store(limit: Int = 24) = InjectionSiteStore("med-Z", repo, historyLimit = limit)

    private suspend fun seed(site: InjectionSite, second: Long) =
        repo.addSite(medicationID = "med-Z", injectedAt = Instant.ofEpochSecond(second), site = site, note = null)

    private fun intake(id: String, second: Long, site: String?): PaginatedIntakeEvent {
        val at = Instant.ofEpochSecond(second)
        return PaginatedIntakeEvent(id = id, takenAt = at, skipped = false, scheduledFor = at, injectionSite = site)
    }

    @Test
    fun `nothing noted, nothing suggested`() = onMain {
        val store = store()
        store.load(serverIntakes = emptyList())
        assertEquals(0, store.mergedHistory.size)
        assertNull(store.lastUsedSite)
        assertNull(store.suggestedNextSite)
    }

    @Test
    fun `the newest stands first, and the next site is another one`() = onMain {
        seed(InjectionSite.abdomenLeftUpper, second = 1_700_000_000)
        seed(InjectionSite.thighRight, second = 1_800_000_000)
        val store = store()
        store.load(serverIntakes = emptyList())
        assertEquals(listOf(InjectionSite.thighRight, InjectionSite.abdomenLeftUpper), store.mergedHistory.map { it.site })
        assertEquals(InjectionSite.thighRight, store.lastUsedSite)
        assertNotEquals(InjectionSite.thighRight, store.suggestedNextSite)
    }

    @Test
    fun `an intake counts only with a site this app can name`() = onMain {
        val store = store()
        store.load(
            serverIntakes = listOf(
                intake("i1", 1_700_000_000, "abdomen_left_upper"), intake("i2", 1_750_000_000, "garbage_site"), intake("i3", 1_780_000_000, null),
            ),
        )
        assertEquals(
            listOf(InjectionSite.abdomenLeftUpper to InjectionSiteRecord.Source.server), store.mergedHistory.map { it.site to it.source },
        )
    }

    @Test
    fun `both together, up to the limit`() = onMain {
        for (offset in 0..1) seed(InjectionSite.thighLeft, second = 1_700_000_000L + offset * 100)
        val store = store(limit = 3)
        store.load(serverIntakes = (0..1).map { intake("srv-$it", 1_750_000_000L + it * 100, "abdomen_left_upper") })
        assertEquals(3, store.mergedHistory.size)
    }

    @Test
    fun `a site on the phone can be deleted, one of the server stays`() = onMain {
        seed(InjectionSite.thighRight, second = 1_800_000_000)
        val store = store()
        store.load(serverIntakes = listOf(intake("srv1", 1_700_000_000, "abdomen_left_upper")))
        assertTrue(store.delete(id = store.mergedHistory.first { it.source == InjectionSiteRecord.Source.local }.id))
        assertEquals(listOf(InjectionSiteRecord.Source.server), store.mergedHistory.map { it.source })
    }
}
