package dev.healthlog.android.screens.onboarding

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import dev.healthlog.android.designsystem.Font
import dev.healthlog.android.designsystem.HLCard
import dev.healthlog.android.designsystem.HLIconSize
import dev.healthlog.android.designsystem.HLSpace
import dev.healthlog.android.designsystem.HLText
import dev.healthlog.android.designsystem.Image
import dev.healthlog.android.designsystem.Text
import dev.healthlog.android.designsystem.TextField
import dev.healthlog.android.designsystem.localizedString
import dev.healthlog.android.models.records.AllergyCreate
import dev.healthlog.android.stores.AllergiesStore
import dev.healthlog.android.stores.AppContainer
import dev.healthlog.android.stores.CoachAboutMeStore
import dev.healthlog.android.util.Task
import dev.healthlog.android.util.localized
import dev.healthlog.android.util.prefixCharacters
import dev.healthlog.android.util.trimmingWhitespacesAndNewlines

object AnamnesisStep {
    /** What one "Continue" achieved for the allergies. */
    data class AllergySaveResult(
        /** How many were sent. What is already on file is not. */
        val attempted: Int,
        /** What the server refused, in the order it was typed. */
        val failed: List<String>,
    ) {
        companion object {
            val nothingAttempted = AllergySaveResult(attempted = 0, failed = emptyList())
        }
    }

    /** What the page has to say, given both writes. */
    sealed interface SaveDisclosure {
        data object Complete : SaveDisclosure

        /** The free text landed, some allergies did not. */
        data class Partial(val failed: Int) : SaveDisclosure

        /** The free text did not land. */
        data object Failed : SaveDisclosure
    }

    fun disclosure(allergies: AllergySaveResult, conditionsFailed: Boolean): SaveDisclosure = when {
        conditionsFailed -> SaveDisclosure.Failed
        allergies.failed.isEmpty() -> SaveDisclosure.Complete
        else -> SaveDisclosure.Partial(failed = allergies.failed.size)
    }

    /** Numbers only. The entries are health data and stay in the field, which is also what makes the next try a next try. */
    fun partialSaveMessage(failed: Int, attempted: Int): String = localized("onboarding.anamnesis.partialSave", failed, attempted)

    /** One entry per line or comma, trimmed, at most as long as the server takes. */
    fun parseSubstances(text: String): List<String> =
        text.split('\n', ',').map { it.trimmingWhitespacesAndNewlines() }.filter { it.isNotEmpty() }.map { it.prefixCharacters(160) }
}

/** The `@State` of `AnamnesisStep` and what it does with it. */
internal class AnamnesisStepState(private val store: CoachAboutMeStore, private val allergiesStore: AllergiesStore) {
    var conditions by mutableStateOf("")
    var allergies by mutableStateOf("")
    var goals by mutableStateOf("")
    var isSaving by mutableStateOf(false)
        private set
    var saveFailed by mutableStateOf(false)
        private set

    /** How many allergies were refused. Null when none was, or none was sent. */
    var partialSave: AnamnesisStep.AllergySaveResult? by mutableStateOf(null)
        private set
    private var isPrepared = false

    /** Fills the fields from what the server has, so walking the setup again takes nothing away. */
    suspend fun prepareStore() {
        if (isPrepared) return
        isPrepared = true
        if (!store.didLoad) store.load()
        conditions = store.conditions
        goals = store.coachFocus
        if (allergiesStore.records.isEmpty()) allergiesStore.load()
        allergies = allergiesStore.records.joinToString(", ") { it.substance }
    }

    /**
     * Conditions and goals go to what the Coach knows, allergies to the records
     * the page "Allergies" reads. True when the setup may go on.
     */
    suspend fun save(): Boolean {
        val trimmedConditions = conditions.trimmingWhitespacesAndNewlines()
        val trimmedAllergies = allergies.trimmingWhitespacesAndNewlines()
        val trimmedGoals = goals.trimmingWhitespacesAndNewlines()
        if (trimmedConditions.isEmpty() && trimmedAllergies.isEmpty() && trimmedGoals.isEmpty()) return true
        isSaving = true
        saveFailed = false
        partialSave = null
        try {
            // A write without a network waits in the outbox and counts as done. A refusal is a refusal.
            val allergyResult = persistAllergies(trimmedAllergies)
            store.conditions = trimmedConditions
            store.coachFocus = trimmedGoals
            store.save()
            val conditionsFailed = store.saveOutcome == CoachAboutMeStore.SaveOutcome.failed || store.saveOutcome == CoachAboutMeStore.SaveOutcome.conflict
            val disclosure = AnamnesisStep.disclosure(allergies = allergyResult, conditionsFailed = conditionsFailed)
            if (allergyResult.failed.isNotEmpty()) {
                // Only what was refused stays, so "Continue" sends exactly that again.
                allergies = allergyResult.failed.joinToString(", ")
                partialSave = allergyResult
            }
            saveFailed = disclosure == AnamnesisStep.SaveDisclosure.Failed
            return disclosure == AnamnesisStep.SaveDisclosure.Complete
        } finally {
            isSaving = false
        }
    }

    /** One record per entry that is not on file yet, whatever its case. One after the other: the store itself looks for doubles. */
    private suspend fun persistAllergies(text: String): AnamnesisStep.AllergySaveResult {
        val seen = allergiesStore.records.mapTo(mutableSetOf()) { it.substance.lowercase() }
        var attempted = 0
        val failed = mutableListOf<String>()
        for (substance in AnamnesisStep.parseSubstances(text)) {
            if (!seen.add(substance.lowercase())) continue
            attempted += 1
            if (allergiesStore.create(AllergyCreate(substance = substance)) == null) failed += substance
        }
        return AnamnesisStep.AllergySaveResult(attempted = attempted, failed = failed)
    }
}

/** Goals, conditions and allergies. Can be left out and filled in later. "Continue" saves only when something was typed. */
@Composable
internal fun AnamnesisStep(container: AppContainer, onNext: () -> Unit, onSkip: () -> Unit) {
    val state = remember(container) { AnamnesisStepState(container.coachAboutMeStore, container.allergiesStore) }
    LaunchedEffect(state) { state.prepareStore() }
    SetupQuestionPage(
        icon = "list.clipboard",
        title = localizedString("onboarding.anamnesis.title"),
        subtitle = localizedString("onboarding.anamnesis.subtitle"),
        name = "onboarding.anamnesis",
        isLoading = state.isSaving,
        notices = {
            state.partialSave?.let {
                SetupProblemLine(AnamnesisStep.partialSaveMessage(failed = it.failed.size, attempted = it.attempted), "onboarding.anamnesis.partialFailure")
            }
            if (state.saveFailed) SetupProblemLine(localizedString("onboarding.save.failed"), "onboarding.anamnesis.saveFailed")
        },
        onContinue = { Task { if (state.save()) onNext() } },
        onSkip = onSkip,
    ) {
        AnamnesisCard(
            icon = "scope",
            title = localizedString("onboarding.anamnesis.goals.title"),
            prompt = localizedString("onboarding.anamnesis.goals.prompt"),
            text = state.goals,
            onChange = { state.goals = it },
            identifier = "onboarding.anamnesis.goals",
        )
        AnamnesisCard(
            icon = "stethoscope",
            title = localizedString("onboarding.anamnesis.conditions.title"),
            prompt = localizedString("onboarding.anamnesis.conditions.prompt"),
            text = state.conditions,
            onChange = { state.conditions = it },
            identifier = "onboarding.anamnesis.conditions",
        )
        AnamnesisCard(
            icon = "allergens",
            title = localizedString("onboarding.anamnesis.allergies.title"),
            prompt = localizedString("onboarding.anamnesis.allergies.prompt"),
            text = state.allergies,
            onChange = { state.allergies = it },
            identifier = "onboarding.anamnesis.allergies",
        )
        Text(localizedString("onboarding.anamnesis.footer"), font = Font.hlCaption, foregroundStyle = HLText.tertiary)
    }
}

@Composable
private fun AnamnesisCard(icon: String, title: String, prompt: String, text: String, onChange: (String) -> Unit, identifier: String) = HLCard {
    Column(verticalArrangement = Arrangement.spacedBy(HLSpace.sm)) {
        Row(horizontalArrangement = Arrangement.spacedBy(HLSpace.sm), verticalAlignment = Alignment.CenterVertically) {
            Image(icon, font = Font.hlIcon(HLIconSize.rowAction), foregroundStyle = HLText.secondary)
            Text(title, font = Font.hlHeadline, foregroundStyle = HLText.primary)
        }
        TextField(prompt, text, onChange, Modifier.testTag(identifier), Font.hlBody, growsVertically = true, minLines = 1, maxLines = 4)
    }
}

// omitted: appeared, entranceOffset, cardAnimation: entrance in WelcomeStep.kt
// inlined: header, saveThenContinue, cards: SetupQuestionPage and save above
// inlined: onboarding.anamnesis.continue, onboarding.anamnesis.skip: SetupQuestionPage puts them together
// inlined: hlBottomBar, HLLayout.onboardingColumnWidth 0 of 1: SetupQuestionPage
