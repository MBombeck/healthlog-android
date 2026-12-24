package dev.healthlog.android.screens.settings

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.UriHandler
import dev.healthlog.android.designsystem.HLColor
import dev.healthlog.android.designsystem.HLSpace
import dev.healthlog.android.designsystem.HLTextRole
import dev.healthlog.android.designsystem.Image
import dev.healthlog.android.designsystem.Text
import dev.healthlog.android.designsystem.localizedString
import dev.healthlog.android.models.ConnectionTestResult
import dev.healthlog.android.stores.AppContainer
import dev.healthlog.android.util.absoluteString
import dev.healthlog.android.util.appendingPathComponent

/* What the pages of the single services share. Swift writes it out on each. */

/**
 * What is typed to connect a service: the client ID or the address, and the
 * secret beside it. It stays with its page while another tab is in front, as
 * the `@State` of iOS does, and only in memory: the state the system saves is
 * written to the storage of the phone.
 */
@Stable
internal class IntegrationDraft {
    var name by mutableStateOf("")
    var secret by mutableStateOf("")
    var allowPrivateHost by mutableStateOf(false)
}

/** How the test of a connection went, with the time it took. */
@Composable
internal fun TestResultRow(result: ConnectionTestResult) = Row(horizontalArrangement = Arrangement.spacedBy(HLSpace.md), verticalAlignment = Alignment.CenterVertically) {
    Image(if (result.ok) "checkmark.circle.fill" else "xmark.circle.fill", foregroundStyle = if (result.ok) HLColor.statusOK else HLColor.statusBad)
    val latency = result.latencyMs
    Text(
        when {
            result.ok && latency != null -> localizedString("integration.test.ok_latency", latency)
            result.ok -> localizedString("integration.test.ok")
            else -> localizedString("integration.test.failed")
        },
        HLTextRole.prose, Modifier.weight(1f),
    )
}

/** The sign-in at the service runs in the browser, on the session the person has at their server. */
internal fun AppContainer.openConnect(provider: String, openURL: UriHandler) {
    configuredServer.baseURL?.appendingPathComponent("/api/$provider/connect")?.let { openURL.openUri(it.absoluteString) }
}
