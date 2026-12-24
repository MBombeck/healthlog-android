package dev.healthlog.android.screens.personalsettings

import android.content.Context
import android.graphics.Bitmap
import android.graphics.ImageDecoder
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts.PickVisualMedia
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.autofill.ContentType
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.contentType
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import dev.healthlog.android.designsystem.Button
import dev.healthlog.android.designsystem.ControlSize
import dev.healthlog.android.designsystem.DatePicker
import dev.healthlog.android.designsystem.DatePickerComponent
import dev.healthlog.android.designsystem.Font
import dev.healthlog.android.designsystem.HLColor
import dev.healthlog.android.designsystem.HLDeleteAction
import dev.healthlog.android.designsystem.HLDeleteButton
import dev.healthlog.android.designsystem.HLForm
import dev.healthlog.android.designsystem.HLFormErrorText
import dev.healthlog.android.designsystem.HLFormPicker
import dev.healthlog.android.designsystem.HLNavigationPage
import dev.healthlog.android.designsystem.HLProfileAvatar
import dev.healthlog.android.designsystem.HLRowTitle
import dev.healthlog.android.designsystem.HLSectionHeader
import dev.healthlog.android.designsystem.HLSpace
import dev.healthlog.android.designsystem.HLText
import dev.healthlog.android.designsystem.HLTextRole
import dev.healthlog.android.designsystem.Label
import dev.healthlog.android.designsystem.LabeledContent
import dev.healthlog.android.designsystem.OnChange
import dev.healthlog.android.designsystem.ProgressView
import dev.healthlog.android.designsystem.Section
import dev.healthlog.android.designsystem.Text
import dev.healthlog.android.designsystem.TextField
import dev.healthlog.android.designsystem.Toggle
import dev.healthlog.android.designsystem.font
import dev.healthlog.android.designsystem.localizedString
import dev.healthlog.android.designsystem.scrollDismissesKeyboard
import dev.healthlog.android.models.avatarInitials
import dev.healthlog.android.stores.AppContainer
import dev.healthlog.android.stores.AvatarStore
import dev.healthlog.android.stores.SettingsStore
import dev.healthlog.android.util.HLClock
import dev.healthlog.android.util.Task
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlin.math.max

/** The page of the profile on a stack; `EditProfileSheet` shows the same form in a sheet. */
@Composable
fun EditProfileScreen(container: AppContainer, onBack: () -> Unit) {
    val state = remember { EditProfileState(container.settingsStore) }
    HLNavigationPage(onBack, title = localizedString("Edit Profile"), trailing = { SavedCue(state) }) { EditProfileForm(container, state) }
}

@Composable
internal fun EditProfileForm(container: AppContainer, state: EditProfileState) {
    val settings = container.settingsStore
    val haptics = LocalHapticFeedback.current
    LaunchedEffect(settings.profile != null) { state.loadBaseline() }
    DisposableEffect(state) { onDispose { state.leave() } }
    LaunchedEffect(settings.profile?.avatarUrl) { container.avatarStore.load(avatarURLPath = settings.profile?.avatarUrl) }
    OnChange(state.saves) { _, _ -> haptics.performHapticFeedback(HapticFeedbackType.Confirm) }
    HLForm(Modifier.scrollDismissesKeyboard()) {
        AvatarSection(settings, container.avatarStore, state::signalSaved)
        IdentitySection(state)
        BodySection(state)
        PatientIdentitySection(state)
        UnitsSection(settings)
        FormatsSection(settings)
        AccountTimeZoneSection(settings)
        ProfileRejectedFieldsSection(settings.rejectedProfileFields.filterNot { EditProfileState.showsRejectionAtField(it.path) })
        settings.error?.let { error ->
            Section { Label(error.userFacingDescription, "exclamationmark.triangle.fill", Modifier.testTag("editProfile.error"), foregroundStyle = HLColor.statusBad) }
        }
    }
}

@Composable
private fun IdentitySection(state: EditProfileState) {
    val length = EditProfileState.displayNameFooterError(state.form.displayName, state.hasUserEditedDisplayName)
    Section(
        header = { HLSectionHeader(localizedString("Identity")) },
        footer = if (length == null) null else ({ HLFormErrorText(length) }),
    ) {
        FieldRow(localizedString("Display name"), localizedString("Optional"), state.form.displayName, "editProfile.displayName", autofill = ContentType.PersonFullName) { typed ->
            state.edit { it.copy(displayName = typed) }
        }
    }
}

@Composable
private fun BodySection(state: EditProfileState) = Section(
    header = { HLSectionHeader(localizedString("aboutMe.body.title")) },
    footer = {
        Text(localizedString("Used for age-based reference ranges (e.g. pulse zones)."))
        state.heightValidationError?.let { HLFormErrorText(it) }
    },
) {
    Toggle(state.hasDateOfBirth, { state.setBirthday(it) }, Modifier.testTag("editProfile.hasDateOfBirth")) { HLRowTitle(localizedString("Set date of birth")) }
    if (state.hasDateOfBirth) {
        DatePicker(
            state.dateOfBirth, { state.setBirthday(true, it) }, Modifier.testTag("editProfile.dateOfBirth"), setOf(DatePickerComponent.date),
            earliest = EditProfileState.minBirthDate, latest = HLClock.now(),
        ) { HLRowTitle(localizedString("Date of birth")) }
    }
    RejectionText(state.settings, "dateOfBirth")
    HLFormPicker(
        localizedString("Gender"), state.form.gender, { gender -> state.edit { it.copy(gender = gender) } }, GenderOption.entries, Modifier.testTag("editProfile.gender"),
    ) { localizedString(it.label) }
    FieldRow(localizedString("Height (cm)"), localizedString("Optional"), state.form.heightCm, "editProfile.heightCm", KeyboardType.Number) { typed ->
        state.edit { it.copy(heightCm = typed) }
    }
}

/** A row of the form: the name at the left, what is typed at the right. */
@Composable
internal fun FieldRow(
    label: String,
    prompt: String,
    text: String,
    identifier: String,
    keyboard: KeyboardType = KeyboardType.Text,
    capitalization: KeyboardCapitalization = KeyboardCapitalization.Words,
    autofill: ContentType? = null,
    onChange: (String) -> Unit,
) = LabeledContent({ HLRowTitle(label) }) { ProfileField(label, prompt, text, identifier, keyboard, capitalization, autofill, onChange) }

@Composable
internal fun ProfileField(
    label: String, prompt: String, text: String, identifier: String, keyboard: KeyboardType, capitalization: KeyboardCapitalization, autofill: ContentType?, onChange: (String) -> Unit,
) = TextField(
    prompt, text, onChange,
    Modifier.fillMaxWidth().testTag(identifier).semantics {
        contentDescription = label
        if (autofill != null) contentType = autofill
    },
    keyboardOptions = KeyboardOptions(capitalization = capitalization, autoCorrectEnabled = false, keyboardType = keyboard),
    multilineTextAlignment = TextAlign.End,
)

@Composable
internal fun RejectionText(settings: SettingsStore, `for`: String) {
    val field = settings.rejectedProfileFields.firstOrNull { it.path == `for` } ?: return
    HLFormErrorText(field.reasonText, Modifier.testTag("editProfile.rejection.$`for`"), HLTextRole.rowSubtitle.font)
}

// MARK: - Photo

@Composable
private fun AvatarSection(settings: SettingsStore, store: AvatarStore, onSaved: () -> Unit) {
    val context = LocalContext.current
    var pickError by remember { mutableStateOf(false) }
    var isPreparing by remember { mutableStateOf(false) }
    val picker = rememberLauncherForActivityResult(PickVisualMedia()) { uri ->
        if (uri == null) return@rememberLauncherForActivityResult
        pickError = false
        isPreparing = true
        Task {
            val picked = decode(context, uri)
            isPreparing = false
            if (picked == null) pickError = true else if (store.upload(picked)) onSaved()
        }
    }
    val hasImage = store.image != null
    val isBusy = store.isUploading || isPreparing
    Section(
        header = { HLSectionHeader(localizedString("Photo")) },
        footer = {
            val error = store.error
            when {
                pickError -> HLFormErrorText(localizedString("Could not load the selected photo."))
                error != null -> HLFormErrorText(error.userFacingDescription)
                else -> Text(localizedString("Your photo is stored on your own HealthLog server — never shared with a third party."))
            }
        },
    ) {
        Row(Modifier.fillMaxWidth().padding(vertical = HLSpace.xs), Arrangement.spacedBy(HLSpace.md), Alignment.CenterVertically) {
            HLProfileAvatar(64.dp, settings.profile?.avatarInitials ?: "?", image = remember(store.image) { store.image?.asImageBitmap() })
            Column(Modifier.weight(1f), Arrangement.spacedBy(HLSpace.xs)) {
                // The label of the picker: the weight of a row title in the tint of the app, like the row under it.
                Button(
                    { picker.launch(PickVisualMediaRequest(PickVisualMedia.ImageOnly)) }, Modifier.testTag("editProfile.avatarPicker"), enabled = !isBusy,
                ) {
                    Text(
                        localizedString(if (hasImage) "Change photo" else "Add photo"), Modifier.alpha(if (isBusy) 0.5f else 1f),
                        Font.hlSubhead.weight(Font.Weight.semibold), HLText.primary,
                    )
                }
                if (hasImage) {
                    HLDeleteButton(
                        HLDeleteButton.Form.row, HLDeleteAction.confirmed(localizedString("settings.profile.photo.remove.confirm.title")) { store.remove() },
                        Modifier.testTag("editProfile.avatarRemove"), title = localizedString("Remove photo"), enabled = !isBusy,
                    )
                }
            }
            if (isBusy) {
                Row(Modifier.semantics(mergeDescendants = true) {}.testTag("editProfile.avatarProgress"), Arrangement.spacedBy(HLSpace.xs), Alignment.CenterVertically) {
                    ProgressView(controlSize = ControlSize.small)
                    Text(localizedString("Loading photo…"), HLTextRole.rowSubtitle)
                }
            }
        }
    }
}

/** Reads the picture with its orientation. A photo of a camera is several times larger than the picture of an account ever is. */
private suspend fun decode(context: Context, uri: Uri): Bitmap? = withContext(Dispatchers.IO) {
    try {
        ImageDecoder.decodeBitmap(ImageDecoder.createSource(context.contentResolver, uri)) { decoder, info, _ ->
            decoder.allocator = ImageDecoder.ALLOCATOR_SOFTWARE
            decoder.setTargetSampleSize(max(1, max(info.size.width, info.size.height) / 2_048))
        }
    } catch (cancellation: CancellationException) {
        throw cancellation
    } catch (_: Exception) {
        null
    }
}

// inlined: avatarSection, handlePickedAvatar, loadBaseline, scheduleCommit, commitNow, commitProfile, buildPatch, signalSaved, formState, sameDay, minBirthDate, defaultBirthDate, ProfileFormState: the parts above and EditProfileState.kt
// inlined: displayNameValidationError: IdentitySection
// inlined: featureKeys: EditProfileState.offersInsuranceCountry
// inlined: HLSpace.xs 3 of 4: the foot of a Section has this gap
// inlined: font hlSubhead 1 of 2: one text says Change photo or Add photo
// omitted: t_required_4850: the display name is optional, see EditProfileFormValidator
