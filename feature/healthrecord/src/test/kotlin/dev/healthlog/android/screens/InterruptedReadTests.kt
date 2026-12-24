package dev.healthlog.android.screens

import dev.healthlog.android.models.AnamnesisFactKind
import dev.healthlog.android.models.AnamnesisFactValue
import dev.healthlog.android.repositories.AnamnesisRepository
import dev.healthlog.android.stores.AnamnesisFactsStore
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

/** Leaving a page while it reads for the first time. Nothing is known then, and the page says so when it comes back. */
class InterruptedReadTests : HealthRecordTest() {
    private lateinit var world: HealthRecordWorld

    @Before
    fun open() {
        world = HealthRecordWorld(HealthRecordWorld.Mode.silent)
    }

    @After
    fun close() {
        world.close()
    }

    private suspend fun breakOff(path: String, load: suspend () -> Unit) = coroutineScope {
        val page = launch { load() }
        while (world.asked.none { it.path == path }) delay(5)
        page.cancelAndJoin()
        world.mode = HealthRecordWorld.Mode.filled
    }

    @Test
    fun `the answers about a life are unknown, not never given`() = onMain {
        val store = AnamnesisFactsStore(AnamnesisRepository(world.container.api))
        breakOff("/api/anamnesis/facts") { store.load() }
        assertFalse("the page goes on loading instead of saying never recorded", store.didLoad)
        assertFalse(store.isLoading)
        store.load()
        assertTrue(store.didLoad)
        assertEquals(AnamnesisFactValue.former, store.state(AnamnesisFactKind.smokingStatus).value)
    }

    @Test
    fun `the surroundings are not empty`() = onMain {
        val store = world.container.environmentStore
        breakOff("/api/environment") { store.load() }
        assertFalse(store.hasLoaded)
        assertFalse(store.isLoading)
        store.load()
        assertTrue(store.hasLoaded)
        assertTrue(store.hasContent)
    }
}
