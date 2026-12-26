package dev.healthlog.android.screens.aboutme

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import dev.healthlog.android.designsystem.HLBlockFailure
import dev.healthlog.android.designsystem.HLCard
import dev.healthlog.android.designsystem.HLCardLayout
import dev.healthlog.android.designsystem.HLSettingsActionRow
import dev.healthlog.android.designsystem.HLSettingsStatRow
import dev.healthlog.android.designsystem.HLText
import dev.healthlog.android.designsystem.Sheet
import dev.healthlog.android.designsystem.localizedString
import dev.healthlog.android.designsystem.rememberPageStore
import dev.healthlog.android.models.records.AdvanceDirectiveStatus
import dev.healthlog.android.models.records.EmergencyBloodType
import dev.healthlog.android.models.records.EmergencyProfile
import dev.healthlog.android.models.records.EmergencyText
import dev.healthlog.android.models.records.OrganDonorStatus
import dev.healthlog.android.repositories.EmergencyProfileRepository
import dev.healthlog.android.stores.EmergencyProfileStore
import dev.healthlog.android.util.localized

/**
 * The facts behind the emergency card, built like the body data card: rows to
 * read, then the row that opens the sheet. A text the server cannot read says so
 * and is never shown as missing.
 */
@Composable
fun EmergencyProfileCard(repository: EmergencyProfileRepository) {
    val store = rememberPageStore("aboutMe.emergencyProfile") { EmergencyProfileStore(repository) }
    var showEdit by rememberSaveable { mutableStateOf(false) }
    LaunchedEffect(Unit) { store.load() }
    when (val state = store.state) {
        EmergencyProfileStore.State.Loading, EmergencyProfileStore.State.Unavailable -> Unit
        EmergencyProfileStore.State.Failed -> HLCard(localizedString("emergencyProfile.title")) {
            HLBlockFailure(message = localizedString("emergencyProfile.loadFailed"), retryIdentifier = "aboutMe.emergencyProfile.retry") { store.load() }
        }
        is EmergencyProfileStore.State.Loaded -> Card(state.profile) { showEdit = true }
    }
    Sheet(showEdit, { showEdit = false }) { store.profile?.let { EmergencyProfileSheet(store, it) } }
}

@Composable
private fun Card(profile: EmergencyProfile, edit: () -> Unit) = HLCard(
    localizedString("emergencyProfile.title"), Modifier.testTag("aboutMe.emergencyProfile"), layout = HLCardLayout.rows,
) {
    for (row in EmergencyProfileCopy.rows(profile)) {
        key(row.id) {
            HLSettingsStatRow(
                localizedString(row.label), row.value ?: localizedString("emergencyProfile.value.none"), Modifier.testTag("aboutMe.${row.label}"),
                tint = if (row.value == null) HLText.tertiary else HLText.secondary, wrapsLabel = true,
            )
        }
    }
    HLSettingsActionRow(
        localizedString("emergencyProfile.edit"), HLSettingsActionRow.Presents.sheet, Modifier.testTag("aboutMe.emergencyProfile.edit"), icon = "square.and.pencil", action = edit,
    )
}

/** The words of the profile. */
object EmergencyProfileCopy {
    /** [label] is the key of its name; a null [value] is a fact nobody recorded. */
    data class Row(val label: String, val value: String?) {
        val id: String get() = label
    }

    fun rows(profile: EmergencyProfile): List<Row> = listOf(
        Row("emergencyProfile.bloodType", profile.bloodType?.let(::label)),
        Row("emergencyProfile.organDonor", profile.organDonor?.let(::label)),
        Row("emergencyProfile.advanceDirective", profile.advanceDirective?.let(::label)),
        Row("emergencyProfile.contacts", text(profile.contacts)),
        Row("emergencyProfile.implants", text(profile.implants)),
        Row("emergencyProfile.note", text(profile.note)),
    )

    fun text(text: EmergencyText): String? = when (text) {
        EmergencyText.Empty -> null
        EmergencyText.Unreadable -> localized("anamnesis.state.unreadable")
        is EmergencyText.Text -> text.value
    }

    fun label(value: EmergencyBloodType): String = when (value) {
        EmergencyBloodType.unknown -> localized("Unknown")
        EmergencyBloodType.unrecognized -> localized("anamnesis.state.unreadable")
        else -> localized("emergencyProfile.bloodType.${value.rawValue}")
    }

    fun label(value: OrganDonorStatus): String = localized(
        when (value) {
            OrganDonorStatus.yes -> "life.yes"
            OrganDonorStatus.no -> "life.no"
            OrganDonorStatus.unknown -> "life.noAnswer"
            OrganDonorStatus.unrecognized -> "anamnesis.state.unreadable"
        },
    )

    fun label(value: AdvanceDirectiveStatus): String = localized(
        when (value) {
            AdvanceDirectiveStatus.exists -> "emergencyProfile.advanceDirective.EXISTS"
            AdvanceDirectiveStatus.noDirective -> "emergencyProfile.advanceDirective.NONE"
            AdvanceDirectiveStatus.unknown -> "life.noAnswer"
            AdvanceDirectiveStatus.unrecognized -> "anamnesis.state.unreadable"
        },
    )

    /** What a picker offers: the known values, and the stored one when this build does not know it, so opening the sheet never drops it. */
    fun <Value : Any> choices(known: List<Value>, stored: Value?): List<Value> = if (stored == null || stored in known) known else known + stored
}
// omitted: emergencyprofile_medicalid_footer, t_open_apple_health_eab9, aboutMe.emergencyProfile.medicalID, heart.text.square, HKReadinessStore: Medical ID belongs to Apple's Health app
// omitted: recordID: the app shows one record only
// omitted: DemoNotice, intercept: the public demo refuses a write itself, and the sheet says so
