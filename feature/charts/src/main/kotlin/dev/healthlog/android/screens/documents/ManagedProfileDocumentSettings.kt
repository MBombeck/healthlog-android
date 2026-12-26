package dev.healthlog.android.screens.documents

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.semantics.error
import dev.healthlog.android.designsystem.HLFormErrorText
import dev.healthlog.android.designsystem.HLSectionHeader
import dev.healthlog.android.designsystem.HLSectionRank
import dev.healthlog.android.designsystem.HLSettingsToggleRow
import dev.healthlog.android.designsystem.Section
import dev.healthlog.android.designsystem.localizedString
import dev.healthlog.android.models.AccountAccess
import dev.healthlog.android.models.documents.isGuardianOfManagedProfile
import dev.healthlog.android.repositories.RecordSettingsRepository
import dev.healthlog.android.util.HLError
import dev.healthlog.android.util.Task
import dev.healthlog.android.util.value
import kotlinx.coroutines.CancellationException

/**
 * Whether the documents of a managed profile are read by themselves. Only its
 * guardian sees the switch, and turning it on is their standing consent for the
 * profile. The AI is the one of the server, never a key of the guardian.
 */
@Composable
fun ManagedProfileDocumentSettingsSection(repository: RecordSettingsRepository) {
    var isOn by remember { mutableStateOf(false) }
    var loaded by remember { mutableStateOf(false) }
    var isSaving by remember { mutableStateOf(false) }
    var failure: String? by remember { mutableStateOf(null) }
    LaunchedEffect(repository) {
        try {
            isOn = repository.documentSettings().autoAiRead
            loaded = true
            failure = null
        } catch (cancellation: CancellationException) {
            throw cancellation
        } catch (error: Exception) {
            failure = HLError.userFacingText(error)
        }
    }
    fun save(value: Boolean) {
        val previous = isOn
        isOn = value
        isSaving = true
        Task {
            try {
                isOn = repository.setAutoAiRead(value).autoAiRead
                failure = null
            } catch (cancellation: CancellationException) {
                throw cancellation
            } catch (error: Exception) {
                isOn = previous
                failure = HLError.userFacingText(error)
            } finally {
                isSaving = false
            }
        }
    }
    Section(header = { HLSectionHeader(localizedString("documents.managed.header"), rank = HLSectionRank.group) }) {
        HLSettingsToggleRow(
            localizedString("documents.managed.autoRead.title"), localizedString("documents.managed.autoRead.description"), isOn, ::save, isBusy = isSaving, isEnabled = loaded && !isSaving,
            accessibilityID = "documents.managed.autoRead",
        )
        failure?.let { HLFormErrorText(it) }
    }
}

object ManagedProfileContext {
    /** Whether the person acts as the guardian of a managed profile. */
    fun isGuardian(access: AccountAccess?): Boolean = access?.active?.isGuardianOfManagedProfile == true
}
