package dev.healthlog.android.stores

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import dev.healthlog.android.models.ReportFormat
import dev.healthlog.android.models.ReportSelection
import dev.healthlog.android.models.ReportWindow
import dev.healthlog.android.models.ShareLinkSelectionPolicy
import dev.healthlog.android.models.VisitQuestionsContract
import dev.healthlog.android.services.pdf.ReportLocale
import dev.healthlog.android.util.AppLanguage
import dev.healthlog.android.util.Calendar
import dev.healthlog.android.util.HLClock
import dev.healthlog.android.util.RawRepresentable
import java.io.File
import java.time.Instant

/**
 * The page that shares the record: what goes out, how far back, and last of all
 * as what. The first two are the saved profile of the account, so a link, a
 * PDF, a package and a FHIR file all say the same.
 */
class UnifiedSharingStore(
    /** Scope, period and charts live there and nowhere else. */
    val profile: ReportSelectionStore,
    form: OutputForm? = null,
    internal val now: () -> Instant = { HLClock.now() },
    internal val calendar: Calendar = Calendar.current,
    /** Whether the server lists the questions for a visit. */
    internal val areVisitQuestionsOpen: () -> Boolean = { VisitQuestionsContract.isOpen() },
) : LogoutClearable {
    /** What the page asks, in this order. */
    enum class Question(override val rawValue: String) : RawRepresentable { what("what"), period("period"), form("form") }

    enum class OutputForm(override val rawValue: String) : RawRepresentable {
        link("link"),
        pdf("pdf"),
        zip("zip"),
        fhir("fhir"),
        ;

        val id: String
            get() = rawValue

        /** Null for a link: it is no format of an export, and the saved one stays. */
        val profileFormat: ReportFormat?
            get() = when (this) {
                pdf -> ReportFormat.pdf
                zip -> ReportFormat.`package`
                fhir -> ReportFormat.fhir
                link -> null
            }
    }

    /** What the server would refuse about the end of a link, found before it is asked. */
    sealed interface ExpiryIssue {
        data object Missing : ExpiryIssue
        data object NotInFuture : ExpiryIssue
        data class TooFarAhead(val maxDays: Int) : ExpiryIssue
    }

    /** How the attempt stands, the same for all four. */
    sealed interface Outcome {
        data object Idle : Outcome
        data object Working : Outcome
        data object Produced : Outcome

        /** In words for the person, never a code. */
        data class Failed(val message: String) : Outcome
    }

    /** What the PDF is asked for with. From `UnifiedSharingStore+Outputs.swift`. */
    data class PDFArguments(
        val days: Int,
        val locale: String,
        val selection: ReportSelection,
        /** Null when the field was left empty. */
        val practiceName: String?,
        /** The days of a visit. Null sends the period. */
        val window: ReportWindow? = null,
        /** The visit whose open questions are printed. */
        val encounterID: String? = null,
    )

    // MARK: - State

    /** Null until the person picks one. */
    var outputForm: OutputForm? by mutableStateOf(null)
        private set

    /** The days of a visit instead of the period, see `UnifiedSharingStore+VisitWindow.kt`. */
    var window: ReportWindow? by mutableStateOf(null)
        internal set

    /** The booked visits a report can print the open questions of, the soonest first. */
    var reportVisits: List<ReportVisit> by mutableStateOf(emptyList())
        internal set

    /** The one it does. */
    var reportVisitID: String? by mutableStateOf(null)

    /** When the link stops working. Not the period it shows. */
    var expiresAt: Instant? by mutableStateOf(null)

    /** The person knows the link by it later. */
    var linkLabel by mutableStateOf("")

    /** Whom the PDF is addressed to. May stay empty. */
    var practiceName by mutableStateOf("")

    /** Begins as the language of the app. */
    var reportLanguage: ReportLocale by mutableStateOf(ReportLocale.of(AppLanguage.current))

    /** What the last choice of a form took out of the scope. The page says it. */
    var droppedForForm: List<String> by mutableStateOf(emptyList())
        private set
    var outcome: Outcome by mutableStateOf(Outcome.Idle)
        internal set

    /** The files for the share sheet. */
    var artifacts: List<File> by mutableStateOf(emptyList())
        internal set

    /** Set when the FHIR bundle was empty: whether a choice is saved at all. */
    var emptyBundleHasSelection: Boolean? by mutableStateOf(null)
        internal set

    /** The page shows the secret of the new link once. */
    var didMintLink by mutableStateOf(false)
        internal set

    init {
        expiresAt = defaultExpiry()
        if (form != null) setOutputForm(form)
    }

    private fun defaultExpiry(): Instant = calendar.dateByAddingDays(defaultExpiryDays, to = now())

    // MARK: - Derived

    val phase: ReportSelectionStore.Phase
        get() = profile.phase

    val isReady: Boolean
        get() = profile.isReady

    val vocabulary: List<String>
        get() = profile.vocabulary

    val chosen: Set<String>
        get() = profile.chosen

    /** The one period of the profile, for every form. */
    var periodDays: Int
        get() = profile.rangeDays
        set(value) {
            profile.rangeDays = value
        }

    var includeCharts: Boolean
        get() = profile.includeCharts
        set(value) {
            profile.includeCharts = value
        }

    /** What the chosen form may carry. A link never takes the insurance. */
    val offeredLeaves: List<String>
        get() = if (outputForm == OutputForm.link) ShareLinkSelectionPolicy.offeredLeaves(from = profile.vocabulary) else profile.vocabulary

    val currentSelection: ReportSelection
        get() = profile.currentSelection

    /** Null while there is nothing true to send. An empty choice is an answer. */
    val resolvedSelection: ReportSelection?
        get() = profile.resolvedSelection

    val isDocumentsOnly: Boolean
        get() = profile.chosen.isEmpty()

    /** Neither of the two carries documents from here, so nothing chosen would be a link or a file with nothing in it. */
    val needsSectionChoice: Boolean
        get() = isDocumentsOnly && (outputForm == OutputForm.zip || outputForm == OutputForm.link)

    // MARK: - Editing

    /** Only ever takes away, and says what. */
    @JvmName("chooseOutputForm")
    fun setOutputForm(form: OutputForm) {
        outputForm = form
        if (!formTakesWindow(form)) window = null
        val allowed = offeredLeaves.toSet()
        val dropped = profile.chosen - allowed
        droppedForForm = dropped.sorted()
        if (dropped.isNotEmpty()) profile.choose(profile.chosen intersect allowed)
    }

    fun toggle(leaf: String) {
        droppedForForm = emptyList()
        profile.toggle(leaf)
    }

    fun isChosen(leaf: String): Boolean = profile.isChosen(leaf)

    /** Everything the form may carry. The person does this, it is never the state one starts in. */
    fun selectAll() {
        droppedForForm = emptyList()
        profile.choose(offeredLeaves)
    }

    /** Allowed: no health data. */
    fun clearSelection() {
        droppedForForm = emptyList()
        profile.selectNone()
    }

    // MARK: - Round-trip

    suspend fun load() {
        profile.loadIfNeeded()
        reapplyOutputForm()
    }

    suspend fun reload() {
        profile.reload()
        reapplyOutputForm()
    }

    /** The saved profile came after the form was set: it is cut to it now. */
    private fun reapplyOutputForm() {
        outputForm?.let { setOutputForm(it) }
    }

    suspend fun save() {
        outputForm?.profileFormat?.let { profile.format = it }
        profile.save()
    }

    // MARK: - Expiry

    /** Present, in the future, and 90 days ahead at most. */
    fun validateExpiry(): List<ExpiryIssue> {
        val expiresAt = expiresAt ?: return listOf(ExpiryIssue.Missing)
        val reference = now()
        if (expiresAt <= reference) return listOf(ExpiryIssue.NotInFuture)
        val cap = calendar.dateByAddingDays(maxExpiryDays, to = reference)
        return if (expiresAt > cap) listOf(ExpiryIssue.TooFarAhead(maxDays = maxExpiryDays)) else emptyList()
    }

    /** The profile clears itself. */
    override fun clearOnLogout() {
        outputForm = null
        window = null
        reportVisits = emptyList()
        reportVisitID = null
        expiresAt = defaultExpiry()
        linkLabel = ""
        practiceName = ""
        reportLanguage = ReportLocale.of(AppLanguage.current)
        droppedForForm = emptyList()
        clearOutcome()
    }

    companion object {
        /** The form comes last. */
        val questionOrder: List<Question> = listOf(Question.what, Question.period, Question.form)

        /** What every one of the routes takes. */
        val periodOptions: List<Int> = listOf(30, 90, 180, 365)
        const val maxExpiryDays = 90
        const val defaultExpiryDays = 30

        /** Nothing. A name that is in the list is in the report, so a full list by itself would send the whole record of somebody who never looked. */
        val defaultSelection: ReportSelection = ReportSelection.empty

        /** Of a link, counted as a person counts letters. From `UnifiedSharingStore+Outputs.swift`. */
        val linkLabelLength: IntRange = 1..120
    }
}

// omitted: artifactSource: every file is the server's here, the phone draws no report and writes no bundle of its own
// inlined: Unavailability: ReportSelectionStore.Unavailability
