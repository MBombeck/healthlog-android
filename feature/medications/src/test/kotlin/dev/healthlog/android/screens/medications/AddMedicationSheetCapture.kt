package dev.healthlog.android.screens.medications

import androidx.compose.runtime.remember
import androidx.compose.ui.test.junit4.ComposeContentTestRule
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.onAllNodesWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import dev.healthlog.android.designsystem.Sheet
import dev.healthlog.android.models.ServerFeatureMirror
import dev.healthlog.android.models.ServerFeatures
import dev.healthlog.android.models.TimeOfDay
import dev.healthlog.android.testing.capture.CaptureVariant
import dev.healthlog.android.testing.capture.ScreenCapture
import dev.healthlog.android.util.localized
import java.time.Instant
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Test

/** The form for a new medication in every rhythm, `16-meds-add` and `16-meds-add-advanced` of the iOS sweep and the states it does not walk. */
class AddMedicationSheetCapture(variant: CaptureVariant) : ScreenCapture(variant) {
    /** The server of the iOS sweep knows medications that are kept as a record. */
    @Before
    fun serverKnowsRecords() = ServerFeatureMirror.shared.store(ServerFeatures(trackIntake = true))

    @After
    fun forget() = ServerFeatureMirror.shared.store(null)

    private fun form(name: String, before: ComposeContentTestRule.() -> Unit = {}, prepare: AddMedicationSheetState.() -> Unit = {}) {
        val screen = capture(name, before = before) {
            val store = remember { FormServer().store() }
            val state = remember {
                AddMedicationSheetState().apply {
                    onAppear()
                    prepare()
                }
            }
            Sheet(true, {}) { AddMedicationSheet({}, store, state) }
        }
        assertEquals("the sheet is there", 1, screen.elements.count { it.id == "hl.sheet.confirm" })
    }

    private fun kind(kind: CadenceKind, prepare: AddMedicationSheetState.() -> Unit = {}) = form("16-meds-add-${kind.rawValue}") {
        name = "Ozempic"
        dose = "1.0 mg"
        onCadenceKind(kind)
        prepare()
    }

    @Test fun add() = form("16-meds-add")

    @Test fun addEnd() = form("16-meds-add-end", before = { onNodeWithTag("med.add.advanced").performScrollTo() })

    @Test fun advanced() = form("16-meds-add-advanced", before = { onNodeWithText(localized("med.schedule.advanced.grace.label")).performScrollTo() }) {
        showAdvanced = true
        graceEnabled = true
        graceMinutes = 1440
    }

    @Test fun injection() = form("16-meds-add-injection", before = { onNodeWithTag("med.form.unitsPerDose").performScrollTo() }) {
        showAdvanced = true
        deliveryForm = MedicationDeliveryFormOption.injection
        trackInjectionSites = true
        dosesPerUnitText = "1001"
    }

    @Test fun kinds() = form("16-meds-add-kinds", before = {
        onAllNodesWithContentDescription(localized("med.schedule.cadence.label")).onFirst().performClick()
    })

    @Test fun times() = form("16-meds-add-times", before = { onNodeWithTag("med.add.advanced").performScrollTo() }) {
        times = ScheduleTimeRow.rows(listOf(TimeOfDay(hour = 8, minute = 0), TimeOfDay(hour = 12, minute = 0), TimeOfDay(hour = 20, minute = 30)))
        startsOn = Instant.parse("2026-12-01T00:00:00Z")
        endsOn = Instant.parse("2026-11-30T00:00:00Z")
    }

    @Test fun record() = form("16-meds-add-record") { trackIntake = false }

    @Test fun weekdays() = kind(CadenceKind.weekdays)

    @Test fun everyNWeeks() = kind(CadenceKind.everyNWeeks)

    @Test fun everyNMonths() = kind(CadenceKind.everyNMonths)

    @Test fun yearly() = kind(CadenceKind.yearly)

    @Test fun rolling() = kind(CadenceKind.rolling)

    @Test fun cyclic() = kind(CadenceKind.cyclic)

    @Test fun oneShot() = kind(CadenceKind.oneShot)

    @Test fun asNeeded() = kind(CadenceKind.asNeeded)
}
