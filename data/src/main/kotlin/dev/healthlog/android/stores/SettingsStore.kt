package dev.healthlog.android.stores

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import dev.healthlog.android.cache.CacheKey
import dev.healthlog.android.cache.SWRCoordinator
import dev.healthlog.android.cache.SWRState
import dev.healthlog.android.designsystem.HLTimeFormat
import dev.healthlog.android.models.BloodPressureUnit
import dev.healthlog.android.models.GlucoseUnit
import dev.healthlog.android.models.HLUnitPreference
import dev.healthlog.android.models.UnitPreferences
import dev.healthlog.android.models.UserProfile
import dev.healthlog.android.models.WeightUnit
import dev.healthlog.android.repositories.SettingsRepository
import dev.healthlog.android.services.AuthenticatedSessionLease
import dev.healthlog.android.services.AuthenticatedSessionLeaseRegistry
import dev.healthlog.android.util.HLClock
import dev.healthlog.android.util.HLError
import dev.healthlog.android.util.StoreEffectDiagnostics
import dev.healthlog.android.util.UserDefaults
import dev.healthlog.android.util.fromRawValue
import dev.healthlog.android.util.trimmingWhitespacesAndNewlines
import dev.healthlog.android.util.tryOrNull
import java.time.ZoneId
import kotlinx.coroutines.flow.takeWhile

/** Profile, units and time zone of the account. The settings pages bring the rest of it. */
class SettingsStore(
    private val repo: SettingsRepository,
    private val defaults: UserDefaults,
    private val swr: SWRCoordinator,
    private val authenticatedSessionRegistry: AuthenticatedSessionLeaseRegistry,
    private val userIDProvider: () -> String?,
) : LogoutClearable {
    var profile: UserProfile? by mutableStateOf(null)
        private set

    /** Told of every change of the day zone. */
    var onProfileTimeZoneChange: ((ZoneId) -> Unit)? = null
    private var accountTimeZoneIdentifier: String? = null
    var isLoading by mutableStateOf(false)
        private set
    var error: HLError? by mutableStateOf(null)
        private set
    var isShowingStaleCache by mutableStateOf(false)
        private set
    var unitPreference by mutableStateOf(HLUnitPreference.current(defaults))
        private set
    var glucoseUnit by mutableStateOf(GlucoseUnit.entries.fromRawValue(defaults.string(forKey = Keys.glucoseUnit)) ?: GlucoseUnit.mgdL)
        private set

    /** Weight and pressure are a choice of the device; the pages for it come with the settings. */
    val unitPreferences: UnitPreferences
        get() = UnitPreferences(
            weight = WeightUnit.entries.fromRawValue(defaults.string(forKey = Keys.weightUnit)) ?: unitPreference.defaultWeightUnit,
            bloodPressure = BloodPressureUnit.entries.fromRawValue(defaults.string(forKey = Keys.bpUnit)) ?: BloodPressureUnit.mmHg,
            glucose = glucoseUnit,
            system = unitPreference,
        )

    /** The zone the server cuts the days in. */
    val resolvedProfileTimeZone: ZoneId
        get() = listOf(accountTimeZoneIdentifier, profile?.timezone).firstNotNullOfOrNull(::zone) ?: HLClock.zone()

    private fun zone(identifier: String?): ZoneId? = identifier?.let { tryOrNull { ZoneId.of(it) } }

    private fun captureAuthenticatedSessionLease(): AuthenticatedSessionLease? =
        userIDProvider()?.trimmingWhitespacesAndNewlines()?.ifEmpty { null }?.let { authenticatedSessionRegistry.capture(ownerID = it) }

    suspend fun load() {
        val sessionLease = captureAuthenticatedSessionLease()
        if (sessionLease == null) {
            StoreEffectDiagnostics.recordRefusal(StoreEffectDiagnostics.Refusal.leaseUnavailable, StoreEffectDiagnostics.Store.settings)
            return
        }
        try {
            swr.observe<UserProfile>(CacheKey.UserProfile) { repo.profile().also { sessionLease.requireCurrent() } }
                .takeWhile { sessionLease.isCurrent() }
                .collect { state ->
                    when (state) {
                        is SWRState.Empty -> {
                            isLoading = true
                            error = null
                        }
                        is SWRState.Cached -> adopt(state.value, isStale = true, sessionLease)
                        is SWRState.Fresh -> {
                            error = null
                            adopt(state.value, isStale = false, sessionLease)
                        }
                        is SWRState.Failed -> {
                            state.lastKnown?.let { adopt(it, isStale = true, sessionLease) }
                            if (sessionLease.isCurrent()) error = state.error
                        }
                    }
                }
        } finally {
            if (sessionLease.ownsRegistryGeneration) isLoading = false
        }
    }

    private suspend fun adopt(value: UserProfile, isStale: Boolean, sessionLease: AuthenticatedSessionLease) {
        profile = value
        isShowingStaleCache = isStale
        isLoading = false
        val timeFormat = HLTimeFormat.entries.fromRawValue(value.timeFormat) ?: HLTimeFormat.auto
        defaults.set(timeFormat.rawValue, forKey = HLTimeFormat.defaultsKey)
        onProfileTimeZoneChange?.invoke(resolvedProfileTimeZone)
        hydrateAuthMeExtras(sessionLease)
    }

    /** What the profile does not say. A failure leaves everything as it is. */
    private suspend fun hydrateAuthMeExtras(sessionLease: AuthenticatedSessionLease) {
        val prefs = tryOrNull { repo.authMeServerPrefs() } ?: return
        if (!sessionLease.isCurrent()) return
        HLUnitPreference.entries.fromRawValue(prefs.unitPreference)?.let {
            unitPreference = it
            defaults.set(it.rawValue, forKey = HLUnitPreference.defaultsKey)
        }
        if (prefs.glucoseUnitPresent) {
            glucoseUnit = GlucoseUnit.resolvedServerValue(prefs.glucoseUnit)
            defaults.set(glucoseUnit.rawValue, forKey = Keys.glucoseUnit)
        }
        if (zone(prefs.timezone) != null && prefs.timezone != accountTimeZoneIdentifier) {
            accountTimeZoneIdentifier = prefs.timezone
            onProfileTimeZoneChange?.invoke(resolvedProfileTimeZone)
        }
    }

    override fun clearOnLogout() {
        profile = null
        error = null
        isLoading = false
        isShowingStaleCache = false
        unitPreference = HLUnitPreference.metric
        defaults.removeObject(forKey = HLUnitPreference.defaultsKey)
        glucoseUnit = GlucoseUnit.mgdL
        defaults.removeObject(forKey = Keys.glucoseUnit)
        defaults.removeObject(forKey = HLTimeFormat.defaultsKey)
        accountTimeZoneIdentifier = null
        onProfileTimeZoneChange?.invoke(resolvedProfileTimeZone)
    }

    private object Keys {
        const val weightUnit = "hl.settings.weightUnit"
        const val bpUnit = "hl.settings.bpUnit"
        const val glucoseUnit = "hl.settings.glucoseUnit"
    }
}

// omitted: AppearanceMode, ComplianceHeatmapWeeks, DashboardLayout, appearance, authenticatedEffectIsCurrent: the settings pages, with their package
// omitted: biometric, biometricLockEnabled, cards, coachHeroDismissed, colorScheme, complianceHeatmapWeeks: the settings pages, with their package
// omitted: cycleRepo, cycleTrackingOptIn, cycleTrackingServerEnabled, dark, darkDefaultReasserted, dashLayout: the settings pages, with their package
// omitted: dashboardLayout, dateFormat, eight, four, hkConfig, id, insuranceCountryOffered, label, light: the settings pages, with their package
// omitted: onAccountUnitsChange, onGlucoseUnitChange, onMedicationReminderServerDelivery: the settings pages, with their package
// omitted: onMoodReminderEnabledChanged, rejectedProfileFields, setDateFormat, setTimeFormat, toggle, twelve: the settings pages, with their package
// omitted: twentySix, updateMoodReminderEnabled, updateProfile, weightUnitOverride: the settings pages, with their package
