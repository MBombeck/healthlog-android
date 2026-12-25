package dev.healthlog.android.screens.insights.sub

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import dev.healthlog.android.designsystem.Divider
import dev.healthlog.android.designsystem.HLSleepRatingFaces
import dev.healthlog.android.designsystem.HLSpace
import dev.healthlog.android.designsystem.HLTextRole
import dev.healthlog.android.designsystem.Text
import dev.healthlog.android.models.AccountAccessEntry
import dev.healthlog.android.models.AccountAccessSection
import dev.healthlog.android.models.ServerFeatureKey
import dev.healthlog.android.models.ServerFeatureKeys
import dev.healthlog.android.models.SleepRatingLevel
import dev.healthlog.android.models.SleepRatingSaveFailure
import dev.healthlog.android.models.SleepRatingSaveOutcome
import dev.healthlog.android.models.of
import dev.healthlog.android.util.HLError
import dev.healthlog.android.util.Task

/** How the night felt, on five faces. The answer shows at once and goes back when the server refuses it. */
@Composable
fun SleepNightRatingRow(
    dayKey: String,
    stored: Int?,
    model: SleepNightRatingModel,
    save: suspend (String, SleepRatingLevel) -> SleepRatingSaveOutcome,
    onSaved: (String, SleepRatingLevel) -> Unit,
) {
    Column(Modifier.testTag("sleep.night.rating"), verticalArrangement = Arrangement.spacedBy(HLSpace.md)) {
        Divider()
        HLSleepRatingFaces(model.shown(stored, dayKey), isEnabled = !model.isSaving) { level -> Task { model.select(level, dayKey, stored, save, onSaved) } }
        model.failure(dayKey)?.let { Text(it.message, HLTextRole.note, Modifier.testTag("sleep.rating.error")) }
    }
}

class SleepNightRatingModel {
    var pending: Pair<String, SleepRatingLevel>? by mutableStateOf(null)
        private set
    private var lastFailure: Pair<String, SleepRatingSaveFailure>? by mutableStateOf(null)
    val isSaving: Boolean get() = pending != null

    fun shown(stored: Int?, dayKey: String): SleepRatingLevel? = pending?.takeIf { it.first == dayKey }?.second ?: SleepRatingLevel.of(stored)

    fun failure(`for`: String): SleepRatingSaveFailure? = lastFailure?.takeIf { it.first == `for` }?.second

    /** False when nothing was saved: another answer is under way, it is the one that stands, or the server refused. */
    suspend fun select(
        level: SleepRatingLevel,
        dayKey: String,
        stored: Int?,
        save: suspend (String, SleepRatingLevel) -> SleepRatingSaveOutcome,
        onSaved: (String, SleepRatingLevel) -> Unit = { _, _ -> },
    ): Boolean {
        if (pending != null || shown(stored, dayKey) == level) return false
        pending = dayKey to level
        lastFailure = null
        try {
            save(dayKey, level)
            onSaved(dayKey, level)
            return true
        } catch (failure: HLError) {
            lastFailure = dayKey to SleepRatingSaveFailure.of(failure)
            return false
        } finally {
            pending = null
        }
    }
}

object SleepNightRatingGate {
    /** The server takes the answer, and in the record of somebody else only who may write there. */
    fun isShown(featureKeys: String?, active: AccountAccessEntry?): Boolean =
        ServerFeatureKeys.isOpen(ServerFeatureKey.sleepNightRating, stored = featureKeys) &&
            (active == null || active.allows(section = AccountAccessSection.measurements, write = true))
}
