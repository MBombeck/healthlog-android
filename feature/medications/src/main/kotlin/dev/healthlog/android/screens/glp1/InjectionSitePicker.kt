package dev.healthlog.android.screens.glp1

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.semantics
import dev.healthlog.android.designsystem.HLButton
import dev.healthlog.android.designsystem.HLButtonPair
import dev.healthlog.android.designsystem.HLCard
import dev.healthlog.android.designsystem.HLCardLayout
import dev.healthlog.android.designsystem.HLDateFormat
import dev.healthlog.android.designsystem.HLDeleteAction
import dev.healthlog.android.designsystem.HLFormErrorText
import dev.healthlog.android.designsystem.HLLayout
import dev.healthlog.android.designsystem.HLRow
import dev.healthlog.android.designsystem.HLRowAccessory
import dev.healthlog.android.designsystem.HLRowButton
import dev.healthlog.android.designsystem.HLSectionHeader
import dev.healthlog.android.designsystem.HLSectionRank
import dev.healthlog.android.designsystem.HLSourcesLink
import dev.healthlog.android.designsystem.HLSpace
import dev.healthlog.android.designsystem.HLTextRole
import dev.healthlog.android.designsystem.HLTimeFormat
import dev.healthlog.android.designsystem.HlDeleteConfirmation
import dev.healthlog.android.designsystem.Text
import dev.healthlog.android.designsystem.ViewThatFits
import dev.healthlog.android.designsystem.localizedString
import dev.healthlog.android.medicalsources.MedicalSourceTopic
import dev.healthlog.android.models.InjectionSite
import dev.healthlog.android.models.Medication
import dev.healthlog.android.stores.InjectionSitePrefsStore
import dev.healthlog.android.util.Task
import dev.healthlog.android.util.UserDefaults
import java.time.Instant

/**
 * Where the last dose went in: the body, the next site of the rotation, and the
 * site to set on the last dose. Below it what was once written down without a
 * dose, and the sites of the last weeks.
 */
@Composable
fun InjectionSitePicker(store: InjectionSiteStore, injectionPrefs: InjectionSitePrefsStore, medication: Medication) {
    var stagedSite: InjectionSite? by remember { mutableStateOf(null) }
    val allowed = injectionPrefs.offeredSites(medication)
    val suggested = store.suggestedNextSite?.takeIf { it in allowed }
    LaunchedEffect(Unit) { injectionPrefs.refresh() }
    HlDeleteConfirmation {
        Column(Modifier.fillMaxWidth(), Arrangement.spacedBy(HLLayout.cardGap)) {
            HLSectionHeader(localizedString("Injektionsstelle"), rank = HLSectionRank.area)
            HLCard {
                Column(Modifier.fillMaxWidth(), Arrangement.spacedBy(HLSpace.md)) {
                    if (suggested != null) RotationLine(suggested)
                    LastInjectionLine(store)
                    InjectionBodyMap(allowed, store.lastUsedSite, suggested, stagedSite) { site ->
                        if (store.canSetSite && site in allowed) stagedSite = if (stagedSite == site) null else site
                    }
                    store.notice?.let { HLFormErrorText(it) }
                    SiteActions(store, stagedSite) { stagedSite = null }
                }
            }
            OffersCard(store)
            HistoryCard(store)
        }
    }
}

@Composable
private fun RotationLine(site: InjectionSite) {
    val text = localizedString("Vorschlag laut Rotationsplan: %@", site.localizedLabel)
    ViewThatFits(
        forms = listOf(
            {
                Row(horizontalArrangement = Arrangement.spacedBy(HLSpace.sm), verticalAlignment = Alignment.CenterVertically) {
                    Text(text, HLTextRole.prose)
                    HLSourcesLink(MedicalSourceTopic.InjectionRotation)
                }
            },
            {
                Column(Modifier.fillMaxWidth()) {
                    Text(text, HLTextRole.prose)
                    HLSourcesLink(MedicalSourceTopic.InjectionRotation)
                }
            },
        ),
    )
}

@Composable
private fun LastInjectionLine(store: InjectionSiteStore) {
    val takenAt = store.lastInjection?.takenAt
    val site = store.lastInjectionSite
    Text(
        when {
            takenAt == null -> localizedString("glp1.site.noDose")
            site != null -> localizedString("glp1.site.lastInjection.withSite", moment(takenAt), site.localizedLabel)
            else -> localizedString("glp1.site.lastInjection.noSite", moment(takenAt))
        },
        HLTextRole.footnote,
    )
}

@Composable
private fun SiteActions(store: InjectionSiteStore, staged: InjectionSite?, onDone: () -> Unit) {
    if (staged != null) {
        Text(localizedString("Selected: %@", staged.localizedLabel), HLTextRole.prose)
        HLButtonPair(
            primary = {
                HLButton(localizedString("glp1.site.setOnLastInjection"), Modifier.testTag("glp1.site.setOnLastInjection"), isLoading = store.isSaving) {
                    Task { if (store.setSiteOnLastInjection(staged)) onDone() }
                }
            },
            secondary = { HLButton(localizedString("Reset"), variant = HLButton.Variant.secondary, action = onDone) },
        )
    } else if (store.canSetSite && store.lastInjectionSite != null) {
        HLButton(
            localizedString("glp1.site.clearOnLastInjection"), Modifier.testTag("glp1.site.clearOnLastInjection"), variant = HLButton.Variant.secondary,
        ) { Task { store.setSiteOnLastInjection(null) } }
    }
}

@Composable
private fun OffersCard(store: InjectionSiteStore) {
    val offers = store.offers
    if (offers.isEmpty()) return
    val hint = localizedString("glp1.site.offer.hint")
    Column(Modifier.fillMaxWidth(), Arrangement.spacedBy(HLSpace.sm)) {
        HLCard(layout = HLCardLayout.rows) {
            for (offer in offers) key(offer.id) {
                HLRowButton({ Task { store.apply(offer) } }, Modifier.semantics { onClick(hint, null) }) {
                    HLRow(
                        offer.site.localizedLabel, detail = localizedString("glp1.site.offer.detail", moment(offer.takenAt)),
                        accessory = HLRowAccessory.Symbol("plus.circle"),
                    )
                }
            }
        }
        Text(localizedString("glp1.site.offers.footer"), HLTextRole.footnote)
    }
}

@Composable
private fun HistoryCard(store: InjectionSiteStore) {
    val history = store.mergedHistory
    if (history.isEmpty()) return
    val title = localizedString("Delete entry?")
    val message = localizedString("The history entry will be removed. This action cannot be undone.")
    HLCard(layout = HLCardLayout.rows) {
        for (record in history) key(record.id) {
            // One that stands on a dose is changed with the dose.
            val delete = if (record.source == InjectionSiteRecord.Source.local) HLDeleteAction.confirmed(title, message) { store.delete(record.id) } else null
            Glp1RowActions(delete = delete) { HLRow(record.site.localizedLabel, detail = moment(record.`when`)) }
        }
    }
}

private fun moment(date: Instant): String = "${HLDateFormat.dayMonth(date)}, ${HLTimeFormat.time(date, UserDefaults.standard)}"

// inlined: OfferRow, HistoryRow, bodyMapCard, actions, deleteAction: composables of the file
// inlined: role footnote 2 of 3: LastInjectionLine says both sentences in one text
