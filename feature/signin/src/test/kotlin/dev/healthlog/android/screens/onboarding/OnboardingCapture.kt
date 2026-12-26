package dev.healthlog.android.screens.onboarding

import android.content.Context
import android.content.pm.PackageManager
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextInput
import androidx.test.core.app.ApplicationProvider
import dev.healthlog.android.cache.SWRCache
import dev.healthlog.android.designsystem.HLColor
import dev.healthlog.android.designsystem.HLSheetScaffold
import dev.healthlog.android.designsystem.Sheet
import dev.healthlog.android.designsystem.localizedString
import dev.healthlog.android.models.AccountDeletionReceipt
import dev.healthlog.android.repositories.OutboxStore
import dev.healthlog.android.repositories.PlainOutboxPayloads
import dev.healthlog.android.screens.settings.sub.ServerAccessHeadersScreen
import dev.healthlog.android.services.ConfiguredServerSnapshot
import dev.healthlog.android.services.InMemoryKeychain
import dev.healthlog.android.services.KeychainKey
import dev.healthlog.android.services.MfaMethod
import dev.healthlog.android.services.NetworkPath
import dev.healthlog.android.services.OidcStatus
import dev.healthlog.android.stores.AppContainer
import dev.healthlog.android.stores.AuthStore
import dev.healthlog.android.stores.OnboardingStep
import dev.healthlog.android.stores.WebLoginAvailability
import dev.healthlog.android.testing.capture.CaptureVariant
import dev.healthlog.android.testing.capture.ScreenCapture
import dev.healthlog.android.util.AppEnvironment
import dev.healthlog.android.util.InMemoryUserDefaults
import dev.healthlog.android.util.url
import java.time.Instant
import org.junit.Assert.assertTrue
import org.junit.Test
import org.robolectric.Shadows.shadowOf

/** The setup and the pages before the app. No request leaves the machine: nobody taps a button that sends one. */
class OnboardingCapture(variant: CaptureVariant) : ScreenCapture(variant) {
    private val server = ConfiguredServerSnapshot(url("https://health.example.org"))

    private fun container(address: String? = "https://health.example.org"): AppContainer {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val keychain = InMemoryKeychain(if (address == null) emptyMap() else mapOf(KeychainKey.serverURL to address))
        return AppContainer(
            environment = AppEnvironment.resolve(keychain),
            keychain = keychain,
            defaults = InMemoryUserDefaults(),
            networkPathMonitor = { it(NetworkPath(true)) },
            openOutboxStore = { OutboxStore.makeInMemory(context, PlainOutboxPayloads()) },
            openCache = { SWRCache.makeInMemory(context) },
            webAuthenticationDriver = null,
        )
    }

    /** A step on its own, below the status bar as in the flow. */
    @Composable
    private fun Step(content: @Composable () -> Unit) = Box(Modifier.fillMaxSize().background(HLColor.background).statusBarsPadding()) { content() }

    @Test
    fun welcome() {
        val screen = capture("onboarding-welcome") { OnboardingFlow(remember { container(address = null) }, FakeOnboardingPermissions()) }
        assertTrue(screen.elements.any { it.id == "onboarding.welcome.cta" })
        assertTrue(screen.elements.any { it.id == "onboarding.progress" })
    }

    @Test
    fun serverAddress() {
        capture("onboarding-server-address") {
            OnboardingFlow(remember { container(address = null).apply { onboardingDraft.step = OnboardingStep.serverURL } }, FakeOnboardingPermissions())
        }
    }

    @Test
    fun serverAddressRefused() {
        val screen = capture("onboarding-server-address-fehler", before = {
            onNodeWithTag("onboarding.serverCustom").performTextInput("https://")
            onNodeWithTag("onboarding.serverURLContinue").performClick()
        }) { OnboardingFlow(remember { container(address = null).apply { onboardingDraft.step = OnboardingStep.serverURL } }, FakeOnboardingPermissions()) }
        assertTrue(screen.elements.any { it.id == "onboarding.backButton" })
    }

    @Test
    fun serverAccessHeaders() {
        capture("onboarding-server-headers", before = {
            onNodeWithTag("onboarding.serverURLAccessHeaders").performClick()
            waitForIdle()
            onNodeWithTag("serverAccessHeaders.preset.cloudflare", useUnmergedTree = true).performClick()
        }) { OnboardingFlow(remember { container(address = null).apply { onboardingDraft.step = OnboardingStep.serverURL } }, FakeOnboardingPermissions()) }
    }

    /** The same rows as a page of the settings, with a check in the bar. */
    @Test
    fun settingsAccessHeaders() {
        capture("access-headers", before = { onNodeWithTag("serverAccessHeaders.preset.pangolin", useUnmergedTree = true).performClick() }) {
            ServerAccessHeadersScreen(remember { container() }, onBack = {})
        }
    }

    /** What a deleted account leaves on the sign-in page. */
    @Test
    fun deletionReceipt() {
        val screen = capture("deletion-receipt") {
            OnboardingFlow(
                remember { container().apply { authStore.deletionReceipt = AccountDeletionReceipt(Instant.parse("2027-01-29T09:00:00Z")) } },
                FakeOnboardingPermissions(),
            )
        }
        assertTrue(screen.elements.any { it.id == "account.deleted.receipt.ok" })
    }

    @Test
    fun trustBoundary() {
        capture("onboarding-trust-boundary") {
            Step { ServerURLStep(remember { container() }, onContinue = {}) }
            Sheet(true, onDismiss = {}) { TrustBoundarySheet(checkNotNull(server.baseURL), onConfirm = {}, onCancel = {}) }
        }
    }

    @Test
    fun signInWithTheBrowser() {
        val screen = capture("onboarding-auth-browser") {
            Step {
                ServerAuthStep(
                    remember { container().authStore }, server, registrationEnabled = true, oidcStatus = OidcStatus(enabled = false),
                    webLoginAvailability = WebLoginAvailability.available, onChangeServer = {},
                )
            }
        }
        assertTrue(screen.elements.any { it.id == "onboarding.webLoginCTA" })
        assertTrue(screen.elements.none { it.id == "onboarding.passwordLoginCTA" })
    }

    @Test
    fun signInWithPassword() {
        val screen = capture("onboarding-auth-password") {
            Step {
                ServerAuthStep(
                    remember { container().authStore }, server, registrationEnabled = true, oidcStatus = OidcStatus(enabled = true, buttonLabel = "Praxis-Konto"),
                    webLoginAvailability = WebLoginAvailability.unavailable, onChangeServer = {},
                )
            }
        }
        for (id in listOf("onboarding.passwordLoginCTA", "onboarding.ssoCTA", "onboarding.registerCTA", "onboarding.changeServerCTA")) {
            assertTrue(id, screen.elements.any { it.id == id })
        }
    }

    @Test
    fun signInOnlyAtTheProvider() {
        val screen = capture("onboarding-auth-sso-only") {
            Step {
                ServerAuthStep(
                    remember { container().authStore }, server, registrationEnabled = true, oidcStatus = OidcStatus(enabled = true, only = true),
                    webLoginAvailability = WebLoginAvailability.unavailable, onChangeServer = {},
                )
            }
        }
        assertTrue(screen.elements.none { it.id == "onboarding.passwordLoginCTA" || it.id == "onboarding.registerCTA" })
    }

    @Test
    fun registration() {
        capture("onboarding-registration-fehler", before = {
            onNodeWithTag("onboarding.registerCTA").performClick()
            waitForIdle()
            onNodeWithTag("onboarding.registrationSubmit").performClick()
        }) {
            Step {
                ServerAuthStep(
                    remember { container().authStore }, server, registrationEnabled = true, setupRequired = true, oidcStatus = OidcStatus(enabled = false),
                    webLoginAvailability = WebLoginAvailability.unavailable, onChangeServer = {},
                )
            }
        }
    }

    @Test
    fun mfaCode() {
        val challenge = AuthStore.MfaChallenge(listOf(MfaMethod.totp, MfaMethod.recovery))
        capture("onboarding-mfa-code") {
            Step {}
            Sheet(challenge, onDismiss = {}) { MfaChallengeSheet(it, remember { container().authStore }) }
        }
    }

    @Test
    fun mfaRecovery() {
        val challenge = AuthStore.MfaChallenge(listOf(MfaMethod.totp, MfaMethod.recovery))
        capture("onboarding-mfa-recovery", before = { onNodeWithTag("mfa.recoveryToggle").performClick() }) {
            val store = remember { container().authStore }
            Step {}
            Sheet(challenge, onDismiss = {}) { MfaChallengeSheet(it, store) }
        }
    }

    @Test
    fun lookupFailed() {
        capture("onboarding-lookup-fehler") { Step { CompletionUnavailableStep(onRetry = {}) } }
    }

    @Test
    fun disclaimer() {
        capture("disclaimer-ack") {
            MedicalDisclaimerAckSheet(onAcknowledge = {}, isSubmitting = false, errorMessage = null, onOpenSources = {})
        }
    }

    @Test
    fun mfaEnrollment() {
        capture("mfa-enrollment-gate") {
            MfaEnrollmentGateSheet(
                MfaEnrollmentDestination.current(checkNotNull(server.baseURL)), requiredSince = Instant.parse("2026-11-01T00:00:00Z"),
                recheckFoundNoFactor = true, onRecheck = {}, onSignOut = {},
            )
        }
    }

    /** A link instead of typing. The scanner is offered where there is a camera. */
    @Test
    fun serverLink() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        shadowOf(context.packageManager).setSystemFeature(PackageManager.FEATURE_CAMERA_ANY, true)
        val screen = capture("onboarding-server-link", before = {
            onNodeWithTag(ServerLinkIntake.toggleIdentifier).performScrollTo().performClick()
            waitForIdle()
            onNodeWithTag(ServerLinkIntake.scanIdentifier).performScrollTo()
        }) { OnboardingFlow(remember { container(address = null).apply { onboardingDraft.step = OnboardingStep.serverURL } }, FakeOnboardingPermissions()) }
        assertTrue(screen.elements.any { it.id == ServerLinkIntake.pasteIdentifier })
    }

    @Test
    fun cameraRefused() {
        capture("onboarding-server-scan-refused") {
            Step {}
            Sheet(true, onDismiss = {}) { HLSheetScaffold(localizedString("onboarding.serverurl.link.scan")) { Box(Modifier.fillMaxSize(), Alignment.Center) { CameraRefused() } } }
        }
    }

    @Composable
    private fun InvitedStep() = Step {
        ServerAuthStep(
            remember { container().authStore }, server, registrationEnabled = false, prefilledInviteToken = "hlv_invented", oidcStatus = OidcStatus(enabled = false),
            webLoginAvailability = WebLoginAvailability.unavailable, onChangeServer = {},
        )
    }

    /** An invite opens the new account at once. Its words are a secret and stand nowhere. */
    @Test
    fun invited() {
        val screen = capture("onboarding-registration-invite") { InvitedStep() }
        assertTrue(screen.elements.any { it.id == "onboarding.inviteAppliedChip" })
        assertTrue(screen.texts.none { "hlv_" in it.text })
    }

    @Test
    fun invitedAfterTheSheet() {
        val screen = capture("onboarding-auth-invite", before = {
            onNodeWithTag("hl.sheet.close").performClick()
            waitForIdle()
        }) { InvitedStep() }
        assertTrue(screen.elements.any { it.id == "onboarding.inviteBanner" })
    }
}
