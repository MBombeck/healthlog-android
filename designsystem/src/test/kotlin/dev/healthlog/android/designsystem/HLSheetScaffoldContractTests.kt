package dev.healthlog.android.designsystem

import androidx.compose.ui.unit.dp
import dev.healthlog.android.testing.MainDispatcherRule
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.async
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class HLSheetScaffoldContractTests {
    @get:Rule
    val main = MainDispatcherRule()

    @Test
    fun `each action names its kind`() {
        assertEquals(HLSheetActionKind.closeOnly, HLSheetAction.none.kind)
        assertEquals(HLSheetActionKind.save, HLSheetAction.save { true }.kind)
        assertEquals(HLSheetActionKind.add, HLSheetAction.add { true }.kind)
        assertEquals(HLSheetActionKind.done, HLSheetAction.done().kind)
        assertEquals(HLSheetActionKind.confirm, HLSheetAction.confirm("Send") { true }.kind)
        assertFalse(HLSheetAction.save(isEnabled = false) { true }.isEnabled)
        assertTrue(HLSheetAction.none.isEnabled)
    }

    @Test
    fun `every sheet leaves through the cross, only a form has a check mark`() {
        assertTrue(HLSheetActionKind.entries.all(HLSheetBar::showsClose))
        assertEquals(
            listOf(HLSheetActionKind.save, HLSheetActionKind.add, HLSheetActionKind.confirm),
            HLSheetActionKind.entries.filter(HLSheetBar::showsConfirm),
        )
    }

    @Test
    fun `the buttons are spoken with the word of their kind`() {
        assertEquals(HLControlWord.cancel, HLSheetBar.closeWord(HLSheetActionKind.save))
        assertEquals(HLControlWord.cancel, HLSheetBar.closeWord(HLSheetActionKind.confirm))
        assertEquals(HLControlWord.close, HLSheetBar.closeWord(HLSheetActionKind.closeOnly))
        assertEquals(HLControlWord.close, HLSheetBar.closeWord(HLSheetActionKind.done))
        assertEquals(HLControlWord.save, HLSheetBar.confirmWord(HLSheetActionKind.save))
        assertEquals(HLControlWord.add, HLSheetBar.confirmWord(HLSheetActionKind.add))
        assertEquals(null, HLSheetBar.confirmWord(HLSheetActionKind.confirm))
    }

    @Test
    fun `the result of the action decides whether the sheet may close`() = runTest(main.dispatcher) {
        val runner = HLSheetActionRunner()
        var runs = 0
        assertTrue(runner.run(HLSheetAction.save { true }))
        assertFalse(runner.run(HLSheetAction.save { false }))
        assertFalse(runner.run(HLSheetAction.add(isEnabled = false) { runs += 1; true }))
        assertEquals(0, runs)
        assertTrue(runner.run(HLSheetAction.done { runs += 1 }))
        assertEquals(1, runs)
        assertFalse(runner.isRunning)
    }

    @Test
    fun `a second tap during a save does not save twice`() = runTest(main.dispatcher) {
        val runner = HLSheetActionRunner()
        val gate = CompletableDeferred<Unit>()
        var runs = 0
        val action = HLSheetAction.save {
            runs += 1
            gate.await()
            true
        }
        val first = async { runner.run(action) }
        runCurrent()
        assertTrue(runner.isRunning)
        assertFalse(runner.run(action))
        gate.complete(Unit)
        assertTrue(first.await())
        assertFalse(runner.isRunning)
        assertEquals(1, runs)
    }

    @Test
    fun `a close is reported once and never after a confirm`() {
        var closes = 0
        val exit = HLSheetExit()
        exit.closed { closes += 1 }
        exit.closed { closes += 1 }
        assertEquals(1, closes)
        val confirmed = HLSheetExit()
        confirmed.confirmed()
        confirmed.closed { closes += 1 }
        assertEquals(1, closes)
        val silent = HLSheetExit()
        silent.closed(null)
        silent.closed { closes += 1 }
        assertEquals(1, closes)
    }

    @Test
    fun `the sizes and their detents`() {
        assertEquals(listOf(PresentationDetent.Medium, PresentationDetent.Large), HLSheetSize.Standard.detents)
        assertEquals(listOf(PresentationDetent.Medium), HLSheetSize.Compact.detents)
        assertEquals(listOf(PresentationDetent.Large), HLSheetSize.Form.detents)
        assertEquals(listOf(PresentationDetent.Height(312.dp)), HLSheetSize.Fitted(312.dp).detents)
    }

    @Test
    fun `running work holds the sheet, unsaved input asks`() {
        assertEquals(HLSheetBar.CloseStep.locked, HLSheetBar.closeStep(isDirty = true, isBusy = true))
        assertEquals(HLSheetBar.CloseStep.locked, HLSheetBar.closeStep(isDirty = false, isBusy = true))
        assertEquals(HLSheetBar.CloseStep.asksFirst, HLSheetBar.closeStep(isDirty = true, isBusy = false))
        assertEquals(HLSheetBar.CloseStep.leaves, HLSheetBar.closeStep(isDirty = false, isBusy = false))
        assertFalse(HLDiscardGuard.closesForDeepLink(isDirty = false, isSaving = true))
        assertTrue(HLDiscardGuard.closesForDeepLink(isDirty = false, isSaving = false))
    }
}
