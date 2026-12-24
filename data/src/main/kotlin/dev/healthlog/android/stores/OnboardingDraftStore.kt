package dev.healthlog.android.stores

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import dev.healthlog.android.services.OidcStatus
import dev.healthlog.android.util.ServerAccessHeader
import java.util.UUID
import kotlinx.coroutines.Job

/** The steps from the welcome to the app. Swift: `OnboardingFlow.Step`. */
enum class OnboardingStep {
    welcome,
    serverURL,
    auth,

    /** Signed in, and the server is asked whether the setup is done. */
    checkingCompletion,
    completionUnavailable,
    healthKit,
    notifications,

    /** Which assistant. After the permissions, so the person has seen what the app is for. */
    aiSource,

    /** Conditions, allergies and goals. Can be left out. */
    anamnesis,

    /** Name, height, day of birth, gender. Can be left out. */
    baselineProfile,

    /** The setup as the server resolved it. Which pages it has is the server's answer, so here it is one step and no part of the route. */
    serverSetup,
    done,
    ;

    val isPreAuthentication: Boolean
        get() = this == welcome || this == serverURL || this == auth
}

/** What was typed during the setup. In memory only: it holds an invite and the values of headers. */
class OnboardingDraftStore {
    var step by mutableStateOf(initialStep)
    var hasStartedServerSetup by mutableStateOf(false)
    var setupScope by mutableStateOf(PostAuthenticationSetupScope.full)

    /** The answers of the last address, so a page that is built again shows the same doors. */
    var registrationEnabled by mutableStateOf(true)

    /** A server without an account: the first one needs the setup token. */
    var setupRequired by mutableStateOf(false)
    var oidcStatus: OidcStatus by mutableStateOf(OidcStatus.unknown)
    var webLoginAvailability by mutableStateOf(WebLoginAvailability.probing)

    /** Secret. */
    var inviteToken: String? by mutableStateOf(null)
    var routeResolution: Job? = null

    /** The walk through the server's setup, so a page that is built again comes back to the place it left. */
    var setupFlow: SetupFlowModel? by mutableStateOf(null)
    var server by mutableStateOf(ServerAddressDraft())

    /** Settings, access headers: what is typed there, while the page is open. */
    var settingsAccessHeaderRows: List<ServerAddressDraft.Row>? by mutableStateOf(null)

    /** Settings, change server: open while it holds an address. */
    var changeServerAddress: String? by mutableStateOf(null)

    /** Every setup page calls it when it comes up. */
    fun prepareForAppearance(phase: AuthStore.Phase) {
        // The sheets of the settings belong to a session that is gone once the setup is there.
        settingsAccessHeaderRows = null
        changeServerAddress = null
        val orphaned = phase !is AuthStore.Phase.Authenticating && !step.isPreAuthentication
        if (step == OnboardingStep.done || orphaned) resetOnboarding()
    }

    fun resetOnboarding() {
        routeResolution?.cancel()
        routeResolution = null
        step = initialStep
        hasStartedServerSetup = false
        setupScope = PostAuthenticationSetupScope.full
        registrationEnabled = true
        setupRequired = false
        oidcStatus = OidcStatus.unknown
        webLoginAvailability = WebLoginAvailability.probing
        inviteToken = null
        setupFlow = null
        server = ServerAddressDraft()
        settingsAccessHeaderRows = null
        changeServerAddress = null
    }

    companion object {
        val initialStep = OnboardingStep.welcome
    }
}

/** The address and what stands under "Advanced". */
data class ServerAddressDraft(
    val address: String = "",
    val showsAdvanced: Boolean = false,
    val headerRows: List<Row> = emptyList(),
    /** Filled once from what is stored. After that the person's text counts. */
    val isSeeded: Boolean = false,
) {
    /** Swift: `ServerAccessHeadersEditor.Row`. */
    data class Row(val name: String, val value: String, val id: UUID = UUID.randomUUID()) {
        constructor(header: ServerAccessHeader) : this(name = header.name, value = header.value)
    }
}

