package dev.healthlog.android.screens.lifecircumstances

import dev.healthlog.android.models.AnamnesisFactValue
import dev.healthlog.android.models.lifecircumstances.LifeDerived
import dev.healthlog.android.models.lifecircumstances.LifeDietPattern
import dev.healthlog.android.models.lifecircumstances.LifeDietSpecific
import dev.healthlog.android.models.lifecircumstances.LifeHealthGoal
import dev.healthlog.android.models.lifecircumstances.LifeLatestCaffeine
import dev.healthlog.android.models.lifecircumstances.LifeSectionKey
import dev.healthlog.android.models.lifecircumstances.LifeTobaccoProduct
import dev.healthlog.android.models.lifecircumstances.LifeWeekday
import dev.healthlog.android.models.lifecircumstances.LifeWorkExposure
import dev.healthlog.android.models.lifecircumstances.LifeWorkPhysicalNature
import dev.healthlog.android.models.lifecircumstances.LifeWorkSituation
import dev.healthlog.android.util.localized

/** The words for every section and answer. The names of the answers are those of their texts. */
object LifeCopy {
    fun title(key: LifeSectionKey): String = localized("life.section.${key.name}")

    fun symbol(key: LifeSectionKey): String = when (key) {
        LifeSectionKey.tobacco -> "smoke.fill"
        LifeSectionKey.alcohol -> "wineglass.fill"
        LifeSectionKey.activity -> "figure.walk"
        LifeSectionKey.work -> "briefcase.fill"
        LifeSectionKey.habits -> "bed.double.fill"
        LifeSectionKey.goals -> "target"
    }

    fun smoking(value: AnamnesisFactValue): String = localized(
        when (value) {
            AnamnesisFactValue.never -> "life.value.smoking.never"
            AnamnesisFactValue.former -> "life.value.smoking.former"
            AnamnesisFactValue.current -> "life.value.smoking.current"
            else -> "anamnesis.value.unknown"
        },
    )

    fun shift(value: AnamnesisFactValue): String = localized(
        when (value) {
            AnamnesisFactValue.declaredNone -> "life.value.shift.none"
            AnamnesisFactValue.fixedShift -> "life.value.shift.fixed"
            AnamnesisFactValue.rotating -> "life.value.shift.rotating"
            else -> "anamnesis.value.unknown"
        },
    )

    fun product(value: LifeTobaccoProduct): String = localized("life.value.product.${value.name}")
    fun situation(value: LifeWorkSituation): String = localized("life.value.situation.${value.name}")
    fun physicalNature(value: LifeWorkPhysicalNature): String = localized("life.value.nature.${value.name}")
    fun exposure(value: LifeWorkExposure): String = localized("life.value.exposure.${value.name}")
    fun weekday(value: LifeWeekday): String = localized("life.value.weekday.${value.rawValue}")
    fun diet(value: LifeDietPattern): String = localized("life.value.diet.${value.name}")
    fun dietSpecific(value: LifeDietSpecific): String = localized("life.value.dietSpecific.${value.name}")

    fun caffeine(value: LifeLatestCaffeine): String = localized(
        when (value) {
            LifeLatestCaffeine.before12 -> "life.value.caffeine.before12"
            LifeLatestCaffeine.noonTo15 -> "life.value.caffeine.12to15"
            LifeLatestCaffeine.afternoon15To18 -> "life.value.caffeine.15to18"
            LifeLatestCaffeine.after18 -> "life.value.caffeine.after18"
        },
    )

    fun goal(value: LifeHealthGoal): String = localized("life.value.goal.${value.name}")
    fun screeningTitle(id: LifeDerived.ScreeningHint.HintID): String = localized("life.screening.title.${id.name}")
    fun screeningStatus(status: LifeDerived.ScreeningHint.Status): String = localized("life.screening.status.${status.name}")

    /** Null for a reason this app has no words for. */
    fun screeningReason(key: String): String? = screeningReasons[key]?.let { localized(it) }

    internal val screeningReasons: Map<String, String> = mapOf(
        "never_smoked" to "life.screening.reason.neverSmoked",
        "missing_birth_date" to "life.screening.reason.missingBirthDate",
        "age_out_of_range" to "life.screening.reason.ageOutOfRange",
        "missing_smoking_status" to "life.screening.reason.missingSmokingStatus",
        "no_cigarettes" to "life.screening.reason.noCigarettes",
        "missing_smoking_history" to "life.screening.reason.missingSmokingHistory",
        "pack_years_below_15" to "life.screening.reason.packYearsBelow15",
        "pack_years_below_20" to "life.screening.reason.packYearsBelow20",
        "smoked_years_below_25" to "life.screening.reason.smokedYearsBelow25",
        "missing_quit_date" to "life.screening.reason.missingQuitDate",
        "quit_over_10_years" to "life.screening.reason.quitOver10Years",
        "quit_over_15_years" to "life.screening.reason.quitOver15Years",
        "missing_sex" to "life.screening.reason.missingSex",
        "sex_not_male" to "life.screening.reason.sexNotMale",
    )
}
