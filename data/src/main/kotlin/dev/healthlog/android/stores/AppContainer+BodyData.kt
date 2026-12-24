package dev.healthlog.android.stores

import dev.healthlog.android.cache.SWRCoordinator
import dev.healthlog.android.repositories.AIRunsRepository
import dev.healthlog.android.repositories.CustomMetricsRepository
import dev.healthlog.android.repositories.DocumentAIConsentLeaseProvider
import dev.healthlog.android.repositories.DocumentsRepository
import dev.healthlog.android.repositories.EncountersRepository
import dev.healthlog.android.repositories.EnergyBalanceRepository
import dev.healthlog.android.repositories.Glp1DoseChangeRepository
import dev.healthlog.android.repositories.ImagingRepository
import dev.healthlog.android.repositories.InjectionSitePrefsRepository
import dev.healthlog.android.repositories.LabUploadGraceProviding
import dev.healthlog.android.repositories.LabsOCRRepository
import dev.healthlog.android.repositories.LabsRepository
import dev.healthlog.android.repositories.MeasurementReminderRepository
import dev.healthlog.android.repositories.MeasurementsRepository
import dev.healthlog.android.repositories.MedicationsRepository
import dev.healthlog.android.repositories.NoLabUploadGrace
import dev.healthlog.android.repositories.NutrientReadRepository
import dev.healthlog.android.repositories.OutboxDiscardNotice
import dev.healthlog.android.repositories.OutboxPayloadCiphering
import dev.healthlog.android.repositories.OutboxQueue
import dev.healthlog.android.repositories.RecordSettingsRepository
import dev.healthlog.android.repositories.TreatmentSeriesRepository
import dev.healthlog.android.repositories.UserThresholdsRepository
import dev.healthlog.android.repositories.VisitsRepository
import dev.healthlog.android.repositories.WorkoutRoutesSettingRepository
import dev.healthlog.android.repositories.WorkoutsRepository
import dev.healthlog.android.screens.glp1.GLP1LocalRepository
import dev.healthlog.android.screens.glp1.GLP1LocalStore
import dev.healthlog.android.services.APIClientProtocol
import dev.healthlog.android.services.AuthenticatedSessionLeaseRegistry
import dev.healthlog.android.services.DocumentUploads
import dev.healthlog.android.services.HLLog
import dev.healthlog.android.util.UserDefaults
import java.io.File
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * The part of the container that holds what is measured and written down: labs,
 * documents and imaging, visits, readings, metrics of one's own, nutrition,
 * workouts, and the journals of a GLP-1 medication. On iOS each is a field of
 * `AppContainer`; the extensions below give them those names.
 */
class BodyDataContainer internal constructor(
    api: APIClientProtocol,
    outbox: OutboxQueue,
    swr: SWRCoordinator,
    defaults: UserDefaults,
    medicationsRepo: MedicationsRepository,
    measurementsRepo: MeasurementsRepository,
    moduleGate: ModuleGate,
    undoCoordinator: UndoCoordinator,
    filesDirectory: File?,
    fileCipher: OutboxPayloadCiphering?,
    ownerIDProvider: () -> String?,
    selectedRecord: suspend () -> String?,
) {
    /** Set by the settings of AI. Until somebody agreed, no document goes to a model. */
    var documentAIConsent: DocumentAIConsentLeaseProvider = DocumentAIConsentLeaseProvider.denied
    private val consent = DocumentAIConsentLeaseProvider { documentAIConsent.currentLease() }

    /** Keeps the app going while a lab report is sent. :platform sets the one that does. */
    var labUploadGrace: LabUploadGraceProviding = NoLabUploadGrace
    private val uploadGrace = object : LabUploadGraceProviding {
        override suspend fun begin(name: String, onExpiry: () -> Unit) = labUploadGrace.begin(name, onExpiry)
    }

    // MARK: Repositories

    val labsRepo = LabsRepository(api = api, outbox = outbox, swr = swr)
    val aiRunsRepo = AIRunsRepository(api)
    val labsOCRRepo = LabsOCRRepository(api = api, consent = consent, runs = aiRunsRepo, uploadGrace = uploadGrace)
    val documentsRepo = DocumentsRepository(api = api, externalAIConsent = consent)
    val imagingRepo = ImagingRepository(api)
    val recordSettingsRepo = RecordSettingsRepository(api)
    val visitsRepo = VisitsRepository(api = api, swr = swr)
    val encountersRepo = EncountersRepository(api)
    val treatmentSeriesRepo = TreatmentSeriesRepository(api, defaults)
    val measurementReminderRepo = MeasurementReminderRepository(api)
    val customMetricsRepo = CustomMetricsRepository(api = api, outbox = outbox, swr = swr)
    val userThresholdsRepo = UserThresholdsRepository(api = api, outbox = outbox)
    val nutrientReadRepo = NutrientReadRepository(api = api, outbox = outbox)
    val energyBalanceRepo = EnergyBalanceRepository(api)
    val workoutsRepo = WorkoutsRepository(api)
    val workoutRoutesSettingRepo = WorkoutRoutesSettingRepository(api)
    val injectionSitePrefsRepo = InjectionSitePrefsRepository(api)
    val glp1LocalRepo = GLP1LocalRepository(
        store = GLP1LocalStore(file = filesDirectory?.resolve("glp1.sealed"), cipher = fileCipher),
        doseChangeServer = Glp1DoseChangeRepository(api = api, medications = medicationsRepo),
    )

    /** Files on their way into the vault, over the end of the process. */
    val documentUploads = DocumentUploads(
        repository = documentsRepo,
        directory = filesDirectory?.resolve("uploads"),
        cipher = fileCipher,
        currentOwner = ownerIDProvider,
        selectedRecord = selectedRecord,
    )

    // MARK: Stores

    val labsStore = LabsStore(repository = labsRepo, undo = undoCoordinator)
    val documentsStore = DocumentsStore(repository = documentsRepo, undo = undoCoordinator, uploads = documentUploads)
    val imagingStore = ImagingStore(imagingRepo)
    val measurementsStore = MeasurementsStore(
        repo = measurementsRepo, undoCoordinator = undoCoordinator, swr = swr, serverVersionDefaults = defaults,
    )
    val userThresholdsStore = UserThresholdsStore(userThresholdsRepo)
    val customMetricsStore = CustomMetricsStore(repository = customMetricsRepo, undo = undoCoordinator)
    val nutrientStore = NutrientStore(repository = nutrientReadRepo, moduleGate = moduleGate, enableModule = { moduleGate.setEnabled(it, enabled = true) })
    val workoutsStore = WorkoutsStore(repo = workoutsRepo)
    val injectionSitePrefsStore = InjectionSitePrefsStore(injectionSitePrefsRepo)
    val measurementRemindersStore = MeasurementRemindersStore(measurementReminderRepo, swr = swr)

    /**
     * Two more moments need this list, and their pages bring them. Another
     * record on the screen (`performSharingScopeCleanup`): [measurementsStore],
     * [labsStore], [customMetricsStore], [imagingStore] and [documentsStore],
     * then [documentUploads] takes up what waits for that record. All data
     * deleted on the server (`AppContainer+DataReset.swift`): every store, and
     * [DocumentUploads.clear], or a kept file would come back.
     */
    internal val logoutClearables: List<LogoutClearable>
        get() = listOf(
            labsStore, documentsStore, imagingStore, measurementsStore, userThresholdsStore, customMetricsStore, nutrientStore, workoutsStore,
            injectionSitePrefsStore, measurementRemindersStore,
        )

    internal fun bind(registry: AuthenticatedSessionLeaseRegistry, ownerIDProvider: () -> String?) {
        labsStore.bindAuthenticatedSessionRegistry(registry, ownerIDProvider)
        documentsStore.bindAuthenticatedSessionRegistry(registry, ownerIDProvider)
        measurementsStore.bindAuthenticatedSessionRegistry(registry, ownerIDProvider)
    }

    /** What lies on the phone. A sign-out keeps the uploads and the journals for their owner, like the unsent writes. */
    internal suspend fun wipe(reason: LogoutReason) {
        if (reason.clearsOutbox) documentUploads.clear()
        if (reason != LogoutReason.accountDeleted) return
        try {
            glp1LocalRepo.deleteAll()
        } catch (cancellation: CancellationException) {
            throw cancellation
        } catch (error: Exception) {
            HLLog.storage.error("logout GLP-1 local-repo wipe failed, data of the last account may linger: ${error.javaClass.simpleName}")
        }
    }
}

/** Says which documents were given up. See [DocumentUploads.takeGivenUp]. */
suspend fun AppContainer.noteGivenUpUploads(isInFront: Boolean) {
    val names = bodyData.documentUploads.takeGivenUp(isInFront)
    val notice = OutboxDiscardNotice(kind = DocumentUploads.discardKind, reason = OutboxDiscardNotice.Reason.serverRejected)
    withContext(Dispatchers.Main) { syncStateStore.noteDiscarded(names.map { notice }) }
}

val AppContainer.labsStore: LabsStore get() = bodyData.labsStore
val AppContainer.documentsStore: DocumentsStore get() = bodyData.documentsStore
val AppContainer.imagingStore: ImagingStore get() = bodyData.imagingStore
val AppContainer.measurementsStore: MeasurementsStore get() = bodyData.measurementsStore
val AppContainer.userThresholdsStore: UserThresholdsStore get() = bodyData.userThresholdsStore
val AppContainer.customMetricsStore: CustomMetricsStore get() = bodyData.customMetricsStore
val AppContainer.nutrientStore: NutrientStore get() = bodyData.nutrientStore
val AppContainer.workoutsStore: WorkoutsStore get() = bodyData.workoutsStore
val AppContainer.injectionSitePrefsStore: InjectionSitePrefsStore get() = bodyData.injectionSitePrefsStore
val AppContainer.measurementRemindersStore: MeasurementRemindersStore get() = bodyData.measurementRemindersStore
val AppContainer.glp1LocalRepo: GLP1LocalRepository get() = bodyData.glp1LocalRepo
