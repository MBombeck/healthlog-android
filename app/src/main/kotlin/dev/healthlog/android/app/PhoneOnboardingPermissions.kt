package dev.healthlog.android.app

import android.Manifest
import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.os.Build
import android.os.SystemClock
import androidx.activity.compose.LocalActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.ActivityResultLauncher
import androidx.activity.result.contract.ActivityResultContract
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.platform.LocalContext
import androidx.lifecycle.compose.LocalLifecycleOwner
import dev.healthlog.android.models.HealthKitBackfillWindow
import dev.healthlog.android.models.ReminderAccess
import dev.healthlog.android.screens.notifications.askedForNotificationsKey
import dev.healthlog.android.screens.onboarding.OnboardingPermissionOutcome
import dev.healthlog.android.screens.onboarding.OnboardingPermissionRequest
import dev.healthlog.android.screens.onboarding.OnboardingPermissions
import dev.healthlog.android.stores.AppContainer
import dev.healthlog.android.stores.HealthAccessPhone
import dev.healthlog.android.stores.healthBackfillWindow
import dev.healthlog.android.stores.isHealthSyncConnected
import dev.healthlog.android.stores.requestHealthData
import dev.healthlog.android.util.tryOrNull
import kotlinx.coroutines.CompletableDeferred

/** Puts the questions of the setup to the phone, each at the moment its page asks for it. Once for the whole app, above the [lock]. */
@Composable
internal fun rememberOnboardingPermissions(container: AppContainer, lock: AppLock = remember(container) { AppLock(container) }): PhoneOnboardingPermissions {
    val context = LocalContext.current
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    val activity = LocalActivity.current
    val answers = remember { PhoneAnswers() }
    val health = rememberLauncherForActivityResult(container.healthSync?.permissionContract ?: NoPermissions) { answers.health.arrive(it) }
    val visit = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) { answers.visit.arrive(Unit) }
    val notifications = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { answers.notifications.arrive(it) }
    return remember(container, context, activity, lock) {
        PhoneOnboardingPermissions(
            container, context, answers, health, visit, notifications,
            awaitOpen = { lock.awaitOpen(lifecycle) },
            mayAskAgain = {
                Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU && activity?.shouldShowRequestPermissionRationale(Manifest.permission.POST_NOTIFICATIONS) == true
            },
        )
    }
}

/** An answer of the system comes back to the page, the question waits in a coroutine. */
internal class PhoneAnswer<T> {
    private var waiting: CompletableDeferred<T>? = null

    suspend fun after(launch: () -> Unit): T {
        val deferred = CompletableDeferred<T>()
        waiting = deferred
        launch()
        return deferred.await()
    }

    fun arrive(answer: T) {
        waiting?.complete(answer)
        waiting = null
    }
}

internal class PhoneAnswers {
    val health = PhoneAnswer<Set<String>>()
    val visit = PhoneAnswer<Unit>()
    val notifications = PhoneAnswer<Boolean>()
}

/** For a phone without Health Connect, where its page never comes. */
private object NoPermissions : ActivityResultContract<Set<String>, Set<String>>() {
    override fun createIntent(context: Context, input: Set<String>): Intent = Intent()
    override fun parseResult(resultCode: Int, intent: Intent?): Set<String> = emptySet()
    override fun getSynchronousResult(context: Context, input: Set<String>): SynchronousResult<Set<String>> = SynchronousResult(emptySet())
}

internal class PhoneOnboardingPermissions(
    private val container: AppContainer,
    private val context: Context,
    private val answers: PhoneAnswers,
    private val health: ActivityResultLauncher<Set<String>>,
    private val visit: ActivityResultLauncher<Intent>,
    private val notifications: ActivityResultLauncher<String>,
    /** Until the app is in front and not locked. */
    private val awaitOpen: suspend () -> Unit,
    /** The system says so after one no, and never after two. */
    private val mayAskAgain: () -> Boolean,
) : OnboardingPermissions, HealthAccessPhone {
    private val reminders get() = container.localReminders?.reminders

    // MARK: Health Connect

    override suspend fun connectHealth(window: HealthKitBackfillWindow): OnboardingPermissionOutcome =
        // Health Connect is another app and can fail in the middle. That is a failure to say, not the end of this one.
        tryOrNull { OnboardingPermissionOutcome.healthKit(container.requestHealthData(phone = this, window = window)) } ?: OnboardingPermissionOutcome.failed

    /** What the start page and the settings asked for. It stands here because a page can be gone before the answer is there. */
    val connection = OnboardingPermissionRequest()

    /** Whether the next question goes to the settings of Health Connect at once, because the button says so. */
    private var asksInSettings = false

    /** Connects anew, with the start that was chosen before. [inSettings]: the button said "Open settings". */
    suspend fun reconnectHealth(inSettings: Boolean = false) {
        val token = connection.begin() ?: return
        asksInSettings = inSettings
        val outcome = connectHealth(container.healthBackfillWindow)
        asksInSettings = false
        connection.settle(outcome, token)
    }

    override suspend fun healthDetours(): Set<OnboardingPermissions.HealthDetour> = buildSet {
        if (!container.isHealthSyncConnected()) add(OnboardingPermissions.HealthDetour.browser)
        if (container.healthSync?.isSyncAppInstalled() == true) add(OnboardingPermissions.HealthDetour.syncApp)
    }

    override suspend fun front() = awaitOpen()

    override fun open(pages: List<Intent>) = context.startFirst(pages)

    override suspend fun ask(permissions: Set<String>): Set<String> {
        val sync = container.healthSync ?: return emptySet()
        if (!asksInSettings) {
            val asked = SystemClock.elapsedRealtime()
            val granted = answers.health.after { health.launch(permissions) }
            // After two times no Health Connect shows nothing any more and answers at once. Its settings still can.
            val wasShown = SystemClock.elapsedRealtime() - asked > shownAtLeast
            if (wasShown || sync.readsAnything(granted) && sync.readsInBackground(granted)) return granted
        }
        visit(sync.settingsPage())
        return sync.grantedPermissions()
    }

    override suspend fun visit(page: Intent) = answers.visit.after {
        try {
            visit.launch(page)
        } catch (_: ActivityNotFoundException) {
            answers.visit.arrive(Unit)
        }
    }

    // MARK: Notifications

    override val notificationPermissionIsOpen: Boolean
        get() = reminders?.asksForNotifications == true && !container.defaults.bool(forKey = askedForNotificationsKey)

    override suspend fun requestNotifications(): Boolean {
        val reminders = reminders ?: return false
        if (reminders.access().showsNotifications) return true
        // Below Android 13 there is no question, and after two times no there is none either.
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) return false
        if (!notificationPermissionIsOpen && !mayAskAgain()) return false
        container.defaults.set(true, forKey = askedForNotificationsKey)
        val granted = answers.notifications.after { notifications.launch(Manifest.permission.POST_NOTIFICATIONS) }
        // Answered here, so the first medication does not ask the same again.
        ReminderPermissionFlow.answer(ReminderPermissionFlow.Step.notifications, container.defaults)
        reminders.accessChanged()
        return granted
    }

    override fun openNotificationSettings() {
        reminders?.let { context.startFirst(listOf(it.notificationSettings())) }
    }

    override fun skipNotifications() = ReminderPermissionFlow.later(container.defaults)

    override val owesOnTime: Boolean
        get() = reminders?.access()?.ringsOnTime == false && ReminderPermissionFlow.Step.onTime !in ReminderPermissionFlow.answered(container.defaults)

    override fun requestOnTime() {
        ReminderPermissionFlow.answer(ReminderPermissionFlow.Step.onTime, container.defaults)
        reminders?.let { context.startFirst(listOf(it.fix(ReminderAccess.Obstacle.notOnTime), it.notificationSettings())) }
    }

    override fun skipOnTime() = ReminderPermissionFlow.later(container.defaults)

    private companion object {
        /** Milliseconds. Nobody reads and answers a dialog faster. */
        const val shownAtLeast = 1000L
    }
}

/** Some phones leave a page out. Then the next one. */
internal fun Context.startFirst(pages: List<Intent>) {
    for (page in pages) {
        try {
            startActivity(page.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
            return
        } catch (_: ActivityNotFoundException) {
            continue
        } catch (_: SecurityException) {
            // A page of the maker that only its own apps may open.
            continue
        }
    }
}
