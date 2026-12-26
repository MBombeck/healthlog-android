package dev.healthlog.android.stores

import androidx.compose.runtime.MutableState
import dev.healthlog.android.TestServer
import dev.healthlog.android.World
import dev.healthlog.android.repositories.CustomMetricsRepository
import dev.healthlog.android.repositories.DocumentsRepository
import dev.healthlog.android.repositories.ImagingRepository
import dev.healthlog.android.repositories.InjectionSitePrefsRepository
import dev.healthlog.android.repositories.LabsRepository
import dev.healthlog.android.repositories.MeasurementReminderRepository
import dev.healthlog.android.repositories.MeasurementsRepository
import dev.healthlog.android.repositories.NutrientReadRepository
import dev.healthlog.android.repositories.UserThresholdsRepository
import dev.healthlog.android.repositories.WorkoutsRepository
import dev.healthlog.android.screens.glp1.GLP1LocalRepository
import dev.healthlog.android.screens.glp1.GLP1LocalStore
import dev.healthlog.android.screens.glp1.InjectionSiteStore
import dev.healthlog.android.screens.glp1.PenInventoryStore
import dev.healthlog.android.screens.glp1.SideEffectsLogbookStore
import dev.healthlog.android.screens.glp1.TitrationLadderStore
import dev.healthlog.android.testing.guards.assertClearsEverything
import java.lang.reflect.Modifier
import java.time.Instant
import kotlinx.coroutines.Job
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * The stores of labs, documents, readings, nutrition, workouts and the
 * journals. Every field is filled by reflection, whatever it is called, so one
 * that is added later is checked without a change here.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class BodyDataLogoutTest {
    @get:Rule
    val server = TestServer()

    private val world by lazy { World(server) }
    private val journals by lazy { GLP1LocalRepository(GLP1LocalStore(file = null, cipher = null)) }

    private val session = "belongs to the container, or begins anew with the sign-out"
    private val counter = "only counts, the clear itself moves it"
    private val wiring = "set once by the container, holds nothing of an account"
    private val lease = mapOf(
        "authenticatedSessionRegistry" to session,
        "authenticatedSessionOwnerProvider" to session,
        "ownsAuthenticatedSessionRegistry" to session,
    )

    private fun <Store : LogoutClearable> check(kept: Map<String, String> = emptyMap(), create: () -> Store) =
        assertClearsEverything(create = create, fill = { fill(it, except = kept.keys) }, clear = { it.clearOnLogout() }, kept = kept)

    /** The type of a value does not matter here: the store only has to let go of it. */
    private fun fill(store: Any, except: Set<String>) {
        for (field in store.javaClass.declaredFields) {
            if (Modifier.isStatic(field.modifiers) || field.isSynthetic || field.name.removeSuffix("\$delegate") in except) continue
            field.isAccessible = true
            val value = field.get(store)
            @Suppress("UNCHECKED_CAST")
            when {
                value is MutableState<*> -> (value as MutableState<Any?>).value = other(value.value)
                value is MutableCollection<*> && Modifier.isFinal(field.modifiers) -> (value as MutableCollection<Any?>).add("filled")
                Modifier.isFinal(field.modifiers) -> Unit
                field.type == Job::class.java -> field.set(store, Job())
                field.type == Instant::class.java -> field.set(store, Instant.EPOCH)
                else -> field.set(store, other(value))
            }
        }
    }

    private fun other(value: Any?): Any = when (value) {
        is Boolean -> !value
        is Int -> value + 7
        is Long -> value + 7
        is List<*> -> listOf("filled")
        is Set<*> -> setOf("filled")
        is Map<*, *> -> mapOf("filled" to "filled")
        is Enum<*> -> checkNotNull(value.javaClass.enumConstants).first { it != value }
        else -> "filled"
    }

    @Test
    fun labsStore() = check(lease + mapOf("markerMemo" to "an empty one is built anew", "thresholdNudge" to wiring)) { LabsStore(LabsRepository(world.api, world.outbox)) }

    @Test
    fun documentsStore() =
        check(lease + mapOf("queryGeneration" to counter, "queryEpoch" to counter, "pageGeneration" to counter, "factsRevision" to counter)) { DocumentsStore(DocumentsRepository(world.api)) }

    @Test
    fun documentsTrashStore() = check(mapOf("generation" to counter)) { DocumentsTrashStore(DocumentsStore(DocumentsRepository(world.api))) }

    @Test
    fun documentChatStore() = check { DocumentChatStore(DocumentsRepository(world.api), documentId = "doc-1") }

    @Test
    fun imagingStore() = check(mapOf("generation" to counter)) { ImagingStore(ImagingRepository(world.api)) }

    @Test
    fun measurementsStore() = check(
        lease + mapOf(
            "mutationGeneration" to counter, "onRecentDidChange" to wiring, "onCaptured" to wiring, "onAvailabilityDidChange" to wiring,
            "showsSeriesBacked" to wiring,
        ),
    ) { MeasurementsStore(MeasurementsRepository(world.api, outbox = world.outbox)) }

    @Test
    fun userThresholdsStore() = check { UserThresholdsStore(UserThresholdsRepository(world.api, world.outbox)) }

    @Test
    fun customMetricsStore() = check(kept = mapOf("onNamesDidChange" to wiring, "accountGeneration" to counter, "reloading" to "the read under way, let go with the sign-out")) { CustomMetricsStore(CustomMetricsRepository(world.api, world.outbox)) }

    @Test
    fun nutrientStore() =
        check(mapOf("profileTimeZone" to wiring, "now" to wiring)) { NutrientStore(NutrientReadRepository(world.api, world.outbox)) }

    @Test
    fun workoutsStore() = check(mapOf("generation" to counter, "detailGeneration" to counter, "summaryGeneration" to counter)) {
        WorkoutsStore(WorkoutsRepository(world.api))
    }

    @Test
    fun injectionSitePrefsStore() = check { InjectionSitePrefsStore(InjectionSitePrefsRepository(world.api)) }

    @Test
    fun measurementRemindersStore() = check { MeasurementRemindersStore(MeasurementReminderRepository(world.api)) }

    @Test
    fun injectionSiteStore() = check { InjectionSiteStore("med-1", journals) }

    @Test
    fun penInventoryStore() = check { PenInventoryStore("med-1", journals) }

    @Test
    fun sideEffectsLogbookStore() = check { SideEffectsLogbookStore("med-1", journals) }

    @Test
    fun titrationLadderStore() = check { TitrationLadderStore("med-1", catalogDrug = null, repo = journals) }
}
