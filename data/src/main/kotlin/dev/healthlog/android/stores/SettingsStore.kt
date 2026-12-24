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
import dev.healthlog.android.util.AppLanguage
import dev.healthlog.android.util.HLClock
import dev.healthlog.android.util.HLError
import dev.healthlog.android.util.HLWeekStart
import dev.healthlog.android.util.RawRepresentable
import dev.healthlog.android.util.StoreEffectDiagnostics
import dev.healthlog.android.util.UserDefaults
import dev.healthlog.android.util.fromRawValue
import dev.healthlog.android.util.trimmingWhitespacesAndNewlines
import dev.healthlog.android.util.tryOrNull
import java.time.ZoneId
import kotlinx.coroutines.CancellationException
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

    /** Light, dark, or as the phone has it. Dark until someone chooses, whatever the phone says. The page to choose comes with the settings package. */
    var appearance by mutableStateOf(AppearanceMode.entries.fromRawValue(defaults.string(forKey = Keys.appearance)) ?: AppearanceMode.dark)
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
                            backfillAccountLanguageIfNeeded(sessionLease)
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
        mirrorTimeFormatPreference(value)
        mirrorDateFormatPreference(value)
        onProfileTimeZoneChange?.invoke(resolvedProfileTimeZone)
        hydrateAuthMeExtras(sessionLease)
    }

    private fun mirrorTimeFormatPreference(profile: UserProfile) {
        val timeFormat = HLTimeFormat.entries.fromRawValue(profile.timeFormat) ?: HLTimeFormat.auto
        defaults.set(timeFormat.rawValue, forKey = HLTimeFormat.defaultsKey)
    }

    /** Read by `HLDateFormat.current` wherever a date is written. A value nobody knows reads as "by language" there. */
    private fun mirrorDateFormatPreference(profile: UserProfile) =
        defaults.set(profile.dateFormat ?: dateFormatAuto, forKey = dateFormatDefaultsKey)

    /**
     * From `SettingsStore+ServerPrefs.swift`: an account that never picked a
     * language gets this device's, once, because the server words some texts
     * itself. A stored language is never replaced, a language the app does not
     * ship is no choice, and only a profile fresh from the server counts. An
     * answer that will not change settles it; without one the next load tries again.
     */
    private suspend fun backfillAccountLanguageIfNeeded(sessionLease: AuthenticatedSessionLease) {
        if (!sessionLease.isCurrent() || profile?.locale?.isEmpty() == false || profile == null) return
        val deviceChoice = AppLanguage.deviceChoice ?: return
        if (defaults.bool(forKey = accountLanguageBackfillSettledKey)) return
        try {
            val inForce = repo.setAccountLanguage(deviceChoice.serverCode)
            sessionLease.requireCurrent()
            defaults.set(true, forKey = accountLanguageBackfillSettledKey)
            // Another answer can have brought a profile with a language meanwhile; it keeps it.
            profile?.takeIf { it.locale.isNullOrEmpty() }?.let { profile = it.replacingLocale(inForce) }
        } catch (cancellation: CancellationException) {
            throw cancellation
        } catch (failure: Exception) {
            if (!sessionLease.isCurrent()) return
            if ((failure as? HLError.Server)?.status in 400..499) defaults.set(true, forKey = accountLanguageBackfillSettledKey)
        }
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
        HLWeekStart.record(weekStart = prefs.weekStart, weekStartDay = prefs.weekStartDay, defaults = defaults)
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
        defaults.removeObject(forKey = dateFormatDefaultsKey)
        defaults.removeObject(forKey = accountLanguageBackfillSettledKey)
        accountTimeZoneIdentifier = null
        onProfileTimeZoneChange?.invoke(resolvedProfileTimeZone)
        HLWeekStart.forget(defaults = defaults)
    }

    private object Keys {
        const val weightUnit = "hl.settings.weightUnit"
        const val bpUnit = "hl.settings.bpUnit"
        const val glucoseUnit = "hl.settings.glucoseUnit"
        const val appearance = "hl.settings.appearance"
    }

    companion object {
        const val accountLanguageBackfillSettledKey = "hl.settings.accountLanguage.backfillSettled.v1"

        /** `HLDateFormat.defaultsKey` and its first value. The enum is in `:designsystem`, which this module does not see. */
        const val dateFormatDefaultsKey = "hl.settings.dateFormat"
        const val dateFormatAuto = "AUTO"
    }
}

enum class AppearanceMode(override val rawValue: String) : RawRepresentable {
    dark("dark"),
    light("light"),
    system("system"),
}

// omitted: ComplianceHeatmapWeeks, DashboardLayout, authenticatedEffectIsCurrent: the settings pages, with their package
// omitted: biometric, biometricLockEnabled, cards, coachHeroDismissed, colorScheme, complianceHeatmapWeeks: the settings pages, with their package
// omitted: cycleRepo, cycleTrackingOptIn, cycleTrackingServerEnabled, darkDefaultReasserted, dashLayout: the settings pages, with their package
// omitted: dashboardLayout, dateFormat, eight, four, hkConfig, id, insuranceCountryOffered, label: the settings pages, with their package
// omitted: onAccountUnitsChange, onGlucoseUnitChange, onMedicationReminderServerDelivery: the settings pages, with their package
// omitted: onMoodReminderEnabledChanged, rejectedProfileFields, setDateFormat, setTimeFormat, toggle, twelve: the settings pages, with their package
// omitted: twentySix, updateMoodReminderEnabled, updateProfile, weightUnitOverride: the settings pages, with their package
