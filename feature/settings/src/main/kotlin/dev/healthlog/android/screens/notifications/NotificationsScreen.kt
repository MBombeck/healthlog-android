package dev.healthlog.android.screens.notifications

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import dev.healthlog.android.designsystem.Alert
import dev.healthlog.android.designsystem.AlertButton
import dev.healthlog.android.designsystem.HLNavigationPage
import dev.healthlog.android.designsystem.HLPage
import dev.healthlog.android.designsystem.HLSyncStatusFooter
import dev.healthlog.android.designsystem.HLTabHeaderAction
import dev.healthlog.android.designsystem.HLTabHeaderActions
import dev.healthlog.android.designsystem.HlPullToRefresh
import dev.healthlog.android.designsystem.localizedString
import dev.healthlog.android.designsystem.rememberPageStore
import dev.healthlog.android.models.medicationLowStockRunwayDefault
import dev.healthlog.android.repositories.EmailChannelRepository
import dev.healthlog.android.repositories.NotificationServicesRepository
import dev.healthlog.android.repositories.NotificationsRepository
import dev.healthlog.android.services.LockScreenPrivacy
import dev.healthlog.android.services.NotificationContentPrivacy
import dev.healthlog.android.services.thresholdnudge.ThresholdNudgePrefStore
import dev.healthlog.android.stores.AppContainer
import dev.healthlog.android.stores.EmailChannelStore
import dev.healthlog.android.stores.LocalReminders
import dev.healthlog.android.stores.NotificationServicesStore
import dev.healthlog.android.stores.NotificationsStore
import dev.healthlog.android.stores.SettingsStore
import dev.healthlog.android.util.localized
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.launch

/** The `@State` of `NotificationsScreen`. Its cards are the extensions in the files beside it. */
class NotificationsScreenState(
    val store: NotificationsStore,
    val servicesStore: NotificationServicesStore,
    val emailStore: EmailChannelStore,
    val reminders: LocalReminders?,
    val settingsStore: SettingsStore,
) {
    suspend fun load() = coroutineScope {
        launch { store.load() }
        launch { servicesStore.load() }
        launch { emailStore.load() }
        Unit
    }

    var moodReminderInFlight by mutableStateOf(false)

    /** While a write runs a second one would overtake it. */
    var lowStockInFlight by mutableStateOf(false)

    /** Where the threshold begins when somebody switches the warning on. */
    var lowStockDaysSelection by mutableStateOf(store.lowStockRunwayDays ?: medicationLowStockRunwayDefault)
    var hideMedicationNameOnLockScreen by mutableStateOf(LockScreenPrivacy.hideMedicationNameSetting())
    var outOfRangeNudgeEnabled by mutableStateOf(ThresholdNudgePrefStore.isEnabled())
    var hideNotificationContent by mutableStateOf(NotificationContentPrivacy.isOn())

    /** A test was sent and is said so for a few seconds. */
    var showsTestConfirmation by mutableStateOf(false)
}

/** The notifications of this phone and of the server, one card each. */
@Composable
fun NotificationsScreen(container: AppContainer, routes: NotificationsRoutes) {
    val state = rememberPageStore("notifications") {
        NotificationsScreenState(
            NotificationsStore(NotificationsRepository(container.api), container.swr, container.defaults).also { it.onMoodReminderHourChanged = { container.localReminders?.offerMood() } },
            NotificationServicesStore(NotificationServicesRepository(container.api)),
            EmailChannelStore(EmailChannelRepository(container.api)),
            container.localReminders?.reminders,
            container.settingsStore,
        )
    }
    val store = state.store
    LaunchedEffect(state) { state.load() }
    HLNavigationPage(
        routes.onBack, title = localizedString("Notifications"),
        actions = HLTabHeaderActions(HLTabHeaderAction.info(NotificationsScreen.info, identifier = "notifications.info")),
    ) {
        HlPullToRefresh({ state.load() }) {
            HLPage {
                state.SystemPermissionCard()
                state.ChannelsCard()
                state.ServiceChannelCards()
                state.MoodReminderCard()
                state.SnoozeCard()
                state.LowStockCard()
                MeasurementReminderCard(routes)
                state.OutOfRangeNudgeCard()
                state.PreferencesCards()
                state.LockScreenPrivacyCard()
                state.NotificationContentCard()
                state.TestPushCard(routes)
                state.SystemSettingsCard()
                HLSyncStatusFooter(screenLoading = store.isLoading)
            }
        }
    }
    val error = store.error
    Alert(
        localizedString("Error"), isPresented = error != null, onDismiss = { store.error = null },
        buttons = listOf(AlertButton(localizedString("OK"))), message = error?.userFacingDescription,
    )
}

/** Where the rows lead. */
class NotificationsRoutes(val onBack: () -> Unit, val openLog: () -> Unit, val openReminders: () -> Unit)

/** What the phone allows, as the card on top says it. */
enum class NotificationsSystemStatus {
    authorized,
    denied,

    /** The system still has its question to ask. */
    notDetermined,
    ;

    val symbol: String
        get() = when (this) {
            authorized -> "checkmark.shield.fill"
            denied -> "xmark.shield.fill"
            // iOS names questionmark.shield, which is no symbol, and shows nothing.
            notDetermined -> "exclamationmark.shield.fill"
        }

    val title: String
        get() = when (this) {
            authorized -> localized("Push notifications active")
            denied -> localized("Push notifications blocked")
            notDetermined -> localized("Not decided yet")
        }

    /** Null when the title says it all. */
    val subtitle: String?
        get() = when (this) {
            authorized -> null
            denied -> localized("iOS is not showing banners right now. Re-enable them below.")
            notDetermined -> localized("iOS will ask you the first time.")
        }
}

/** The events of the server in words. */
object NotificationEventLocalization {
    private val titleByEvent = mapOf(
        "MEDICATION_REMINDER" to "Medication reminder",
        "MEASUREMENT_ANOMALY" to "Notable value",
        "COMPLIANCE_LOW" to "Low compliance",
        "WITHINGS_SYNC_FAILED" to "Withings sync failed",
        "SYSTEM_ALERT" to "System notice",
        "PERSONAL_RECORD" to "Personal record",
        "PERSONAL_RECORD_ACHIEVED" to "Personal record",
        "INSIGHT_READY" to "New insight",
        "DAILY_BRIEFING" to "Daily briefing",
        "ACHIEVEMENT_UNLOCKED" to "New achievement",
        "MOOD_REMINDER" to "Mood reminder",
        "MEASUREMENT_REMINDER" to "measurement.reminder.title",
        "COACH_NUDGE" to "Coach nudge",
        "CYCLE_PERIOD_CONFIRM" to "Confirm period",
        "CYCLE_PERIOD_PREDICTED" to "Period predicted",
        "CYCLE_FERTILE_WINDOW" to "Fertile window",
        "CYCLE_OVULATION" to "Ovulation",
        "REST_DAY" to "Rest day",
        "VORSORGE_DUE" to "Preventive care due",
        "SCREENING_DUE" to "Preventive care due",
        "BACKUP_HEALTH" to "notifications.event.backupHealth",
        "CYCLE_PERIOD_SOON" to "notifications.event.cyclePeriodSoon",
        "CYCLE_FERTILE_SOON" to "notifications.event.cycleFertileSoon",
        "MEDICATION_LOW_STOCK" to "notifications.event.medicationLowStock",
        "SECURITY_ALERT" to "notifications.event.securityAlert",
        "SHARED_RECORD_INTAKE" to "notifications.event.sharedRecordIntake",
        "SEIZURE_CLUSTER" to "notifications.event.seizureCluster",
        "SYNC_STALLED" to "notifications.event.syncStalled",
    )

    /** Only where the title leaves out something: how often, and about whom. */
    private val hintByEvent = mapOf(
        "DAILY_BRIEFING" to "1 morning banner with your day.",
        "MEASUREMENT_ANOMALY" to "notifications.event.measurementAnomaly.hint",
        "BACKUP_HEALTH" to "notifications.event.backupHealth.hint",
        "SHARED_RECORD_INTAKE" to "notifications.event.sharedRecordIntake.hint",
        "SEIZURE_CLUSTER" to "notifications.event.seizureCluster.hint",
        "SYNC_STALLED" to "notifications.event.syncStalled.hint",
    )

    /** Sent without a word to keep devices in step. Nobody chooses to get them. */
    val internalEvents = setOf("MEDICATION_INTAKE_SYNC", "MEDICATION_INTAKE_RECORDED")

    /** Null for an event this app cannot name: a nameless switch helps nobody. */
    fun title(`for`: String): String? = titleByEvent[`for`]?.takeIf { `for` !in internalEvents }?.let { localized(it) }

    fun listed(eventTypes: List<String>): List<String> =
        eventTypes.filter { title(it) != null }.sortedWith(compareBy({ NotificationEventPriority.rank(of = it) }, { it }))

    fun hint(`for`: String): String? = hintByEvent[`for`]?.let { localized(it) }
}

/** What people care about first: the day, then medications, values, the cycle, the system. */
object NotificationEventPriority {
    fun rank(of: String): Int = rankByEvent[of] ?: 1000

    private val rankByEvent = mapOf(
        "DAILY_BRIEFING" to 10,
        "MOOD_REMINDER" to 20,
        "MEDICATION_REMINDER" to 30,
        "MEDICATION_LOW_STOCK" to 31,
        "SHARED_RECORD_INTAKE" to 32,
        "MEASUREMENT_REMINDER" to 35,
        "CYCLE_PERIOD_SOON" to 36, "CYCLE_PERIOD_PREDICTED" to 36,
        "CYCLE_PERIOD_CONFIRM" to 37,
        "CYCLE_FERTILE_SOON" to 38, "CYCLE_FERTILE_WINDOW" to 38, "CYCLE_OVULATION" to 38,
        "SEIZURE_CLUSTER" to 39,
        "ACHIEVEMENT_UNLOCKED" to 40, "PERSONAL_RECORD" to 40, "PERSONAL_RECORD_ACHIEVED" to 40,
        "INSIGHT_READY" to 50,
        "COACH_NUDGE" to 55,
        "MEASUREMENT_ANOMALY" to 60,
        "COMPLIANCE_LOW" to 70,
        "WITHINGS_SYNC_FAILED" to 80,
        "SYNC_STALLED" to 81,
        "SECURITY_ALERT" to 85,
        "SYSTEM_ALERT" to 90,
        "BACKUP_HEALTH" to 95,
    )
}

// omitted: TestPushVariant, standard, moodReminder, menuTitle, categoryIdentifier, id, body, t_standard_ef66, t_how_are_you_feeling_right_now_9749, t_log_your_mood_quickly_takes_less_than_30_d437: there is one test, on the channel a dose uses
// inlined: t_healthlog_test_3646, t_if_you_see_this_your_notifications_work_0390: DoseNotification.showTest
// omitted: lastTestVariant, confirmationDismissTask, testTapCount, reduceMotion: showsTestConfirmation and TestPushCard do it
// inlined: lastTestSentAt, haptic: TestPushCard
// omitted: provisional, unknown, needsCallout, tint, t_provisionally_active_11e2, t_status_unknown_e412, t_silent_delivery_to_notification_center_27ba, t_ios_hasn_t_delivered_anything_yet_c841: Android knows on and off, and says it at once
// omitted: systemAuthorizationStatus: SystemPermissionCard reads it from the phone
// inlined: moodReminderHourSelection: the store keeps the hour the moment it is chosen
// omitted: measurementReminderInFlight: its switch silences the push of the iPhone; this app gets none
// omitted: servicesStore, emailStore: the forms of those channels are in the browser
// omitted: PushRelaySettingsCard: there is no relay on Android
// inlined: hlAcknowledgeAlert: Alert with one button
