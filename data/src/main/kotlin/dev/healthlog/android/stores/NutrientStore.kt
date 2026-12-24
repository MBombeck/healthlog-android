package dev.healthlog.android.stores

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import dev.healthlog.android.models.ModuleKey
import dev.healthlog.android.models.NutrientCode
import dev.healthlog.android.models.NutrientDailySeriesDTO
import dev.healthlog.android.models.NutrientOverviewDTO
import dev.healthlog.android.models.NutrientOverviewRowDTO
import dev.healthlog.android.models.NutrientPersonalTarget
import dev.healthlog.android.models.NutrientTargetsPatchDTO
import dev.healthlog.android.models.NutrientWaterWriteMode
import dev.healthlog.android.repositories.NutrientReadRepository
import dev.healthlog.android.services.HLLog
import dev.healthlog.android.util.HLClock
import dev.healthlog.android.util.HLError
import dev.healthlog.android.util.ProfileDay
import java.time.Instant
import java.time.ZoneId
import kotlinx.coroutines.CancellationException

/** What the store asks of the health store of the phone. The sync module answers; without it nothing is asked. */
interface NutrientDailySyncing {
    /** The person switched nutrition on just now, so the phone may ask them. */
    suspend fun requestNutrientAuthorizationIfNeeded()

    /** Sends the totals of the last days. */
    suspend fun triggerNutrientSync()
}

/**
 * Nutrition: the newest amount of each nutrient, the course of one, the
 * targets, and the water button. The area is off until somebody switches it
 * on, and then the page says so instead of showing an error.
 */
class NutrientStore(
    private val repository: NutrientReadRepository,
    private val moduleGate: ModuleGate? = null,
    private val dailySync: NutrientDailySyncing? = null,
    /** Switches the area on. `ModuleGate.setEnabled`, which comes with the settings. */
    private val enableModule: suspend (ModuleKey) -> Unit = {},
) : LogoutClearable {
    var rows: List<NutrientOverviewRowDTO> by mutableStateOf(emptyList())
        private set
    var windowDays by mutableIntStateOf(serverDefaultWindowDays)
        private set
    var dailyByCode: Map<NutrientCode, NutrientDailySeriesDTO> by mutableStateOf(emptyMap())
        private set

    /** By the code as the server writes it. */
    var targets: Map<String, NutrientPersonalTarget> by mutableStateOf(emptyMap())
        private set
    var savingTarget: Set<String> by mutableStateOf(emptySet())
        private set

    /** An older server keeps none, and the editor is not offered. */
    var targetsSupported by mutableStateOf(false)
        private set
    var isLoading by mutableStateOf(false)
        private set
    var loadingDaily: Set<NutrientCode> by mutableStateOf(emptySet())
        private set
    var isDisabled by mutableStateOf(false)
        private set
    var lastError: String? by mutableStateOf(null)
        private set

    /** The page has started its first sync since the app did. */
    var hasPreparedHealthKitAccess by mutableStateOf(false)
        private set
    var isPreparingHealthKitAccess by mutableStateOf(false)
        private set
    private var isReloading = false

    // @ObservationIgnored
    internal var profileTimeZone: () -> ZoneId = { ProfileDay.timeZone }
    internal var now: () -> Instant = { HLClock.now() }

    // MARK: - Derived

    val waterRow: NutrientOverviewRowDTO?
        get() = rows.firstOrNull { it.nutrient == NutrientCode.water }

    val waterLatestAmountMl: Double
        get() = waterRow?.latestAmount ?: 0.0

    /** Not known yet is no reason to say that somebody switched it off. */
    val isModuleEnabled: Boolean
        get() = moduleGate?.isEnabled(ModuleKey.nutrients) != false

    // MARK: - The health store of the phone

    /** Once per start of the app: the area may be on for the account while this phone has sent nothing yet. Asks the person nothing. */
    suspend fun prepareHealthKitAccessIfNeeded() = prepareHealthKitAccess(requestingAuthorization = false)

    private suspend fun prepareHealthKitAccess(requestingAuthorization: Boolean) {
        if (!isModuleEnabled || hasPreparedHealthKitAccess) return
        // Before the first wait, so a second call in the same moment does nothing.
        hasPreparedHealthKitAccess = true
        isPreparingHealthKitAccess = true
        try {
            if (requestingAuthorization) {
                try {
                    dailySync?.requestNutrientAuthorizationIfNeeded()
                } catch (cancellation: CancellationException) {
                    throw cancellation
                } catch (error: Exception) {
                    // The sync then simply finds nothing.
                    HLLog.healthKit.error("nutrient HK auth failed: ${error.javaClass.simpleName}")
                }
            }
            dailySync?.triggerNutrientSync()
            load(days = windowDays)
        } finally {
            isPreparingHealthKitAccess = false
        }
    }

    /** The one button of the page that says the area is off. Whoever taps it may be asked by the phone. */
    suspend fun enableModuleAndPrepare() {
        if (moduleGate == null) return
        enableModule(ModuleKey.nutrients)
        if (!isModuleEnabled) return
        isDisabled = false
        hasPreparedHealthKitAccess = false
        prepareHealthKitAccess(requestingAuthorization = true)
        load(days = windowDays)
    }

    // MARK: - Reads

    suspend fun load(days: Int = overviewWindowDays) {
        if (isReloading) return
        isReloading = true
        isLoading = true
        try {
            val overview = readOverview(days)
            rows = overview.nutrients
            // The window it really used.
            windowDays = overview.windowDays
            isDisabled = false
            lastError = null
        } catch (cancellation: CancellationException) {
            throw cancellation
        } catch (error: Exception) {
            handle(error)
        } finally {
            isLoading = false
            isReloading = false
        }
    }

    /** A server that refuses the wide window is asked once more for its own. */
    private suspend fun readOverview(days: Int): NutrientOverviewDTO = try {
        repository.overview(days = days)
    } catch (error: HLError) {
        if (!isWindowRejection(error) || days == serverDefaultWindowDays) throw error
        HLLog.api.notice("nutrients: window $days d refused, re-reading at the server default")
        repository.overview(days = serverDefaultWindowDays)
    }

    /** A code nobody knows is never asked for: the server would refuse it. */
    suspend fun loadDaily(code: NutrientCode, days: Int = 30) {
        if (code == NutrientCode.unknown) return
        loadingDaily = loadingDaily + code
        try {
            val series = repository.dailySeries(nutrient = code, days = days)
            dailyByCode = dailyByCode + (code to series)
            isDisabled = false
        } catch (cancellation: CancellationException) {
            throw cancellation
        } catch (error: Exception) {
            handle(error)
        } finally {
            loadingDaily = loadingDaily - code
        }
    }

    // MARK: - Personal targets

    fun personalTarget(`for`: NutrientCode): NutrientPersonalTarget? = targets[`for`.rawValue] ?: dailyByCode[`for`]?.personalTarget

    /** A failure leaves what is known. */
    suspend fun loadTargets() {
        try {
            targets = repository.targets().targets
            targetsSupported = true
        } catch (cancellation: CancellationException) {
            throw cancellation
        } catch (error: Exception) {
            if (NutrientReadRepository.isNutrientsDisabled(error)) isDisabled = true
        }
    }

    /** Null takes it away. False leaves the editor open, with [lastError]. */
    suspend fun setTarget(target: NutrientPersonalTarget?, `for`: NutrientCode): Boolean {
        if (`for` == NutrientCode.unknown) return false
        val key = `for`.rawValue
        savingTarget = savingTarget + key
        return try {
            val merged = repository.updateTargets(NutrientTargetsPatchDTO(targets = mapOf(key to target)))
            targets = merged.targets
            dailyByCode[`for`]?.let { series -> dailyByCode = dailyByCode + (`for` to series.withPersonalTarget(merged.targets[key])) }
            lastError = null
            true
        } catch (cancellation: CancellationException) {
            throw cancellation
        } catch (error: Exception) {
            if (NutrientReadRepository.isNutrientsDisabled(error)) isDisabled = true else applyError(error)
            false
        } finally {
            savingTarget = savingTarget - key
        }
    }

    // MARK: - Water quick-add

    /** Counted at once. One that waits stays counted, one that is refused is taken off again. */
    suspend fun addWater(amountMl: Double) {
        if (amountMl <= 0) return
        applyWaterDelta(amountMl)
        try {
            repository.quickAddWater(amountMl = amountMl, mode = NutrientWaterWriteMode.add)
            load(days = windowDays)
        } catch (cancellation: CancellationException) {
            throw cancellation
        } catch (error: Exception) {
            when {
                NutrientReadRepository.isNutrientsDisabled(error) -> {
                    applyWaterDelta(-amountMl)
                    isDisabled = true
                }
                error is HLError && error.shouldPersistToOutbox -> lastError = null
                else -> {
                    applyWaterDelta(-amountMl)
                    applyError(error)
                }
            }
        }
    }

    // MARK: - Private

    /** The split by source no longer fits the new total, so it waits for the next read. */
    private fun applyWaterDelta(deltaMl: Double) {
        val existing = waterRow
        if (existing != null) {
            val next = NutrientOverviewRowDTO(
                nutrient = NutrientCode.water, unit = existing.unit, latestDay = existing.latestDay,
                latestAmount = maxOf(0.0, existing.latestAmount + deltaMl), daysWithData = existing.daysWithData, upperLimit = existing.upperLimit,
            )
            rows = rows.map { if (it === existing) next else it }
        } else if (deltaMl > 0) {
            rows = rows + NutrientOverviewRowDTO(nutrient = NutrientCode.water, unit = "ml", latestDay = todayKey(), latestAmount = deltaMl, daysWithData = 1)
        }
    }

    private fun handle(error: Exception) {
        if (NutrientReadRepository.isNutrientsDisabled(error)) {
            isDisabled = true
            lastError = null
        } else {
            applyError(error)
        }
    }

    private fun applyError(error: Exception) {
        HLLog.ui.error("Nutrients request failed: ${(error as? HLError)?.logLabel ?: error.javaClass.simpleName}")
        lastError = HLError.userFacingText(error)
    }

    /** In the zone of the account, where the server files it. */
    internal fun todayKey(): String = ProfileDay.key(now(), profileTimeZone())

    // MARK: - Logout

    override fun clearOnLogout() {
        rows = emptyList()
        dailyByCode = emptyMap()
        targets = emptyMap()
        savingTarget = emptySet()
        targetsSupported = false
        loadingDaily = emptySet()
        windowDays = serverDefaultWindowDays
        isLoading = false
        isReloading = false
        isDisabled = false
        lastError = null
        // The next account has days of its own to send.
        hasPreparedHealthKitAccess = false
        isPreparingHealthKitAccess = false
    }

    companion object {
        val waterQuickAddAmountsMl: List<Double> = listOf(200.0, 300.0, 500.0)

        /** A nutrient without data in the window is missing from the answer, so it is asked for as widely as on the web. */
        const val overviewWindowDays = 90
        const val serverDefaultWindowDays = 14

        /** The server refuses the question. Not that it fails, and not that the area is off. */
        internal fun isWindowRejection(error: HLError): Boolean = error is HLError.Server && (error.status == 400 || error.status == 422)
    }
}

// inlined: healthKit: `dailySync`, one interface for both
