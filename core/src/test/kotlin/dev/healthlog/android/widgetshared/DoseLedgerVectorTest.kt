package dev.healthlog.android.widgetshared

import dev.healthlog.android.CoreVectors
import dev.healthlog.android.CoreVectors.compare
import dev.healthlog.android.models.IntakeFormWrite
import dev.healthlog.android.models.IntakeSlotAttribution
import dev.healthlog.android.models.TimeOfDay
import dev.healthlog.android.repositories.BulkAheadSlotPolicy
import dev.healthlog.android.repositories.DoseTakeRule
import dev.healthlog.android.util.Calendar
import dev.healthlog.android.util.fromRawValue
import dev.healthlog.android.util.timeIntervalSince
import kotlin.math.abs
import java.time.Instant
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

/** Which dose an intake belongs to, and what the ledger makes of writes, pushes and lists, against the iOS code. */
class DoseLedgerVectorTest {
    @get:Rule
    val folder = TemporaryFolder()

    @Test
    fun `the slot of an intake`() = compare("slots", "attributions") { row ->
        val takenAt = row.instant("takenAt")
        val found = IntakeSlotAttribution.resolve(
            takenAt = takenAt,
            times = row.list("times").mapNotNull { TimeOfDay.parse(it.jsonPrimitive.content) },
            skipped = row.flag("skipped"),
            countNear = row.flag("countNear"),
            calendar = Calendar(row.zone()),
        )
        val write = IntakeFormWrite(
            attribution = found, takenAt = takenAt, skipped = row.flag("skipped"), dose = " 2 mg", configuredDose = "2 mg ",
        )
        // iOS 1.8.0 took the nearest dose, up to four hours off. Since then an open one of the past goes first, however late,
        // and six hours are the limit ahead, see MedicationTapDoseTests.
        val calendar = Calendar(row.zone())
        val nearest = row.list("times").mapNotNull { TimeOfDay.parse(it.jsonPrimitive.content) }
            .map { IntakeSlotAttribution.slotInstant(on = takenAt, at = it, calendar = calendar) }.minByOrNull { abs(it.timeIntervalSince(takenAt)) }
        val meant = when (found) {
            is IntakeSlotAttribution.Skip -> found.slot
            else -> found.countedSlot ?: found.nearSlot
        }
        if (meant != null && (meant.instant != nearest || (!row.flag("skipped") && meant.gapMinutes > 240))) {
            assertTrue(meant.instant <= takenAt || meant.gapMinutes <= IntakeSlotAttribution.nearSlotCeilingMinutes)
            return@compare listOf("counted", "near", "gap", "scheduledFor", "forceSlotInstant", "extraDose").associateWith { row[it] }
        }
        mapOf(
            "counted" to found.countedSlot?.instant,
            "near" to found.nearSlot?.instant,
            "gap" to (found.countedSlot ?: found.nearSlot)?.gapMinutes,
            "scheduledFor" to found.scheduledFor,
            "forceSlotInstant" to found.forceSlotInstant,
            "extraDose" to write.extraDose,
        )
    }

    @Test
    fun `how a take names its slot`() = compare("slots", "rules") { row ->
        val slot = row.instant("slot")
        val takenAt = row.instant("takenAt")
        val fields = DoseTakeRule.singleRouteFields(
            scheduledFor = slot, forceSlotInstant = null, takenAt = takenAt, skipped = row.flag("skipped"), extraDose = row.flag("extra"),
        )
        mapOf(
            "binding" to DoseTakeRule.binding(slot = slot, takenAt = takenAt).name,
            "scheduledFor" to fields.scheduledFor,
            "forceSlotInstant" to fields.forceSlotInstant,
            "extraDose" to fields.extraDose,
            "bulk" to when (val route = BulkAheadSlotPolicy.current.route(slot = slot, takenAt = takenAt, callerPin = null)) {
                is BulkAheadSlotPolicy.Route.Bulk -> if (route.pin == null) "bulk" else "pinned"
                is BulkAheadSlotPolicy.Route.SingleRouteExtraDose -> "single"
            },
        )
    }

    @Test
    fun `random writes, pushes and lists`() {
        val differences = CoreVectors.rows("ledger", "scripts").flatMap { script ->
            val ledger = ResolvedDoseLedger(folder.newFolder().resolve("resolved.json"))
            script.rows("steps").flatMap { step ->
                val now = step.instant("now")
                val medicationId = step.text("medicationId")
                val slotAt = step.instant("slotAt")
                var leavesOpen: Boolean? = null
                val answer: Any? = when (val op = step.text("op")) {
                    "record" -> {
                        val own = step.flag("own")
                        val dose = ResolvedDose(
                            medicationId = medicationId,
                            slotAt = slotAt,
                            recordedAt = now,
                            intakeId = step.text("intakeId"),
                            outcome = MedicationIntakeOutcome.entries.fromRawValue(step.text("outcome")),
                            origin = if (own) ResolvedDose.ownWriteOrigin else null,
                            writeKey = step.textOrNull("writeKey"),
                            awaitsUpload = if (own) true else null,
                            asOfMs = step.instantOrNull("asOf")?.toEpochMilli(),
                        )
                        val outcome = ledger.record(dose, now = now)
                        leavesOpen = outcome.leavesSlotOpen(dose)
                        when (outcome) {
                            is ResolvedDoseLedger.RecordOutcome.Recorded -> "recorded"
                            is ResolvedDoseLedger.RecordOutcome.KnownToList -> "knownToList"
                            is ResolvedDoseLedger.RecordOutcome.Superseded -> "superseded ${outcome.by.intakeId}"
                        }
                    }
                    "settle" -> ledger.settleOwnWrite(writeKey = step.text("writeKey"), landed = step.flag("landed"), now = now)
                    "prune" -> ledger.prune(recordedBefore = step.instant("before"), listAsOf = step.instantOrNull("listAsOf"))
                    "forget" -> null.also { ledger.forgetSlot(medicationId = medicationId, slotAt = slotAt) }
                    "removeOwn" -> null.also { ledger.removeOwnWrites(medicationId = medicationId, slotAt = slotAt) }
                    else -> error(op)
                }
                CoreVectors.differences(
                    step,
                    mapOf(
                        "answer" to answer,
                        "leavesOpen" to leavesOpen,
                        "read" to ledger.read().map { it.intakeId },
                        "reopenings" to ledger.reopenings().map { it.intakeId },
                        "stands" to ledger.listAsOf,
                        "contains" to ledger.contains(
                            medicationId = medicationId,
                            slotAt = slotAt,
                            recordedAfter = now.minusSeconds(60),
                            listAsOf = ledger.listAsOf,
                        ),
                    ),
                ) + step.unused.map { "$it is compared with nothing in $step" }
            }
        }
        assertEquals("", differences.take(8).joinToString("\n"))
    }

    @Test
    fun `the push of a recorded dose`() = compare("ledger", "pushes") { row ->
        val push = row["push"]!!.jsonObject.mapValues { it.value.jsonPrimitive.content }
        val dose = MedicationIntakeRecordedPush.parse(userInfo = push)
        mapOf(
            "slotAt" to dose?.slotAt,
            "takenAt" to dose?.takenAt,
            "source" to dose?.source,
            "outcome" to dose?.outcome?.rawValue,
            "asOf" to dose?.asOf,
            "intakeId" to dose?.intakeId,
        )
    }

    /** Without a catalogue Swift answers with its English default and Kotlin with the key, whose end says the same. */
    @Test
    fun `glyph and tone`() = compare("windows", "looks") { row ->
        val late = row.flag("late")
        val look = MedicationDoseLook.of(wire = row.text("wire"), takenLate = late, lateInWindow = late)
        mapOf(
            "phase" to look?.phase?.rawValue,
            "glyph" to look?.glyph?.systemName,
            "tone" to look?.tone?.rawValue,
            "title" to look?.title?.removePrefix("med.dose.state.")?.replace('_', ' ')?.replaceFirstChar { it.uppercase() },
            "open" to look?.phase?.isOpen,
        )
    }

    /** Read back from the file, a dose noted a moment after a list still counts as newer. */
    @Test
    fun `a dose taken in the same second as the list was read stays taken`() {
        val list = Instant.parse("2026-12-24T07:00:05.200Z")
        val file = folder.root.resolve("same-second.json")
        ResolvedDoseLedger(file).record(ResolvedDose(medicationId = "med-1", slotAt = Instant.parse("2026-12-24T07:00:00Z"), recordedAt = list.plusMillis(300)), now = list.plusMillis(300))
        val stored = ResolvedDoseLedger(file).read().single()
        assertEquals(true, stored.isNewer(than = list, listAsOf = null))
        assertEquals(false, stored.isNewer(than = list.plusMillis(400), listAsOf = null))
    }
}
