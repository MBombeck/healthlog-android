package dev.healthlog.android.screens.medications

import androidx.compose.runtime.Composable
import androidx.compose.ui.res.stringResource
import dev.healthlog.android.designsystem.HLRowTitle
import dev.healthlog.android.designsystem.R
import dev.healthlog.android.designsystem.Toggle
import dev.healthlog.android.models.InjectionSite

object InjectionSiteTrackingSection {
    /**
     * The list after a switch. An empty list means "no restriction", so the
     * first place turned off fills it with all others, and a full one becomes
     * empty again, the default of the server.
     */
    fun allowed(allowed: Set<InjectionSite>, site: InjectionSite, isOn: Boolean): Set<InjectionSite> {
        val all = allowed.ifEmpty { InjectionSite.serverCases.toSet() }
        val next = if (isOn) all + site else all - site
        return if (next.size == InjectionSite.serverCases.size) emptySet() else next
    }
}

/** The rows of an injection: whether its places are tracked, and which ones may be used. */
@Composable
fun InjectionSiteTrackingSection(
    isInjection: Boolean,
    trackInjectionSites: Boolean,
    onTrackInjectionSites: (Boolean) -> Unit,
    allowedInjectionSites: Set<InjectionSite>,
    onAllowedInjectionSites: (Set<InjectionSite>) -> Unit,
) {
    if (!isInjection) return
    Toggle(trackInjectionSites, onTrackInjectionSites) { HLRowTitle(stringResource(R.string.med_injection_track_toggle)) }
    if (!trackInjectionSites) return
    for (site in InjectionSite.serverCases) {
        Toggle(
            allowedInjectionSites.isEmpty() || site in allowedInjectionSites,
            { onAllowedInjectionSites(InjectionSiteTrackingSection.allowed(allowedInjectionSites, site, isOn = it)) },
        ) { HLRowTitle(site.localizedLabel) }
    }
}
