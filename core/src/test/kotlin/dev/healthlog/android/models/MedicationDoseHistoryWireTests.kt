package dev.healthlog.android.models

import dev.healthlog.android.screens.medications.MedicationHeroSection
import dev.healthlog.android.util.hlJson
import java.time.Instant
import kotlinx.serialization.json.jsonObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Transferred from HealthLogTests/Models/MedicationDoseHistoryWireTests.swift. */
class MedicationDoseHistoryWireTests {
    @Test
    fun `the last moment of a dose is read where it can be, and the row stays`() {
        fun row(field: String) = hlJson.decodeFromString<MedicationDoseHistoryRow>("""{"kind":"slot","at":"2026-06-01T06:00:00.000Z","status":"missed"$field}""")
        assertEquals(Instant.parse("2026-06-01T10:00:00Z"), row(""","missedAfter":"2026-06-01T10:00:00.000Z"""").missedAfter)
        for (field in listOf("", ""","missedAfter":null""", ""","missedAfter":"soon"""", ""","missedAfter":7""", ""","missedAfter":{"at":1}""")) assertNull(field, row(field).missedAfter)
    }

    @Test
    fun decodesFullShape() {
        val envelope = hlJson.decodeFromString<MedicationDoseHistoryEnvelope>(
            """
            {
                "from": "2026-03-01T00:00:00.000Z",
                "to": "2026-06-01T12:00:00.000Z",
                "family": "daily",
                "hasExpectedSlots": true,
                "rows": [
                    {"kind": "slot", "at": "2026-06-01T06:00:00.000Z", "timeOfDay": "08:00", "status": "upcoming", "intake": null},
                    {
                        "kind": "slot", "at": "2026-05-31T06:00:00.000Z", "timeOfDay": "08:00", "status": "taken_on_time",
                        "intake": {
                            "id": "evt-1", "scheduledFor": "2026-05-31T06:00:00.000Z", "takenAt": "2026-05-31T06:10:00.000Z",
                            "skipped": false, "autoMissed": false
                        }
                    },
                    {
                        "kind": "slot", "at": "2026-05-30T06:00:00.000Z", "timeOfDay": "08:00", "status": "taken_late", "pinned": true,
                        "intake": {
                            "id": "evt-2", "scheduledFor": "2026-05-30T06:00:00.000Z", "takenAt": "2026-05-30T11:00:00.000Z",
                            "skipped": false, "autoMissed": false
                        }
                    },
                    {"kind": "slot", "at": "2026-05-29T06:00:00.000Z", "timeOfDay": "08:00", "status": "missed", "intake": null},
                    {
                        "kind": "ad_hoc", "at": "2026-05-28T15:30:00.000Z", "timeOfDay": null, "status": "ad_hoc",
                        "nearestSlot": {"at": "2026-05-28T06:00:00.000Z", "timeOfDay": "08:00", "filled": false},
                        "intake": {
                            "id": "evt-3", "scheduledFor": "2026-05-28T15:30:00.000Z", "takenAt": "2026-05-28T15:30:00.000Z",
                            "skipped": false, "autoMissed": false
                        }
                    }
                ]
            }
            """,
        )
        assertEquals("daily", envelope.family)
        assertEquals(true, envelope.hasExpectedSlots)
        assertEquals(5, envelope.rows.size)
        assertEquals(MedicationDoseHistoryStatus.upcoming, envelope.rows[0].status)
        assertNull(envelope.rows[0].intake)
        assertEquals(MedicationDoseHistoryStatus.takenOnTime, envelope.rows[1].status)
        assertEquals("evt-1", envelope.rows[1].intake?.id)
        assertEquals("08:00", envelope.rows[1].timeOfDay)
        assertEquals(MedicationDoseHistoryStatus.takenLate, envelope.rows[2].status)
        assertEquals(true, envelope.rows[2].pinned)
        assertEquals(MedicationDoseHistoryStatus.missed, envelope.rows[3].status)
        assertNull(envelope.rows[3].intake)
        val adHoc = envelope.rows[4]
        assertTrue(adHoc.isAdHoc)
        assertEquals(MedicationDoseHistoryStatus.adHoc, adHoc.status)
        assertNull(adHoc.timeOfDay)
        assertEquals("08:00", adHoc.nearestSlot?.timeOfDay)
        assertEquals(false, adHoc.nearestSlot?.filled)
        assertEquals(Instant.ofEpochSecond(1_779_948_000), adHoc.nearestSlot?.at)
    }

    @Test
    fun decodesOlderMinimalShape() {
        val envelope = hlJson.decodeFromString<MedicationDoseHistoryEnvelope>(
            """
            {
                "from": "2026-03-01T00:00:00.000Z", "to": "2026-06-01T12:00:00.000Z", "family": "daily", "hasExpectedSlots": true,
                "rows": [{
                    "kind": "slot", "at": "2026-05-31T06:00:00.000Z", "timeOfDay": "08:00", "status": "skipped",
                    "intake": {
                        "id": "evt-1", "scheduledFor": "2026-05-31T06:00:00.000Z", "takenAt": null, "skipped": true, "autoMissed": false
                    }
                }]
            }
            """,
        )
        assertEquals(1, envelope.rows.size)
        assertEquals(MedicationDoseHistoryStatus.skipped, envelope.rows[0].status)
        assertNull(envelope.rows[0].pinned)
        assertNull(envelope.rows[0].nearestSlot)
        assertNull(envelope.rows[0].intake?.takenAt)
        assertEquals(true, envelope.rows[0].intake?.skipped)
    }

    @Test
    fun tolerantUnknownStatus() {
        val envelope = hlJson.decodeFromString<MedicationDoseHistoryEnvelope>(
            """
            {
                "from": "2026-03-01T00:00:00.000Z", "to": "2026-06-01T12:00:00.000Z",
                "rows": [{
                    "kind": "slot", "at": "2026-05-31T06:00:00.000Z", "timeOfDay": "08:00", "status": "taken_with_food", "intake": null
                }]
            }
            """,
        )
        assertNull(envelope.rows[0].status)
        assertEquals("taken_with_food", envelope.rows[0].statusRaw)
        assertNull(envelope.family)
        assertNull(envelope.hasExpectedSlots)
    }

    /** A server before 1.51 says `ad_hoc` for each of them. */
    @Test
    fun `an entry on no slot without a take is no extra dose`() {
        fun row(status: String, intake: String) = hlJson.decodeFromString<MedicationDoseHistoryRow>(
            """{"kind":"ad_hoc","at":"2026-06-01T06:00:00.000Z","status":"$status","intake":{"id":"e","scheduledFor":"2026-06-01T06:00:00.000Z",$intake}}""",
        )
        val taken = "2026-06-01T06:05:00.000Z"
        assertEquals(MedicationDoseHistoryStatus.adHoc, row("ad_hoc", """"takenAt":"$taken","skipped":false""").status)
        for (status in listOf("ad_hoc", "skipped")) {
            val skipped = row(status, """"takenAt":null,"skipped":true""")
            assertEquals(MedicationDoseHistoryStatus.skipped, skipped.status)
            assertNull(MedicationHeroSection.latestTake(listOf(skipped), emptyList()))
        }
        for (status in listOf("ad_hoc", "missed")) {
            assertEquals(MedicationDoseHistoryStatus.missed, row(status, """"takenAt":null,"skipped":false,"autoMissed":true""").status)
        }
    }

    @Test
    fun rowIdentity() {
        val anchor = Instant.ofEpochSecond(1_780_000_000)
        val withIntake = MedicationDoseHistoryRow(
            kind = "slot", at = anchor, timeOfDay = "08:00", statusRaw = "taken_on_time",
            intake = MedicationDoseHistoryRow.Intake(id = "evt-9", scheduledFor = anchor, takenAt = anchor, skipped = false),
        )
        val pureMiss = MedicationDoseHistoryRow(kind = "slot", at = anchor, timeOfDay = "08:00", statusRaw = "missed")
        assertEquals("evt-9", withIntake.id)
        assertEquals("slot-1780000000.0-08:00", pureMiss.id)
    }

    /** Swift leaves nil out when it writes. A null would clear the field on the server. */
    @Test
    fun `absent values are not written`() {
        val row = MedicationDoseHistoryRow(kind = "slot", at = Instant.ofEpochMilli(1_780_000_000_250), statusRaw = "missed")
        val written = hlJson.encodeToJsonElement(MedicationDoseHistoryRow.serializer(), row).jsonObject
        assertEquals(setOf("kind", "at", "status"), written.keys)
        assertEquals("\"2026-05-28T20:26:40Z\"", written["at"].toString())
    }
}
