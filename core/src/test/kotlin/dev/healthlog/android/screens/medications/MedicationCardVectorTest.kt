package dev.healthlog.android.screens.medications

import dev.healthlog.android.CoreVectors
import dev.healthlog.android.models.ComplianceCurrentDose
import dev.healthlog.android.models.ComplianceDisplay
import dev.healthlog.android.models.IntakeSlotAttribution
import dev.healthlog.android.models.MedicationIntake
import dev.healthlog.android.models.MedicationSupplySummary
import dev.healthlog.android.models.TimeOfDay
import dev.healthlog.android.util.hlJson
import java.time.Instant
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.long
import org.junit.Test

/** The rules of the cards and the page of a medication against the answers of the Swift code. */
class MedicationCardVectorTest {
    @Test
    fun `the next dose and how it is called`() = CoreVectors.compare("cards", "next", "name") { row ->
        val medication = row.medication()
        val now = row.instant("now")
        val dose = row.textOrNull("currentDose")?.let { hlJson.decodeFromString<ComplianceCurrentDose>(it) }
        val slot = MedicationHeroSection.nextDose(medication, dose, row.zone(), now, serverNamesDose = row.flag("names"))
        mapOf(
            "card" to MedicationCard.computeNextDose(medication, row.zone(), now),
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
        mapOf("scheduledFor" to ActiveMedicationsSection.resolveAdHocScheduledFor(row.medication(), row.instant("now"), row.zone(), slots))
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
        mapOf(
            "dispatch" to ActiveMedicationsSection.resolveDispatchDose("m1", intakes, now)?.id,
            "lastTaken" to ActiveMedicationsSection.lastTakenAt(row.medication(), intakes),
            "snoozedUntil" to ActiveMedicationsSection.snoozedUntil("m1", intakes),
            "timed" to (server != null),
            "window" to server?.status?.name,
            "settled" to MedicationDueRule.allDosesSettled("m1", intakes),
            "open" to MedicationDetailDoseActions.openDose("m1", intakes, now)?.id,
            "current" to MedicationDetailDoseActions.currentOpenDose("m1", intakes, display, now, serverNamesDose = true)?.id,
            "looks" to intakes.flatMap { dose -> listOf(true, false).map { MedicationDetailDoseActions.look(dose, now, serverState = it).phase.rawValue } },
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
