package dev.healthlog.android.screens.medications

import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import dev.healthlog.android.designsystem.DatePicker
import dev.healthlog.android.designsystem.DatePickerComponent
import dev.healthlog.android.designsystem.Font
import dev.healthlog.android.designsystem.HLConfirmPage
import dev.healthlog.android.designsystem.HLDeleteAction
import dev.healthlog.android.designsystem.HLDeleteButton
import dev.healthlog.android.designsystem.HLForm
import dev.healthlog.android.designsystem.HLFormErrorText
import dev.healthlog.android.designsystem.HLRowTitle
import dev.healthlog.android.designsystem.HLSheetAction
import dev.healthlog.android.designsystem.HlDeleteConfirmation
import dev.healthlog.android.designsystem.LocalDismiss
import dev.healthlog.android.designsystem.Section
import dev.healthlog.android.designsystem.Text
import dev.healthlog.android.designsystem.localizedString
import dev.healthlog.android.models.MedicationCourse
import dev.healthlog.android.models.UpdateMedicationCourseBody
import java.time.Instant
import kotlin.coroutines.cancellation.CancellationException

object MedicationCourseEditPage {
    /** By the days, so a course of one day is one. */
    fun isRangeValid(startsOn: Instant, endsOn: Instant): Boolean =
        MedicationCadenceLogic.courseDay(endsOn) >= MedicationCadenceLogic.courseDay(startsOn)

    fun body(startsOn: Instant, endsOn: Instant) =
        UpdateMedicationCourseBody(startsOn = MedicationCadenceLogic.courseDay(startsOn), endsOn = MedicationCadenceLogic.courseDay(endsOn))

    fun body(of: MedicationCourse) = UpdateMedicationCourseBody(startsOn = of.startsOn, endsOn = of.endsOn ?: of.startsOn)
}

/** The `@State` of the page, and what it writes. */
private class CourseEditState(val course: MedicationCourse, val model: MedicationCoursesModel) {
    var startsOn: Instant by mutableStateOf(course.startDay ?: CourseWindowRow.today())
    var endsOn: Instant by mutableStateOf(course.endDay ?: startsOn)
    var isWorking by mutableStateOf(false)
    var errorText: String? by mutableStateOf(null)

    val canSave: Boolean
        get() = !isWorking && MedicationCourseEditPage.isRangeValid(startsOn, endsOn) && isDirty

    /** Picked days that differ from the course, also a range that is not valid yet. */
    val isDirty: Boolean
        get() = MedicationCourseEditPage.body(startsOn, endsOn) != MedicationCourseEditPage.body(course)

    suspend fun save(): Boolean {
        val body = MedicationCourseEditPage.body(startsOn, endsOn)
        return write { model.update(course, body.startsOn, body.endsOn) }
    }

    suspend fun delete(): Boolean = write { model.delete(course) }

    /** True when it went through; else the reason stands on the page. */
    private suspend fun write(work: suspend () -> Unit): Boolean {
        isWorking = true
        errorText = null
        try {
            work()
            return true
        } catch (cancellation: CancellationException) {
            throw cancellation
        } catch (error: Exception) {
            errorText = MedicationCoursesModel.message(error)
            return false
        } finally {
            isWorking = false
        }
    }
}

/** A past course: its first and its last day to correct, and the way to delete it. */
@Composable
fun MedicationCourseEditPage(course: MedicationCourse, model: MedicationCoursesModel) {
    val state = remember { CourseEditState(course, model) }
    val dismiss = LocalDismiss.current
    HLConfirmPage(
        localizedString("med.courses.edit.title"),
        HLSheetAction.save(isEnabled = state.canSave) { state.save() },
        identifier = "med.courses.edit.save",
        isDirty = state.isDirty,
        isBusy = state.isWorking,
    ) {
        HlDeleteConfirmation {
            HLForm {
                Section(footer = { Text(localizedString("med.courses.edit.footer"), font = Font.hlCaption) }) {
                    DayRow("med.schedule.course.startsOn", state.startsOn, "med.courses.edit.startsOn") { state.startsOn = it }
                    DayRow("med.schedule.course.endsOn", state.endsOn, "med.courses.edit.endsOn") { state.endsOn = it }
                    if (!MedicationCourseEditPage.isRangeValid(state.startsOn, state.endsOn)) {
                        HLFormErrorText(localizedString("med.schedule.course.invalidRange"), font = Font.hlCaption)
                    }
                }
                state.errorText?.let { Section { HLFormErrorText(it) } }
                Section {
                    HLDeleteButton(
                        HLDeleteButton.Form.row,
                        // A course goes for good, so it asks first.
                        HLDeleteAction.confirmed(title = localizedString("med.courses.delete.question")) { if (state.delete()) dismiss() },
                        Modifier.testTag("med.courses.edit.delete"),
                        title = localizedString("med.courses.delete.action"),
                        enabled = !state.isWorking,
                    )
                }
            }
        }
    }
}

/** Days of a course are midnight UTC, so they are picked there. */
@Composable
private fun DayRow(titleKey: String, day: Instant, tag: String, onChange: (Instant) -> Unit) =
    DatePicker(day, onChange, Modifier.testTag(tag), setOf(DatePickerComponent.date), zone = CourseWindowRow.anchorTimeZone) {
        HLRowTitle(localizedString(titleKey))
    }
