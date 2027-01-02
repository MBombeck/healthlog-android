package dev.healthlog.android.stores

import androidx.compose.runtime.MutableState
import dev.healthlog.android.TestServer
import dev.healthlog.android.World
import dev.healthlog.android.cache.SWRCache
import dev.healthlog.android.cache.SWRCoordinator
import dev.healthlog.android.context
import dev.healthlog.android.models.DashboardWidgetLayout
import dev.healthlog.android.models.IntradayVitalDTO
import dev.healthlog.android.models.WidgetOrderLookup
import dev.healthlog.android.repositories.MeasurementsRepository
import dev.healthlog.android.services.AuthenticatedSessionLeaseRegistry
import dev.healthlog.android.services.ai.CoachChatStore
import dev.healthlog.android.services.ai.CoachLaunchScope
import dev.healthlog.android.services.ai.CoachScopeSource
import dev.healthlog.android.services.ReachabilityProviding
import dev.healthlog.android.util.HLClock
import dev.healthlog.android.util.InMemoryUserDefaults
import java.io.File
import java.lang.reflect.Field
import java.lang.reflect.Modifier
import java.time.Instant
import java.time.ZoneId
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * Every field of every store of the area gets a value of somebody, then the
 * account leaves. What is not like in a new store is named. A field added later
 * is filled as well, so nobody has to remember this test.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class OverviewLogoutTest {
    @get:Rule
    val server = TestServer()

    /** What stays, with the reason. */
    private val kept = mapOf(
        "CoachCadenceSuggestionsStore.dismissedIDs" to "the answers are about the phone, as on iOS",
        "DismissedHintsStore.isFlushing" to "true only while a request runs, and the one who started it takes it back",
        "DailyBriefingStore.revalidationDelays" to "how long it waits, holds nothing of an account",
        "DashboardLayoutStore.writeGeneration" to "counts the saves; the sign-out counts as well, so a save on its way lands nowhere",
        "CoachConversationStore.turn" to "counts the turns; the sign-out counts as well, so an answer on its way lands nowhere",
        "DailyDigestStore.generation" to "counts the accounts; an answer on its way to the one before lands nowhere",
        "IntradayPulseStore.generation" to "the same",
        "IntradayVitalStore.generation" to "the same",
        "TimelineStore.values" to "the lines are a choice of this phone, as on iOS",
        "TimelineStore.hiddenLanes" to "the same",
    )

    /** A store that begins with a date begins with the same one twice. */
    @Before
    fun holdTheClock() = HLClock.hold(Instant.parse("2026-12-24T08:00:00Z"), ZoneId.of("Europe/Berlin"))

    @After
    fun releaseTheClock() = HLClock.release()

    private fun area(): OverviewArea {
        val world = World(server)
        val swr = SWRCoordinator(
            SWRCache.makeInMemory(context),
            object : ReachabilityProviding {
                override val isOnlineStream = MutableStateFlow(true)
                override suspend fun isCurrentlyOnline() = true
            },
        )
        return OverviewArea(
            api = world.api, swr = swr, outbox = world.outbox, defaults = InMemoryUserDefaults(),
            measurementsRepo = MeasurementsRepository(api = world.api, swr = swr), ownerIDProvider = { "hermetic-user" },
            authenticatedSessionRegistry = AuthenticatedSessionLeaseRegistry(), moduleGate = ModuleGate(), aiCapabilityGate = AICapabilityGate(), briefingConsent = { true }, reloadReminders = {},
            coachChatStore = CoachChatStore(file = null, cipher = null), isOwnRecord = { true },
        )
    }

    private fun stores(area: OverviewArea): List<LogoutClearable> = area.logoutClearables +
        listOf(
            area.makeIntradayVitalStore(IntradayVitalDTO.Kind.spo2), area.makeTimelineStore(), area.makeUnifiedSharingStore(),
            area.makeReportSelectionStore(), area.makeReportPracticeNameStore(),
        )

    @Test
    fun `after a logout every store is like a new one`() {
        val left = stores(area()).zip(stores(area())).flatMap { (fresh, store) ->
            val name = store.javaClass.simpleName
            val before = fields(fresh).associate { it.name to read(it, fresh) }
            val filled = fields(store).filter { fill(it, store) }
            check(filled.isNotEmpty()) { "$name has nothing to fill" }
            store.clearOnLogout()
            filled.filter { read(it, store) != before[it.name] }.map { "$name.${it.name.removeSuffix("\$delegate")}" }
        }
        assertEquals(emptyList<String>(), left.filter { it !in kept })
        assertEquals("kept, but cleared or gone", emptySet<String>(), kept.keys - left.toSet())
    }

    private fun fields(store: Any): List<Field> = store.javaClass.declaredFields
        .filter { !Modifier.isStatic(it.modifiers) && !it.isSynthetic }.onEach { it.isAccessible = true }

    private fun read(field: Field, store: Any): Any? {
        val value: Any? = field.get(store)
        if (value is MutableState<*>) return value.value
        return if (value is Map<*, *>) value.toMap() else value
    }

    /** False for what the container hands in, and for what is never written again. */
    @Suppress("UNCHECKED_CAST")
    private fun fill(field: Field, store: Any): Boolean {
        val value: Any? = field.get(store)
        if (value is MutableState<*>) {
            (value as MutableState<Any?>).value = other(value.value)
            return true
        }
        if (value is LinkedHashMap<*, *> && Modifier.isFinal(field.modifiers)) {
            (value as MutableMap<Any, Any>)["somebody"] = Job()
            return true
        }
        if (Modifier.isFinal(field.modifiers) || Function::class.java.isAssignableFrom(field.type)) return false
        field.set(store, sample(field.type, value))
        return true
    }

    /** The type behind a state is erased, so anything will do as long as nobody reads it. */
    private fun other(value: Any?): Any = when (value) {
        is Boolean -> !value
        is Int -> value + 1
        is String -> "$value of somebody"
        is List<*> -> value + "somebody"
        is Set<*> -> value + "somebody"
        is Map<*, *> -> value + ("somebody" to "something")
        else -> "somebody"
    }

    private fun sample(type: Class<*>, value: Any?): Any = when {
        type == Boolean::class.java -> !(value as Boolean)
        type == Int::class.java -> (value as Int) + 1
        type == Int::class.javaObjectType -> 1
        type == Long::class.java -> (value as Long) + 1
        type == String::class.java -> "somebody"
        type == Instant::class.java -> Instant.EPOCH
        type == File::class.java -> File("somebody")
        type == DashboardWidgetLayout::class.java -> DashboardWidgetLayout(widgets = emptyList())
        type == CoachLaunchScope::class.java -> CoachLaunchScope(CoachScopeSource.weight)
        type == WidgetOrderLookup::class.java -> WidgetOrderLookup(widgets = emptyList())
        type.isEnum -> checkNotNull(type.enumConstants).last()!!
        type.isAssignableFrom(CompletableDeferred::class.java) -> CompletableDeferred(Unit)
        List::class.java.isAssignableFrom(type) || Set::class.java.isAssignableFrom(type) || Map::class.java.isAssignableFrom(type) -> other(value ?: emptyList<Any>())
        else -> error("nothing to fill a ${type.simpleName} with")
    }
}
