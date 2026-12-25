package dev.healthlog.android.screens.dashboard

import dev.healthlog.android.models.DailyAsk
import dev.healthlog.android.models.DailyDigest
import dev.healthlog.android.models.DailyMorning
import dev.healthlog.android.util.hlJson
import kotlinx.serialization.decodeFromString

/** One ask of every kind, the rows of the administrator, a digest and a morning with its two scores. */
object HomeDFixtures {
    val asksJSON = """
        [
          { "kind": "dose_window", "tier": "safety", "itemKey": "dose_window:med-1:2026-11-27T07:00:00.000Z",
            "title": "Ramipril is overdue", "body": "5 mg, planned for 08:00.", "subject": "Ramipril",
            "actions": [
              { "labelKey": "daily.action.logDose", "intent": "dose.log", "href": "/medications/med-1" },
              { "labelKey": "daily.action.later", "intent": "dose.snooze:med-1" } ],
            "learnMore": null },
          { "kind": "coach_checkin", "tier": "decision", "itemKey": "coach_checkin:plan-7",
            "title": "How is the evening walk going?", "body": "Your plan is due for a look.", "subject": null,
            "actions": [
              { "labelKey": "daily.action.answer", "intent": "coach.checkin.adjust", "href": "/coach?ask=plan-7" },
              { "labelKey": "daily.action.later", "intent": "ask.later:ask-later:2026-11-27:coach_checkin:plan-7" } ],
            "learnMore": null },
          { "kind": "preventive_care", "tier": "due", "itemKey": "preventive_care:waist",
            "title": "Check-up due", "body": "Your waist measurement has been due for two weeks.", "subject": null,
            "actions": [
              { "labelKey": "daily.action.open", "intent": "checkup.view", "href": "/checkups" },
              { "labelKey": "daily.action.later", "intent": "ask.later:ask-later:2026-11-27:preventive_care:waist" } ],
            "learnMore": null },
          { "kind": "upcoming_visit", "tier": "due", "itemKey": "upcoming_visit:v-9",
            "title": "Visit tomorrow", "body": "Dr. Weber, 09:30.", "subject": null,
            "actions": [
              { "labelKey": "daily.action.open", "intent": "checkup.view", "href": "/checkups?visit=v-9" },
              { "labelKey": "daily.action.later", "intent": "ask.later:ask-later:2026-11-27:upcoming_visit:v-9" } ],
            "learnMore": null },
          { "kind": "sync_issue", "tier": "due", "itemKey": "sync_issue:withings",
            "title": "Reconnect Withings", "body": "Nothing has arrived since yesterday.", "subject": null,
            "actions": [
              { "labelKey": "daily.action.reconnectShort", "intent": "sync.reconnect", "href": "/settings/integrations#withings" },
              { "labelKey": "daily.action.later", "intent": "ask.later:ask-later:2026-11-27:sync_issue:withings" } ],
            "learnMore": null }
        ]
        """

    /** The server sends these to a browser only; the app still knows what each action means. */
    val adminAsksJSON = """
        [
          { "kind": "push_relay", "tier": "decision", "itemKey": "push_relay:question",
            "title": "Send reminders to the iPhone?", "body": "Through the HealthLog relay.", "subject": null,
            "actions": [
              { "labelKey": "admin.pushRelay.question.yes", "intent": "relay.yes" },
              { "labelKey": "admin.pushRelay.question.no", "intent": "relay.no" } ],
            "learnMore": { "labelKey": "daily.action.learnMore", "href": "https://docs.healthlog.dev/push-relay" } },
          { "kind": "server_setup", "tier": "decision", "itemKey": "server_setup:notice",
            "title": "Finish the server setup", "body": "Two steps are open.", "subject": null,
            "actions": [
              { "labelKey": "daily.action.setUp", "intent": "admin.setup.open", "href": "/onboarding/server" },
              { "labelKey": "daily.action.later", "intent": "admin.notice.later" } ],
            "learnMore": null }
        ]
        """

    fun digestJSON(asks: String?) = """
        { "generatedAt": "2026-11-27T07:00:00.000Z", "phase": "final", "sleepPending": false,
          "score": { "value": 78, "band": "green", "delta": 1, "numberBand": "green" },
          "topSignal": null, "briefingLead": null, "line": "A calm day.",
          "worthALook": [
            { "kind": "milestone", "itemKey": "milestone:steps", "title": "10,000 steps", "body": null,
              "status": "success", "actions": [], "moduleKey": null } ]${asks?.let { """, "asks": $it""" }.orEmpty()} }
        """

    val morningJSON = """
        {
          "lead": { "rank": 8, "key": "in_range", "text": "Everything is in range.", "language": "en" },
          "cards": [],
          "scores": {
            "sleep": { "ring": { "score": 64, "band": "yellow", "fresh": true, "asOfDay": "2026-11-27" },
                       "line": "6 h 05 min asleep", "href": "/insights/scores/sleep" },
            "readiness": { "ring": { "score": null, "band": null, "fresh": false, "asOfDay": "2026-11-24" },
                           "line": "Last 81 on Nov 24", "href": "/insights/scores/readiness" }
          },
          "generatedAt": "2026-11-27T07:00:00.000Z"
        }
        """

    /** From `MorningBlockLayoutTests`: the card "To do today" with every kind of row. */
    val fullDigestJSON = """
        {
          "generatedAt": "2026-11-26T07:00:00Z",
          "phase": "final",
          "sleepPending": false,
          "score": { "value": 78, "band": "green", "delta": 2, "steadyWeeks": 3 },
          "line": "A calm day.",
          "worthALook": [
            { "kind": "dose_window", "title": "Medication due", "body": "Ramipril is due today.", "status": "warning",
              "actions": [{ "labelKey": "daily.action.logDose", "intent": "dose.log", "href": "/medications" }],
              "moduleKey": "medications" },
            { "kind": "coach_checkin", "title": "Still on your walking plan?", "body": "Day 5 of 14.", "status": "info",
              "actions": [{ "labelKey": "daily.action.keep", "intent": "coach.checkin.keep:plan_1", "href": null },
                          { "labelKey": "daily.action.letGo", "intent": "coach.checkin.letGo:plan_1", "href": null }] },
            { "kind": "milestone", "itemKey": "milestone:30d", "title": "30 days logged", "body": "", "status": "success",
              "actions": [] }
          ],
          "today": [
            { "kind": "sleep", "label": "Sleep", "value": "7 h 20 min, close to your usual", "href": "/insights/sleep" },
            { "kind": "cycle", "label": "Cycle", "value": "Day 12", "href": "/cycle", "moduleKey": "cycle" },
            { "kind": "medications", "label": "Medications", "value": "3 of 5 taken", "href": "/medications", "moduleKey": "medications" },
            { "kind": "vitals", "label": "Vitals", "value": "3 in range", "href": "/insights" }
          ]
        }
        """

    val shortDigestJSON = """
        {
          "generatedAt": "2026-11-26T07:00:00Z",
          "phase": "final",
          "sleepPending": false,
          "score": null,
          "line": "A calm day.",
          "worthALook": [
            { "kind": "preventive_care", "title": "Check-up due", "body": "Dentist", "status": "info", "actions": [] }
          ],
          "today": [
            { "kind": "medications", "label": "Medications", "value": "3 of 5 taken", "href": "/medications", "moduleKey": "medications" },
            { "kind": "cycle", "label": "Cycle", "value": "Day 12", "href": "/cycle", "moduleKey": "cycle" }
          ]
        }
        """

    fun digest(asks: String?): DailyDigest = hlJson.decodeFromString(digestJSON(asks))
    fun digestOf(json: String): DailyDigest = hlJson.decodeFromString(json)
    fun morning(json: String = morningJSON): DailyMorning = hlJson.decodeFromString(json)
    fun asks(json: String): List<DailyAsk> = hlJson.decodeFromString(json)

    /** What a write went wrong with would look the same: a replacement that hits nothing fails here. */
    fun String.replacing(old: String, new: String): String {
        check(old in this) { "not in the fixture: $old" }
        return replace(old, new)
    }
}
