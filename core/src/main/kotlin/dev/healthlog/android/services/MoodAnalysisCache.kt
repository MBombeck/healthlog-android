package dev.healthlog.android.services

import dev.healthlog.android.models.MoodEntry
import dev.healthlog.android.models.scored
import dev.healthlog.android.screens.mood.MoodAnalysisEngine
import dev.healthlog.android.screens.mood.MoodAnalysisKey
import dev.healthlog.android.screens.mood.MoodAnalysisRequest
import dev.healthlog.android.screens.mood.MoodAnalysisSnapshot
import dev.healthlog.android.screens.mood.MoodTrendChart
import dev.healthlog.android.screens.mood.MoodTrendSeries
import dev.healthlog.android.util.value
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.withContext

/** Calculates an analysis once, beside the main thread, and keeps the last few. An actor in Swift. */
class MoodAnalysisCache(private val dispatcher: CoroutineDispatcher = Dispatchers.Default) {
    private val isolation = dispatcher.limitedParallelism(1)
    private val tasks = CoroutineScope(SupervisorJob() + dispatcher)

    /** The most recently used one last. Guarded by itself, because a sign-out empties it without waiting. */
    private val entries = mutableListOf<MoodAnalysisSnapshot>()

    /** Counts the emptyings: what was calculated before one is not kept after it. */
    private var generation = 0

    /** One calculation per key, however many ask. */
    private val inFlight = mutableMapOf<MoodAnalysisKey, Deferred<MoodAnalysisSnapshot>>()

    fun residentKeyCount(): Int = synchronized(entries) { entries.size }

    fun isResident(key: MoodAnalysisKey): Boolean = synchronized(entries) { entries.any { it.key == key } }

    fun removeAll() = synchronized(entries) {
        generation += 1
        entries.clear()
    }

    private fun resident(key: MoodAnalysisKey): MoodAnalysisSnapshot? = synchronized(entries) {
        entries.firstOrNull { it.key == key }?.also {
            entries -= it
            entries += it
        }
    }

    private fun currentGeneration(): Int = synchronized(entries) { generation }

    private fun retain(snapshot: MoodAnalysisSnapshot, generation: Int) = synchronized(entries) {
        if (this.generation != generation) return@synchronized
        entries.removeAll { it.key == snapshot.key }
        entries += snapshot
        while (entries.size > capacity) entries.removeAt(0)
    }

    suspend fun snapshot(key: MoodAnalysisKey, entries: List<MoodEntry>, engine: MoodAnalysisEngine): MoodAnalysisSnapshot = withContext(isolation) {
        resident(key)?.let { hit ->
            val request = MoodAnalysisRequest(entries, key.scope, now = key.dayStart, calendar = key.calendar, enrichment = key.enrichment, windowDays = key.periodDays)
            return@withContext hit.copy(insights = engine.insights(request, resident = hit.insights))
        }
        inFlight[key]?.let { return@withContext it.value() }
        val generation = currentGeneration()
        val work = tasks.async { compute(key, entries, engine) }
        inFlight[key] = work
        try {
            work.value().also { retain(it, generation) }
        } finally {
            inFlight.remove(key)
        }
    }

    companion object {
        /** Two pages, each with its period and the whole history. */
        const val capacity = 4

        fun compute(key: MoodAnalysisKey, entries: List<MoodEntry>, engine: MoodAnalysisEngine): MoodAnalysisSnapshot {
            val scoped = scopedEntries(key, entries)
            val request = MoodAnalysisRequest(scoped, key.scope, now = key.dayStart, calendar = key.calendar, enrichment = key.enrichment, windowDays = key.periodDays)
            // The line only has levels with a name.
            val trend = MoodEntry.scored(scoped).sortedBy { it.entry.recordedAt }.map { MoodTrendChart.Entry(it.entry.recordedAt, it.score) }
            return MoodAnalysisSnapshot(key, engine.insights(request), trend, MoodTrendSeries.of(trend, key.calendar))
        }

        private fun scopedEntries(key: MoodAnalysisKey, entries: List<MoodEntry>): List<MoodEntry> {
            val days = key.periodDays ?: return entries
            val cutoff = key.calendar.dateByAddingDays(-days, to = key.dayStart)
            return entries.filter { it.recordedAt >= cutoff }
        }
    }
}
// omitted: Residency: the list and its counter, held together by one lock
