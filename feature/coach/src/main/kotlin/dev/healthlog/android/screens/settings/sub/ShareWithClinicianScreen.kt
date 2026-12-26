package dev.healthlog.android.screens.settings.sub

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.key
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import dev.healthlog.android.designsystem.Font
import dev.healthlog.android.designsystem.HLAccessList
import dev.healthlog.android.designsystem.HLAccessRow
import dev.healthlog.android.designsystem.HLCard
import dev.healthlog.android.designsystem.HLCardLayout
import dev.healthlog.android.designsystem.HLColor
import dev.healthlog.android.designsystem.HLDateFormat
import dev.healthlog.android.designsystem.HLInfoContent
import dev.healthlog.android.designsystem.HLLinkButton
import dev.healthlog.android.designsystem.HLNavigationPage
import dev.healthlog.android.designsystem.HLPage
import dev.healthlog.android.designsystem.HLRowDetail
import dev.healthlog.android.designsystem.HLSettingsActionRow
import dev.healthlog.android.designsystem.HLSpace
import dev.healthlog.android.designsystem.HLTabHeaderAction
import dev.healthlog.android.designsystem.HLTabHeaderActions
import dev.healthlog.android.designsystem.HLTextRole
import dev.healthlog.android.designsystem.LocalNavigationPath
import dev.healthlog.android.designsystem.Text
import dev.healthlog.android.designsystem.localizedString
import dev.healthlog.android.models.ShareLinkDTO
import dev.healthlog.android.stores.AppContainer
import dev.healthlog.android.stores.ShareLinkStore
import dev.healthlog.android.stores.SharingRoute
import dev.healthlog.android.stores.UnifiedSharingStore
import dev.healthlog.android.util.iso8601WithFractional
import dev.healthlog.android.util.localized

/** The links a doctor can open: a new one, the ones the server retired, and the ones that still work, each with the way to end it. */
@Composable
fun ShareWithClinicianScreen(container: AppContainer, onBack: () -> Unit) {
    val store = container.overview.shareLinkStore
    val path = LocalNavigationPath.current
    val create: () -> Unit = { path?.add(SharingRoute(UnifiedSharingStore.OutputForm.link)) }
    // With every return too: the page above makes the new ones.
    LaunchedEffect(store) { store.load() }
    HLNavigationPage(onBack, title = localizedString("Share with clinician"), actions = HLTabHeaderActions(HLTabHeaderAction.info(info(store), "settings.shareLinks.info"))) {
        HLPage {
            HLCard {
                Column(verticalArrangement = Arrangement.spacedBy(HLSpace.sm)) {
                    HLSettingsActionRow(localizedString("New share link"), HLSettingsActionRow.Presents.push, Modifier.testTag("settings.shareLinks.create"), action = create)
                    store.error?.let { Text(it, Modifier.testTag("settings.shareLinks.error"), Font.hlFootnote, HLColor.statusBad) }
                }
            }
            if (store.retiredLinks.isNotEmpty()) RetiredCard(store.retiredLinks, create)
            // Without an answer nobody can say that no link is open.
            if (store.error == null || store.links.isNotEmpty()) HLCard(localizedString("Active links"), layout = HLCardLayout.rows) {
                HLAccessList(
                    store.activeLinks, { it.id }, isLoading = store.isLoading && store.links.isEmpty(), empty = localizedString("No active share links."),
                    emptyIdentifier = "settings.shareLinks.empty",
                ) { link -> ShareLinkRow(link) { store.revoke(link.id) } }
            }
        }
    }
}

@Composable
private fun info(store: ShareLinkStore) = HLInfoContent(
    title = localizedString("Share with clinician"),
    identifier = "settings.shareLinks.info.sheet",
    about = localizedString("settings.shareLinks.info.about"),
    sections = if (store.retiredLinks.isEmpty()) emptyList() else listOf(HLInfoContent.Section(localizedString("shareLink.retired.title"), listOf(localizedString("shareLink.remint.body")))),
)

/** Closed by the server: what they showed has to be chosen anew. */
@Composable
private fun RetiredCard(links: List<ShareLinkDTO>, create: () -> Unit) = HLCard(localizedString("shareLink.retired.title"), subtitle = localizedString("shareLink.retired.subtitle")) {
    Column(verticalArrangement = Arrangement.spacedBy(HLSpace.md)) {
        for (link in links) {
            key(link.id) {
                Column {
                    Text(link.label, HLTextRole.rowTitle)
                    HLLinkButton(
                        localizedString("shareLink.retired.action"), Modifier.testTag("settings.shareLinks.retired.remint"), alignment = HLLinkButton.Alignment.leading, action = create,
                    )
                }
            }
        }
    }
}

/** Until when it works, and whether anyone has opened it. */
@Composable
fun ShareLinkRow(link: ShareLinkDTO, onRevoke: suspend () -> Unit) = HLAccessRow(
    link.label, "settings.shareLinks.revoke", SettingsRevokeAction.shareLink(onRevoke),
    detail = HLRowDetail.joined(listOf(ShareLinkRow.expiryText(link), ShareLinkRow.openedText(link.accessCount))),
)

object ShareLinkRow {
    fun openedText(count: Int): String = if (count > 0) localized("shareLink.row.opened %lld", count) else localized("shareLink.row.neverOpened")

    fun expiryText(link: ShareLinkDTO): String =
        iso8601WithFractional(link.expiresAt)?.let { localized("Until %@", HLDateFormat.date(it)) } ?: localized("Expires soon")
}

// inlined: connectedBody, createCard, retiredCard, linksCard, ShareLinkDateFormat: the parts above and `iso8601WithFractional`
// inlined: parse: iso8601WithFractional
// inlined: UnifiedSharingScreen: SharingRoute with the form of a link
