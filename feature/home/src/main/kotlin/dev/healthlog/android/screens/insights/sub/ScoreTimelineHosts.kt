package dev.healthlog.android.screens.insights.sub

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import dev.healthlog.android.cache.BerlinDayKey
import dev.healthlog.android.designsystem.month
import dev.healthlog.android.medicalsources.MedicalSourceTopic
import dev.healthlog.android.models.ScoreDetail
import dev.healthlog.android.stores.DerivedInsightsStore
import dev.healthlog.android.util.HLClock

/** The page "History" of one score: the newest day first, then every day somebody picks, each read once. */
@Composable
fun ScoreTimelineHost(
    metric: String,
    title: String,
    sourcesTopic: MedicalSourceTopic,
    store: DerivedInsightsStore,
    /** The band of a part of the health score, from its own report. */
    partBands: Map<String, String> = emptyMap(),
    onSelect: ((ScoreDetailModel.Target) -> Unit)? = null,
    withheldRow: @Composable () -> Unit = {},
    notes: @Composable () -> Unit = {},
    methodExtras: @Composable () -> Unit = {},
) {
    var frame by remember(metric) { mutableStateOf<ScoreDetail?>(null) }
    var pickedDay by rememberSaveable(metric) { mutableStateOf<String?>(null) }
    val answers = remember(metric) { mutableStateMapOf<String, ScoreTimelineModel.DayAnswer>() }
    var window by rememberSaveable { mutableStateOf(ScoreTimelineModel.Window.month) }
    val today = BerlinDayKey.string(timeZone = HLClock.zone())
    val day = ScoreTimelineHostLogic.day(pickedDay, frame, fallback = today)
    LaunchedEffect(metric) {
        val newest = store.fetchDetail(metric, day = null)
        frame = newest
        answers[newest?.day ?: day] = ScoreTimelineHostLogic.answer(newest)
    }
    LaunchedEffect(day, frame) { if (frame != null && day !in answers) answers[day] = ScoreTimelineHostLogic.answer(store.fetchDetail(metric, day)) }
    ScoreTimelinePage(
        ScoreTimelineModel.page(metric, title, day, answers[day] ?: ScoreTimelineModel.DayAnswer.Loading, frame, fallbackToday = today, partBands),
        sourcesTopic, window, { window = it }, onPick = { pickedDay = it }, onSelect, withheldRow, notes, methodExtras,
        history = { days -> store.scoreHistory(metric, days).orEmpty() },
    )
}

/** The pure decisions of the host. */
object ScoreTimelineHostLogic {
    /** The one picked, else the day of the newest page. */
    fun day(picked: String?, frame: ScoreDetail?, fallback: String): String = picked ?: frame?.day ?: fallback

    fun answer(detail: ScoreDetail?): ScoreTimelineModel.DayAnswer = detail?.let { ScoreTimelineModel.DayAnswer.Loaded(it) } ?: ScoreTimelineModel.DayAnswer.Missing
}

// inlined: canOpenMood: the pager knows whether there is a page
