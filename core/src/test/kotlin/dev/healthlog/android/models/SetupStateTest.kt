package dev.healthlog.android.models

import dev.healthlog.android.util.InMemoryUserDefaults
import dev.healthlog.android.util.KnownServerVersion
import dev.healthlog.android.util.hlJson
import kotlinx.serialization.json.JsonElement
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** The setup state of server 1.50 on the wire. Cases of `SetupStateDecodingTests` and `SetupFlowPlanTests`. */
class SetupStateTest {
    private fun decode(json: String): SetupState = hlJson.decodeFromString<SetupState>(json)

    @Test
    fun `the state decodes as the server answers it, and the instance half is not read`() {
        val state = decode(meOnUnits)
        assertEquals(SetupState.FlowStatus.pending, state.person.status)
        assertEquals("units", state.person.currentStep)
        assertEquals(listOf("you", "sources", "reminders", "ai"), state.person.segments.map { it.id })
        assertEquals(listOf("who", "areas", "units", "sources", "reminders", "ai"), state.person.screens.map { it.id })
        assertEquals(SetupState.ScreenStatus.done, state.person.screens.first().status)
        assertTrue(state.person.planned && state.person.cardShown && !state.person.cardDismissed)
        assertEquals(8, state.person.tasks.size)
        assertEquals("resume", state.person.tasks.first().id)
        assertEquals(SetupState.RelayOffer.undecided, state.offers.relay)
        assertTrue(state.offers.ai)
    }

    @Test
    fun `a task carries status, value, deadline and count`() {
        val tasks = decode(meOnUnits).person.tasks.associateBy { it.id }
        val factor = tasks.getValue("second-factor")
        assertEquals(SetupState.TaskStatus.warning, factor.status)
        assertNotNull(factor.deadline)
        assertFalse(factor.isSettled)
        val coach = tasks.getValue("coach")
        assertEquals("off", coach.value)
        assertTrue("a no is settled", coach.isSettled)
        val group = hlJson.decodeFromString<SetupState.TaskRow>("""{"id":"services","status":"done","value":null,"deadline":null,"count":{"done":2,"total":3}}""")
        assertEquals(SetupState.TaskRow.Count(done = 2, total = 3), group.count)
        val dated = hlJson.decodeFromString<SetupState.TaskRow>(
            """{"id":"second-factor","status":"todo","value":null,"deadline":null,"deadlineDate":"2026-12-24","deadlineTimeZone":"Europe/Berlin","count":null}""",
        )
        assertEquals("2026-12-24", dated.deadlineDate)
        assertEquals("Europe/Berlin", dated.deadlineTimeZone)
        assertTrue(dated.hasDeadline)
    }

    @Test
    fun `ids and words this build does not know are kept or fall back`() {
        val state = decode(
            """
            {"person":{"status":"paused","currentStep":"consent-2027","segments":[
              {"id":"legal","screens":[{"id":"consent-2027","status":"waiting"}]}],
              "planned":true,"cardShown":false,"cardDismissed":true,
              "tasks":[{"id":"new-task","status":"blocked","value":"soon","deadline":null,"count":null}]},
             "instance":null,"offers":{"relay":"later","ai":false}}
            """,
        )
        assertEquals(SetupState.FlowStatus.unknown, state.person.status)
        assertEquals("consent-2027", state.person.currentStep)
        assertEquals(SetupState.ScreenStatus.unknown, state.person.screens.first().status)
        assertEquals(SetupState.TaskStatus.unknown, state.person.tasks.first().status)
        assertTrue(state.person.cardDismissed)
        assertEquals(SetupState.RelayOffer.unknown, state.offers.relay)
    }

    @Test
    fun `whether the first run is owed stands beside the person or in it, and absent says nothing`() {
        assertNull(decode(meOnUnits).firstRunOwed)
        assertEquals(true, decode(meOnUnits.replace("\"instance\": null,", "\"instance\": null, \"firstRunOwed\": true,")).firstRunOwed)
        assertEquals(false, decode(meOnUnits.replace("\"planned\": true,", "\"planned\": true, \"firstRunOwed\": false,")).firstRunOwed)
    }

    @Test
    fun `each answer holds exactly the fields its step takes`() {
        fun check(json: String, answer: SetupAnswer) = assertEquals(
            hlJson.parseToJsonElement(json), hlJson.encodeToJsonElement(SetupAnswer.Serializer, answer),
        )
        check("""{"step":"who","recordTarget":"both"}""", SetupAnswer.Who(recordTarget = "both"))
        check("""{"step":"areas","areas":["glucose","sleep"]}""", SetupAnswer.Areas(listOf("glucose", "sleep")))
        check(
            """{"step":"units","units":{"unitPreference":"metric","timezone":"Europe/Berlin"}}""",
            SetupAnswer.Units(unitPreference = "metric", glucoseUnit = null, timezone = "Europe/Berlin"),
        )
        check(
            """{"step":"units","units":{"unitPreference":"imperial","glucoseUnit":"mmol/L"}}""",
            SetupAnswer.Units(unitPreference = "imperial", glucoseUnit = "mmol/L", timezone = null),
        )
        check("""{"step":"sources","sources":[]}""", SetupAnswer.Sources(emptyList()))
        check("""{"step":"reminders"}""", SetupAnswer.Reminders)
        check("""{"step":"ai"}""", SetupAnswer.Ai)
        check("""{"step":"ai","status":"skipped"}""", SetupAnswer.Skipped(step = "ai"))
        check("""{"step":"confirm"}""", SetupAnswer.Confirm(managedRecordId = null))
        check("""{"step":"confirm","managedRecordId":"rec_1"}""", SetupAnswer.Confirm(managedRecordId = "rec_1"))
        val patch: JsonElement = hlJson.encodeToJsonElement(SetupPatchRequest.serializer(), SetupPatchRequest(cardDismissed = true))
        assertEquals(hlJson.parseToJsonElement("""{"cardDismissed":true}"""), patch)
    }

    @Test
    fun `an answer of the account without a ledger is none, and a broken field costs only itself`() {
        assertNull(hlJson.decodeFromString<AuthMeSetupLedger>("""{"id":"user-1"}""").onboarding)
        val ledger = hlJson.decodeFromString<AuthMeSetupLedger>(
            """{"onboarding":{"needs":{"recordTarget":7,"areas":["glucose",3],"units":{"unitPreference":"metric"}}}}""",
        ).onboarding
        assertEquals(SetupLedger.Needs(recordTarget = null, areas = listOf("glucose"), units = SetupLedger.Units(unitPreference = "metric")), ledger?.needs)
    }

    @Test
    fun `the remembered key is read from the last answer about the version, and unknown is closed`() {
        val defaults = InMemoryUserDefaults()
        assertFalse(SetupFeature.isOpen(defaults))
        defaults.set(listOf("daily.asks", SetupFeature.key), forKey = KnownServerVersion.capabilitiesDefaultsKey)
        assertTrue(SetupFeature.isOpen(defaults))
        assertFalse(SetupFeature.isOpen(listOf("daily.asks")))
    }

    companion object {
        /** `SetupFixtures.meOnUnits`. */
        val meOnUnits = """
            {
              "person": {
                "status": "pending",
                "currentStep": "units",
                "segments": [
                  {"id": "you", "screens": [
                    {"id": "who", "status": "done"}, {"id": "areas", "status": "done"}, {"id": "units", "status": "pending"}]},
                  {"id": "sources", "screens": [{"id": "sources", "status": "pending"}]},
                  {"id": "reminders", "screens": [{"id": "reminders", "status": "pending"}]},
                  {"id": "ai", "screens": [{"id": "ai", "status": "pending"}]}
                ],
                "planned": true,
                "cardShown": true,
                "cardDismissed": false,
                "tasks": [
                  {"id": "resume", "status": "todo", "value": null, "deadline": null, "count": null},
                  {"id": "medication", "status": "done", "value": null, "deadline": null, "count": null},
                  {"id": "second-factor", "status": "warning", "value": null, "deadline": "2026-12-01T00:00:00.000Z", "count": null},
                  {"id": "about-you", "status": "todo", "value": null, "deadline": null, "count": null},
                  {"id": "reading", "status": "todo", "value": null, "deadline": null, "count": null},
                  {"id": "source", "status": "todo", "value": null, "deadline": null, "count": null},
                  {"id": "second-channel", "status": "todo", "value": null, "deadline": null, "count": null},
                  {"id": "coach", "status": "declined", "value": "off", "deadline": null, "count": null}
                ]
              },
              "instance": null,
              "offers": {"relay": "undecided", "ai": true}
            }
        """.trimIndent()
    }
}
