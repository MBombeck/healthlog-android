package dev.healthlog.android.screens.aboutme

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import dev.healthlog.android.designsystem.HLAfter
import dev.healthlog.android.designsystem.HLCard
import dev.healthlog.android.designsystem.HLCardLayout
import dev.healthlog.android.designsystem.HLDateFormat
import dev.healthlog.android.designsystem.HLNavigationPage
import dev.healthlog.android.designsystem.HLPage
import dev.healthlog.android.designsystem.HLSettingsActionRow
import dev.healthlog.android.designsystem.HLSettingsStatRow
import dev.healthlog.android.designsystem.HLSettingsToggleRow
import dev.healthlog.android.designsystem.HLSourcesLink
import dev.healthlog.android.designsystem.HLText
import dev.healthlog.android.designsystem.LocalNavigationPath
import dev.healthlog.android.designsystem.PushedPage
import dev.healthlog.android.designsystem.instantDate
import dev.healthlog.android.designsystem.localizedString
import dev.healthlog.android.designsystem.pop
import dev.healthlog.android.designsystem.rememberPageStore
import dev.healthlog.android.medicalsources.MedicalSourceTopic
import dev.healthlog.android.models.HLUnitPreference
import dev.healthlog.android.models.Medication
import dev.healthlog.android.models.UnitPreferences
import dev.healthlog.android.models.UserProfile
import dev.healthlog.android.models.feetAndInches
import dev.healthlog.android.screens.HealthRecordDoor
import dev.healthlog.android.screens.HealthRecordRoutes
import dev.healthlog.android.screens.lifecircumstances.LifeCircumstancesEntryRow
import dev.healthlog.android.screens.records.AllergiesListScreen
import dev.healthlog.android.screens.records.FamilyHistoryListScreen
import dev.healthlog.android.screens.settings.sub.SettingsAnamnesisScreen
import dev.healthlog.android.stores.AppContainer
import dev.healthlog.android.stores.DiabetesStore
import dev.healthlog.android.stores.EmergencyProfileStore
import dev.healthlog.android.stores.MoreRoute
import dev.healthlog.android.util.Calendar
import dev.healthlog.android.util.CalendarDate
import dev.healthlog.android.util.HLClock
import dev.healthlog.android.util.ProfileDay
import dev.healthlog.android.util.Task
import dev.healthlog.android.util.localized
import dev.healthlog.android.util.trimmingWhitespacesAndNewlines
import java.time.Instant
import java.time.ZoneId
import java.time.temporal.ChronoUnit

object AboutMeScreen {
    /** The date of birth is one day everywhere. */
    fun dateOfBirthText(stored: Instant, accountTimeZone: ZoneId = ProfileDay.timeZone, calendar: Calendar = Calendar.current): String =
        HLDateFormat.instantDate(
            CalendarDate.birthDay(ofStored = stored, accountTimeZone = accountTimeZone, calendar = calendar), style = HLDateFormat.Style.long, calendar = calendar,
        )

    /** Whole years up to [now]. Null for a day that is still to come. */
    fun ageInYears(stored: Instant, now: Instant = HLClock.now(), accountTimeZone: ZoneId = ProfileDay.timeZone, calendar: Calendar = Calendar.current): Int? {
        val birthday = calendar.day(CalendarDate.birthDay(ofStored = stored, accountTimeZone = accountTimeZone, calendar = calendar))
        return ChronoUnit.YEARS.between(birthday, calendar.day(now)).toInt().takeIf { it >= 0 && birthday <= calendar.day(now) }
    }

    /** The sites are for who injects something. */
    fun showsInjectionSites(medications: List<Medication>): Boolean = medications.any { it.isInjection }
}

/** What stands about the person: the profile, allergies and family, the answers about their life, and what follows from having diabetes. */
@Composable
fun AboutMeScreen(container: AppContainer, routes: HealthRecordRoutes, onBack: () -> Unit) {
    val settings = container.settingsStore
    val medications = container.medicationsStore
    val path = LocalNavigationPath.current
    LaunchedEffect(Unit) {
        if (settings.profile == null) settings.load()
        container.diabetesStore.refresh()
        // Nobody else may have asked for them yet, and the door to the sites depends on them.
        if (medications.medications.isEmpty()) medications.load()
    }
    val profile = settings.profile
    val emergency = rememberPageStore("aboutMe.emergencyProfile") { EmergencyProfileStore(container.emergencyProfileRepo) }
    HLNavigationPage(onBack, Modifier.testTag("aboutMe.screen"), title = localizedString("aboutMe.title")) {
        HLPage {
            HLCard(localizedString("aboutMe.profile.title"), layout = HLCardLayout.rows) {
                InfoRow(localizedString("aboutMe.profile.name"), profile?.displayName.nonBlank ?: profile?.fullName.nonBlank)
                InfoRow(localizedString("aboutMe.profile.email"), profile?.email.nonBlank)
            }
            BodyDataCard(profile, settings.unitPreference, routes.editProfile)
            if (AboutMeScreen.showsInjectionSites(medications.medications)) {
                HLCard(layout = HLCardLayout.rows) {
                    HLSettingsActionRow(
                        localizedString("Injection sites"), routes.injectionSites.presents(HLSettingsActionRow.Presents.push), Modifier.testTag("aboutMe.injectionSitesRow"),
                        action = routes.injectionSites.open,
                    )
                }
            }
            HistoryCard(
                allergies = { path?.add(PushedPage { AllergiesListScreen(container.allergiesStore, onBack = { path.pop() }) }) },
                familyHistory = { path?.add(PushedPage { FamilyHistoryListScreen(container.familyHistoryStore, onBack = { path.pop() }) }) },
            )
            // The facts the emergency card is made of.
            EmergencyProfileCard(emergency)
            HLAfter(emergency.state != EmergencyProfileStore.State.Loading) {
                HLCard {
                    HLSettingsActionRow(
                        localizedString("anamnesis.title"), HLSettingsActionRow.Presents.push, Modifier.testTag("aboutMe.row.anamnesis"), icon = "smoke.fill",
                        subtitle = localizedString("anamnesis.aboutMe.subtitle"),
                    ) { path?.add(PushedPage { SettingsAnamnesisScreen(container, onBack = { path.pop() }) }) }
                    LifeCircumstancesEntryRow(container.moduleGate.serverFeatures) { path?.add(MoreRoute.lifeCircumstances) }
                }
                GlucoseTargetsCard(container.diabetesStore)
                HLCard(localizedString("aboutMe.insurance.title"), layout = HLCardLayout.rows) {
                    InfoRow(localizedString("Health insurer"), profile?.insurerName.nonBlank)
                }
            }
        }
    }
}

/** The sign at the row while the area is only on the web. */
private fun HealthRecordDoor.presents(inside: HLSettingsActionRow.Presents) = if (leavesApp) HLSettingsActionRow.Presents.external else inside

@Composable
private fun BodyDataCard(profile: UserProfile?, unitPreference: HLUnitPreference, edit: HealthRecordDoor) = HLCard(
    localizedString("aboutMe.body.title"), layout = HLCardLayout.rows,
) {
    InfoRow(localizedString("aboutMe.body.height"), profile?.let { heightDisplay(it, unitPreference) })
    InfoRow(localizedString("aboutMe.body.sex"), sexDisplay(profile?.gender))
    InfoRow(localizedString("aboutMe.body.dateOfBirth"), profile?.dateOfBirth?.let { AboutMeScreen.dateOfBirthText(it) })
    InfoRow(localizedString("aboutMe.body.age"), profile?.dateOfBirth?.let { AboutMeScreen.ageInYears(it) }?.let { localizedString("aboutMe.body.ageValue", it) })
    HLSettingsActionRow(
        localizedString("aboutMe.body.editInProfile"), edit.presents(HLSettingsActionRow.Presents.sheet), Modifier.testTag("aboutMe.body.editInProfile"),
        icon = "square.and.pencil", action = edit.open,
    )
}

/** "183 cm", or "6 ft 0 in" on an imperial account. */
private fun heightDisplay(profile: UserProfile, unitPreference: HLUnitPreference): String? {
    val exact = profile.heightCm ?: return null
    if (unitPreference == HLUnitPreference.imperial) {
        UnitPreferences.feetAndInches(fromCentimetres = exact)?.let { return localized("aboutMe.body.heightValue.imperial %lld %lld", it.feet, it.inches) }
    }
    return profile.heightCmRounded?.let { localized("aboutMe.body.heightValue", it) }
}

/** From `GenderOption`: what the server does not say is not guessed. */
private fun sexDisplay(gender: String?): String? = when (gender?.uppercase()) {
    "MALE" -> localized("Male")
    "FEMALE" -> localized("Female")
    "OTHER" -> localized("Other")
    else -> null
}

@Composable
private fun HistoryCard(allergies: () -> Unit, familyHistory: () -> Unit) = HLCard(localizedString("aboutMe.history.title")) {
    HLSettingsActionRow(
        localizedString("allergies.list.title"), HLSettingsActionRow.Presents.push, Modifier.testTag("more.row.allergies"), icon = "allergens",
        subtitle = localizedString("more.allergies.subtitle"), action = allergies,
    )
    HLSettingsActionRow(
        localizedString("familyHistory.list.title"), HLSettingsActionRow.Presents.push, Modifier.testTag("more.row.family_history"),
        icon = "figure.2.and.child.holdinghands", action = familyHistory,
    )
}

/** Whether the tighter bands for glucose are on. */
@Composable
private fun GlucoseTargetsCard(diabetes: DiabetesStore) = HLCard(localizedString("settings.diabetes.title")) {
    var inFlight by rememberPageStore("aboutMe.diabetesInFlight") { mutableStateOf(false) }
    val enabled = diabetes.hasDiabetes ?: false
    HLSettingsToggleRow(
        localizedString("settings.diabetes.toggle_label"), description = localizedString("settings.diabetes.toggle_caption"), isOn = enabled,
        onChange = { newValue ->
            if (newValue != enabled) {
                Task {
                    inFlight = true
                    try {
                        diabetes.setHasDiabetes(newValue)
                    } finally {
                        inFlight = false
                    }
                }
            }
        },
        isBusy = inFlight, isEnabled = !inFlight && diabetes.hasDiabetes != null, accessibilityID = "aboutMe.diabetesToggle",
    )
    HLSourcesLink(MedicalSourceTopic.GlucoseTargets)
}

/** A value to read. One that is missing says so quietly. */
@Composable
private fun InfoRow(label: String, value: String?) =
    HLSettingsStatRow(label, value ?: localizedString("aboutMe.value.empty"), tint = if (value == null) HLText.tertiary else HLText.secondary)

private val String?.nonBlank: String?
    get() = this?.trimmingWhitespacesAndNewlines()?.ifEmpty { null }
// omitted: latestWeightDisplay, aboutme_body_footer, aboutme_body_weight: read from the store of the home page, which comes with that page
// omitted: sheet, EditProfileSheet, SettingsInjectionSitesScreen: pages of the account and of the medication settings; HealthRecordRoutes leads there
// omitted: EmergencyWalletCard, EmergencyWalletLoad: a pass for Apple Wallet
// inlined: hostedHistoryRows, historyRow, destination: HistoryCard
// inlined: displayName, heightDisplay, sexDisplay, dateOfBirthDisplay, ageDisplay, profileCard, bodyDataCard, injectionSitesCard, historyCard, anamnesisCard, glucoseTargetsCard, insuranceCard, editInProfileRow, infoRow, onDiabetesToggle: the parts of the page
