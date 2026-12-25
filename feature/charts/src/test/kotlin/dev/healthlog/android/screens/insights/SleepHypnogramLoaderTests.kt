package dev.healthlog.android.screens.insights

import dev.healthlog.android.models.SleepNightDTO
import dev.healthlog.android.models.SleepStage
import dev.healthlog.android.screens.insights.SleepNightFixture.segment
import dev.healthlog.android.screens.insights.SleepNightFixture.session
import dev.healthlog.android.screens.insights.sub.SleepHypnogramLoader
import dev.healthlog.android.screens.insights.sub.SleepNightSource
import dev.healthlog.android.util.HLError
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** A night somebody has already left is never shown under the date of the next one. */
@OptIn(ExperimentalCoroutinesApi::class)
class SleepHypnogramLoaderTests {
    private val first = SleepNightDTO(main = session(segment(SleepStage.core, 0, 90)), naps = emptyList())
    private val second = SleepNightDTO(main = session(segment(SleepStage.deep, 0, 60)), naps = emptyList())

    /** The answers come when the test gives them. */
    private val answers = mapOf("2026-11-01" to CompletableDeferred<SleepNightDTO>(), "2026-11-02" to CompletableDeferred())
    private val source = SleepNightSource(cached = { null }, fresh = { answers.getValue(checkNotNull(it)).await() })
    private val loader = SleepHypnogramLoader()

    @Test
    fun `the earlier night answers late and changes nothing`() = runTest {
        launch { loader.load("2026-11-01", source) }
        runCurrent()
        launch { loader.load("2026-11-02", source) }
        answers.getValue("2026-11-02").complete(second)
        runCurrent()
        assertEquals(second, loader.night)
        answers.getValue("2026-11-01").complete(first)
        runCurrent()
        assertEquals(second, loader.night)
        assertFalse(loader.isLoading || loader.loadError)
    }

    @Test
    fun `the earlier night fails late, and the later one goes on loading`() = runTest {
        launch { loader.load("2026-11-01", source) }
        runCurrent()
        launch { loader.load("2026-11-02", source) }
        runCurrent()
        answers.getValue("2026-11-01").completeExceptionally(HLError.Network(HLError.Underlying.Timeout))
        runCurrent()
        assertFalse(loader.loadError)
        assertTrue(loader.isLoading)
        answers.getValue("2026-11-02").complete(second)
        runCurrent()
        assertEquals(second, loader.night)
        assertFalse(loader.isLoading)
    }

    @Test
    fun `a load that was given up shows no night`() = runTest {
        val load = launch { loader.load("2026-11-01", source) }
        runCurrent()
        load.cancel()
        answers.getValue("2026-11-01").complete(first)
        runCurrent()
        assertNull(loader.night)
    }

    @Test
    fun `without a stored night a failure says so, with one it stays`() = runTest {
        val failing = SleepNightSource(cached = { if (it == null) first else null }, fresh = { throw HLError.Network(HLError.Underlying.Timeout) })
        loader.load("2026-11-01", failing)
        assertTrue(loader.loadError)
        loader.load(null, failing)
        assertEquals(first, loader.night)
        assertFalse(loader.loadError || loader.isLoading)
    }
}
