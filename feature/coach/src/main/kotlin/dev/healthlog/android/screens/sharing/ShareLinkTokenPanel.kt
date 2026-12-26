package dev.healthlog.android.screens.sharing

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.LocalLifecycleOwner
import dev.healthlog.android.designsystem.Font
import dev.healthlog.android.designsystem.HLBadge
import dev.healthlog.android.designsystem.HLButton
import dev.healthlog.android.designsystem.HLCard
import dev.healthlog.android.designsystem.HLCardStyle
import dev.healthlog.android.designsystem.HLColor
import dev.healthlog.android.designsystem.HLIconSize
import dev.healthlog.android.designsystem.HLLayout
import dev.healthlog.android.designsystem.HLSpace
import dev.healthlog.android.designsystem.HLTabHeaderAction
import dev.healthlog.android.designsystem.HLText
import dev.healthlog.android.designsystem.HLTextRole
import dev.healthlog.android.designsystem.Image
import dev.healthlog.android.designsystem.QRCodeImage
import dev.healthlog.android.designsystem.ShareLink
import dev.healthlog.android.designsystem.Text
import dev.healthlog.android.designsystem.TextSelection
import dev.healthlog.android.designsystem.localizedString
import dev.healthlog.android.screens.settings.sub.copySensitive
import dev.healthlog.android.stores.ShareLinkStore
import kotlinx.coroutines.delay

/**
 * The one moment a new link can be copied or handed on: the server says its
 * secret once and never again. What stands on the clipboard goes after two
 * minutes, and the store forgets the link with the page.
 */
@Composable
internal fun ShareLinkTokenPanel(store: ShareLinkStore, baseURL: String?) = Column(Modifier.fillMaxWidth(), Arrangement.spacedBy(HLLayout.cardGap)) {
    val context = LocalContext.current
    Column(verticalArrangement = Arrangement.spacedBy(HLSpace.sm)) {
        Image("checkmark.seal.fill", font = Font.hlIcon(HLIconSize.hero), foregroundStyle = HLColor.statusOK)
        store.freshLinkLabel?.let { Text(it, font = Font.hlSubhead.weight(Font.Weight.semibold), foregroundStyle = HLText.primary) }
        Text(localizedString("Send this link to your doctor. It opens a read-only view of your health record."), font = Font.hlSubhead, foregroundStyle = HLText.secondary)
        if (store.freshProtected) HLBadge(localizedString("share.protected.badge"), Modifier.testTag("shareLink.protected.badge"), icon = "lock.shield.fill", tone = HLBadge.Tone.success)
    }
    ShareLinkTokenPanel.shareURL(store, baseURL)?.let { url ->
        HLCard(style = HLCardStyle.outline) { TextSelection { Text(url, font = Font.hlFootnote.monospaced(), foregroundStyle = HLText.primary) } }
        HLButton(localizedString("Share link"), Modifier.testTag("shareLink.token.share"), systemImage = HLTabHeaderAction.shareSymbol) { ShareLink.text(context, url) }
        CopyButton("Copy link", "Copied", "shareLink.token.copy", url)
    }
    store.freshPassphrase?.ifEmpty { null }?.let { PassphraseSection(it, store.freshQrUrl) }
    HLCard(style = HLCardStyle.outline) {
        Row(horizontalArrangement = Arrangement.spacedBy(HLSpace.sm)) {
            Image("exclamationmark.triangle.fill", foregroundStyle = HLColor.statusWarn)
            Text(localizedString("This link is shown only once. We can't show it again — copy or share it now. You can always revoke it later."), HLTextRole.note)
        }
    }
}

internal object ShareLinkTokenPanel {
    /** The address of the server, or put together for one that does not send it. */
    fun shareURL(store: ShareLinkStore, baseURL: String?): String? =
        store.freshShareUrl?.ifEmpty { null } ?: store.freshToken?.let { token -> baseURL?.let { "${it.trimEnd('/')}/c/$token" } }
}

/** The word that opens the link, to be told apart from it, and both together as a picture for a camera. */
@Composable
private fun PassphraseSection(passphrase: String, qrUrl: String?) = Column(Modifier.fillMaxWidth(), Arrangement.spacedBy(HLSpace.md)) {
    Column(verticalArrangement = Arrangement.spacedBy(HLSpace.xs)) {
        Row(horizontalArrangement = Arrangement.spacedBy(HLSpace.xs), verticalAlignment = Alignment.CenterVertically) {
            Image("lock.shield.fill", font = Font.hlIcon(HLIconSize.sm), foregroundStyle = HLColor.statusOK)
            Text(localizedString("share.passphrase.title"), font = Font.hlSubhead.weight(Font.Weight.semibold), foregroundStyle = HLText.primary)
        }
        Text(localizedString("share.passphrase.subtitle"), HLTextRole.note)
    }
    HLCard(modifier = Modifier.testTag("shareLink.passphrase.value"), style = HLCardStyle.outline) {
        TextSelection {
            Text(passphrase, Modifier.fillMaxWidth(), Font.hlTitle3.monospaced(), HLText.primary, multilineTextAlignment = TextAlign.Center)
        }
    }
    CopyButton("share.passphrase.copy", "share.passphrase.copied", "shareLink.passphrase.copy", passphrase)
    if (!qrUrl.isNullOrEmpty()) {
        Column(Modifier.fillMaxWidth(), Arrangement.spacedBy(HLSpace.sm), Alignment.CenterHorizontally) {
            QRCodeImage(qrUrl, Modifier.testTag("shareLink.qr.image"), side = 200.dp)
            Text(localizedString("share.qr.caption"), Modifier.fillMaxWidth(), Font.hlFootnote, HLText.secondary, multilineTextAlignment = TextAlign.Center)
        }
    }
}

/** Says for two seconds that it was copied. */
@Composable
private fun CopyButton(word: String, done: String, identifier: String, secret: String) {
    val context = LocalContext.current
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    val haptics = LocalHapticFeedback.current
    var didCopy by remember { mutableStateOf(false) }
    LaunchedEffect(didCopy) {
        if (!didCopy) return@LaunchedEffect
        delay(2000)
        didCopy = false
    }
    HLButton(
        localizedString(if (didCopy) done else word), Modifier.testTag(identifier), systemImage = if (didCopy) "checkmark.circle.fill" else "doc.on.doc", variant = HLButton.Variant.secondary,
    ) {
        copySensitive(context, lifecycle, secret)
        haptics.performHapticFeedback(HapticFeedbackType.Confirm)
        didCopy = true
    }
}

// inlined: header, urlBox, warning, passphraseSection, copy, copyPassphrase: the parts above
// inlined: haptic 1 of 2, role note 2 of 3: one button copies both, one text role less because the caption of the code is centred
// inlined: HLButtonLabel, hlPressable: HLButton, a share sheet is opened by an action here
