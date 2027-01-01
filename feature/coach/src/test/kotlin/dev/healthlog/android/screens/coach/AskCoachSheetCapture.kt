package dev.healthlog.android.screens.coach

import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.ComposeContentTestRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextInput
import dev.healthlog.android.designsystem.Sheet
import dev.healthlog.android.models.AIProvider
import dev.healthlog.android.screens.CoachWorld
import dev.healthlog.android.screens.tapTag
import dev.healthlog.android.screens.until
import dev.healthlog.android.screens.waitFor
import dev.healthlog.android.screens.waitForTag
import dev.healthlog.android.testing.capture.CaptureVariant
import dev.healthlog.android.testing.capture.ScreenCapture
import dev.healthlog.android.testing.capture.settle
import dev.healthlog.android.util.localized
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Test

private fun turn(vararg events: String) = "raw:" + events.joinToString("") { "data: $it\n\n" }

private const val DONE = """{"type":"done","conversationId":"c1","messageId":"m2","usage":{"totalTokens":812,"model":"m"}}"""
private const val WORDS = """{"type":"token","token":"You slept **7 h 10 min** on average over the last 30 days, a little more than in the month before."}"""

/** The sheet of the coach: before the first question, with an answer and what stands under it, and where there is none. */
class AskCoachSheetCapture(private val variant: CaptureVariant) : ScreenCapture(variant) {
    private val question get() = if (variant.language == "de") "Wie habe ich geschlafen?" else "How did I sleep?"

    private fun world(vararg answers: Pair<String, String>, silent: Set<String> = emptySet(), consents: Boolean = true) = CoachWorld(CoachWorld.account + answers, silent).apply {
        if (consents) container.aiConsentStore.grant(`for` = AIProvider.openai)
    }

    private fun sheet(name: String, world: CoachWorld, launch: CoachLaunch = CoachLaunch(), before: ComposeContentTestRule.() -> Unit) = capture(name, before = before) {
        LaunchedEffect(Unit) { world.load() }
        Sheet(isPresented = true, onDismiss = {}) { AskCoachSheet(world.container, launch, openAssistantSettings = {}) }
    }

    /** Types the question and sends it as a finger would. */
    private fun ComposeContentTestRule.ask(world: CoachWorld, text: String = question) {
        waitFor(hasSetTextAction())
        settle()
        onNode(hasSetTextAction()).performTextInput(text)
        waitForIdle()
        waitForTag("coach.composer.send")
        onNodeWithTag("coach.composer.send").performClick()
        until { world.container.overview.coachConversationStore.chat.isNotEmpty() }
    }

    private fun ComposeContentTestRule.settled(world: CoachWorld) = until { !world.container.overview.coachConversationStore.isResponding }

    @Test
    fun empty() {
        sheet("coach-empty", world()) { waitForTag("coach.composer") }
    }

    @Test
    fun seeded() {
        val screen = sheet("coach-seeded", world(), CoachLaunch(seed = question)) { waitFor(hasText(question)) }
        assertTrue(screen.elements.any { it.id == "coach.composer" })
    }

    @Test
    fun answered() {
        val world = world(
            "POST /api/insights/chat" to turn(
                """{"type":"activity","activity":{"id":"a1","phase":"reading","status":"running","label":"Sleep"}}""", WORDS,
                """{"type":"provenance","metricSource":{"windows":["last30days"],"metrics":["sleep"],"counts":{"sleep":28},"keyValues":[{"label":"Average","value":"7 h 10 min"}]}}""", DONE,
            ),
            "GET /api/insights/chat/c1/messages/m2/trail" to """{"trail":{"entries":[{"id":"a1","title":"Read the nights of the last 30 days","text":"28 nights"}],"recalled":[]}}""",
        )
        sheet("coach-answered", world) {
            ask(world)
            settled(world)
            tapTag("coach.trail.link")
            waitForTag("coach.trail.list")
        }
        assertEquals("one question, one request", 1, world.asked.count { it == "POST /api/insights/chat" })
    }

    /** A table wider than the bubble moves sideways, the words around it stay. */
    @Test
    fun answeredWithTable() {
        val table = """**Last nights**\n| Night | Sleep | Resting pulse | Note |\n| --- | ---: | ---: | --- |\n| Mon | 7 h 10 min | 58 bpm | |\n| Tue | 6 h 5 min | 63 bpm | Late dinner and a warm bedroom |\nTuesday was the shortest."""
        val world = world("POST /api/insights/chat" to turn("""{"type":"token","token":"$table"}""", DONE))
        sheet("coach-table", world) {
            ask(world)
            settled(world)
        }
    }

    @Test
    fun trailRefused() {
        val world = world("POST /api/insights/chat" to turn("""{"type":"activity","activity":{"id":"a1","phase":"reading","status":"running","label":"Sleep"}}""", WORDS, DONE))
        sheet("coach-trail-refused", world) {
            ask(world)
            settled(world)
            tapTag("coach.trail.link")
            waitForTag("coach.trail.retry")
        }
    }

    @Test
    fun responding() {
        val world = world(silent = setOf("POST /api/insights/chat"))
        sheet("coach-responding", world) {
            ask(world)
            until { world.container.overview.coachConversationStore.isResponding }
        }
    }

    @Test
    fun suggestion() {
        val world = world("POST /api/insights/chat" to suggested())
        sheet("coach-suggestion", world) {
            ask(world)
            waitFor(hasText(localized("coach.reminderSuggestion.title")))
        }
    }

    @Test
    fun suggestionAccepted() {
        val world = world("POST /api/insights/chat" to suggested(), "POST /api/coach/reminder-suggestions" to "{}")
        sheet("coach-suggestion-accepted", world) {
            ask(world)
            val accept = hasText(localized("coach.reminderSuggestion.accept"))
            waitFor(accept)
            onNode(accept).performClick()
            waitFor(hasText(localized("coach.reminderSuggestion.accepted")))
        }
        assertEquals("one tap, one request", 1, world.asked.count { it == "POST /api/coach/reminder-suggestions" })
    }

    private fun suggested() = turn(WORDS, """{"type":"suggestion","suggestion":{"cadenceId":"weight-weekly","measurementType":"WEIGHT","label":"Weekly"}}""", DONE)

    @Test
    fun memoryProposal() {
        val world = world(
            "POST /api/insights/chat" to turn(WORDS, """{"type":"memoryNote","note":{"proposal":true,"proposalId":"p1","category":"goal","fact":"Would like to be in bed by eleven."}}""", DONE),
        )
        sheet("coach-memory", world) {
            ask(world)
            waitForTag("coach.proposal.accept")
        }
    }

    @Test
    fun planProposal() {
        val world = world(
            "POST /api/insights/chat" to turn(
                WORDS, """{"type":"planProposal","proposal":{"planId":"pl1","reviewInDays":14,"ifCue":"When I have dinner","thenAction":"I put the phone away","target":"5 evenings a week"}}""", DONE,
            ),
        )
        sheet("coach-plan", world) {
            ask(world)
            waitForTag("coach.proposal.accept")
        }
    }

    /** Whom to call stands there and nothing was sent. */
    @Test
    fun crisis() {
        val world = world()
        val screen = sheet("coach-crisis", world) {
            ask(world, if (variant.language == "de") "Ich will nicht mehr leben" else "I want to kill myself")
            waitForTag("coach.crisis.card")
        }
        val call = screen.elements.single { it.id == "coach.crisis.callEmergency" }
        assertTrue("the number to call is in view at every text size", call.visible && call.frame.y > 100 && call.frame.y + call.frame.height < 800)
        assertFalse(world.asked.any { it == "POST /api/insights/chat" })
    }

    @Test
    fun refused() {
        val world = world()
        sheet("coach-refused", world) {
            ask(world)
            until { world.container.overview.coachConversationStore.lastError != null }
        }
    }

    /** Nobody agreed yet that the server asks its provider. */
    @Test
    fun consentNeeded() {
        sheet("coach-consent-needed", world(consents = false)) { waitForTag("coach.source.commit") }
    }

    @Test
    fun turnedOff() {
        sheet("coach-turned-off", world("GET /api/auth/me" to CoachWorld.me("""{"available":false,"reason":"operator_disabled","onDeviceAllowed":false}"""))) {
            waitFor(hasText(localized("The Coach is turned off on your server.")))
        }
    }

    @Test
    fun `a suggestion is asked as it stands`() {
        assumeTrue(variant == CaptureVariant.englishDark)
        val world = world("POST /api/insights/chat" to turn(WORDS, DONE))
        drive({
            LaunchedEffect(Unit) { world.load() }
            Sheet(isPresented = true, onDismiss = {}) { AskCoachSheet(world.container, CoachLaunch(), openAssistantSettings = {}) }
        }) {
            waitFor(hasText(localized("How is my sleep?")))
            settle()
            onNode(hasText(localized("How is my sleep?"))).performScrollTo().performClick()
            until { world.container.overview.coachConversationStore.chat.size == 2 }
        }
        assertEquals(localized("How is my sleep?"), world.container.overview.coachConversationStore.chat.first().content)
    }
}
