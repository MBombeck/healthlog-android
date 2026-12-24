package dev.healthlog.android.screens.settings.sub

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.platform.testTag
import dev.healthlog.android.designsystem.ControlSize
import dev.healthlog.android.designsystem.Font
import dev.healthlog.android.designsystem.HLAdaptiveSegmentedPicker
import dev.healthlog.android.designsystem.HLButton
import dev.healthlog.android.designsystem.HLCard
import dev.healthlog.android.designsystem.HLCardLayout
import dev.healthlog.android.designsystem.HLColor
import dev.healthlog.android.designsystem.HLNavigationPage
import dev.healthlog.android.designsystem.HLPage
import dev.healthlog.android.designsystem.HLRowButton
import dev.healthlog.android.designsystem.HLRowIndicator
import dev.healthlog.android.designsystem.HLRowLayout
import dev.healthlog.android.designsystem.HLSettingsActionRow
import dev.healthlog.android.designsystem.HLSpace
import dev.healthlog.android.designsystem.HLTextRole
import dev.healthlog.android.designsystem.LocalNavigationPath
import dev.healthlog.android.designsystem.ProgressView
import dev.healthlog.android.designsystem.ShareLink
import dev.healthlog.android.designsystem.Text
import dev.healthlog.android.designsystem.localizedString
import dev.healthlog.android.designsystem.rememberPageStore
import dev.healthlog.android.screens.settings.PlateField
import dev.healthlog.android.screens.settings.PlateKind
import dev.healthlog.android.screens.settings.StepUpConfirmation
import dev.healthlog.android.screens.settings.WebArea
import dev.healthlog.android.screens.settings.messageTint
import dev.healthlog.android.screens.settings.open
import dev.healthlog.android.services.ExportService
import dev.healthlog.android.stores.AppContainer
import dev.healthlog.android.stores.ExportStore
import dev.healthlog.android.stores.SettingsRoute
import dev.healthlog.android.stores.StepUpRetry
import dev.healthlog.android.stores.makeExportStore
import dev.healthlog.android.util.HLError
import dev.healthlog.android.util.Task
import dev.healthlog.android.util.characterCount
import dev.healthlog.android.util.localized
import kotlinx.coroutines.CancellationException
import java.io.File

/** Everything recorded, as a file to keep. The report for a doctor is on its own page. */
@Composable
fun SettingsExportScreen(container: AppContainer, onBack: () -> Unit) = HLNavigationPage(onBack, title = localizedString("Export")) {
    val path = LocalNavigationPath.current
    val openURL = LocalUriHandler.current
    HLPage {
        HLCard(layout = HLCardLayout.rows) {
            HLSettingsActionRow(
                localizedString("settings.export.share_with_doctor.title"), HLSettingsActionRow.Presents.external, Modifier.testTag("settings.export.shareWithDoctorRow"),
                subtitle = localizedString("settings.export.share_with_doctor.rowSubtitle"),
            ) { openURL.open(WebArea.shareWithDoctor, container.configuredServer) }
        }
        FullBackupExportCard(container)
        EncryptedBackupExportCard(container)
        HLCard(layout = HLCardLayout.rows) {
            HLSettingsActionRow(
                localizedString("import.card.title"), HLSettingsActionRow.Presents.push, Modifier.testTag("settings.export.importRow"),
                subtitle = localizedString("import.card.subtitle"),
            ) { path?.add(SettingsRoute.importData) }
        }
        DomainCSVExportCard(container, ExportService.Domain.measurements, localizedString("Measurements (CSV)"))
        DomainCSVExportCard(container, ExportService.Domain.mood, localizedString("Mood (CSV)"))
        DomainCSVExportCard(container, ExportService.Domain.medications, localizedString("Medications (CSV)"))
    }
}

/**
 * The `@State` the three cards of iOS write out: one run at a time, its file,
 * and what went wrong. Kept with the page, so an export that ends while another
 * tab is in front still has its file to share.
 */
@Stable
private class ExportRun(private val container: AppContainer) {
    var isWorking by mutableStateOf(false)
        private set
    var file: File? by mutableStateOf(null)
        private set
    var errorMessage: String? by mutableStateOf(null)
        private set
    val stepUp = StepUpRetry()

    suspend fun run(download: suspend ExportStore.() -> File) {
        if (isWorking) return
        isWorking = true
        errorMessage = null
        file = null
        try {
            file = container.makeExportStore().download()
        } catch (cancellation: CancellationException) {
            throw cancellation
        } catch (error: HLError) {
            errorMessage = if (stepUp.requestIfProofRefusal(error)) StepUpRetry.requiredMessage else error.userFacingDescription
        } catch (_: Exception) {
            errorMessage = localized("Couldn't export. Please try again.")
        } finally {
            isWorking = false
        }
    }
}

/** The way out for the file, and why there is none. */
@Composable
private fun ExportOutcome(run: ExportRun, shareIdentifier: String) {
    val context = LocalContext.current
    run.file?.let { file ->
        HLButton(localizedString("Share file"), Modifier.testTag(shareIdentifier), systemImage = "square.and.arrow.up", variant = HLButton.Variant.secondary) {
            ShareLink.file(context, file)
        }
    }
    run.errorMessage?.let { Text(it, font = Font.hlFootnote, foregroundStyle = StepUpRetry.messageTint(`for` = it)) }
}

@Stable
private class FullBackupState(container: AppContainer) {
    val run = ExportRun(container)
    var format by mutableStateOf(ExportService.BackupFormat.json)
}

@Composable
private fun FullBackupExportCard(container: AppContainer) {
    val state = rememberPageStore("fullBackup") { FullBackupState(container) }
    val run = state.run
    suspend fun runExport() = run.run { downloadFullBackup(state.format, elevation = run.stepUp.take()) }
    HLCard(localizedString("Full backup (JSON / CSV)")) {
        Column(verticalArrangement = Arrangement.spacedBy(HLSpace.md)) {
            HLAdaptiveSegmentedPicker(localizedString("Format"), ExportService.BackupFormat.entries, state.format, { state.format = it }, { it.rawValue.uppercase() })
            HLButton(
                localizedString("export.create.button"), Modifier.testTag("export.create.button"), systemImage = "square.and.arrow.down",
                variant = HLButton.Variant.secondary, isLoading = run.isWorking,
            ) { Task { runExport() } }
            ExportOutcome(run, "settings.export.full.share")
        }
    }
    StepUpConfirmation(container, run.stepUp) { runExport() }
}

object EncryptedBackupPassphrase {
    const val minLength = 12

    fun isLongEnough(passphrase: String): Boolean = passphrase.characterCount >= minLength

    fun matches(passphrase: String, confirmation: String): Boolean = passphrase.isNotEmpty() && passphrase == confirmation

    fun isAcceptable(passphrase: String, confirmation: String): Boolean = isLongEnough(passphrase) && matches(passphrase, confirmation)
}

/** The passphrase never leaves the memory of this page, not even into the state the system saves, and no one can look it up later. */
@Stable
private class EncryptedBackupState(container: AppContainer) {
    val run = ExportRun(container)
    var passphrase by mutableStateOf("")
    var confirmPassphrase by mutableStateOf("")

    suspend fun runExport() {
        run.run { downloadEncryptedBackup(passphrase, elevation = run.stepUp.take()) }
        if (run.file != null) {
            passphrase = ""
            confirmPassphrase = ""
        }
    }
}

@Composable
private fun EncryptedBackupExportCard(container: AppContainer) {
    val state = rememberPageStore("encryptedBackup") { EncryptedBackupState(container) }
    val run = state.run
    val passphrase = state.passphrase
    val confirmPassphrase = state.confirmPassphrase
    HLCard(localizedString("export.encrypted.title"), subtitle = localizedString("export.encrypted.subtitle"), footer = localizedString("export.encrypted.footer")) {
        Column(verticalArrangement = Arrangement.spacedBy(HLSpace.md)) {
            PlateField(
                null, passphrase, { state.passphrase = it }, PlateKind.newPassword, Modifier.testTag("export.encrypted.passphrase"),
                spoken = null, prompt = localizedString("export.encrypted.passphrase.placeholder"),
            )
            PlateField(
                null, confirmPassphrase, { state.confirmPassphrase = it }, PlateKind.newPassword, Modifier.testTag("export.encrypted.confirm"),
                spoken = null, prompt = localizedString("export.encrypted.confirm.placeholder"),
            )
            if (passphrase.isNotEmpty() && !EncryptedBackupPassphrase.isLongEnough(passphrase)) {
                Text(localizedString("export.encrypted.tooShort %lld", EncryptedBackupPassphrase.minLength), HLTextRole.note, Modifier.testTag("export.encrypted.tooShort"))
            }
            if (confirmPassphrase.isNotEmpty() && !EncryptedBackupPassphrase.matches(passphrase, confirmPassphrase)) {
                Text(localizedString("export.encrypted.mismatch"), font = Font.hlFootnote, foregroundStyle = HLColor.statusBad)
            }
            HLButton(
                localizedString("export.encrypted.button"), Modifier.testTag("export.encrypted.button"), systemImage = "lock.fill",
                variant = HLButton.Variant.secondary, isLoading = run.isWorking,
                enabled = EncryptedBackupPassphrase.isAcceptable(passphrase, confirmation = confirmPassphrase) && !run.isWorking,
            ) { Task { state.runExport() } }
            ExportOutcome(run, "export.encrypted.share")
        }
    }
    StepUpConfirmation(container, run.stepUp) { state.runExport() }
}

@Composable
private fun DomainCSVExportCard(container: AppContainer, domain: ExportService.Domain, title: String) {
    val run = rememberPageStore("csv ${domain.rawValue}") { ExportRun(container) }
    HLCard(title) {
        Column(verticalArrangement = Arrangement.spacedBy(HLSpace.sm)) {
            HLRowButton({ Task { run.run { downloadDomainCSV(domain) } } }, Modifier.testTag("settings.export.csv.${domain.rawValue}"), !run.isWorking) {
                HLRowLayout(
                    localizedString(if (run.isWorking) "Preparing…" else "Download CSV"),
                    indicator = if (run.isWorking) HLRowIndicator.Hidden else HLRowIndicator.Symbol("square.and.arrow.down"),
                    trailing = if (run.isWorking) ({ ProgressView(controlSize = ControlSize.small) }) else null,
                )
            }
            ExportOutcome(run, "settings.export.csv.${domain.rawValue}.share")
        }
    }
}

// inlined: shareWithDoctorCard, domainExportSection, ImportDataCard, ExportFormat, json, csv, label, serviceFormat, HLButtonLabel, SecureField, runExport: the parts above
// inlined: ImportDataScreen, hlPressable, hlSecretEntry: a route, HLButton and PlateField
// omitted: UnifiedSharingScreen: the page for a doctor opens in the browser until the sharing package comes
// omitted: waveform.path.ecg, face.smiling, pills: iOS hands the three cards an icon that none of them draws
// inlined: font hlFootnote 2 of 4: one line says what went wrong with a file, whichever card it belongs to
