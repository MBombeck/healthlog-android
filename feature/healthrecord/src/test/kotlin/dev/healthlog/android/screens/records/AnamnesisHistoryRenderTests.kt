package dev.healthlog.android.screens.records

import dev.healthlog.android.models.AnamnesisCopy
import dev.healthlog.android.models.AnamnesisFactKind
import dev.healthlog.android.models.AnamnesisFactProvenance
import dev.healthlog.android.models.AnamnesisFactRevision
import dev.healthlog.android.models.AnamnesisFactValue
import dev.healthlog.android.screens.HealthRecordTest
import dev.healthlog.android.screens.settings.sub.AnamnesisHistoryRow
import java.time.Instant
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** `AnamnesisHistoryRenderTests.swift`: the earlier answers to one question. */
class AnamnesisHistoryRenderTests : HealthRecordTest() {
    private fun revision(
        id: String,
        kind: AnamnesisFactKind,
        value: AnamnesisFactValue?,
        from: Long,
        until: Long? = null,
        provenance: AnamnesisFactProvenance = AnamnesisFactProvenance.userReported,
        supersededBy: String? = null,
    ) = AnamnesisFactRevision(
        id = id, kind = kind, value = value, unreadable = value == null, validFrom = Instant.ofEpochSecond(from), validUntil = until?.let(Instant::ofEpochSecond),
        provenance = provenance, supersededByRevisionId = supersededBy, createdAt = Instant.ofEpochSecond(from),
    )

    private val history = listOf(
        revision("rev-1", AnamnesisFactKind.smokingStatus, AnamnesisFactValue.current, from = 1_700_000_000, until = 1_705_000_000, supersededBy = "rev-2"),
        revision("rev-2", AnamnesisFactKind.smokingStatus, AnamnesisFactValue.former, from = 1_705_000_000, provenance = AnamnesisFactProvenance.userCorrection),
        revision("rev-alc", AnamnesisFactKind.alcoholPattern, AnamnesisFactValue.declaredNone, from = 1_706_000_000),
    )
    private val smoking = AnamnesisHistoryRow.rows(AnamnesisFactKind.smokingStatus, from = history)

    @Test
    fun `the lines are those of the iPhone, the newest first and of this question only`() {
        val expected = listOf(
            AnamnesisHistoryRow(
                id = "rev-2", labelKey = "anamnesis.value.SMOKING_STATUS.FORMER", provenanceKey = "anamnesis.provenance.userCorrection",
                validFrom = Instant.ofEpochSecond(1_705_000_000), validUntil = null, isCurrent = true, isCorrection = true,
            ),
            AnamnesisHistoryRow(
                id = "rev-1", labelKey = "anamnesis.value.SMOKING_STATUS.CURRENT", provenanceKey = "anamnesis.provenance.userReported",
                validFrom = Instant.ofEpochSecond(1_700_000_000), validUntil = Instant.ofEpochSecond(1_705_000_000), isCurrent = false, isCorrection = false,
            ),
        )
        assertEquals(expected, smoking)
    }

    @Test
    fun `an answer nobody can read stands there and says so`() {
        val row = AnamnesisHistoryRow.rows(AnamnesisFactKind.alcoholPattern, listOf(revision("rev-x", AnamnesisFactKind.alcoholPattern, null, from = 1_700_000_000))).single()
        assertEquals(AnamnesisCopy.unreadable, row.labelKey)
    }

    @Test
    fun `none is worded by its question`() {
        val labels = listOf(AnamnesisFactKind.alcoholPattern, AnamnesisFactKind.shiftSchedule).map {
            AnamnesisHistoryRow.rows(it, listOf(revision("a", it, AnamnesisFactValue.declaredNone, from = 1))).single().labelKey
        }
        assertEquals(listOf("anamnesis.value.ALCOHOL_PATTERN.NONE", "anamnesis.value.SHIFT_SCHEDULE.NONE"), labels)
    }

    @Test
    fun `without a history there are no lines`() {
        assertEquals(emptyList<Any>(), AnamnesisHistoryRow.rows(AnamnesisFactKind.shiftSchedule, from = history))
        assertEquals(emptyList<Any>(), AnamnesisHistoryRow.rows(AnamnesisFactKind.smokingStatus, from = emptyList()))
    }

    @Test
    fun `an answer that holds reads differently from one that ended`() {
        val (open, closed) = smoking.map { it.validityText }
        assertNotEquals(open, closed)
        for (text in listOf(open, closed)) assertTrue(text, text.isNotEmpty() && !text.startsWith("anamnesis."))
    }
}
