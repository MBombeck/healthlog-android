package dev.healthlog.android

import dev.healthlog.android.cache.SWRCache
import dev.healthlog.android.cache.SWRCoordinator
import dev.healthlog.android.designsystem.IcuFormats
import dev.healthlog.android.models.BloodPressureTimeOfDay
import dev.healthlog.android.models.EmptyReason
import dev.healthlog.android.models.IntakeStatus
import dev.healthlog.android.models.MeasurementSource
import dev.healthlog.android.models.MetricDataState
import dev.healthlog.android.models.MetricKind
import dev.healthlog.android.repositories.MeasurementsRepository
import dev.healthlog.android.repositories.MedicationTherapyLogRepository
import dev.healthlog.android.repositories.MedicationsRepository
import dev.healthlog.android.repositories.MetricInsightsRepository
import dev.healthlog.android.repositories.SeenIntake
import dev.healthlog.android.repositories.remember
import dev.healthlog.android.services.ReachabilityProviding
import dev.healthlog.android.stores.ChartDetailRange
import dev.healthlog.android.stores.ChartDetailStore
import dev.healthlog.android.stores.MedicationDetailStore
import dev.healthlog.android.stores.MedicationTodayState
import dev.healthlog.android.stores.MedicationsStore
import dev.healthlog.android.stores.UndoCoordinator
import dev.healthlog.android.stores.activeMedications
import dev.healthlog.android.stores.activePartOfDay
import dev.healthlog.android.stores.applyOptimisticMark
import dev.healthlog.android.stores.archive
import dev.healthlog.android.stores.archivedMedications
import dev.healthlog.android.stores.awaitAuthenticatedSessionQuiescence
import dev.healthlog.android.stores.chartCardPoints
import dev.healthlog.android.stores.choosePartOfDay
import dev.healthlog.android.stores.complianceKPIState
import dev.healthlog.android.stores.create
import dev.healthlog.android.stores.daySlots
import dev.healthlog.android.stores.deleteIntake
import dev.healthlog.android.stores.derivedTodayIntakes
import dev.healthlog.android.stores.editIntakeTakenAt
import dev.healthlog.android.stores.endMedication
import dev.healthlog.android.stores.load
import dev.healthlog.android.stores.loadPartOfDay
import dev.healthlog.android.stores.logIntakeFree
import dev.healthlog.android.stores.markIntakeQuickUndoable
import dev.healthlog.android.stores.markIntakeRetroactively
import dev.healthlog.android.stores.pauseMedication
import dev.healthlog.android.stores.pinIntakeToSlot
import dev.healthlog.android.stores.rangeChange
import dev.healthlog.android.stores.reactivateMedication
import dev.healthlog.android.stores.rollbackOptimisticMark
import dev.healthlog.android.stores.todayState
import dev.healthlog.android.stores.unpinIntake
import dev.healthlog.android.stores.update
import dev.healthlog.android.stores.verlaufGlyphs
import dev.healthlog.android.util.Calendar
import dev.healthlog.android.util.HLError
import dev.healthlog.android.util.LocaleFormats
import dev.healthlog.android.util.rounded
import dev.healthlog.android.util.swiftDescription
import dev.healthlog.android.widgetshared.ResolvedDoseLedger
import java.time.Instant
import java.time.ZoneId
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** The flows of `tools/requests/Sources/requests/Stores.swift`: what a page shows after each step. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class StoreReplayTest : ReplayTest() {
    @get:Rule
    val folder = TemporaryFolder()

    private val berlin = ZoneId.of("Europe/Berlin")

    @Before
    fun formatAsTheAppDoes() {
        LocaleFormats.current = IcuFormats
    }

    private object Online : ReachabilityProviding {
        override val isOnlineStream = MutableStateFlow(true)
        override suspend fun isCurrentlyOnline() = true
    }

    private fun word(error: HLError?): String = when (error) {
        null -> "-"
        is HLError.Server -> "server ${error.status} ${error.code ?: "-"}"
        is HLError.Network -> "network"
        is HLError.Decoding -> "decoding"
        else -> "other"
    }

    private fun word(outcome: MedicationsStore.WriteOutcome): String = when (outcome) {
        is MedicationsStore.WriteOutcome.Success -> "success"
        is MedicationsStore.WriteOutcome.Queued -> "queued"
        is MedicationsStore.WriteOutcome.Failed -> "failed, ${word(outcome.error)}"
    }

    private fun makeStore(w: World): Pair<MedicationsStore, UndoCoordinator> {
        val swr = SWRCoordinator(SWRCache.makeInMemory(context), Online)
        val undo = UndoCoordinator()
        val ledger = ResolvedDoseLedger(url = folder.root.resolve("ledger.json"))
        val defaults = capabilities()
        val repo = MedicationsRepository(w.api, w.outbox, swr = swr, ownDoseLedger = ledger, capabilityDefaults = defaults)
        val store = MedicationsStore(repo, swr, undo, resolvedDoseLedger = ledger, capabilityDefaults = defaults)
        store.profileTimeZoneProvider = { berlin }
        return store to undo
    }

    /**
     * Lets the requests a step has started end first, so no next step finds
     * them under way. Some of them nobody waits for in the app either: they
     * have ended when nothing new was asked for a while.
     */
    private suspend fun sayToday(store: MedicationsStore, after: String) {
        do {
            val asked = server.requests.size
            delay(300)
            store.awaitAuthenticatedSessionQuiescence()
        } while (server.requests.size != asked || store.isLoading)
        say("after", after, word(store.error))
        for (row in store.derivedTodayIntakes) {
            say("  dose", row.id, row.medicationId, row.status.rawValue, wire(row.scheduledAt), wire(row.takenAt))
        }
        when (val state = store.todayState) {
            is MedicationTodayState.Unknown -> say("  unknown")
            is MedicationTodayState.Unconfirmed -> say("  unconfirmed", state.scheduled)
            is MedicationTodayState.Confirmed -> {
                val count = state.count
                say("  today", count.scheduled, count.taken, count.open, count.openMedicationIds.sorted().joinToString(","))
            }
        }
    }

    private fun sayList(store: MedicationsStore, after: String) {
        say("after", after, word(store.error))
        say("  active", store.activeMedications.joinToString { "${it.name} ${it.dose}" })
        say("  archived", store.archivedMedications.joinToString { it.name })
    }

    @Test
    fun `taking, skipping and undoing doses`() = flow("store.doses", bySlot = true, looksAt = ::rowOfTheLastDose, said = ::skippedAsSent) { w, _ ->
        val (store, undo) = makeStore(w)
        store.load()
        store.awaitAuthenticatedSessionQuiescence()
        sayList(store, after = "load")
        sayToday(store, after = "load")
        say(word(store.markIntakeQuickUndoable("intake-3", IntakeStatus.taken, now = moment)))
        sayToday(store, after = "taken")
        undo.performUndo()
        sayToday(store, after = "undone")
        say(word(store.markIntakeQuickUndoable("intake-3", IntakeStatus.skipped, now = moment)))
        sayToday(store, after = "skipped")
        val without = store.derivedTodayIntakes.first { it.medicationId == "med-3" }.id
        say(word(store.markIntakeQuickUndoable(without, IntakeStatus.taken, now = moment)))
        sayToday(store, after = "taken without a row")
        undo.performUndo()
        sayToday(store, after = "undone without a row")
        store.load(force = true)
        sayToday(store, after = "read again")
    }

    @Test
    fun `writes the server refuses`() = writesThatFail("store.refused")

    @Test
    fun `writes the server never answers`() = writesThatFail("store.unreachable")

    /** The server of the recording checks no version, so an undo reads its row first: the one the dose before it made. */
    private fun rowOfTheLastDose(): String {
        val sent = server.requests.last { it.url.encodedPath == "/api/medications/intake/bulk" }.body!!.utf8()
        val dose = Json.parseToJsonElement(sent).jsonObject.getValue("entries").jsonArray.single().jsonObject
        val id = if (dose.getValue("medicationId").jsonPrimitive.content == "med-3") "intake-9" else "intake-3"
        return JsonArray(listOf(JsonObject(dose + ("id" to JsonPrimitive(id))))).toString()
    }

    /** The stub of iOS answers the skip with a dose that was taken. An answer by the slot names no outcome, so here the page shows what was sent. */
    private fun skippedAsSent(lines: List<String>): List<String> {
        var isAfterTheSkip = false
        return lines.map { line ->
            if (line.startsWith("after|")) isAfterTheSkip = line.startsWith("after|skipped") || line.startsWith("after|taken without a row")
            when {
                !isAfterTheSkip -> line
                line.startsWith("  dose|intake-3|") -> "  dose|intake-3|med-2|skipped|${at(12)}|-"
                line == "  today|4|2|2|med-1,med-3" -> "  today|4|1|2|med-1,med-3"
                line == "  today|4|3|1|med-1" -> "  today|4|2|1|med-1"
                else -> line
            }
        }
    }

    private fun writesThatFail(name: String) = flow(name, bySlot = true) { w, _ ->
        val (store, undo) = makeStore(w)
        store.load()
        store.awaitAuthenticatedSessionQuiescence()
        say(word(store.markIntakeQuickUndoable("intake-3", IntakeStatus.taken, now = moment)))
        sayToday(store, after = "taken")
        suspend fun waiting() = w.outbox.snapshot().joinToString(",") { it.kind.rawValue }
        say("undo", undo.current != null, "waiting", waiting())
        say(word(store.update("med-1", MedicationsRepository.MedicationPatch(dose = "20 mg"))))
        sayList(store, after = "changed")
        say(word(store.archive("med-2", now = moment)))
        sayList(store, after = "archived")
        say("waiting", waiting())
    }

    @Test
    fun `the list of medications changes`() = flow("store.list") { w, _ ->
        val (store, _) = makeStore(w)
        store.load()
        store.awaitAuthenticatedSessionQuiescence()
        say(word(store.create(MedicationsRepository.MedicationCreate(name = "Magnesium", dose = "300 mg"))))
        sayList(store, after = "added")
        say(word(store.update("med-1", MedicationsRepository.MedicationPatch(dose = "20 mg"))))
        sayList(store, after = "changed")
        say(word(store.archive("med-1", now = moment)))
        sayList(store, after = "archived")
        store.clearOnLogout()
        sayList(store, after = "signed out")
        sayToday(store, after = "signed out")
    }

    /** A local time of the day of the recording. */
    private fun at(hour: Int): Instant = moment.atZone(berlin).toLocalDate().atTime(hour, 0).atZone(berlin).toInstant()

    @Test
    fun `doses and medications corrected afterwards`() = flow(
        "store.corrections", looksAt = { """[{"id":"intake-1","scheduledFor":"${at(8)}","takenAt":"${at(9)}","skipped":false}]""" },
    ) { w, _ ->
        val (store, _) = makeStore(w)
        store.load()
        store.repo.remember("intake-1", SeenIntake(scheduledFor = at(8), takenAt = at(8)))
        // The page shows what the last answer said.
        fun shown() = store.repo.seenIntakes.getValue("intake-1")
        sayToday(store, after = "load")
        say(word(store.editIntakeTakenAt("med-1", "intake-1", takenAt = at(9), shown = shown(), now = moment)))
        sayToday(store, after = "another time")
        say(word(store.editIntakeTakenAt("med-1", "intake-1", takenAt = moment.plusSeconds(2 * 86_400), shown = shown(), now = moment)))
        sayToday(store, after = "a time to come")
        say(word(store.markIntakeRetroactively("med-1", "intake-1", IntakeStatus.skipped, scheduledAt = at(8), shown = shown(), now = moment)))
        sayToday(store, after = "skipped after all")
        say(word(store.pinIntakeToSlot("med-1", "intake-1", slotInstant = at(20), shown = shown())))
        say(word(store.unpinIntake("med-1", "intake-1", shown = shown())))
        sayToday(store, after = "pinned and unpinned")
        say(word(store.deleteIntake("med-1", "intake-1", shown = shown())))
        sayToday(store, after = "deleted")
        say(word(store.logIntakeFree("med-2", takenAt = at(10), skipped = false, doseTaken = "500 mg")))
        sayToday(store, after = "entered by hand")
        say("slots", store.daySlots("med-2", day = moment)?.size ?: -1)
        say(word(store.endMedication("med-2", on = moment)))
        say(word(store.pauseMedication("med-1")))
        say(word(store.reactivateMedication("med-1")))
        sayList(store, after = "ended, paused and taken up")
    }

    @Test
    fun `one medication with its history`() = detail("store.detail")

    @Test
    fun `one medication on a server without the history`() = detail("store.detailOlderServer")

    private fun detail(name: String) = flow(name) { w, _ ->
        val repo = MedicationsRepository(w.api, w.outbox)
        val medication = repo.list().first()
        val store = MedicationDetailStore(
            medication = medication, repo = repo, therapyRepo = MedicationTherapyLogRepository(w.api, w.outbox), profileTimeZoneProvider = { berlin },
        )
        store.load()
        // iOS 1.8.0 reads on to the end in any case; with the ledger of the server the first page is enough.
        fun hasMore() = store.hasMoreIntakes && store.doseHistory == null
        say(word(store.error), store.isLoading, store.intakes.size, hasMore(), store.hasSettledComplianceLoad)
        when (val state = store.complianceKPIState()) {
            is MedicationDetailStore.ComplianceKPIState.Pending -> say("pending")
            is MedicationDetailStore.ComplianceKPIState.Server -> {
                val a = state.adherence
                say("server", a.rate, a.taken, a.expected, a.windowDays ?: -1, a.missed ?: -1)
            }
            is MedicationDetailStore.ComplianceKPIState.NotApplicable -> say("not applicable")
            is MedicationDetailStore.ComplianceKPIState.NotTracked -> say("not tracked")
            is MedicationDetailStore.ComplianceKPIState.Unavailable -> say("unavailable")
        }
        say(store.verlaufGlyphs(days = 14, now = moment).joinToString(",") { it.name })
        say(store.inventoryItems?.size ?: -1, store.inventorySummary?.dosesRemaining ?: -1, store.details?.doseChanges?.size ?: -1)
        if (hasMore()) store.loadMoreIntakes()
        say(store.intakes.size, hasMore())
        val id = store.intakes.first().id
        val original = store.applyOptimisticMark(id, IntakeStatus.skipped, now = moment)
        say(store.intakes.first().skipped, wire(store.intakes.first().takenAt))
        if (original != null) store.rollbackOptimisticMark(id, original)
        say(store.intakes.first().skipped, wire(store.intakes.first().takenAt))
    }

    private fun rounded(value: Double?): String = value?.let { ((it * 1000).rounded() / 1000).swiftDescription() } ?: "-"

    private fun sayPage(store: ChartDetailStore, after: String) {
        say("after", after, word(store.error), store.isLoading, store.queryKey)
        val points = store.chartPoints
        say("  points", points.size, points.firstOrNull()?.value ?: 0.0, points.lastOrNull()?.secondary ?: 0.0, wire(store.latestPoint?.at))
        say("  readings", store.recentInRange.size)
        say(
            "  mean", rounded(store.stats?.mean), rounded(store.stats?.min), rounded(store.stats?.max), rounded(store.median),
            rounded(store.diastolicStats?.mean), rounded(store.diastolicMedian),
        )
        val change = store.rangeChange
        say("  change", rounded(change?.delta), change?.trend?.rawValue ?: "-", change?.sentiment?.rawValue ?: "-", change?.unit ?: "-")
        say("  summary", rounded(store.metricSummary?.mean))
        when (val state = store.dataState) {
            is MetricDataState.Unknown -> say("  unknown")
            is MetricDataState.Loading -> say("  loading")
            is MetricDataState.Empty -> say(
                "  empty",
                when (state.reason) {
                    is EmptyReason.NoData -> "noData"
                    is EmptyReason.OutsideRange -> "outsid"
                    is EmptyReason.SourceFiltered -> "source"
                },
            )
            is MetricDataState.Ready -> say("  ready", wire(state.latest.recordedAt), state.samples.size)
        }
    }

    @Test
    fun `the page of the blood pressure`() = flow("store.bloodPressure") { w, _ ->
        val store = ChartDetailStore(MetricKind.bloodPressure, MeasurementsRepository(w.api), MetricInsightsRepository(w.api))
        store.load()
        sayPage(store, after = "a month")
        store.range = ChartDetailRange.week
        store.load()
        sayPage(store, after = "a week")
        store.sourceFilter = MeasurementSource.withings
        store.load()
        sayPage(store, after = "one source")
        store.sourceFilter = null
        store.range = ChartDetailRange.month
        store.load()
        store.choosePartOfDay(BloodPressureTimeOfDay.Part.morning)
        store.loadPartOfDay(now = moment, calendar = Calendar(berlin))
        say(
            store.activePartOfDay?.rawValue ?: "-", store.partOfDayChart.isUnsupported, store.partOfDayChart.phase.name,
            store.chartCardPoints.size,
        )
    }
}
