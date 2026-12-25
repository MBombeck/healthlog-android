package dev.healthlog.android.screens.notifications

import dev.healthlog.android.models.MeasurementReminderEvent
import dev.healthlog.android.models.MeasurementReminderEventKind
import dev.healthlog.android.models.MeasurementReminderEventSource
import dev.healthlog.android.models.MeasurementReminderHistoryPage
import dev.healthlog.android.screens.notifications.VorsorgeCard.LedgerState
import dev.healthlog.android.stores.MeasurementReminderLedger
import dev.healthlog.android.util.HLError
import java.time.Instant
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** What was done with a check-up, as the server tells it. */
class VorsorgeReminderHistoryTests {
    private val day = Instant.ofEpochSecond(1_700_000_000)

    private fun event(
        id: String,
        kind: MeasurementReminderEventKind = MeasurementReminderEventKind.Satisfied,
        source: MeasurementReminderEventSource = MeasurementReminderEventSource.Known.manual,
        onTime: Boolean = true,
    ) = MeasurementReminderEvent(id = id, kind = kind, occurredAt = day, onTime = onTime, source = source, createdAt = day)

    private fun ledger(vararg events: MeasurementReminderEvent, total: Int = events.size) =
        MeasurementReminderLedger(events.toList(), MeasurementReminderHistoryPage.Meta(total = total, limit = 50, offset = 0))

    @Test
    fun `the entries are the server's, in its order and with its word on the day`() {
        val state = VorsorgeCard.ledgerState(
            ledger(
                event("e3", MeasurementReminderEventKind.Skipped, MeasurementReminderEventSource.Known.skip, onTime = false),
                event("e2", source = MeasurementReminderEventSource.Known.autoMeasurement), event("e1", onTime = false),
            ),
        ) as LedgerState.Loaded
        assertEquals(listOf("e3", "e2", "e1"), state.entries.map { it.id })
        assertEquals(listOf("skipped", "satisfied", "satisfied"), state.entries.map { it.kindKey.substringAfterLast('.') })
        assertEquals(listOf("skip", "autoMeasurement", "manual"), state.entries.map { it.sourceKey.substringAfterLast('.') })
        assertEquals(listOf("late", "onTime", "late"), state.entries.map { it.punctualityKey.substringAfterLast('.') })
        assertFalse(state.hasMore)
    }

    @Test
    fun `a word nobody knows is shown as it came, never dropped`() {
        val state = VorsorgeCard.ledgerState(
            ledger(event("e2", source = MeasurementReminderEventSource.Unknown("insurance_portal")), event("e1", MeasurementReminderEventKind.Unknown("EXPIRED"))),
        ) as LedgerState.Loaded
        assertEquals(listOf("insurance_portal", "EXPIRED"), state.entries.map { it.unknownWireValue })
    }

    @Test
    fun `not read, not offered and empty are three answers`() {
        assertEquals(LedgerState.Loading, VorsorgeCard.ledgerState(MeasurementReminderLedger()))
        assertEquals(LedgerState.Unsupported, VorsorgeCard.ledgerState(MeasurementReminderLedger(isUnsupported = true)))
        assertEquals(LedgerState.Empty, VorsorgeCard.ledgerState(ledger()))
        assertEquals("read again it stays empty", LedgerState.Empty, VorsorgeCard.ledgerState(ledger().copy(isLoading = true)))
    }

    @Test
    fun `a page that failed keeps what is there and offers the rest`() {
        val state = VorsorgeCard.ledgerState(ledger(event("e1"), total = 5).copy(error = HLError.Offline)) as LedgerState.Failed
        assertTrue(state.entries.size == 1 && state.hasMore)
    }

    @Test
    fun `put off is a time that lies ahead`() {
        assertTrue(VorsorgeCard.isSnoozed(reminder(snoozedUntil = day.plusSeconds(60)), day))
        assertFalse(VorsorgeCard.isSnoozed(reminder(snoozedUntil = day.minusSeconds(60)), day) || VorsorgeCard.isSnoozed(reminder(), day))
    }

    @Test
    fun `skipped is skipped after it was last done`() {
        val later = day.plusSeconds(60)
        assertTrue(VorsorgeCard.hasSkippedCurrentCycle(reminder(lastSatisfiedAt = day, lastSkippedAt = later)))
        assertTrue(VorsorgeCard.hasSkippedCurrentCycle(reminder(lastSkippedAt = day)))
        assertFalse(VorsorgeCard.hasSkippedCurrentCycle(reminder(lastSatisfiedAt = later, lastSkippedAt = day)))
        assertFalse(VorsorgeCard.hasSkippedCurrentCycle(reminder(lastSatisfiedAt = later)))
    }
}
