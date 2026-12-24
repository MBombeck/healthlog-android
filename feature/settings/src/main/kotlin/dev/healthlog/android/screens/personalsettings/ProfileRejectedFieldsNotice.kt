package dev.healthlog.android.screens.personalsettings

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.semantics
import dev.healthlog.android.designsystem.Font
import dev.healthlog.android.designsystem.HLColor
import dev.healthlog.android.designsystem.HLSpace
import dev.healthlog.android.designsystem.Label
import dev.healthlog.android.designsystem.Section
import dev.healthlog.android.designsystem.Text
import dev.healthlog.android.designsystem.localizedString
import dev.healthlog.android.models.ProfileRejectedField
import dev.healthlog.android.util.localized

/** The name of the field in the form it came from. */
val ProfileRejectedField.fieldLabel: String
    get() = when (path) {
        "displayName" -> localized("Display name")
        "heightCm" -> localized("Height")
        "dateOfBirth" -> localized("Date of birth")
        "gender" -> localized("Gender")
        "fullName" -> localized("Full name")
        "insurerName" -> localized("Health insurer")
        "insuranceNumber" -> localized("Insurance number")
        "insurerIkNumber" -> localized("Insurer ID (IK)")
        "insuranceNumberCountry" -> localized("editProfile.insurance.country")
        "insuranceGroupNumber" -> localized("editProfile.insurance.groupNumber")
        "timeFormat" -> localized("settings.time_format.title")
        "dateFormat" -> localized("settings.date_format.title")
        "moodReminderEnabled" -> localized("Mood reminder")
        "email" -> localized("profile.rejected.field.email")
        "locale" -> localized("profile.rejected.field.locale")
        "timezone" -> localized("profile.rejected.field.timezone")
        else -> path
    }

/** The server's code in words. Its own message is English and stays out. */
val ProfileRejectedField.reasonText: String
    get() = when {
        code == "custom" && path == "dateOfBirth" -> localized("profile.rejected.reason.dateOfBirth")
        code == "too_big" -> localized("profile.rejected.reason.tooBig")
        code == "too_small" -> localized("profile.rejected.reason.tooSmall")
        code == "rate_limited" -> localized("profile.rejected.reason.rateLimited")
        code == "invalid_kvnr" -> localized("profile.rejected.reason.invalidKvnr")
        code == "invalid_svnr" -> localized("profile.rejected.reason.invalidSvnr")
        code == "invalid_ahv" -> localized("profile.rejected.reason.invalidAhv")
        code == "invalid_bsn" -> localized("profile.rejected.reason.invalidBsn")
        code == "invalid_nir" -> localized("profile.rejected.reason.invalidNir")
        code == "invalid_member_id" -> localized("profile.rejected.reason.invalidMemberId")
        else -> localized("profile.rejected.reason.invalid")
    }

val ProfileRejectedField.displayLine: String
    get() = localized("profile.rejected.line %@ %@", fieldLabel, reasonText)

/** Which fields of a write the server did not take, and why. The others are kept. */
@Composable
fun ProfileRejectedFieldsNotice(fields: List<ProfileRejectedField>) {
    if (fields.isEmpty()) return
    Column(Modifier.semantics(mergeDescendants = true) {}.testTag("profile.rejectedFields"), Arrangement.spacedBy(HLSpace.xs)) {
        Label(
            localizedString("profile.rejected.title"), "exclamationmark.triangle.fill", font = Font.hlCaption.weight(Font.Weight.semibold), foregroundStyle = HLColor.statusBad,
        )
        for (field in fields) Text(field.displayLine, font = Font.hlCaption, foregroundStyle = HLColor.statusBad)
    }
}

@Composable
fun ProfileRejectedFieldsSection(fields: List<ProfileRejectedField>) {
    if (fields.isNotEmpty()) Section { ProfileRejectedFieldsNotice(fields) }
}
