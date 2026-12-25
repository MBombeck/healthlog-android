package dev.healthlog.android.stores

import dev.healthlog.android.models.IntakeStatus
import dev.healthlog.android.models.MedicationIntake
import dev.healthlog.android.repositories.MedicationAlreadyTaken
import dev.healthlog.android.repositories.ReminderIntakeReceipt
import dev.healthlog.android.util.HLError
import dev.healthlog.android.widgetshared.ExternalTakeLog
import dev.healthlog.android.widgetshared.ExternalTakeLog.Binding
import java.time.Instant
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

/** One tap in the shade can be taken back, and only by whoever made it. */
class ExternalTakeUndoTest {
    @get:Rule
    val folder = TemporaryFolder()

    private val now: Instant = Instant.parse("2026-12-23T08:10:00Z")
    private val eight: Instant = Instant.parse("2026-12-23T08:00:00Z")
    private lateinit var log: ExternalTakeLog

    @Before
    fun open() {
        log = ExternalTakeLog(folder.root.resolve(ExternalTakeLog.filename))
    }

    private fun intake(id: String, key: String? = null, status: IntakeStatus = IntakeStatus.taken, takenAt: Instant = eight) =
        MedicationIntake(id = id, medicationId = "med-1", scheduledAt = eight, takenAt = takenAt, status = status, idempotencyKey = key)

    private fun note(row: String?, key: String?, at: Instant = now) = log.record("med-1", eight, ExternalTakeLog.Source.notification, Binding(row, key), takenAt = eight, now = at)

    @Test
    fun `offered once, the newest first, and nothing after half an hour`() {
        log.record("med-1", eight, ExternalTakeLog.Source.notification, Binding("row-1", "key-1"), takenAt = eight, now = now.minusSeconds(60))
        log.record("med-2", eight, ExternalTakeLog.Source.alarm, Binding("row-2", "key-2"), takenAt = eight, now = now)
        assertEquals("row-2", log.takeOffer(now)?.rowID)
        assertNull("the older one goes with it", log.takeOffer(now))
        note("row-3", "key-3", at = now.minusSeconds(1801))
        assertNull(log.takeOffer(now))
    }

    @Test
    fun `a dose whose row is not in the list yet waits for the next time`() {
        note("row-1", "key-1")
        assertNull(log.takeOffer(now, isUndoable = { false }))
        assertEquals("row-1", log.takeOffer(now)?.rowID)
    }

    @Test
    fun `only the row this device wrote`() {
        val mine = ExternalTakeLog.Entry("med-1", eight, ExternalTakeLog.Source.notification, now, rowID = "row-1", idempotencyKey = "key-1", takenAt = eight)
        assertEquals("row-1", MedicationsStore.intakeToUndo(mine, listOf(intake("row-0"), intake("row-1")))?.id)
        assertNull("the pill box took the same slot", MedicationsStore.intakeToUndo(mine, listOf(intake("row-0", key = "key-0"))))
        val waited = mine.copy(rowID = null)
        assertEquals("row-9", MedicationsStore.intakeToUndo(waited, listOf(intake("row-8"), intake("row-9", key = "key-1")))?.id)
        assertNull("corrected since", MedicationsStore.intakeToUndo(mine, listOf(intake("row-1", takenAt = now))))
        assertNull("the row of another key", MedicationsStore.intakeToUndo(mine, listOf(intake("row-1", key = "key-0"))))
        assertNull("an entry that does not say what was sent", MedicationsStore.intakeToUndo(mine.copy(takenAt = null), listOf(intake("row-1"))))
        assertNull("open again already", MedicationsStore.intakeToUndo(mine, listOf(intake("row-1", status = IntakeStatus.pending))))
    }

    @Test
    fun `what was not written is not offered`() {
        assertNull(Binding.forCommit(MedicationAlreadyTaken(takenAt = eight, source = "WEB"), receipt = null, idempotencyKey = "key-1"))
        assertNull(Binding.forCommit(HLError.Server(422, "x", "refused"), receipt = null, idempotencyKey = "key-1"))
        assertEquals(Binding(null, "key-1"), Binding.forCommit(HLError.Offline, receipt = null, idempotencyKey = "key-1"))
        assertEquals(Binding("row-1", "key-1", syncVersion = 1), Binding.forCommit(null, ReminderIntakeReceipt(rowID = "row-1", syncVersion = 1), idempotencyKey = "key-1"))
        note(null, null)
        assertEquals(emptyList<ExternalTakeLog.Entry>(), log.read())
    }
}
