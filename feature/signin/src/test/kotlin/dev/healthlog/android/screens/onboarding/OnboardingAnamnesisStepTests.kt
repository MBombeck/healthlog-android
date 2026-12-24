package dev.healthlog.android.screens.onboarding

import dev.healthlog.android.stores.OnboardingStep
import org.junit.Assert.assertEquals
import org.junit.Test

/** The two questions about the account that can be left out: what is typed is checked, and what was refused is said. */
class OnboardingAnamnesisStepTests {
    @Test
    fun `after the assistant come the goals and conditions`() {
        val route = OnboardingFlowRoute.activeRoute()
        assertEquals(OnboardingStep.anamnesis, route[route.indexOf(OnboardingStep.aiSource) + 1])
    }

    // MARK: - Allergies

    @Test
    fun `allergies are split at commas and lines, without blanks`() {
        assertEquals(listOf("Penicillin", "Pollen", "Lactose"), AnamnesisStep.parseSubstances("Penicillin, Pollen\n  Lactose  \n\n , "))
    }

    @Test
    fun `blanks are no allergy`() {
        for (blank in listOf("   \n , ", "")) assertEquals(emptyList<String>(), AnamnesisStep.parseSubstances(blank))
    }

    @Test
    fun `an entry is cut where the server cuts it`() {
        assertEquals(listOf(160), AnamnesisStep.parseSubstances("a".repeat(200)).map { it.length })
    }

    // MARK: - The height

    @Test
    fun `no height is fine`() {
        for (blank in listOf("", "   ", "\t")) assertEquals(BaselineProfileStep.HeightEntry.Blank, BaselineProfileStep.validateHeight(blank))
    }

    @Test
    fun `both ends of the range belong to it`() {
        for ((raw, value) in listOf("50" to 50, "300" to 300, " 170 " to 170)) {
            assertEquals(BaselineProfileStep.HeightEntry.Valid(value), BaselineProfileStep.validateHeight(raw))
        }
    }

    @Test
    fun `what is no height does not go away without a word`() {
        for (wrong in listOf("49", "301", "500", "0", "-170", "abc", "17.0", "1e2", "170cm")) {
            assertEquals(wrong, BaselineProfileStep.HeightEntry.Invalid, BaselineProfileStep.validateHeight(wrong))
        }
    }

    // MARK: - What was saved

    @Test
    fun `nothing refused is a complete save`() {
        for (saved in listOf(AnamnesisStep.AllergySaveResult(attempted = 3, failed = emptyList()), AnamnesisStep.AllergySaveResult.nothingAttempted)) {
            assertEquals(AnamnesisStep.SaveDisclosure.Complete, AnamnesisStep.disclosure(saved, conditionsFailed = false))
        }
    }

    @Test
    fun `some refused is an answer of its own, with their number`() {
        val some = AnamnesisStep.AllergySaveResult(attempted = 5, failed = listOf("Pollen", "Lactose"))
        assertEquals(AnamnesisStep.SaveDisclosure.Partial(failed = 2), AnamnesisStep.disclosure(some, conditionsFailed = false))
    }

    @Test
    fun `a refused text outranks the allergies`() {
        for (saved in listOf(AnamnesisStep.AllergySaveResult(attempted = 2, failed = listOf("Pollen")), AnamnesisStep.AllergySaveResult.nothingAttempted)) {
            assertEquals(AnamnesisStep.SaveDisclosure.Failed, AnamnesisStep.disclosure(saved, conditionsFailed = true))
        }
    }
}

// omitted: anamnesisKeysResolve, baselineProfileKeysResolve, consentLegalKeysResolve, article9CopyNamesLegalBasis, subProcessorNamesProviders: strings.py checks every key against the catalogue of iOS
// omitted: partialSaveMessageIsRedacted: the message takes two numbers and nothing else, the capture onboarding-anamnesis-teilweise shows it
