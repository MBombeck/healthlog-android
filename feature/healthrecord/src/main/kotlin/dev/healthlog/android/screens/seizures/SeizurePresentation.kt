package dev.healthlog.android.screens.seizures

import dev.healthlog.android.designsystem.HLDateFormat
import dev.healthlog.android.designsystem.HLRowDetail
import dev.healthlog.android.models.seizures.SeizureAlertThreshold
import dev.healthlog.android.models.seizures.SeizureCertainty
import dev.healthlog.android.models.seizures.SeizureClusterRule
import dev.healthlog.android.models.seizures.SeizureDateFormat
import dev.healthlog.android.models.seizures.SeizureDiaryDTO
import dev.healthlog.android.models.seizures.SeizureEventDTO
import dev.healthlog.android.models.seizures.SeizureEventWrite
import dev.healthlog.android.models.seizures.SeizureIlaeType
import dev.healthlog.android.models.seizures.SeizureOnsetPrecision
import dev.healthlog.android.models.seizures.SeizureRescueDoseDTO
import dev.healthlog.android.models.seizures.SeizureTypeDTO
import dev.healthlog.android.util.HLNumberFormat
import dev.healthlog.android.util.localized
import dev.healthlog.android.util.swiftInt
import dev.healthlog.android.util.trimmingWhitespaces

/** The signs of the diary, the same on the row under More. */
object SeizureSymbols {
    const val module = "bolt.circle"
    const val timer = "timer"
    const val rescue = "cross.vial"
}

/** The words of the diary. */
object SeizurePresentation {
    /** The family's own name, else the one of ILAE, else "no type". */
    fun typeName(of: SeizureEventDTO, `in`: SeizureDiaryDTO?): String {
        `in`?.type(id = of.typeProfileId)?.let { return it.displayName }
        return (of.effectiveIlaeType ?: of.ilaeType)?.takeIf { it != SeizureIlaeType.unrecognized }?.label ?: localized("seizures.untyped")
    }

    /** "4:07", or that none was noted. */
    fun duration(seconds: Int?): String = seconds?.let(SeizureDateFormat::clock) ?: localized("seizures.duration.none")

    /** With the time of day unless that is unknown. */
    fun onset(event: SeizureEventDTO): String {
        val date = event.onsetDate ?: return event.onsetAt
        return if (event.onsetPrecision == SeizureOnsetPrecision.unknownTime) {
            HLDateFormat.date(date, HLDateFormat.Style.abbreviated)
        } else {
            HLDateFormat.dateTime(date, HLDateFormat.Style.abbreviated)
        }
    }

    /** The second line of a row: when, how long, how many. */
    fun detail(event: SeizureEventDTO): String? = HLRowDetail.joined(
        listOf(
            onset(event),
            event.durationSec?.let(SeizureDateFormat::clock),
            if (event.count > 1) localized("seizures.event.count %lld", event.count) else null,
        ),
    )

    /** One word beside a row. That it is only suspected comes before the cluster, and that before the rescue dose. */
    fun status(event: SeizureEventDTO, clustered: Boolean): String? = when {
        event.certainty == SeizureCertainty.suspected -> SeizureCertainty.suspected.label
        clustered -> localized("seizures.list.cluster")
        event.rescueDoses.isNotEmpty() -> localized("seizures.list.rescue")
        else -> null
    }

    /** Who noted it, null for the person's own. */
    fun loggedBy(event: SeizureEventDTO): String? = when {
        event.loggedBy != SeizureEventDTO.LoggedBy.delegate -> null
        event.loggedByViewer -> localized("seizures.list.loggedByYou")
        !event.loggedByName.isNullOrEmpty() -> localized("seizures.list.loggedByName %@", event.loggedByName!!)
        else -> localized("seizures.list.loggedByDelegate")
    }

    /** Why the plan stands there now. */
    fun thresholdLine(alert: SeizureAlertThreshold): String {
        val time = SeizureDateFormat.clock(alert.seconds)
        return when (alert.source) {
            SeizureAlertThreshold.Source.t1 -> localized("seizures.quick.threshold.t1 %@", time)
            SeizureAlertThreshold.Source.usualPlusTwo -> localized("seizures.quick.threshold.usualPlusTwo %@", time)
            SeizureAlertThreshold.Source.generic, SeizureAlertThreshold.Source.unrecognized -> localized("seizures.quick.threshold.generic %@", time)
        }
    }

    /** Only while the timer runs. */
    fun isOverThreshold(elapsed: Int, alert: SeizureAlertThreshold?, isRunning: Boolean): Boolean =
        isRunning && elapsed >= (alert ?: SeizureAlertThreshold.generic).seconds

    /** "2 or more in 24 h" */
    fun ruleText(rule: SeizureClusterRule): String = localized("seizures.report.ruleText %lld %lld", rule.count, rule.windowHours)

    /** The medication the plan names, for the button of the timer. */
    fun rescueName(type: SeizureTypeDTO?): String? = type?.takeIf { it.hasRescueMedication }?.rescueMedicationName?.trimmingWhitespaces()?.ifEmpty { null }

    /** "10 mg, buccal" */
    fun doseLine(dose: SeizureRescueDoseDTO): String? {
        val amount = dose.doseAmount?.let { HLNumberFormat.decimalMaximumFractionDigits(it, maximumFractionDigits = 2) }
        return HLRowDetail.joined(listOf(listOfNotNull(amount, dose.doseUnit).filter { it.isNotEmpty() }.joinToString(" "), dose.route?.label))
    }

    /**
     * The number for a medical emergency in the country the phone is in (`DeviceRegion`), never by its language. Null for a
     * country not in this list, or where the country is not known: a wrong number is worse than none.
     */
    fun emergencyNumber(region: String?): String? = region?.let { emergencyNumbers[it.uppercase()] }

    /** By region, and only where the number is certain. */
    val emergencyNumbers: Map<String, String> = buildMap {
        for (region in listOf(
            "AT", "BE", "BG", "CH", "CY", "CZ", "DE", "DK", "EE", "ES", "FI", "FR", "GR", "HR", "HU",
            "IE", "IS", "IT", "LI", "LT", "LU", "LV", "MT", "NL", "NO", "PL", "PT", "RO", "SE", "SI", "SK",
        )) {
            put(region, "112")
        }
        for (region in listOf("US", "CA", "PR", "MX", "CR", "PA", "SV", "HN", "DO", "EC", "UY", "VE")) put(region, "911")
        putAll(
            mapOf(
                "GB" to "999", "AR" to "107", "CL" to "131", "PE" to "106", "CO" to "123", "BR" to "192",
                "KR" to "119", "JP" to "119", "AU" to "000", "NZ" to "111",
            ),
        )
    }

    /** `tel:` with nothing but the digits. */
    fun callURL(number: String): String? = number.filter { it.isDigit() || it == '+' }.ifEmpty { null }?.let { "tel:$it" }

    /** A duration in the two fields of a form. */
    fun split(seconds: Int?): Pair<String, String> = if (seconds == null) "" to "" else "${seconds / 60}" to "${seconds % 60}"

    /** What the two fields say. Null while both are empty, and for what is no duration of at most a day. */
    fun seconds(minutes: String, seconds: String): Int? {
        val minuteText = minutes.trimmingWhitespaces()
        val secondText = seconds.trimmingWhitespaces()
        if (minuteText.isEmpty() && secondText.isEmpty()) return null
        val minuteValue = if (minuteText.isEmpty()) 0 else minuteText.swiftInt() ?: return null
        val secondValue = if (secondText.isEmpty()) 0 else secondText.swiftInt() ?: return null
        if (minuteValue < 0 || secondValue < 0) return null
        val total = minuteValue * 60L + secondValue
        return if (total <= SeizureEventWrite.maxDurationSec) total.toInt() else null
    }
}
