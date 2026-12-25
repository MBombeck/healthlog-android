package dev.healthlog.android.stores

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import dev.healthlog.android.models.mentalhealth.AssessmentWording
import dev.healthlog.android.models.mentalhealth.CreateAssessmentRequest
import dev.healthlog.android.models.mentalhealth.CreateAssessmentResponse
import dev.healthlog.android.models.mentalhealth.CrisisResourceFallback
import dev.healthlog.android.models.mentalhealth.CrisisResourceSet
import dev.healthlog.android.models.mentalhealth.MentalHealthAssessmentDTO
import dev.healthlog.android.models.mentalhealth.MentalHealthInstrument
import dev.healthlog.android.models.mentalhealth.MentalHealthTrendDTO
import dev.healthlog.android.repositories.MentalHealthRepository
import dev.healthlog.android.repositories.QuestionnaireWordingRepository
import dev.healthlog.android.services.LogSanitizer
import dev.healthlog.android.util.AppLanguage
import dev.healthlog.android.util.HLError
import dev.healthlog.android.util.UserDefaults
import java.util.UUID
import kotlin.coroutines.cancellation.CancellationException

/** The self-checks: choose one, answer it, read the result. The answers live only until they are sent. */
class MentalHealthStore(
    private val repository: MentalHealthRepository,
    /** The questions themselves; iOS has them in its bundle. */
    private val wordingRepository: QuestionnaireWordingRepository,
    /** Asked each time: the language can change while the app runs. */
    private val currentLanguage: () -> AppLanguage = { AppLanguage.current },
    internal val serverDefaults: UserDefaults = UserDefaults.standard,
) : LogoutClearable {
    enum class Phase { choose, form, result }

    val language: AppLanguage
        get() = currentLanguage()

    /** The language of the interface with the region of the device: `de-CH`. */
    internal val presentedLocale: String
        get() = language.regionTag

    var phase by mutableStateOf(Phase.choose)
        private set

    /** The newest first. */
    var history: List<MentalHealthAssessmentDTO> by mutableStateOf(emptyList())
        private set
    var trends: List<MentalHealthTrendDTO> by mutableStateOf(emptyList())
        private set
    var isLoading by mutableStateOf(false)
        private set
    var isSubmitting by mutableStateOf(false)
        private set
    var lastError: String? by mutableStateOf(null)
        private set
    var detailInstrument: MentalHealthInstrument? by mutableStateOf(null)
        private set
    var detailHistory: List<MentalHealthAssessmentDTO> by mutableStateOf(emptyList())
        private set
    var isDetailLoading by mutableStateOf(false)
        private set
    var detailError: String? by mutableStateOf(null)
        private set
    var activeInstrument by mutableStateOf(MentalHealthInstrument.phq9)
        private set

    /** The page before the first question. */
    var isOnIntro by mutableStateOf(false)
        private set

    /** One per question, -1 while it is open. */
    var answers: List<Int> by mutableStateOf(emptyList())
        private set
    var functionalDifficulty: Int? by mutableStateOf(null)
        private set

    /** The person switched to the English original. */
    var showsEnglishOriginal by mutableStateOf(false)
        internal set
    var result: Result? by mutableStateOf(null)
        private set

    data class Result(
        val instrument: MentalHealthInstrument,
        val totalScore: Int,
        val severityBand: String,
        val actionThreshold: Int,
        val item9Flagged: Boolean,
        val crisis: CrisisResourceSet?,
        /** False for a result calculated here, because the server could not be asked. */
        val serverDerived: Boolean,
        val wording: AssessmentWording? = null,
        val assessmentID: String? = null,
        val takenAt: String? = null,
    ) {
        /** The threshold is the server's as soon as it answered. */
        val showConsiderProfessional: Boolean
            get() = instrument.needsFollowUp(forTotal = totalScore, threshold = actionThreshold)
    }

    private var isReloading = false
    private var detailLoadID: UUID? = null

    // MARK: - Load

    suspend fun load() {
        if (isReloading) return
        isReloading = true
        isLoading = true
        try {
            val snapshot = repository.historySnapshot()
            history = snapshot.assessments
            trends = snapshot.trends
            lastError = null
        } catch (cancellation: CancellationException) {
            throw cancellation
        } catch (error: Exception) {
            applyError(error)
        } finally {
            isLoading = false
            isReloading = false
        }
    }

    /**
     * Asks the server although an answer is kept: a check-in was made beside
     * this app, in the browser. iOS never leaves the app for one.
     */
    suspend fun reload() {
        repository.forgetHistory()
        load()
    }

    /** Whether a check-in can be done here. If not, the server has it in the browser. */
    val offersCheckIn: Boolean
        get() = wordingRepository.isOffered

    suspend fun loadWording(): Boolean = wordingRepository.load(language)

    // MARK: - Instrument detail

    /** At once with what is known, so the page never shows another questionnaire's rows. */
    fun beginDetail(instrument: MentalHealthInstrument) {
        detailLoadID = null
        detailInstrument = instrument
        detailHistory = history.filter { it.instrument == instrument }
        detailError = null
        isDetailLoading = false
    }

    /** A failure keeps the rows that are there. */
    suspend fun loadDetail(instrument: MentalHealthInstrument) {
        if (detailInstrument != instrument) beginDetail(instrument)
        if (isDetailLoading) return
        val loadID = UUID.randomUUID()
        detailLoadID = loadID
        isDetailLoading = true
        detailError = null
        try {
            val rows = repository.history(instrument = instrument, limit = 200)
            if (detailInstrument == instrument && detailLoadID == loadID) detailHistory = rows
        } catch (cancellation: CancellationException) {
            throw cancellation
        } catch (error: Exception) {
            if (detailInstrument == instrument && detailLoadID == loadID) detailError = LogSanitizer.redact(error.toString())
        } finally {
            if (detailLoadID == loadID) isDetailLoading = false
        }
    }

    // MARK: - Flow

    fun begin(instrument: MentalHealthInstrument) {
        activeInstrument = instrument
        answers = List(instrument.itemCount) { -1 }
        functionalDifficulty = null
        showsEnglishOriginal = false
        result = null
        lastError = null
        isOnIntro = true
        phase = Phase.form
    }

    fun startQuestions() {
        if (phase == Phase.form) isOnIntro = false
    }

    /** The answers stay. */
    fun returnToIntro() {
        if (phase == Phase.form) isOnIntro = true
    }

    fun backToChoose() {
        dropAnswers()
        showsEnglishOriginal = false
        result = null
        lastError = null
        isOnIntro = false
        phase = Phase.choose
    }

    fun setAnswer(value: Int, at: Int) {
        if (at !in answers.indices || value !in 0..activeInstrument.itemMax) return
        answers = answers.toMutableList().apply { this[at] = value }
    }

    fun answerFunctional(value: Int?) {
        if (!activeInstrument.showsFunctionalFollowUp) {
            functionalDifficulty = null
            return
        }
        if (value == null || value in 0..3) functionalDifficulty = value
    }

    /** The question no score counts may stay open. */
    val isComplete: Boolean
        get() = answers.isNotEmpty() && answers.all { it >= 0 }

    /** Then leaving asks first. */
    val hasAnswers: Boolean
        get() = answers.any { it >= 0 } || functionalDifficulty != null

    // MARK: - Submit

    suspend fun submit() {
        if (!isComplete || isSubmitting) return
        isSubmitting = true
        lastError = null
        val instrument = activeInstrument
        val items = answers
        // Before anything goes out: whatever happens on the way, whoever needs the numbers sees them.
        val localFlag = instrument.isSafetyFlagged(items = items)
        val shownWording = presentedWording
        val body = CreateAssessmentRequest(
            instrument = instrument,
            items = items,
            functionalDifficulty = functionalDifficulty,
            locale = presentedLocale,
            englishOriginal = englishOriginalField(),
            source = clientSource,
            externalId = UUID.randomUUID().toString().uppercase(),
        )
        try {
            try {
                val response = repository.submit(body)
                applyServerResult(response, shownWording, localFlag)
                dropAnswers()
                phase = Phase.result
            } catch (failure: Exception) {
                val waits = (failure as? HLError)?.shouldPersistToOutbox == true
                if (waits || localFlag) {
                    applyOfflineResult(instrument, items, item9Flagged = localFlag, wording = shownWording)
                    dropAnswers()
                    phase = Phase.result
                }
                if (failure is CancellationException) throw failure
                if (!waits) applyError(failure)
                return
            }
            // Not inside: a history that is cut short must not turn the answer of the server into one of this phone.
            load()
        } finally {
            isSubmitting = false
        }
    }

    /** The history names no numbers, so they come from the app. */
    fun crisisSet(forHistoryRow: MentalHealthAssessmentDTO): CrisisResourceSet =
        CrisisResourceFallback.forLocale(forHistoryRow.locale.ifEmpty { presentedLocale })

    // MARK: - Result builders

    private fun applyServerResult(response: CreateAssessmentResponse, shownWording: AssessmentWording, localFlag: Boolean) {
        val assessment = response.assessment
        val isFlagged = assessment.item9Flagged || localFlag
        result = Result(
            instrument = assessment.instrument,
            totalScore = assessment.totalScore,
            severityBand = assessment.severityBand,
            actionThreshold = response.actionThreshold,
            item9Flagged = isFlagged,
            // The server sends them with the flag. Should it ever forget either, the app does not.
            crisis = response.crisis ?: if (isFlagged) CrisisResourceFallback.forLocale(presentedLocale) else null,
            serverDerived = true,
            wording = assessment.wording ?: shownWording,
            assessmentID = assessment.id.ifEmpty { null },
            takenAt = assessment.takenAt.ifEmpty { null },
        )
    }

    private fun applyOfflineResult(instrument: MentalHealthInstrument, items: List<Int>, item9Flagged: Boolean, wording: AssessmentWording?) {
        val total = instrument.scoreTotal(items = items)
        result = Result(
            instrument = instrument,
            totalScore = total,
            severityBand = instrument.severityBand(forTotal = total),
            actionThreshold = instrument.actionThreshold,
            item9Flagged = item9Flagged,
            crisis = if (item9Flagged) CrisisResourceFallback.forLocale(presentedLocale) else null,
            serverDerived = false,
            wording = wording,
        )
    }

    private fun dropAnswers() {
        answers = emptyList()
        functionalDifficulty = null
    }

    // MARK: - Logout

    override fun clearOnLogout() {
        history = emptyList()
        trends = emptyList()
        isOnIntro = false
        detailInstrument = null
        detailHistory = emptyList()
        detailError = null
        isDetailLoading = false
        detailLoadID = null
        dropAnswers()
        activeInstrument = MentalHealthInstrument.phq9
        showsEnglishOriginal = false
        result = null
        phase = Phase.choose
        isLoading = false
        isReloading = false
        isSubmitting = false
        lastError = null
    }

    /** Never an answer or a flag in it. */
    private fun applyError(error: Exception) {
        lastError = LogSanitizer.redact(error.toString())
    }

    companion object {
        /** The server knows the web and iOS; for a client that is not the web it takes this word. */
        internal const val clientSource = "IOS"
    }
}
// inlined: deviceDisplayLocale: `presentedLocale`
// omitted: submitStarted: a signpost for Instruments, a tool of iOS
// omitted: seedForTesting, applyOfflineResultForTesting: tests answer the request instead
// inlined: setFunctionalDifficulty: `answerFunctional`; that name is the setter of the property for Java
// omitted: appleHealth: the copy of a questionnaire in Apple Health; Health Connect has no such record
// omitted: onSubmitted: asks for a review in the App Store no sooner than after a bad moment; this app asks for none
