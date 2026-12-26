package dev.healthlog.android.screens.medications

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.EaseInOut
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import dev.healthlog.android.designsystem.FeatureDisabledCard
import dev.healthlog.android.designsystem.Font
import dev.healthlog.android.designsystem.HLBlockFailure
import dev.healthlog.android.designsystem.HLBlockLoading
import dev.healthlog.android.designsystem.HLButton
import dev.healthlog.android.designsystem.HLCard
import dev.healthlog.android.designsystem.HLCardLabel
import dev.healthlog.android.designsystem.HLDateFormat
import dev.healthlog.android.designsystem.HLEmptyNote
import dev.healthlog.android.designsystem.HLFormErrorText
import dev.healthlog.android.designsystem.HLLayout
import dev.healthlog.android.designsystem.HLLinkButton
import dev.healthlog.android.designsystem.HLRowLayout
import dev.healthlog.android.designsystem.HLSpace
import dev.healthlog.android.designsystem.HLTimeFormat
import dev.healthlog.android.designsystem.HlRowLink
import dev.healthlog.android.designsystem.LocalNavigationPath
import dev.healthlog.android.designsystem.PushedPage
import dev.healthlog.android.designsystem.hlAnimation
import dev.healthlog.android.designsystem.localizedString
import dev.healthlog.android.designsystem.rememberPageStore
import dev.healthlog.android.models.AccountAccess
import dev.healthlog.android.models.Medication
import dev.healthlog.android.models.MedicationCourse
import dev.healthlog.android.models.MedicationCourseList
import dev.healthlog.android.models.MedicationPlanHistory
import dev.healthlog.android.models.ModuleKey
import dev.healthlog.android.models.canManageMedications
import dev.healthlog.android.models.displaySchedule
import dev.healthlog.android.models.offersCourseHistory
import dev.healthlog.android.repositories.MedicationsRepository
import dev.healthlog.android.repositories.courseErrorCode
import dev.healthlog.android.repositories.courses
import dev.healthlog.android.repositories.deleteCourse
import dev.healthlog.android.repositories.planHistory
import dev.healthlog.android.repositories.startCourse
import dev.healthlog.android.repositories.updateCourse
import dev.healthlog.android.stores.AppContainer
import dev.healthlog.android.stores.AuthStore
import dev.healthlog.android.util.HLClock
import dev.healthlog.android.util.HLError
import dev.healthlog.android.util.ProfileDay
import dev.healthlog.android.util.Task
import dev.healthlog.android.util.UserDefaults
import dev.healthlog.android.util.localized
import dev.healthlog.android.util.tryOrNull
import java.time.Instant
import java.time.ZoneId
import java.time.ZoneOffset
import kotlin.coroutines.cancellation.CancellationException

/**
 * The courses of a medication, under "Advanced" on its page: every course with
 * its days, and the start of a new one where the server allows it. Read when it
 * is unfolded, not on every visit, and there only with a server that knows
 * courses. Under them stands "Change dose": the dose is edited with the
 * packaging, but people look for it here.
 */
@Composable
fun MedicationCoursesSection(
    medication: Medication,
    container: AppContainer,
    /** Opens the editor at the packaging. Offered only to someone who may change the medication. */
    onChangeDose: (() -> Unit)? = null,
) {
    if (!medication.offersCourseHistory) return
    val model = rememberPageStore("courses") { MedicationCoursesModel() }
    var isExpanded by rememberSaveable { mutableStateOf(false) }
    // The plans before the one in force. Null until read, and with a server or a record that does not answer.
    var planHistory: MedicationPlanHistory? by remember { mutableStateOf(null) }
    Column(Modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally) {
        HLLinkButton(localizedString("Advanced"), Modifier.testTag("med.courses.advanced"), isExpanded = isExpanded) { isExpanded = !isExpanded }
        AnimatedVisibility(
            isExpanded,
            enter = fadeIn(hlAnimation(tween(250, easing = EaseInOut))) + expandVertically(hlAnimation(tween(250, easing = EaseInOut)), clip = false),
            exit = fadeOut(hlAnimation(tween(250, easing = EaseInOut))) + shrinkVertically(hlAnimation(tween(250, easing = EaseInOut)), clip = false),
        ) {
            LaunchedEffect(medication.id) {
                model.load(
                    medicationID = medication.id,
                    repo = container.medicationsRepo,
                    offReason = { container.moduleGate.offReason(ModuleKey.medications) },
                    afterWrite = { container.medicationsStore.load(force = true) },
                )
            }
            LaunchedEffect(medication.id, medication.displaySchedule) {
                planHistory = tryOrNull { container.medicationsRepo.planHistory(medication.id) } ?: planHistory
            }
            // The gap of the stack around it on iOS, unfolded with the card.
            Column(Modifier.fillMaxWidth().padding(top = HLSpace.sm), verticalArrangement = Arrangement.spacedBy(HLLayout.cardGap)) {
                Content(medication, model, MedicationChangeDose.action(access = container.accountAccess, open = onChangeDose))
                planHistory?.takeIf { model.state is MedicationCoursesModel.State.Loaded }?.let { MedicationPlanHistoryCard(it, oneShot = medication.oneShot) }
            }
        }
    }
}

/** The record in use. Null while signed out or unknown: then it is the person's own, and the server refuses otherwise. */
internal val AppContainer.accountAccess: AccountAccess?
    get() = (authStore.phase as? AuthStore.Phase.Authenticated)?.user?.accountAccess

@Composable
private fun Content(medication: Medication, model: MedicationCoursesModel, onChangeDose: (() -> Unit)?) {
    when (val state = model.state) {
        MedicationCoursesModel.State.Idle -> {
            val loading = localizedString("med.courses.loading")
            HLCard(modifier = Modifier.semantics { contentDescription = loading }) { HLBlockLoading(rows = 2) }
        }
        is MedicationCoursesModel.State.Loaded -> MedicationCoursesCard(state.list, medication, model, onChangeDose)
        is MedicationCoursesModel.State.Disabled -> FeatureDisabledCard(Modifier.testTag("med.courses.disabled"), FeatureDisabledCard.Variant.inline, state.reason)
        MedicationCoursesModel.State.Failed -> HLCard {
            Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(HLSpace.sm)) {
                HLCardLabel(localizedString("med.courses.title"))
                HLBlockFailure(message = localizedString("med.courses.loadFailed"), retryIdentifier = "med.courses.retry") { model.reload() }
            }
        }
    }
}

/** The courses, the newest first, and the way to begin a new one. */
@Composable
fun MedicationCoursesCard(
    list: MedicationCourseList,
    medication: Medication,
    model: MedicationCoursesModel,
    /** Null without the right to change the medication. */
    onChangeDose: (() -> Unit)? = null,
) =
    HLCard(localizedString("med.courses.title"), Modifier.testTag("med.courses.section")) {
        Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(HLSpace.sm)) {
            if (list.courses.isEmpty()) {
                HLEmptyNote(localizedString("med.courses.none"))
            } else {
                for (course in list.newestFirst) key(course.id) { CourseRow(course, model) }
            }
            if (onChangeDose != null) {
                HLLinkButton(
                    localizedString("medications.course.changeDose"), Modifier.testTag(MedicationChangeDose.identifier),
                    alignment = HLLinkButton.Alignment.leading, action = onChangeDose,
                )
            }
            if (MedicationCoursesModel.offersStart(list, medication)) {
                HLButton(
                    localizedString("med.lifecycle.start"),
                    Modifier.testTag("med.courses.start"),
                    variant = HLButton.Variant.secondary,
                    width = HLButton.Width.fitted,
                    enabled = !model.isWorking,
                ) { Task { model.start() } }
            }
            model.writeError?.let { HLFormErrorText(it, font = Font.hlCaption) }
        }
    }

/** A past course opens its page as a whole row, without a chevron: it is an entry, not a menu. */
@Composable
private fun CourseRow(course: MedicationCourse, model: MedicationCoursesModel) {
    val tag = Modifier.testTag("med.courses.row.${course.id}")
    val path = LocalNavigationPath.current
    if (course.isCorrectable) {
        HlRowLink({ path?.add(PushedPage { MedicationCourseEditPage(course, model) }) }, tag) { MedicationCourseRowLabel(course) }
    } else {
        MedicationCourseRowLabel(course, tag)
    }
}

/** "Change dose" under the courses, for whoever may change the medication. It opens the editor at the packaging. */
object MedicationChangeDose {
    const val identifier = "med.courses.changeDose"

    /** Null, signed out or unknown, reads as the person's own record. */
    fun isOffered(access: AccountAccess?): Boolean = access?.canManageMedications ?: true

    /** Null when the row stays hidden. */
    fun action(access: AccountAccess?, open: (() -> Unit)?): (() -> Unit)? = open?.takeIf { isOffered(access) }
}

/** What the editor of the page opens with, and where. */
data class MedicationEditRequest(val medication: Medication, val landing: EditMedicationSheet.Landing = EditMedicationSheet.Landing.top) {
    val id: String get() = medication.id

    companion object {
        fun changeDose(medication: Medication) = MedicationEditRequest(medication, EditMedicationSheet.Landing.dose)

        /** At the plan, for a medication from the phone's health data that came without one. */
        fun setUpSchedule(medication: Medication) = MedicationEditRequest(medication, EditMedicationSheet.Landing.schedule)
    }
}

/** One course: its days, and under them where it stands. */
@Composable
fun MedicationCourseRowLabel(course: MedicationCourse, modifier: Modifier = Modifier) = HLRowLayout(
    MedicationCourseFormat.range(course),
    modifier.clearAndSetSemantics { contentDescription = MedicationCourseFormat.accessibilityLabel(course) },
    subtitle = MedicationCourseFormat.status(course),
)

/** Calendar days are kept as midnight UTC and written in UTC; the end is a moment and written in the zone of the device. */
object MedicationCourseFormat {
    fun day(date: Instant): String = HLDateFormat.auto.formatDate(date, HLDateFormat.Style.abbreviated, ZoneOffset.UTC)

    fun range(course: MedicationCourse): String {
        val start = course.startDay?.let(::day) ?: return course.startsOn
        val end = course.endDay?.let(::day) ?: return localized("med.courses.since %@", start)
        return localized("med.courses.range %@ %@", start, end)
    }

    fun status(course: MedicationCourse): String? {
        val endedAt = course.endedAt
        if (endedAt != null) {
            return localized("med.courses.endedAt %@ %@", HLDateFormat.date(endedAt, HLDateFormat.Style.abbreviated), HLTimeFormat.time(endedAt, UserDefaults.standard))
        }
        return when (course.status) {
            MedicationCourse.Status.current -> localized("med.courses.status.current")
            MedicationCourse.Status.upcoming -> localized("med.courses.status.upcoming")
            MedicationCourse.Status.ended -> localized("med.courses.status.ended")
            null -> null
        }
    }

    /** The days, then where it stands, as one sentence. */
    fun accessibilityLabel(course: MedicationCourse): String = listOfNotNull(range(course), status(course)).joinToString(", ")
}

/** The list of courses and what is written to it. After a write the medications are read again: the server moved their window with the course. */
class MedicationCoursesModel {
    sealed interface State {
        data object Idle : State
        data class Loaded(val list: MedicationCourseList) : State
        data class Disabled(val reason: String?) : State
        data object Failed : State
    }

    var state: State by mutableStateOf(State.Idle)
        private set
    var isWorking by mutableStateOf(false)
        private set

    /** Under the card after a start the server refused. */
    var writeError: String? by mutableStateOf(null)
        private set

    private var medicationID: String? = null
    private var repo: MedicationsRepository? = null
    private var offReason: (() -> String?)? = null
    private var afterWrite: (suspend () -> Unit)? = null

    suspend fun load(medicationID: String, repo: MedicationsRepository, offReason: () -> String? = { null }, afterWrite: suspend () -> Unit = {}) {
        this.medicationID = medicationID
        this.repo = repo
        this.offReason = offReason
        this.afterWrite = afterWrite
        reload()
    }

    suspend fun reload() {
        val repo = repo ?: return
        val medicationID = medicationID ?: return
        state = try {
            State.Loaded(repo.courses(medicationID))
        } catch (cancellation: CancellationException) {
            throw cancellation
        } catch (error: Exception) {
            stateAfter(error, offReason?.invoke()) ?: return
        }
    }

    /** A new open course from today on, by the day of the account. */
    suspend fun start(now: Instant = HLClock.now(), timeZone: ZoneId = ProfileDay.timeZone) {
        val repo = repo ?: return
        val medicationID = medicationID ?: return
        if (isWorking) return
        isWorking = true
        writeError = null
        try {
            repo.startCourse(medicationID, startsOn = ProfileDay.key(now, timeZone))
            finishWrite()
        } catch (cancellation: CancellationException) {
            throw cancellation
        } catch (error: Exception) {
            writeError = message(error)
        } finally {
            isWorking = false
        }
    }

    /** Corrects the days of a past course. Throws what the server refuses, for the page to say. */
    suspend fun update(course: MedicationCourse, startsOn: String, endsOn: String) {
        val repo = repo ?: return
        val medicationID = medicationID ?: return
        repo.updateCourse(medicationID, course.id, startsOn, endsOn)
        finishWrite()
    }

    /** One that is gone already counts as deleted: the list is what has to change. */
    suspend fun delete(course: MedicationCourse) {
        val repo = repo ?: return
        val medicationID = medicationID ?: return
        try {
            repo.deleteCourse(medicationID, course.id)
        } catch (error: HLError.Server) {
            if (!isGone(error)) throw error
        }
        finishWrite()
    }

    private suspend fun finishWrite() {
        afterWrite?.invoke()
        reload()
    }

    companion object {
        fun offersStart(list: MedicationCourseList, medication: Medication): Boolean = list.canStartCourse && medication.active

        /** Null keeps what is there: a read that was cancelled changes nothing. */
        fun stateAfter(error: Exception, offReason: String?): State? = when {
            error is HLError.Canceled -> null
            error is HLError.ModuleDisabled || error is HLError.Server && error.status == 403 -> State.Disabled(offReason)
            else -> State.Failed
        }

        fun isGone(error: Exception): Boolean = error is HLError.Server && error.status == 404

        /** What a refused write says, by the code of the server. */
        fun message(`for`: Exception): String? {
            if (`for` is HLError.Canceled) return null
            when (MedicationsRepository.courseErrorCode(`for`)) {
                "medications.course.overlap" -> return localized("med.courses.error.overlap")
                "medications.course.invalidRange" -> return localized("med.schedule.course.invalidRange")
                "medications.course.currentOpen" -> return localized("med.courses.error.currentOpen")
                "medications.course.notFound" -> return localized("med.courses.error.gone")
            }
            return localized(
                when {
                    `for` is HLError.ModuleDisabled || `for` is HLError.Server && `for`.status == 403 -> "med.courses.error.notAllowed"
                    `for` is HLError.Server && `for`.status == 404 -> "med.courses.error.gone"
                    else -> "med.courses.error.generic"
                },
            )
        }
    }
}

// omitted: opens, stacked: HlRowLink makes the row a button, and HLRowLayout knows the type size
