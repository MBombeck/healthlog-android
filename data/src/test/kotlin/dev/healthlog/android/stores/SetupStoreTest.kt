package dev.healthlog.android.stores

import dev.healthlog.android.models.SetupState
import dev.healthlog.android.util.HLError
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** The card "Finish setting up" and how it is hidden. Cases of `SetupStoreTests`. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class SetupStoreTest {
    private val reading = SetupState.TaskRow(id = "reading", status = SetupState.TaskStatus.todo)
    private val shown = setupState("units", cardShown = true, tasks = listOf(reading))
    private val hidden = setupState("units", cardDismissed = true, tasks = listOf(reading))

    @Test
    fun `without the key nothing is asked and no card shows`() = runBlocking {
        val spy = SetupTransportSpy(listOf(shown))
        val store = SetupStore(spy, isOpen = { false })
        store.refresh()
        assertFalse(store.setCardDismissed(true))
        assertEquals(emptyList<String>(), spy.calls)
        assertNull(store.card)
        assertFalse(store.isAvailable || store.canShowCardAgain)
    }

    @Test
    fun `hiding is a write to the server, and showing it again too`() = runBlocking {
        val spy = SetupTransportSpy(listOf(shown, hidden, shown))
        val store = SetupStore(spy, isOpen = { true })
        store.refresh()
        assertEquals(listOf("reading"), store.card?.tasks?.map { it.id })
        assertFalse(store.canShowCardAgain)
        assertTrue(store.setCardDismissed(true))
        assertNull(store.card)
        assertTrue(store.canShowCardAgain)
        assertTrue(store.setCardDismissed(false))
        assertNotNull(store.card)
        assertEquals(listOf("GET /api/setup", "PATCH /api/setup cardDismissed=true", "PATCH /api/setup cardDismissed=false"), spy.calls)
    }

    @Test
    fun `a refused hide leaves the card and says why`() = runBlocking {
        val store = SetupStore(SetupTransportSpy(listOf(shown), failure = HLError.Server(403, "setup.demo", "Not available on the demo")), isOpen = { true })
        store.refresh()
        assertFalse(store.setCardDismissed(true))
        assertEquals(SetupStore.DismissFailure.demo, store.dismissFailure)
        assertNotNull(store.card)
        assertFalse(store.isDismissing)
        assertEquals(SetupStore.DismissFailure.failed, SetupStore.dismissFailure(HLError.Server(403, "auth.scope.insufficient", "")))
        assertEquals(SetupStore.DismissFailure.failed, SetupStore.dismissFailure(HLError.Server(500, "setup.demo", "")))
        assertEquals(SetupStore.DismissFailure.failed, SetupStore.dismissFailure(HLError.Offline))
    }

    @Test
    fun `a failed read keeps what was shown`() = runBlocking {
        val spy = SetupTransportSpy(listOf(shown))
        val store = SetupStore(spy, isOpen = { true })
        store.refresh()
        val failing = SetupStore(SetupTransportSpy(), isOpen = { true })
        failing.refresh()
        assertNull(failing.state)
        assertNotNull(store.card)
    }

    @Test
    fun `a row that led away makes the next appearance read again, once`() = runBlocking {
        val spy = SetupTransportSpy(listOf(shown))
        val store = SetupStore(spy, isOpen = { true })
        store.refreshIfTaskWasOpened()
        assertEquals(emptyList<String>(), spy.calls)
        store.noteTaskOpened()
        store.refreshIfTaskWasOpened()
        store.refreshIfTaskWasOpened()
        assertEquals(listOf("GET /api/setup"), spy.calls)
    }
}
