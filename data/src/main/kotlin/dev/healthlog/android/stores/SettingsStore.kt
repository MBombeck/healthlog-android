package dev.healthlog.android.stores

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import dev.healthlog.android.cache.CacheKey
import dev.healthlog.android.cache.SWRCoordinator
import dev.healthlog.android.cache.SWRState
import dev.healthlog.android.designsystem.HLTimeFormat
import dev.healthlog.android.models.AccountTimeZonePrompt
import dev.healthlog.android.models.BloodPressureUnit
import dev.healthlog.android.models.GlucoseUnit
import dev.healthlog.android.models.HLUnitPreference
import dev.healthlog.android.models.ProfilePatch
import dev.healthlog.android.models.ProfileRejectedField
import dev.healthlog.android.models.ProfileWriteRefusal
import dev.healthlog.android.models.ServerFeatureKey
import dev.healthlog.android.models.ServerFeatureKeys
import dev.healthlog.android.models.UnitPreferences
import dev.healthlog.android.models.UserProfile
import dev.healthlog.android.models.WeightUnit
import dev.healthlog.android.models.records.RecordPatchField
import dev.healthlog.android.repositories.SettingsRepository
import dev.healthlog.android.services.AuthenticatedSessionLease
import dev.healthlog.android.services.AuthenticatedSessionLeaseRegistry
import dev.healthlog.android.util.AppLanguage
import dev.healthlog.android.util.HLClock
import dev.healthlog.android.util.HLError
import dev.healthlog.android.util.HLWeekStart
import dev.healthlog.android.util.ProfileTimeZoneBox
import dev.healthlog.android.util.RawRepresentable
import dev.healthlog.android.util.StoreEffectDiagnostics
import dev.healthlog.android.util.UserDefaults
import dev.healthlog.android.util.fromRawValue
import dev.healthlog.android.util.trimmingWhitespacesAndNewlines
import dev.healthlog.android.util.tryOrNull
import java.time.ZoneId
import kotlin.properties.ReadWriteProperty
import kotlin.reflect.KProperty
import kotlin.time.Duration.Companion.seconds
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.takeWhile
import kotlinx.coroutines.withTimeoutOrNull

/** Profile, units and time zone of the account, and what this device keeps for itself: light or dark, the lock, the span of the heatmap. */
class SettingsStore(
    internal val repo: SettingsRepository,
    internal val defaults: UserDefaults,
    private val swr: SWRCoordinator,
    private val authenticatedSessionRegistry: AuthenticatedSessionLeaseRegistry,
    private val userIDProvider: () -> String?,
    /** Whether the lock is on when the app starts for the first time. iOS says yes; an app on a phone without a screen lock could then never be opened. */
    lockByDefault: Boolean = true,
) : LogoutClearable {
    var profile: UserProfile? by mutableStateOf(null)
        internal set

    /** Told of every change of the day zone. */
    var onProfileTimeZoneChange: ((ZoneId) -> Unit)? = null
    var accountTimeZoneIdentifier: String? by mutableStateOf(null)
        internal set
    var isLoading by mutableStateOf(false)
        private set
    var error: HLError? by mutableStateOf(null)
        internal set

    /** What the last change of the profile left behind: each refused field with its rule. */
    var rejectedProfileFields by mutableStateOf(emptyList<ProfileRejectedField>())
        private set
    var isShowingStaleCache by mutableStateOf(false)
        private set
    var unitPreference by mutableStateOf(HLUnitPreference.current(defaults))
        private set

    /** A choice of this device, stored at once. */
    private fun <T> stored(key: String, initial: T, raw: (T) -> Any = { it as Any }) = object : ReadWriteProperty<Any?, T> {
        private var value by mutableStateOf(initial)

        override fun getValue(thisRef: Any?, property: KProperty<*>): T = value
        override fun setValue(thisRef: Any?, property: KProperty<*>, value: T) {
            this.value = value
            defaults.set(raw(value), forKey = key)
        }
    }

    /** Light, dark, or as the phone has it. Dark until someone chooses, whatever the phone says. */
    var appearance: AppearanceMode by stored(Keys.appearance, AppearanceMode.entries.fromRawValue(defaults.string(forKey = Keys.appearance)) ?: AppearanceMode.dark) { it.rawValue }

    /** Asks for the finger, the face or the code of the phone before the app opens. */
    var biometricLockEnabled: Boolean by stored(Keys.biometric, initialLock(lockByDefault))

    /**
     * Decided at the first start and written down at once, as on iOS. A screen
     * lock that somebody takes off the phone later must not open the records:
     * the app stays locked and says why.
     */
    private fun initialLock(lockByDefault: Boolean): Boolean {
        if (!defaults.contains(Keys.biometric)) defaults.set(lockByDefault, forKey = Keys.biometric)
        return defaults.bool(forKey = Keys.biometric)
    }

    /** How many weeks the map of the doses goes back. */
    var complianceHeatmapWeeks: ComplianceHeatmapWeeks by stored(
        Keys.complianceHeatmapWeeks, ComplianceHeatmapWeeks.entries.firstOrNull { it.rawValue == defaults.integer(forKey = Keys.complianceHeatmapWeeks) } ?: ComplianceHeatmapWeeks.twelve,
    ) { it.rawValue }
    var glucoseUnit by mutableStateOf(GlucoseUnit.entries.fromRawValue(defaults.string(forKey = Keys.glucoseUnit)) ?: GlucoseUnit.mgdL)
        private set
    private var weightUnitOverride: WeightUnit? by mutableStateOf(WeightUnit.entries.fromRawValue(defaults.string(forKey = Keys.weightUnit)))

    /** Follows the system of the account until someone picks one here. A choice of this device. */
    var weightUnit: WeightUnit
        get() = weightUnitOverride ?: unitPreference.defaultWeightUnit
        set(value) {
            weightUnitOverride = value
            defaults.set(value.rawValue, forKey = Keys.weightUnit)
        }

    /** A choice of this device. */
    var bloodPressureUnit: BloodPressureUnit by stored(Keys.bpUnit, BloodPressureUnit.entries.fromRawValue(defaults.string(forKey = Keys.bpUnit)) ?: BloodPressureUnit.mmHg) { it.rawValue }

    val unitPreferences: UnitPreferences
        get() = UnitPreferences(
            weight = weightUnit,
            bloodPressure = bloodPressureUnit,
            glucose = glucoseUnit,
            system = unitPreference,
        )

    /** The zone the server cuts the days in. */
    val resolvedProfileTimeZone: ZoneId
        get() = listOf(accountTimeZoneIdentifier, profile?.timezone).firstNotNullOfOrNull(::zone) ?: HLClock.deviceZone()

    internal fun zone(identifier: String?): ZoneId? = identifier?.let { tryOrNull { ZoneId.of(it) } }

    internal fun captureAuthenticatedSessionLease(): AuthenticatedSessionLease? =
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
                            if (state.error.deniesData && sessionLease.isCurrent()) profile = null
                            isShowingStaleCache = profile != null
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

    private fun adoptProfile(value: UserProfile?) {
        profile = value
        value?.let(::mirrorTimeFormatPreference)
        value?.let(::mirrorDateFormatPreference)
        onProfileTimeZoneChange?.invoke(resolvedProfileTimeZone)
    }

    /**
     * Sends what changed. `true` only when all of it was taken; the fields the
     * server refused stand in [rejectedProfileFields] with their reasons.
     */
    suspend fun updateProfile(patch: ProfilePatch): Boolean {
        val sessionLease = captureAuthenticatedSessionLease() ?: return false
        if (patch.isEmpty) return true
        error = null
        rejectedProfileFields = emptyList()
        try {
            val result = repo.patchProfile(patch)
            sessionLease.requireCurrent()
            val reread = insuranceReread(after = patch)
            sessionLease.requireCurrent()
            val merged = result.merged(onto = profile, patch = patch)
            val updated = reread?.let { merged.replacingInsurance(from = it) } ?: merged
            adoptProfile(updated)
            rejectedProfileFields = result.rejectedFields
            swr.writeThrough(CacheKey.UserProfile, value = updated)
            return sessionLease.isCurrent() && !result.isPartial
        } catch (cancellation: CancellationException) {
            throw cancellation
        } catch (refusal: ProfileWriteRefusal) {
            if (sessionLease.isCurrent()) rejectedProfileFields = refusal.fields
        } catch (failure: Exception) {
            if (sessionLease.isCurrent()) error = failure.asHLError()
        }
        return false
    }

    /** The answer to a change leaves the number out. The form of its country comes with the profile. */
    private suspend fun insuranceReread(after: ProfilePatch): UserProfile? {
        if (!after.touchesInsuranceNumber || !ServerFeatureKeys.isOpen(ServerFeatureKey.profileInsuranceNumberCountry)) return null
        return tryOrNull { repo.profile() }
    }

    val timeFormat: HLTimeFormat
        get() = HLTimeFormat.entries.fromRawValue(profile?.timeFormat) ?: HLTimeFormat.auto

    /** Applies at once and goes back when the server refuses. */
    suspend fun setTimeFormat(format: HLTimeFormat): Boolean =
        timeFormat == format || changeProfile({ it.replacingTimeFormat(format.rawValue) }, ProfilePatch(timeFormat = RecordPatchField.Set(format.rawValue)))

    /** [format] is the raw value of `HLDateFormat`, which this module does not see. */
    suspend fun setDateFormat(format: String): Boolean =
        profile?.let { it.dateFormatExact ?: it.dateFormat } == format || changeProfile({ it.replacingDateFormat(format) }, ProfilePatch(dateFormat = RecordPatchField.Set(format)))

    /** The evening question about the mood. The reminders of this phone hear of it with every change of [profile]. */
    suspend fun updateMoodReminderEnabled(enabled: Boolean): Boolean =
        profile?.moodReminderEnabled == enabled || changeProfile({ it.copy(moodReminderEnabled = enabled) }, ProfilePatch(moodReminderEnabled = enabled))

    private suspend fun changeProfile(optimistic: (UserProfile) -> UserProfile, patch: ProfilePatch): Boolean {
        val sessionLease = captureAuthenticatedSessionLease() ?: return false
        val previous = profile
        previous?.let { adoptProfile(optimistic(it)) }
        val ok = updateProfile(patch)
        if (!sessionLease.isCurrent()) return false
        if (!ok) adoptProfile(previous)
        return ok
    }

    private fun mirrorTimeFormatPreference(profile: UserProfile) {
        val timeFormat = HLTimeFormat.entries.fromRawValue(profile.timeFormat) ?: HLTimeFormat.auto
        defaults.set(timeFormat.rawValue, forKey = HLTimeFormat.defaultsKey)
    }

    /** Read by `HLDateFormat.current` wherever a date is written. A value nobody knows reads as "by language" there. */
    private fun mirrorDateFormatPreference(profile: UserProfile) =
        defaults.set(profile.shownDateFormat ?: dateFormatAuto, forKey = dateFormatDefaultsKey)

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
            if (failure is HLError.Server && !failure.fromElsewhere && failure.status in 400..499) defaults.set(true, forKey = accountLanguageBackfillSettledKey)
        }
    }

    /** What the profile does not say. A failure leaves everything as it is. */
    private suspend fun hydrateAuthMeExtras(sessionLease: AuthenticatedSessionLease) {
        val prefs = tryOrNull { repo.authMeServerPrefs() } ?: return
        if (!sessionLease.isCurrent()) return
        if (!prefs.avatarUrl.isNullOrEmpty()) profile?.takeIf { it.avatarUrl == null }?.let { profile = it.copy(avatarUrl = prefs.avatarUrl) }
        HLUnitPreference.entries.fromRawValue(prefs.unitPreference)?.let(::adoptUnitPreference)
        if (prefs.glucoseUnitPresent) adoptGlucoseUnit(GlucoseUnit.resolvedServerValue(prefs.glucoseUnit))
        HLWeekStart.record(weekStart = prefs.weekStart, weekStartDay = prefs.weekStartDay, defaults = defaults)
        // An account without a zone takes the one of this phone, before the first entry is made in it.
        if (prefs.timezoneSet != false) return adoptAccountTimeZone(prefs.timezone, sessionLease)
        val isBeingNamed = ProfileTimeZoneBox.shared.isBeingNamed
        isBeingNamed.value = true
        try {
            // Forms wait for this, so it ends soon. Without an answer the zone the server goes by counts, and the next load tries again.
            val named = withTimeoutOrNull(5.seconds) { tryOrNull { repo.setAccountTimeZoneIfUnset(HLClock.deviceZone().id) } }
            adoptAccountTimeZone(named ?: prefs.timezone, sessionLease)
        } finally {
            isBeingNamed.value = false
        }
    }

    private suspend fun adoptAccountTimeZone(named: String?, sessionLease: AuthenticatedSessionLease) {
        if (!sessionLease.isCurrent()) return
        if (zone(named) != null && named != accountTimeZoneIdentifier) {
            accountTimeZoneIdentifier = named
            onProfileTimeZoneChange?.invoke(resolvedProfileTimeZone)
        }
    }

    private fun adoptUnitPreference(value: HLUnitPreference) {
        unitPreference = value
        defaults.set(value.rawValue, forKey = HLUnitPreference.defaultsKey)
    }

    private fun adoptGlucoseUnit(value: GlucoseUnit) {
        glucoseUnit = value
        defaults.set(value.rawValue, forKey = Keys.glucoseUnit)
    }

    /** One setting of the account: shown at once, kept as the server echoes it, taken back when it refuses. */
    internal suspend fun <T> changeAccount(value: T, previous: T, adopt: (T) -> Unit, write: suspend () -> T): Boolean {
        val sessionLease = captureAuthenticatedSessionLease() ?: return false
        if (value == previous) return true
        adopt(value)
        error = null
        try {
            val echoed = write()
            sessionLease.requireCurrent()
            adopt(echoed)
            return true
        } catch (cancellation: CancellationException) {
            throw cancellation
        } catch (failure: Exception) {
            if (!sessionLease.isCurrent()) return false
            adopt(previous)
            error = failure.asHLError()
            return false
        }
    }

    suspend fun setUnitPreference(value: HLUnitPreference): Boolean = changeAccount(value, unitPreference, ::adoptUnitPreference) {
        HLUnitPreference.entries.fromRawValue(repo.setUnitPreference(value.rawValue)) ?: value
    }

    suspend fun setGlucoseUnit(value: GlucoseUnit): Boolean = changeAccount(value, glucoseUnit, ::adoptGlucoseUnit) {
        GlucoseUnit.resolvedServerValue(repo.setGlucoseUnit(value.serverValue))
    }

    /** From `SettingsStore+ServerPrefs.swift`: only where the server knows of it, the page shows no row otherwise. */
    suspend fun setWeekStart(value: HLWeekStart): Boolean = changeAccount<HLWeekStart?>(
        value, HLWeekStart.stored(defaults = defaults), { choice -> HLWeekStart.record(choice?.rawValue, choice?.isoWeekday, defaults) },
    ) { HLWeekStart.stored(`in` = repo.setWeekStart(value.rawValue)) ?: value }

    override fun clearOnLogout() {
        profile = null
        rejectedProfileFields = emptyList()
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
        AccountTimeZonePrompt.forget(`in` = defaults)
        HLWeekStart.forget(defaults = defaults)
    }

    private object Keys {
        const val biometric = "hl.settings.biometricLock"
        const val complianceHeatmapWeeks = "hl.settings.complianceHeatmap.weeks"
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

enum class ComplianceHeatmapWeeks(val rawValue: Int) {
    four(4),
    eight(8),
    twelve(12),
    twentySix(26),
}

enum class AppearanceMode(override val rawValue: String) : RawRepresentable {
    dark("dark"),
    light("light"),
    system("system"),
    ;

    /** A key of the catalogue. */
    val label: String
        get() = when (this) {
            dark -> "Dark"
            light -> "Light"
            system -> "System"
        }
}

// The lock is on before anyone chose, as on iOS, unless the phone has no screen lock at all. iOS shows a hint and
// "Sign out" there. On Android such phones are common, and an app that locks itself for good after half a minute
// would lose the person on the first day.
// inlined: colorScheme: `HLEnvironment` takes the mode
// omitted: DashboardLayout, dashboardLayout, dashLayout, cards: one value, nobody reads it on iOS either
// omitted: darkDefaultReasserted: put an older default of iOS right
// omitted: hkConfig, toggle, loadDirect, consumeConfig: what Apple Health syncs, with the sync module
// omitted: cycleRepo, cycleTrackingOptIn, cycleTrackingServerEnabled: the cycle has its own package
// omitted: coachHeroDismissed: a card of the coach, with its package
// omitted: onMoodReminderEnabledChanged: LocalReminderFeed hears of every change of the profile, a load included
// omitted: onAccountUnitsChange, onGlucoseUnitChange: tell the widgets and the watch
// omitted: onMedicationReminderServerDelivery: who reminds, with the reminders
// omitted: authenticatedEffectIsCurrent: the lease says it itself
// omitted: insuranceCountryOffered: a test puts the key into the defaults
// inlined: id: the enums name themselves
