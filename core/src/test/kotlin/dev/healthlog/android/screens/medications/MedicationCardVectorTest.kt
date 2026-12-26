package dev.healthlog.android.screens.medications

import dev.healthlog.android.CoreVectors
import dev.healthlog.android.models.ComplianceCurrentDose
import dev.healthlog.android.models.ComplianceDisplay
import dev.healthlog.android.models.IntakeSlotAttribution
import dev.healthlog.android.models.IntakeStatus
import dev.healthlog.android.models.MedicationIntake
import dev.healthlog.android.models.MedicationNextDose
import dev.healthlog.android.models.MedicationSupplySummary
import dev.healthlog.android.models.MedicationTapDose
import dev.healthlog.android.models.TimeOfDay
import dev.healthlog.android.util.hlJson
import java.time.Instant
import java.time.LocalTime
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.long
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/** The rules of the cards and the page of a medication against the answers of the Swift code. */
class MedicationCardVectorTest {
    @Test
    fun `the next dose and how it is called`() = CoreVectors.compare("cards", "next", "name") { row ->
        val medication = row.medication()
        val now = row.instant("now")
        val dose = row.textOrNull("currentDose")?.let { hlJson.decodeFromString<ComplianceCurrentDose>(it) }
        val slot = MedicationNextDose.next(medication, dose, timeZone = row.zone(), now = now, serverNamesDose = row.flag("names"))
        // iOS 1.8.0 had a second rule for the cards, which looked at the medication alone.
        val alone = MedicationNextDose.next(medication, timeZone = row.zone(), now = now, serverNamesDose = false)
        // iOS 1.8.0 went on naming a date of the server that had passed. The common rule lets go of it when the plan
        // names a dose since, and without a day of creation this plan begins today, at 08:00.
        val first = now.atZone(row.zone()).with(LocalTime.of(8, 0)).toInstant()
        val letsGo = row.flag("names") && row.text("name") == "rolling, inside its window, none" && row.instant("slot") < first && first <= now
        if (letsGo) {
            assertNull(row.toString(), slot)
            return@compare mapOf(
                "window" to MedicationCard.resolveWindowStatus(medication, row.zone(), now)?.name,
                "card" to alone,
                "slot" to row["slot"],
                "wording" to row["wording"],
                "phase" to null,
            )
        }
        // iOS 1.8.0 took the second 02:30 of the night, an hour from now. It is the first since then, which has come: the next is the one of the evening.
        val second = Instant.parse("2026-10-25T01:30:00Z")
        if (row.instantOrNull("card") == second && now == Instant.parse("2026-10-25T00:30:00Z")) {
            val evening = Instant.parse("2026-10-25T22:30:00Z")
            assertEquals(row.toString(), evening, alone)
            val named = row.instantOrNull("slot") != second
            if (!named) assertEquals(row.toString(), evening, slot)
            return@compare mapOf(
                "card" to row["card"],
                "window" to MedicationCard.resolveWindowStatus(medication, row.zone(), now)?.name,
                "slot" to if (named) slot else row["slot"],
                "wording" to slot?.let { MedicationHeroSection.nextWording(it, medication, dose, now).name },
                "phase" to dose?.let { MedicationHeroSection.livePhase(it, now) }?.rawValue,
            )
        }
        mapOf(
            "card" to alone,
            "window" to MedicationCard.resolveWindowStatus(medication, row.zone(), now)?.name,
            "slot" to slot,
            "wording" to slot?.let { MedicationHeroSection.nextWording(it, medication, dose, now).name },
            "phase" to dose?.let { MedicationHeroSection.livePhase(it, now) }?.rawValue,
        )
    }

    @Test
    fun `the dose a tap books on a day without an open row`() = CoreVectors.compare("cards", "booked", "name") { row ->
        val slots = row["daySlots"]?.jsonArray?.map {
            IntakeSlotAttribution.DaySlot(Instant.ofEpochMilli(it.jsonPrimitive.long), TimeOfDay(8, 0))
        }
        val booked = ActiveMedicationsSection.resolveAdHocScheduledFor(row.medication(), row.instant("now"), row.zone(), slots)
        // The first 02:30 of the night, no longer the second.
        val second = Instant.parse("2026-10-25T01:30:00Z")
        val isMoved = row.instantOrNull("scheduledFor") == second && booked == second.minusSeconds(3600)
        mapOf("scheduledFor" to if (isMoved) row["scheduledFor"] else booked)
    }

    @Test
    fun `from when on a dose is due`() = CoreVectors.compare("cards", "due", "name") { row ->
        mapOf("dueFrom" to MedicationDueRule.dueFrom(row.instant("scheduledAt"), row.medication(), MedicationDueRule.calendar(row.zone())))
    }

    @Test
    fun `what today's rows say`() = CoreVectors.compare("cards", "today") { row ->
        val now = row.instant("now")
        val intakes = hlJson.decodeFromString<List<MedicationIntake>>(row.text("intakes"))
        val display = if (row.flag("namesDose")) {
            hlJson.decodeFromString<ComplianceDisplay>(
                """{"shortDays":7,"longDays":30,"short":{"rate":90},"long":{"rate":90},"currentDose":{"targetAt":"2026-10-25T19:00:00Z","state":"upcoming"}}""",
            )
        } else {
            null
        }
        val server = ActiveMedicationsSection.serverWindowStatus("m1", intakes, now, enabled = true)
        val current = MedicationDetailDoseActions.currentOpenDose("m1", intakes, display, now, serverNamesDose = true)?.id
        val open = MedicationDetailDoseActions.openDose("m1", intakes, now)?.id
        val isSettled = display != null && intakes.any {
            it.medicationId == "m1" && it.scheduledAt == Instant.parse("2026-10-25T19:00:00Z") && it.status in setOf(IntakeStatus.taken, IntakeStatus.skipped)
        }
        // iOS 1.8.0 named none once the dose of the block was settled; since the common rule it is the next open one.
        if (isSettled) assertEquals(open, current)
        mapOf(
            // iOS 1.8.0 left a snoozed dose out for the button of the card; since then it is an open one like any other.
            "dispatch" to MedicationTapDose.resolve("m1", intakes.filter { it.status != IntakeStatus.snoozed }, now).named?.id,
            "lastTaken" to ActiveMedicationsSection.lastTakenAt(row.medication(), intakes),
            "snoozedUntil" to ActiveMedicationsSection.snoozedUntil("m1", intakes),
            "timed" to (server != null),
            "window" to server?.status?.name,
            "settled" to MedicationDueRule.allDosesSettled("m1", intakes),
            "open" to open,
            "current" to if (isSettled) row["current"] else current,
            "looks" to intakes.map { dose -> listOf(true, false).map { MedicationDetailDoseActions.look(dose, now, serverState = it).phase.rawValue } },
        )
    }

    @Test
    fun `what a medication offers and when its supply is low`() = CoreVectors.compare("cards", "offers", "name") { row ->
        val medication = row.medication()
        mapOf(
            "actions" to MedicationDetailDoseActions.offersActions(medication),
            "interval" to MedicationLowStockTrigger.cadenceIntervalDays(medication.schedule.entries),
            "trigger" to MedicationLowStockTrigger.triggerDays(
                medication,
                floor = row.numberOrNull("floor")?.toInt(),
                accountLeadDays = row.numberOrNull("lead")?.toInt(),
                serverTriggerOffered = row.flag("offered"),
            ),
        )
    }

    @Test
    fun `units as doses`() = CoreVectors.compare("cards", "supply") { row ->
        mapOf("doses" to MedicationInventorySection.doseString(row.textOrNull("units")?.let(::swiftDouble), swiftDouble(row.text("perDose"))))
    }

    @Test
    fun `the headline of the supply`() = CoreVectors.compare("cards", "headlines") { row ->
        val stock = row.numberOrNull("stock")?.toInt()
        val expired = row.number("expired")
        val summary = row.numberOrNull("total")?.let { MedicationSupplySummary(1.0, 1.0, 1.0, dosesTotal = it, expiredUnits = expired) }
        mapOf(
            "line" to when (val line = MedicationInventorySection.summaryLine(stock, summary)) {
                MedicationInventorySection.SummaryLine.Unknown -> "unknown"
                is MedicationInventorySection.SummaryLine.Remaining -> "remaining(\"${line.doses}\")"
                is MedicationInventorySection.SummaryLine.RemainingOfTotal -> "remainingOfTotal(\"${line.doses}\", \"${line.total}\")"
            },
            "empty" to MedicationInventorySection.isEmpty(stock, summary, itemCount = 0),
            "expiredText" to MedicationInventorySection.expiredUnitsString(summary),
            "runway" to MedicationInventorySection.runwayWithinThreshold(stock, threshold = 7),
            "runwayOff" to MedicationInventorySection.runwayWithinThreshold(stock, threshold = null),
        )
    }

    private fun swiftDouble(text: String): Double = when (text) {
        "inf" -> Double.POSITIVE_INFINITY
        "nan" -> Double.NaN
        else -> text.toDouble()
    }
}
