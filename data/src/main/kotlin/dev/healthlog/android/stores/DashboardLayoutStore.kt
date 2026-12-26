package dev.healthlog.android.stores

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import dev.healthlog.android.cache.CacheKey
import dev.healthlog.android.cache.SWRCoordinator
import dev.healthlog.android.cache.SWRState
import dev.healthlog.android.models.DashboardWidgetId
import dev.healthlog.android.models.DashboardWidgetLayout
import dev.healthlog.android.models.HeroItemKind
import dev.healthlog.android.models.HeroRingID
import dev.healthlog.android.models.ScoreRingID
import dev.healthlog.android.models.WidgetOrderLookup
import dev.healthlog.android.models.hasExplicitHeroItemKindSelection
import dev.healthlog.android.models.hasExplicitScoreRingSelection
import dev.healthlog.android.models.resolvedEnabledHeroItemKinds
import dev.healthlog.android.models.resolvedHeroRingOrder
import dev.healthlog.android.models.resolvedScoreRingSelection
import dev.healthlog.android.models.resolvedTilesExpanded
import dev.healthlog.android.models.resolvedTodayCardVisible
import dev.healthlog.android.models.settingEnabledHeroItemKinds
import dev.healthlog.android.models.settingHeroRings
import dev.healthlog.android.models.settingRowPinned
import dev.healthlog.android.models.settingScoreRings
import dev.healthlog.android.models.settingTilesExpanded
import dev.healthlog.android.models.settingTodayCardVisible
import dev.healthlog.android.models.wireBody
import dev.healthlog.android.repositories.DashboardRepository
import dev.healthlog.android.services.HLLog
import dev.healthlog.android.util.HLClock
import dev.healthlog.android.util.HLError
import dev.healthlog.android.util.StoreEffectDiagnostics
import dev.healthlog.android.util.UserDefaults
import java.time.Instant
import kotlinx.coroutines.CancellationException

/** Which tiles the start page has and in what order. A change stands at once, goes to the server and comes back when it is refused. */
class DashboardLayoutStore(
    private val repo: DashboardRepository,
    private val swr: SWRCoordinator? = null,
    private val defaults: UserDefaults = UserDefaults.standard,
) : LogoutClearable {
    /** The layout of the server for somebody without one, until the first answer. */
    var layout: DashboardWidgetLayout by mutableStateOf(DashboardWidgetLayout.default)
        private set
    var isLoading by mutableStateOf(false)
        private set
    var error: HLError? by mutableStateOf(null)
        private set
    var lastUpdatedAt: Instant? by mutableStateOf(null)
        private set
    var isShowingStaleCache by mutableStateOf(false)
        private set

    /** What was just pinned shows although it has no value yet: the person asked for it. */
    var recentlyPinnedIds: Set<String> by mutableStateOf(emptySet())
        private set

    /** Counts the saves, so only the last one settles the layout. */
    private var writeGeneration = 0
    private var cachedLookup: WidgetOrderLookup? = null
    private var cachedLookupLayout: DashboardWidgetLayout? = null

    /** Worked out once for each layout. */
    val widgetOrderLookup: WidgetOrderLookup
        get() {
            cachedLookup?.takeIf { cachedLookupLayout == layout }?.let { return it }
            return WidgetOrderLookup(layout.widgets).also {
                cachedLookup = it
                cachedLookupLayout = layout
            }
        }

    /** Once for each phone: a layout saved by an older app gets the tiles that came since. It is tried again until it was saved. */
    private suspend fun runDefaultsMigrationIfNeeded(loaded: DashboardWidgetLayout) {
        if (defaults.bool(forKey = defaultsMigrationKey)) return
        val merged = mergedWithDefaults(loaded)
        if (merged == loaded) {
            markMigrated()
            return
        }
        try {
            // Widgets only: the preferences stay out, so the server keeps its own.
            val saved = repo.setWidgetLayout(merged.wireBody())
            layout = saved
            lastUpdatedAt = HLClock.now()
            swr?.writeThrough(CacheKey.DashboardWidgetLayout, saved)
            markMigrated()
        } catch (cancellation: CancellationException) {
            throw cancellation
        } catch (failure: Exception) {
            HLLog.ui.debug("Dashboard layout migration deferred: ${failure.javaClass.simpleName}")
        }
    }

    private fun markMigrated() {
        defaults.set(true, forKey = defaultsMigrationKey)
        defaults.set(true, forKey = migrationKey)
    }

    suspend fun load() {
        try {
            val swr = swr
            if (swr == null) {
                loadDirect()
                return
            }
            swr.observe<DashboardWidgetLayout>(CacheKey.DashboardWidgetLayout) { repo.widgetLayout() }.collect { state ->
                when (state) {
                    is SWRState.Empty -> {
                        isLoading = true
                        error = null
                    }
                    is SWRState.Cached -> {
                        layout = state.value
                        lastUpdatedAt = HLClock.now()
                        isShowingStaleCache = true
                        isLoading = false
                    }
                    is SWRState.Fresh -> {
                        layout = state.value
                        lastUpdatedAt = HLClock.now()
                        isShowingStaleCache = false
                        isLoading = false
                        error = null
                        runDefaultsMigrationIfNeeded(state.value)
                    }
                    is SWRState.Failed -> {
                        state.lastKnown?.let {
                            layout = it
                            isShowingStaleCache = true
                        }
                        if (state.error.deniesData) {
                            layout = DashboardWidgetLayout.default
                            isShowingStaleCache = false
                        }
                        isLoading = false
                        error = state.error
                    }
                }
            }
        } finally {
            if (isLoading) StoreEffectDiagnostics.recordRefusal(StoreEffectDiagnostics.Refusal.loadInterrupted, StoreEffectDiagnostics.Store.dashboardLayout)
            isLoading = false
        }
    }

    /** Without a cache, in tests. */
    private suspend fun loadDirect() {
        isLoading = true
        error = null
        try {
            val loaded = repo.widgetLayout()
            layout = loaded
            lastUpdatedAt = HLClock.now()
            isShowingStaleCache = false
            runDefaultsMigrationIfNeeded(loaded)
        } catch (cancellation: CancellationException) {
            throw cancellation
        } catch (failure: Exception) {
            error = failure.asHLError()
        } finally {
            isLoading = false
        }
    }

    suspend fun refresh() = load()

    // MARK: - Mutations

    suspend fun toggleTileVisible(forId: String) = persist(layout.togglingTileVisibility(forId), rollbackTo = layout)

    fun isPinned(forId: String): Boolean = layout.widgets.firstOrNull { it.id == forId }?.effectiveTileVisible ?: false

    /** "Add to Home": the tile shows and stands last. Taken away it keeps its place. Answers whether the layout holds it now. */
    suspend fun setPinned(forId: String, pinned: Boolean): Boolean = setPinned(forIds = listOf(forId), pinned = pinned)

    /** Several rows in one save. The place of the pulse needs it: with the resting heart rate in it both rows have to go. */
    suspend fun setPinned(forIds: List<String>, pinned: Boolean): Boolean {
        val previous = layout
        val next = forIds.fold(layout) { value, id -> value.settingTileVisible(forId = id, visible = pinned, moveToTailWhenShowing = pinned) }
        if (next != previous) {
            // Before the change is drawn, or the new tile would be hidden for its missing value.
            recentlyPinnedIds = if (pinned) recentlyPinnedIds + forIds else recentlyPinnedIds - forIds.toSet()
            persist(next, rollbackTo = previous)
        }
        return forIds.all { isPinned(forId = it) == pinned }
    }

    suspend fun reorder(newOrderIds: List<String>) = persist(layout.reordering(newOrderIds), rollbackTo = layout)

    val selectedScoreRings: List<ScoreRingID>
        get() = layout.resolvedScoreRingSelection

    val hasExplicitScoreRingSelection: Boolean
        get() = layout.hasExplicitScoreRingSelection

    val heroRingOrder: List<HeroRingID>
        get() = layout.resolvedHeroRingOrder

    /** The selection and the order in one save, so the two never disagree. */
    suspend fun setScoreRings(selected: List<ScoreRingID>, heroOrder: List<HeroRingID>?) = persist(
        layout.settingScoreRings(selected = selected, heroOrder = heroOrder),
        sending = setOfNotNull(
            DashboardWidgetLayout.Preference.selectedScoreRings,
            DashboardWidgetLayout.Preference.heroRingOrder.takeIf { heroOrder != null },
        ),
        rollbackTo = layout,
    )

    /** The rings of the row of scores, from server 1.51 on. */
    suspend fun setHeroRings(chosen: List<HeroRingID>) = persist(
        layout.settingHeroRings(chosen),
        sending = setOf(DashboardWidgetLayout.Preference.selectedScoreRings, DashboardWidgetLayout.Preference.heroRingOrder),
        rollbackTo = layout,
    )

    /** As it is stored, for `HeroRingChoice.chosen`. */
    val storedHeroRingOrder: List<String>?
        get() = layout.heroRingOrder

    // MARK: - Today

    val enabledHeroItemKinds: List<HeroItemKind>
        get() = layout.resolvedEnabledHeroItemKinds

    val hasExplicitHeroItemKindSelection: Boolean
        get() = layout.hasExplicitHeroItemKindSelection

    /** An empty list is sent as one: none of them. */
    suspend fun setEnabledHeroItemKinds(kinds: List<HeroItemKind>) = persist(
        layout.settingEnabledHeroItemKinds(kinds), sending = setOf(DashboardWidgetLayout.Preference.enabledHeroItemKinds), rollbackTo = layout,
    )

    val todayCardVisible: Boolean
        get() = layout.resolvedTodayCardVisible

    suspend fun setTodayCardVisible(visible: Boolean) = persist(
        layout.settingTodayCardVisible(visible), sending = setOf(DashboardWidgetLayout.Preference.todayCardVisible), rollbackTo = layout,
    )

    // MARK: - One row of tiles (server 1.50)

    /** Whether "All values" is open. */
    val tilesExpanded: Boolean
        get() = layout.resolvedTilesExpanded

    suspend fun setTilesExpanded(expanded: Boolean) {
        if (expanded == tilesExpanded) return
        persist(layout.settingTilesExpanded(expanded), sending = setOf(DashboardWidgetLayout.Preference.tilesExpanded), rollbackTo = layout)
    }

    /** Whether the tile always makes the row. */
    fun isRowPinned(forId: String): Boolean = layout.widgets.firstOrNull { it.id == forId }?.isRowPinned ?: false

    /** Answers whether the layout holds it now. */
    suspend fun setRowPinned(forId: String, pinned: Boolean): Boolean {
        if (layout.widgets.none { it.id == forId }) return false
        if (isRowPinned(forId) == pinned) return true
        persist(layout.settingRowPinned(forId = forId, pinned = pinned), rollbackTo = layout)
        return isRowPinned(forId) == pinned
    }

    /** Back to the layout of the server. It is read again and not guessed: the default of this app knows fewer widgets. */
    suspend fun resetToDefaults() {
        val previous = layout
        try {
            repo.resetWidgetLayout()
            swr?.invalidate(listOf(CacheKey.DashboardWidgetLayout))
            load()
        } catch (cancellation: CancellationException) {
            throw cancellation
        } catch (failure: Exception) {
            layout = previous
            error = failure.asHLError()
        }
    }

    /**
     * The one way a change is saved. [next] is the whole layout and stands at
     * once; the request carries the widgets and the preferences this save
     * changes. While a later save runs an earlier one neither takes its answer
     * over nor goes back: the later change was made on top of it.
     */
    private suspend fun persist(
        next: DashboardWidgetLayout,
        sending: Set<DashboardWidgetLayout.Preference> = emptySet(),
        rollbackTo: DashboardWidgetLayout,
    ) {
        writeGeneration += 1
        val generation = writeGeneration
        layout = next
        try {
            val saved = repo.setWidgetLayout(next.wireBody(sending = sending))
            swr?.writeThrough(CacheKey.DashboardWidgetLayout, saved)
            if (generation != writeGeneration) return
            layout = saved
            lastUpdatedAt = HLClock.now()
            isShowingStaleCache = false
            error = null
        } catch (cancellation: CancellationException) {
            if (generation == writeGeneration) goBack(rollbackTo)
            throw cancellation
        } catch (failure: Exception) {
            if (generation != writeGeneration) return
            goBack(rollbackTo)
            error = failure.asHLError()
        }
    }

    private fun goBack(to: DashboardWidgetLayout) {
        layout = to
        reconcilePinExemptionsWithLayout()
    }

    /** A tile the server refused is not kept on the page for being new. */
    private fun reconcilePinExemptionsWithLayout() {
        recentlyPinnedIds = recentlyPinnedIds.filter { isPinned(forId = it) }.toSet()
    }

    override fun clearOnLogout() {
        // A save on its way belongs to the account that left.
        writeGeneration += 1
        layout = DashboardWidgetLayout.default
        error = null
        lastUpdatedAt = null
        isShowingStaleCache = false
        isLoading = false
        // iOS keeps the next two for the next account.
        recentlyPinnedIds = emptySet()
        cachedLookup = null
        cachedLookupLayout = null
    }

    companion object {
        const val migrationKey = "hl.dashboardLayoutMigratedToV041"
        const val defaultsMigrationKey = "hl.dashboardLayoutMigratedToV053HKCompleteness"

        /**
         * The seven whose default was turned on between two versions: a hidden
         * one was nobody's choice then. Closed for ever; every other hidden
         * tile was hidden by a person, here or on the web.
         */
        internal val v041FlipIds: Set<String> = setOf(
            DashboardWidgetId.sleep, DashboardWidgetId.steps, DashboardWidgetId.glucose, DashboardWidgetId.totalBodyWater,
            DashboardWidgetId.boneMass, DashboardWidgetId.oxygenSaturation, DashboardWidgetId.vo2Max,
        )

        /** Turns those seven on and puts every widget the layout does not know behind the last one. */
        internal fun mergedWithDefaults(existing: DashboardWidgetLayout): DashboardWidgetLayout {
            val defaults = DashboardWidgetLayout.default.widgets
            val shownByDefault = defaults.filter { it.effectiveTileVisible }.map { it.id }.toSet()
            val flipped = existing.widgets.map { row ->
                if (row.id in v041FlipIds && row.id in shownByDefault && !row.effectiveTileVisible) row.copy(tileVisible = true) else row
            }
            val existingIds = flipped.map { it.id }.toSet()
            val baseOrder = (flipped.maxOfOrNull { it.order } ?: -1) + 1
            val appended = defaults.filter { it.id !in existingIds }.sortedBy { it.order }
                .mapIndexed { offset, row -> row.copy(order = baseOrder + offset) }
            return existing.copy(widgets = flipped + appended)
        }
    }
}
