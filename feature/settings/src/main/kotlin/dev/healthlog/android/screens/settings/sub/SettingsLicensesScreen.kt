package dev.healthlog.android.screens.settings.sub

import android.content.Context
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.produceState
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.platform.testTag
import dev.healthlog.android.designsystem.HLCard
import dev.healthlog.android.designsystem.HLCardLayout
import dev.healthlog.android.designsystem.HLNavigationPage
import dev.healthlog.android.designsystem.HLObjectCard
import dev.healthlog.android.designsystem.HLPage
import dev.healthlog.android.designsystem.HLRow
import dev.healthlog.android.designsystem.HLRowAccessory
import dev.healthlog.android.designsystem.HLRowDetail
import dev.healthlog.android.designsystem.HLSettingsActionRow
import dev.healthlog.android.designsystem.HLSettingsStatRow
import dev.healthlog.android.designsystem.HLSpace
import dev.healthlog.android.designsystem.HLTextRole
import dev.healthlog.android.designsystem.HlRowLink
import dev.healthlog.android.designsystem.LocalDismiss
import dev.healthlog.android.designsystem.LocalNavigationPath
import dev.healthlog.android.designsystem.PushedPage
import dev.healthlog.android.designsystem.Text
import dev.healthlog.android.designsystem.localizedString
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** Under which terms the app stands, and each library in it. */
@Composable
fun SettingsLicensesScreen(onBack: () -> Unit) = HLNavigationPage(onBack, Modifier.testTag("settings.licenses"), title = localizedString("settings.about.licenses")) {
    val context = LocalContext.current
    val path = LocalNavigationPath.current
    val packages by produceState(emptyList<ThirdPartyLicense>()) { value = ThirdPartyLicenseCatalog.decode(asset(context, ThirdPartyLicenseCatalog.resourceName)) }
    HLPage {
        AppCard()
        if (packages.isNotEmpty()) {
            HLCard(localizedString("settings.licenses.packages"), Modifier.testTag("settings.licenses.packages"), layout = HLCardLayout.rows) {
                for (item in packages) {
                    key(item.identity) {
                        HlRowLink({ path?.add(PushedPage { SettingsLicenseDetailScreen(item, LocalDismiss.current) }) }, Modifier.testTag("settings.licenses.package.${item.identity}")) {
                            HLRow(item.name, detail = HLRowDetail.text(item.license, item.version), accessory = HLRowAccessory.Chevron)
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun AppCard() = HLCard("HealthLog", layout = HLCardLayout.rows) {
    val openURL = LocalUriHandler.current
    Column(verticalArrangement = Arrangement.spacedBy(HLSpace.xs)) {
        Text(localizedString("settings.licenses.appLicense"), HLTextRole.prose)
        SelectionContainer { Text(HealthLogAppLicense.requiredNotice, HLTextRole.note) }
    }
    HLSettingsActionRow(localizedString("settings.licenses.licenseTerms"), HLSettingsActionRow.Presents.external, Modifier.testTag("settings.licenses.appLicenseLink")) {
        openURL.openUri(HealthLogAppLicense.licenseURL)
    }
    HLSettingsActionRow(localizedString("settings.licenses.sourceCode"), HLSettingsActionRow.Presents.external, Modifier.testTag("settings.licenses.sourceCodeLink")) {
        openURL.openUri(HealthLogAppLicense.sourceCodeURL)
    }
}

@Composable
fun SettingsLicenseDetailScreen(item: ThirdPartyLicense, onBack: () -> Unit) = HLNavigationPage(onBack, Modifier.testTag("settings.licenses.detail"), title = item.name) {
    val context = LocalContext.current
    val openURL = LocalUriHandler.current
    val text by produceState("", item) { value = withContext(Dispatchers.Default) { ThirdPartyLicense.reflowed(asset(context, item.text).decodeToString()) } }
    HLPage {
        HLObjectCard(item.name, layout = HLCardLayout.rows) {
            if (item.version.isNotEmpty()) HLSettingsStatRow(localizedString("Version"), item.version)
            HLSettingsStatRow(localizedString("settings.licenses.licenseType"), item.license)
            HLSettingsActionRow(localizedString("settings.licenses.sourceCode"), HLSettingsActionRow.Presents.external, Modifier.testTag("settings.licenses.detail.sourceLink")) {
                openURL.openUri(item.source)
            }
        }
        TextCard(localizedString("settings.licenses.text"), text, "settings.licenses.detail.text")
        item.notice?.let { TextCard(localizedString("settings.licenses.notice"), ThirdPartyLicense.reflowed(it), "settings.licenses.detail.notice") }
    }
}

@Composable
private fun TextCard(title: String, text: String, identifier: String) = HLCard(title, Modifier.testTag(identifier)) {
    SelectionContainer { Text(text, HLTextRole.prose, Modifier.fillMaxWidth()) }
}

private suspend fun asset(context: Context, name: String): ByteArray = withContext(Dispatchers.IO) { context.assets.open(name).use { it.readBytes() } }

// inlined: appCard, packagesCard: the parts above
