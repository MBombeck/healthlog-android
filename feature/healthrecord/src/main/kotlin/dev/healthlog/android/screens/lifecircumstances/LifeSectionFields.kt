package dev.healthlog.android.screens.lifecircumstances

import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import dev.healthlog.android.designsystem.Disabled
import dev.healthlog.android.designsystem.Font
import dev.healthlog.android.designsystem.HLText
import dev.healthlog.android.designsystem.HLTextLink
import dev.healthlog.android.designsystem.HLValueFormat
import dev.healthlog.android.designsystem.LocalIsEnabled
import dev.healthlog.android.designsystem.Text
import dev.healthlog.android.designsystem.localizedString
import dev.healthlog.android.medicalsources.MedicalSourceCatalog
import dev.healthlog.android.medicalsources.MedicalSourceID
import dev.healthlog.android.models.AnamnesisFactKind
import dev.healthlog.android.models.AnamnesisFactValue
import dev.healthlog.android.models.lifecircumstances.LifeDerived
import dev.healthlog.android.models.lifecircumstances.LifeDietPattern
import dev.healthlog.android.models.lifecircumstances.LifeDietSpecific
import dev.healthlog.android.models.lifecircumstances.LifeFactKind
import dev.healthlog.android.models.lifecircumstances.LifeFactValue
import dev.healthlog.android.models.lifecircumstances.LifeHealthGoal
import dev.healthlog.android.models.lifecircumstances.LifeLatestCaffeine
import dev.healthlog.android.models.lifecircumstances.LifeSection
import dev.healthlog.android.models.lifecircumstances.LifeSectionDraft
import dev.healthlog.android.models.lifecircumstances.LifeSectionKey
import dev.healthlog.android.models.lifecircumstances.LifeTobaccoDetail
import dev.healthlog.android.models.lifecircumstances.LifeTobaccoProduct
import dev.healthlog.android.models.lifecircumstances.LifeWeekday
import dev.healthlog.android.models.lifecircumstances.LifeWorkExposure
import dev.healthlog.android.models.lifecircumstances.LifeWorkPhysicalNature
import dev.healthlog.android.models.lifecircumstances.LifeWorkSituation

/** The questions of one section. An answer this app cannot read keeps its question shut, so nothing is written over it. */
@Composable
internal fun LifeSectionFields(
    section: LifeSection,
    derived: LifeDerived,
    draft: LifeSectionDraft,
    onChange: (LifeSectionDraft) -> Unit,
    /** The questionnaire about alcohol. */
    alcohol: @Composable () -> Unit,
) {
    val fields = Fields(section, draft, onChange)
    when (section.key) {
        LifeSectionKey.tobacco -> fields.Tobacco(derived)
        LifeSectionKey.alcohol -> alcohol()
        LifeSectionKey.activity -> fields.Activity(derived)
        LifeSectionKey.work -> fields.Work()
        LifeSectionKey.habits -> fields.Habits()
        LifeSectionKey.goals -> fields.Goals()
    }
}

private class Fields(private val section: LifeSection, private val draft: LifeSectionDraft, private val onChange: (LifeSectionDraft) -> Unit) {
    private fun id(name: String): String = "life.${section.key.rawValue}.$name"

    @Composable
    private fun Locked(kind: LifeFactKind, content: @Composable () -> Unit) =
        Disabled(!LocalIsEnabled.current || section.fact(kind)?.value == LifeFactValue.Unsupported, content)

    @Composable
    fun Tobacco(derived: LifeDerived) {
        val detail = draft.tobacco
        fun set(new: LifeTobaccoDetail) = onChange(draft.copy(tobacco = new))
        Locked(LifeFactKind.smokingStatus) {
            LifeChoiceRow(
                localizedString("life.field.smokingStatus"), AnamnesisFactKind.smokingStatus.allowedValues, LifeCopy::smoking, draft.smokingStatus,
                { onChange(draft.copy(smokingStatus = it)) }, id("status"),
            )
        }
        Locked(LifeFactKind.tobaccoDetail) {
            if (draft.asksTobaccoDetails) {
                LifeMultiChoiceRows(
                    localizedString("life.field.products"), LifeTobaccoProduct.entries, LifeCopy::product, detail.products, { set(detail.copy(products = it)) }, id("products"),
                )
            }
        }
        Locked(LifeFactKind.tobaccoDetail) {
            if (draft.asksCigarettesPerDay) {
                LifeNumberRow(
                    localizedString("life.field.cigarettesPerDay"), LifeTobaccoDetail.cigarettesRange, detail.cigarettesPerDay,
                    { set(detail.copy(cigarettesPerDay = it)) }, id("cigarettes"),
                )
            }
        }
        Locked(LifeFactKind.tobaccoDetail) {
            if (draft.asksTobaccoDetails) {
                LifeYearRow(
                    localizedString("life.field.startYear"), LifeTobaccoDetail.earliestStartYear, detail.startYear, { set(detail.copy(startYear = it)) }, id("startYear"),
                )
            }
        }
        Locked(LifeFactKind.tobaccoDetail) {
            if (draft.asksQuitMonth) LifeMonthPickerRow(localizedString("life.field.quitMonth"), detail.quitMonth, { set(detail.copy(quitMonth = it)) }, id("quitMonth"))
        }
        Locked(LifeFactKind.tobaccoDetail) {
            LifeBoolRow(localizedString("life.field.secondhandSmoke"), detail.secondhandSmoke, { set(detail.copy(secondhandSmoke = it)) }, id("secondhand"))
        }
        PackYears(derived.packYears)
    }

    /** As the server computed them, or what it misses. */
    @Composable
    private fun PackYears(pack: LifeDerived.PackYears?) {
        val value = pack?.value
        if (pack?.status == LifeDerived.PackYears.Status.computed && value != null) {
            LifeDerivedLine(
                localizedString("life.derived.packYears %@", HLValueFormat.number(value, fractionDigits = 1..1)), identifier = "life.derived.packYears",
            )
        } else if (pack?.status == LifeDerived.PackYears.Status.missingInputs && draft.smokingStatus != null && draft.smokingStatus != AnamnesisFactValue.never) {
            LifeDerivedLine(localizedString("life.derived.packYearsMissing"), secondary = true, identifier = "life.derived.packYearsMissing")
        }
    }

    @Composable
    fun Activity(derived: LifeDerived) {
        val habit = draft.activity
        Locked(LifeFactKind.activityHabit) {
            LifeChoiceRow(
                localizedString("life.field.moderateDaysPerWeek"), (0..7).toList(), { "$it" }, habit.moderateDaysPerWeek,
                { onChange(draft.copy(activity = habit.copy(moderateDaysPerWeek = it))) }, id("days"),
            )
        }
        Locked(LifeFactKind.activityHabit) {
            LifeNumberRow(
                localizedString("life.field.moderateMinutesPerDay"), 0..600, habit.moderateMinutesPerDay,
                { onChange(draft.copy(activity = habit.copy(moderateMinutesPerDay = it))) }, id("minutes"),
            )
        }
        Locked(LifeFactKind.activityHabit) {
            LifeHalfHourRow(
                localizedString("life.field.sittingHoursWorkday"), habit.sittingHoursWorkday,
                { onChange(draft.copy(activity = habit.copy(sittingHoursWorkday = it))) }, id("sitting"),
            )
        }
        val minutes = derived.activityMinutesPerWeek ?: return
        if (minutes.value != null) {
            LifeDerivedLine(localizedString("life.derived.activityMinutes %lld", minutes.value!!), identifier = "life.derived.activityMinutes")
            minutes.meetsWho150?.let { meets ->
                LifeDerivedLine(localizedString(if (meets) "life.derived.meetsWho" else "life.derived.belowWho"), identifier = "life.derived.who")
                val source = MedicalSourceCatalog.source(MedicalSourceID.who2020PhysicalActivity)
                LifeSourceLink(source.name, source.url)
            }
        }
        if (minutes.measuredStepsAvailable) LifeDerivedLine(localizedString("life.derived.measuredSteps"), secondary = true)
    }

    @Composable
    fun Work() {
        val work = draft.work
        Locked(LifeFactKind.workContext) {
            LifeChoiceRow(
                localizedString("life.field.situation"), LifeWorkSituation.entries, LifeCopy::situation, work.situation,
                { onChange(draft.copy(work = work.copy(situation = it))) }, id("situation"),
            )
        }
        Locked(LifeFactKind.workContext) {
            LifeChoiceRow(
                localizedString("life.field.physicalNature"), LifeWorkPhysicalNature.entries, LifeCopy::physicalNature, work.physicalNature,
                { onChange(draft.copy(work = work.copy(physicalNature = it))) }, id("nature"),
            )
        }
        Locked(LifeFactKind.shiftSchedule) {
            LifeChoiceRow(
                localizedString("life.field.shiftSchedule"), AnamnesisFactKind.shiftSchedule.allowedValues, LifeCopy::shift, draft.shiftSchedule,
                { onChange(draft.copy(shiftSchedule = it)) }, id("shift"),
            )
        }
        Locked(LifeFactKind.workContext) {
            if (draft.asksNightWork) {
                LifeBoolRow(localizedString("life.field.nightWork"), work.nightWork, { onChange(draft.copy(work = work.copy(nightWork = it))) }, id("nightWork"))
            }
        }
        Locked(LifeFactKind.workContext) {
            LifeMultiChoiceRows(
                localizedString("life.field.exposures"), LifeWorkExposure.entries, LifeCopy::exposure, work.exposures,
                { onChange(draft.copy(work = work.copy(exposures = it))) }, id("exposures"),
            )
        }
        Locked(LifeFactKind.freeWeekdays) {
            LifeMultiChoiceRows(
                localizedString("life.field.freeWeekdays"), LifeWeekday.entries, LifeCopy::weekday, draft.freeWeekdays.days,
                { onChange(draft.copy(freeWeekdays = draft.freeWeekdays.copy(days = it))) }, id("freeDays"),
                hint = if (draft.freeWeekdays.isEmpty) localizedString("life.derived.freeDaysDefault") else null,
            )
        }
    }

    @Composable
    fun Habits() {
        val habits = draft.habits
        fun set(new: dev.healthlog.android.models.lifecircumstances.LifeHabits) = onChange(draft.copy(habits = new))

        @Composable
        fun Question(content: @Composable () -> Unit) = Locked(LifeFactKind.habits, content)
        Question { LifeBoolRow(localizedString("life.field.napRegularly"), habits.napRegularly, { set(habits.copy(napRegularly = it)) }, id("nap")) }
        Question { LifeBoolRow(localizedString("life.field.snoringReported"), habits.snoringReported, { set(habits.copy(snoringReported = it)) }, id("snoring")) }
        Question {
            LifeChoiceRow(
                localizedString("life.field.dietPattern"), LifeDietPattern.entries, LifeCopy::diet, habits.dietPattern, { set(habits.copy(dietPattern = it)) }, id("diet"),
            )
        }
        Question {
            LifeMultiChoiceRows(
                localizedString("life.field.dietSpecifics"), LifeDietSpecific.entries, LifeCopy::dietSpecific, habits.dietSpecifics,
                { set(habits.copy(dietSpecifics = it)) }, id("dietSpecifics"),
            )
        }
        Question {
            LifeChoiceRow(
                localizedString("life.field.lateMealsPerWeek"), (0..7).toList(), { "$it" }, habits.lateMealsPerWeek, { set(habits.copy(lateMealsPerWeek = it)) }, id("lateMeals"),
            )
        }
        Question {
            LifeNumberRow(
                localizedString("life.field.fruitVegPortionsPerDay"), 0..15, habits.fruitVegPortionsPerDay, { set(habits.copy(fruitVegPortionsPerDay = it)) }, id("fruitVeg"),
            )
        }
        Question {
            LifeNumberRow(
                localizedString("life.field.caffeineDrinksPerDay"), 0..20, habits.caffeineDrinksPerDay, { set(habits.copy(caffeineDrinksPerDay = it)) }, id("caffeine"),
            )
        }
        Question {
            LifeChoiceRow(
                localizedString("life.field.latestCaffeine"), LifeLatestCaffeine.entries, LifeCopy::caffeine, habits.latestCaffeine,
                { set(habits.copy(latestCaffeine = it)) }, id("latestCaffeine"),
            )
        }
    }

    @Composable
    fun Goals() = Locked(LifeFactKind.healthGoals) {
        LifeMultiChoiceRows(
            localizedString("life.field.goals"), LifeHealthGoal.entries, LifeCopy::goal, draft.goals.goals, { onChange(draft.copy(goals = draft.goals.copy(goals = it))) },
            id("goals"), hint = localizedString("life.field.goalsHint"), limit = LifeHealthGoal.maximum,
        )
    }
}

/** One sentence of the server, as it says it. */
@Composable
internal fun LifeDerivedLine(text: String, secondary: Boolean = false, identifier: String? = null) = Text(
    text,
    if (identifier == null) Modifier.fillMaxWidth() else Modifier.fillMaxWidth().testTag(identifier),
    if (secondary) Font.hlCaption else Font.hlSubhead,
    if (secondary) HLText.secondary else HLText.primary,
)

/** The guideline behind a verdict, as a link where there is one. */
@Composable
internal fun LifeSourceLink(label: String, url: String?) {
    val text = localizedString("life.source %@", label)
    if (url != null) {
        HLTextLink(text, url, font = Font.hlCaption)
    } else {
        Text(text, Modifier.fillMaxWidth(), Font.hlCaption, HLText.secondary)
    }
}
// inlined: locked: Locked
