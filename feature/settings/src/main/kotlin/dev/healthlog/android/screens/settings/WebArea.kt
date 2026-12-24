package dev.healthlog.android.screens.settings

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.platform.UriHandler
import androidx.compose.ui.platform.testTag
import dev.healthlog.android.designsystem.HLButton
import dev.healthlog.android.designsystem.HLCard
import dev.healthlog.android.designsystem.HLCardLayout
import dev.healthlog.android.designsystem.HLEmptyState
import dev.healthlog.android.designsystem.HLLayout
import dev.healthlog.android.designsystem.HLNavigationPage
import dev.healthlog.android.designsystem.HLPage
import dev.healthlog.android.designsystem.HLRowIndicator
import dev.healthlog.android.designsystem.HLTabHeader
import dev.healthlog.android.designsystem.LocalSafeAreaInsets
import dev.healthlog.android.designsystem.hlScreenBackground
import dev.healthlog.android.designsystem.localizedString
import dev.healthlog.android.designsystem.pageInsets
import dev.healthlog.android.services.ConfiguredServerSnapshot
import dev.healthlog.android.util.absoluteString
import dev.healthlog.android.util.appendingPathComponent

/**
 * An area that this app does not have yet. The person's own server has it in
 * the browser, so the way there is never a dead end. Has no counterpart on iOS;
 * each entry goes when its screen comes.
 */
enum class WebArea(internal val path: String) {
    home("/"),
    insights("/insights"),
    measurements("/measurements"),
    mood("/mood"),
    illness("/illness"),
    labs("/labs"),
    imaging("/imaging"),
    seizures("/seizures"),
    documents("/documents"),
    nutrients("/insights/nutrients"),
    environment("/settings/environment"),
    mentalWellbeing("/mental-wellbeing"),
    checkups("/care"),
    achievements("/achievements"),
    workouts("/insights/workouts"),
    timeline("/timeline"),
    profile("/profile"),
    shareWithDoctor("/settings/sharing"),
    settingsAccount("/settings/account"),
    settingsSecurity("/settings/security"),
    settingsNotifications("/settings/notifications"),
    settingsLayout("/settings/layout"),
    settingsIntegrations("/settings/integrations"),
    settingsMcp("/settings/mcp"),
    settingsApi("/settings/api"),
    settingsSources("/settings/sources"),
    settingsAi("/settings/ai"),
    settingsExport("/settings/export"),
    settingsScore("/settings/score"),
    settingsModules("/settings/modules"),
    settingsAdvanced("/settings/advanced"),
    ;

    /** Null while there is no server. */
    fun url(server: ConfiguredServerSnapshot): String? = server.baseURL?.appendingPathComponent(path)?.absoluteString
}

fun UriHandler.open(area: WebArea, server: ConfiguredServerSnapshot) {
    area.url(server)?.let(::openUri)
}

/** The root of a tab whose area is still missing: the title it will have, and the way into the browser. */
@Composable
fun WebAreaScreen(
    title: String,
    icon: String,
    area: WebArea,
    server: ConfiguredServerSnapshot,
    /** Cards of the area that are here already. */
    cards: (@Composable () -> Unit)? = null,
    pages: (@Composable () -> Unit)? = null,
) = HLNavigationPage(onBack = null) {
    val openURL = LocalUriHandler.current
    BoxWithConstraints(Modifier.fillMaxSize().hlScreenBackground().padding(LocalSafeAreaInsets.current)) {
        val height = maxHeight
        Column(Modifier.verticalScroll(rememberScrollState()).heightIn(min = height).fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally) {
            Column(Modifier.padding(HLLayout.pageInsets).widthIn(max = HLLayout.readableWidth).fillMaxWidth(), Arrangement.spacedBy(HLPage.spacing)) {
                HLTabHeader(title)
                cards?.invoke()
                if (pages != null) HLCard(layout = HLCardLayout.rows) { pages() }
            }
            HLEmptyState(icon, localizedString("android.area.web.title"), Modifier.weight(1f)) {
                HLButton(
                    localizedString("settings.passkeys.web.link"), Modifier.testTag("webArea.open"), systemImage = HLRowIndicator.externalSymbol,
                    variant = HLButton.Variant.secondary,
                ) { openURL.open(area, server) }
            }
        }
    }
}
