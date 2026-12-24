package dev.healthlog.android.screens.onboarding

import dev.healthlog.android.designsystem.HLDateFormat
import dev.healthlog.android.models.SetupState
import dev.healthlog.android.util.HLClock
import dev.healthlog.android.util.ProfileDay
import dev.healthlog.android.util.localized
import dev.healthlog.android.util.splitOmittingEmpty
import dev.healthlog.android.util.swiftInt
import dev.healthlog.android.util.tryOrNull
import java.time.Instant
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId

/** One row of the setup card, ready to draw: the server's task in, the words and the route out. A task id this build does not know yields no row. */
data class SetupTaskPresentation(
    val id: String,
    val symbol: String,
    val title: String,
    /** The one line under the title, where the row needs one. */
    val detail: String?,
    val value: String,
    val tone: Tone,
    val route: SetupTaskRoute,
) {
    /** How the value at the end of the row reads. */
    enum class Tone {
        /** Done or declined: a value, in the foreground. */
        settled,

        /** Waiting: quiet. */
        open,

        /** A deadline or "Continue": to do, in the foreground. */
        due,

        /** A detected problem, or a deadline under seven days. */
        warning,
    }

    val isSettled: Boolean
        get() = tone == Tone.settled

    companion object {
        /** The rows of the card in the server's order. */
        fun rows(
            `for`: List<SetupState.TaskRow>,
            resumesNatively: Boolean,
            formatDate: (Instant) -> String = { HLDateFormat.date(it) },
        ): List<SetupTaskPresentation> = `for`.mapNotNull { row(it, resumesNatively, formatDate) }

        fun row(
            `for`: SetupState.TaskRow,
            resumesNatively: Boolean,
            formatDate: (Instant) -> String = { HLDateFormat.date(it) },
        ): SetupTaskPresentation? {
            val route = SetupTaskRoute.resolve(taskID = `for`.id, resumesNatively = resumesNatively) ?: return null
            val title = title(`for`.id) ?: return null
            val symbol = symbol(`for`.id) ?: return null
            if (`for`.status == SetupState.TaskStatus.unknown) return null
            return SetupTaskPresentation(
                id = `for`.id,
                symbol = symbol,
                title = title,
                detail = detail(`for`),
                value = value(`for`, formatDate),
                tone = tone(`for`),
                route = route,
            )
        }

        /**
         * The day a deadline is shown as: the server's calendar day. Only for a
         * server that sends the instant alone the app reads its day, in the zone
         * of the profile.
         */
        fun deadlineDay(`for`: SetupState.TaskRow, profileZone: ZoneId = ProfileDay.timeZone, device: ZoneId = HLClock.zone()): Instant? =
            `for`.deadlineDate?.let { calendarDay(it, device) } ?: `for`.deadline?.let { profileDay(of = it, timeZone = profileZone, device = device) }

        /** Noon in the zone of the device of a `YYYY-MM-DD` day, so a formatter there prints exactly that day. Null for anything else. */
        fun calendarDay(key: String, device: ZoneId = HLClock.zone()): Instant? {
            val parts = key.splitOmittingEmpty('-').mapNotNull { it.swiftInt() }
            if (key.length != 10 || parts.size != 3) return null
            return tryOrNull { LocalDate.of(parts[0], parts[1], parts[2]) }?.let { noon(it, device) }
        }

        /** Noon in the zone of the device of the day [of] falls on in [timeZone]. */
        fun profileDay(of: Instant, timeZone: ZoneId, device: ZoneId = HLClock.zone()): Instant = noon(of.atZone(timeZone).toLocalDate(), device)

        private fun noon(day: LocalDate, zone: ZoneId): Instant = day.atTime(LocalTime.NOON).atZone(zone).toInstant()

        fun tone(`for`: SetupState.TaskRow): Tone = when {
            `for`.status == SetupState.TaskStatus.warning -> Tone.warning
            `for`.isSettled -> Tone.settled
            `for`.hasDeadline || `for`.id == "resume" -> Tone.due
            else -> Tone.open
        }

        /**
         * The value at the end of the row, in the web's order: a count, a deadline
         * on an open row, the server's value word, "Continue" on the resume row,
         * else done or not set up.
         */
        fun value(`for`: SetupState.TaskRow, formatDate: (Instant) -> String): String {
            `for`.count?.let { return localized("setup.value.count %lld %lld", it.done, it.total) }
            if (!`for`.isSettled) deadlineDay(`for`)?.let { return localized("setup.value.until %@", formatDate(it)) }
            `for`.value?.let { valueWord(it, taskID = `for`.id) }?.let { return it }
            if (`for`.id == "resume") return localized("setup.value.continue")
            return if (`for`.isSettled) localized("setup.value.done") else localized("setup.value.notSetUp")
        }

        /** The value words a person's rows carry. The second factor says how, the Coach on, off or that a key is missing; anything else is no value. */
        fun valueWord(value: String, taskID: String): String? = when (taskID to value) {
            "second-factor" to "passkey" -> localized("setup.value.passkey")
            "second-factor" to "authenticator" -> localized("setup.value.authenticator")
            "coach" to "on" -> localized("setup.value.on")
            "coach" to "off" -> localized("setup.value.off")
            "coach" to "add-key" -> localized("setup.value.addKey")
            else -> null
        }

        fun title(`for`: String): String? = when (`for`) {
            "resume" -> localized("setup.task.resume")
            "medication" -> localized("setup.task.medication")
            "second-factor" -> localized("setup.task.secondFactor")
            "about-you" -> localized("setup.task.aboutYou")
            "reading" -> localized("setup.task.reading")
            "source" -> localized("setup.task.source")
            "second-channel" -> localized("setup.task.secondChannel")
            "coach" -> localized("setup.task.coach")
            "managed-profile" -> localized("setup.task.managedProfile")
            else -> null
        }

        fun detail(`for`: SetupState.TaskRow): String? = when {
            `for`.id == "second-factor" && `for`.hasDeadline -> localized("setup.task.requiredHere")
            `for`.id == "about-you" -> localized("setup.task.aboutYou.detail")
            `for`.id == "second-channel" -> localized("setup.task.secondChannel.detail")
            else -> null
        }

        fun symbol(`for`: String): String? = when (`for`) {
            "resume" -> "play"
            "medication" -> "pills"
            "second-factor" -> "touchid"
            "about-you" -> "person"
            "reading" -> "waveform.path.ecg"
            "source" -> "powerplug"
            "second-channel" -> "bubble.left"
            "coach" -> "sparkles"
            "managed-profile" -> "person.badge.plus"
            else -> null
        }
    }
}
