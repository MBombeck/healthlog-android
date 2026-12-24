package dev.healthlog.android.screens.settings.sub

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.os.PersistableBundle
import androidx.activity.compose.LocalActivity
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.withResumed
import dev.healthlog.android.designsystem.Font
import dev.healthlog.android.designsystem.HLAdaptiveSegmentedPicker
import dev.healthlog.android.designsystem.HLCard
import dev.healthlog.android.designsystem.HLDateFormat
import dev.healthlog.android.designsystem.HLIdentifierText
import dev.healthlog.android.designsystem.HLPage
import dev.healthlog.android.designsystem.HLRow
import dev.healthlog.android.designsystem.HLRowAccessory
import dev.healthlog.android.designsystem.HLRowButton
import dev.healthlog.android.designsystem.HLSheetAction
import dev.healthlog.android.designsystem.HLSheetScaffold
import dev.healthlog.android.designsystem.HLText
import dev.healthlog.android.designsystem.HLTextRole
import dev.healthlog.android.designsystem.LocalDismiss
import dev.healthlog.android.designsystem.Text
import dev.healthlog.android.designsystem.TextField
import dev.healthlog.android.designsystem.localizedString
import dev.healthlog.android.models.ApiTokenMintResponse
import dev.healthlog.android.models.McpTokenScope
import dev.healthlog.android.screens.settings.StepUpConfirmation
import dev.healthlog.android.screens.settings.messageTint
import dev.healthlog.android.stores.AppContainer
import dev.healthlog.android.stores.McpStore
import dev.healthlog.android.stores.StepUpRetry
import dev.healthlog.android.util.Task
import dev.healthlog.android.util.trimmingWhitespacesAndNewlines
import kotlinx.coroutines.delay

/** A key for an assistant that is set up by hand. */
@Composable
fun McpTokenMintSheet(container: AppContainer, store: McpStore) {
    var name by remember { mutableStateOf("") }
    var scope by remember { mutableStateOf(McpTokenScope.read) }
    val isNamed = name.trimmingWhitespacesAndNewlines().isNotEmpty()
    DisposableEffect(store) { onDispose { store.abandonMint() } }
    HLSheetScaffold(
        localizedString("New connector token"), action = HLSheetAction.confirm(localizedString("Create"), isEnabled = isNamed) { store.mintToken(name = name, scope = scope) },
        isDirty = isNamed, isBusy = store.isMinting, confirmIdentifier = "settings.mcp.mint.submit",
    ) {
        val dismiss = LocalDismiss.current
        HLPage {
            HLCard(localizedString("Name")) {
                val prompt = localizedString("e.g. My health dashboard")
                val spoken = localizedString("Name")
                TextField(
                    prompt, name, { name = it }, Modifier.fillMaxWidth().testTag("settings.mcp.mint.name").semantics { contentDescription = spoken }, Font.hlSubhead, HLText.primary,
                    keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.None, autoCorrectEnabled = false),
                )
            }
            HLCard(localizedString("Access")) {
                HLAdaptiveSegmentedPicker(
                    localizedString("Access"), McpTokenScope.entries, scope, { scope = it },
                    { localizedString(if (it == McpTokenScope.read) "Read only" else "Read and write") }, Modifier.testTag("settings.mcp.mint.scope"),
                )
                Text(
                    localizedString(
                        if (scope == McpTokenScope.read) {
                            "The assistant can read your health record. It cannot change anything."
                        } else {
                            "The assistant can also add entries. Only grant this if you actually need it."
                        },
                    ),
                    HLTextRole.note,
                )
            }
            store.error?.let { Text(it, font = Font.hlFootnote, foregroundStyle = StepUpRetry.messageTint(`for` = it)) }
        }
        StepUpConfirmation(container, store.stepUp, waiveWhen = { !McpStore.accountNeedsProof(it) }, onWaived = store::waiveProof) {
            if (store.mintToken(name = name, scope = scope)) dismiss()
        }
    }
}

/** The one time the secret is shown. The list never carries it. */
@Composable
fun McpTokenRevealSheet(fresh: ApiTokenMintResponse) {
    val context = LocalContext.current
    val haptics = LocalHapticFeedback.current
    val lifecycle = (LocalActivity.current as? LifecycleOwner)?.lifecycle
    var didCopy by remember { mutableStateOf(false) }
    HLSheetScaffold(localizedString("Your new token"), action = HLSheetAction.done()) {
        HLPage {
            HLCard(localizedString("Shown once")) {
                HLIdentifierText(fresh.token, Modifier.fillMaxWidth().testTag("settings.mcp.reveal.token"), style = Font.TextStyle.footnote, monospaced = true)
                HLRowButton(
                    {
                        copySensitive(context, lifecycle, fresh.token)
                        haptics.performHapticFeedback(HapticFeedbackType.Confirm)
                        didCopy = true
                        Task {
                            delay(2_000)
                            didCopy = false
                        }
                    },
                    Modifier.testTag("settings.mcp.reveal.copy"),
                ) { HLRow(localizedString(if (didCopy) "Copied" else "Copy token"), accessory = HLRowAccessory.Symbol(if (didCopy) "checkmark" else "doc.on.doc")) }
            }
            fresh.expiresAt?.let { HLCard(localizedString("Expires")) { Text(HLDateFormat.date(it), HLTextRole.factLabel) } }
        }
    }
}

/**
 * A secret on the clipboard: the system does not show it in its preview, and it
 * goes after two minutes. An app that is not in front may not look at the
 * clipboard, it seems empty to it. Then the secret goes with the return, unless
 * something else was copied since.
 *
 * @param lifecycle of the window; the page may be gone long before
 */
internal fun copySensitive(context: Context, lifecycle: Lifecycle?, text: String) {
    val clipboard = context.getSystemService(ClipboardManager::class.java) ?: return
    val clip = ClipData.newPlainText(SENSITIVE_LABEL, text)
    clip.description.extras = PersistableBundle().apply { putBoolean(EXTRA_IS_SENSITIVE, true) }
    clipboard.setPrimaryClip(clip)
    Task {
        delay(120_000)
        lifecycle?.withResumed {}
        // The clipboard opens with the focus of the window, a moment after the return.
        delay(500)
        if (clipboard.primaryClipDescription?.label?.toString() == SENSITIVE_LABEL) clipboard.clearPrimaryClip()
    }
}

private const val SENSITIVE_LABEL = "HealthLog"

/** `ClipDescription.EXTRA_IS_SENSITIVE`, which has its name only from Android 13 on; before, the keyboards read it all the same. */
private const val EXTRA_IS_SENSITIVE = "android.content.extra.IS_SENSITIVE"

// inlined: mint, trimmedName, scopeExplanation, copy, haptic: the parts above
