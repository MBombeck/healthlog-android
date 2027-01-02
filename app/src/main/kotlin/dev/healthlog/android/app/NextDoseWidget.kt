package dev.healthlog.android.app

import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.util.TypedValue
import android.view.View
import android.widget.RemoteViews
import dev.healthlog.android.R
import dev.healthlog.android.designsystem.HLTimeFormat
import dev.healthlog.android.services.DoseReminders
import dev.healthlog.android.services.NextDose
import dev.healthlog.android.util.HLClock
import dev.healthlog.android.util.UserDefaults
import dev.healthlog.android.util.localized
import java.time.Instant
import java.time.format.TextStyle
import java.util.UUID
import kotlin.time.Duration.Companion.seconds
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/**
 * The next reminder on the home screen, and the button for a dose that is due.
 * It reads what the reminders have on the phone, never the network, and is drawn
 * anew whenever they plan: at every dose, after every answer, after a restart.
 */
class NextDoseWidget : AppWidgetProvider() {
    override fun onUpdate(context: Context, manager: AppWidgetManager, ids: IntArray) = after(work = { refresh(context) })

    override fun onReceive(context: Context, intent: Intent) {
        super.onReceive(context, intent)
        if (intent.action != askAction) return
        val key = intent.data?.schemeSpecificPart ?: return
        // The question stands for a moment. Left alone it goes, so a later touch does not answer it.
        after(work = {
            refresh(context, asked = key)
            delay(questionStands)
            refresh(context)
        })
    }

    private fun after(work: suspend () -> Unit) {
        val pending = goAsync()
        widgets.launch {
            try {
                work()
            } finally {
                pending?.finish()
            }
        }
    }

    companion object {
        private const val askAction = "dev.healthlog.android.WIDGET_ASK"
        private const val largeFont = 1.3f

        /** As in the layout, in dp. */
        private const val smallestText = 11f

        /** As in the layout, in sp. */
        private const val titleText = 13f
        internal val questionStands = 5.seconds
        private val widgets = CoroutineScope(SupervisorJob() + Dispatchers.Default)

        /** [asked]: the dose whose button was touched once. */
        fun refresh(context: Context, asked: String? = null) {
            val manager = context.getSystemService(AppWidgetManager::class.java) ?: return
            val ids = manager.getAppWidgetIds(ComponentName(context, NextDoseWidget::class.java))
            if (ids.isNotEmpty()) manager.updateAppWidget(ids, views(context, DoseReminders.of(context).nextDose(), asked))
        }

        internal fun views(context: Context, dose: NextDose?, asked: String? = null) = RemoteViews(context.packageName, R.layout.widget_next_dose).apply {
            setTextViewText(R.id.widget_title, dose?.asOf?.let { localized("med.doseState.asOf %@", moment(it)) } ?: localized("android.reminders.log.next"))
            setTextViewText(R.id.widget_name, dose?.name ?: localized("med.card.schedule.value.unset"))
            setTextViewText(R.id.widget_when, dose?.let(::line).orEmpty())
            setViewVisibility(R.id.widget_when, if (dose == null) View.GONE else View.VISIBLE)
            setOnClickPendingIntent(android.R.id.background, dose?.open() ?: app(context))
            val isDue = dose?.isDue == true
            setViewVisibility(R.id.widget_take, if (isDue) View.VISIBLE else View.GONE)
            // With a large font the heading makes room: whoever takes a dose here has to see which one.
            val isTight = isDue && context.resources.configuration.fontScale > largeFont
            setViewVisibility(R.id.widget_title, if (isTight && dose.asOf == null) View.GONE else View.VISIBLE)
            // Of when it is has to stay readable too, so it only gets small.
            // Both sizes are set, since the launcher keeps its views.
            if (isTight) setTextViewTextSize(R.id.widget_title, TypedValue.COMPLEX_UNIT_DIP, smallestText) else setTextViewTextSize(R.id.widget_title, TypedValue.COMPLEX_UNIT_SP, titleText)
            if (dose == null || !isDue) return@apply
            // One touch on a home screen happens by itself, so it takes two to record a dose.
            val isAsked = asked == dose.key
            setTextViewText(R.id.widget_take, localized(if (isAsked) "widget.dose.tap_again" else "med.dose.action.take"))
            setOnClickPendingIntent(R.id.widget_take, if (isAsked) dose.take(UUID.randomUUID().toString()) else ask(context, dose))
        }

        /** Always with its day: nothing draws the widget anew at midnight, and "08:00" alone would be another day by then. */
        private fun line(dose: NextDose): String = listOf(moment(dose.at), dose.dose).filter { it.isNotEmpty() }.joinToString(", ")

        private fun moment(at: Instant): String {
            val format = HLTimeFormat.current(UserDefaults.standard)
            val day = at.atZone(HLClock.deviceZone()).dayOfWeek.getDisplayName(TextStyle.SHORT, format.formattingLocale)
            return "$day ${format.formatTime(at, HLClock.deviceZone())}"
        }

        private fun ask(context: Context, dose: NextDose): PendingIntent = PendingIntent.getBroadcast(
            context, 0, Intent(context, NextDoseWidget::class.java).setAction(askAction).setData(Uri.fromParts("dose", dose.key, null)),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )

        private fun app(context: Context): PendingIntent =
            PendingIntent.getActivity(context, 0, Intent(context, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK), PendingIntent.FLAG_IMMUTABLE)
    }
}
