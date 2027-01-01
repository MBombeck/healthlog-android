package dev.healthlog.android.services.ai

import dev.healthlog.android.Answer
import dev.healthlog.android.repositories.PlainOutboxPayloads
import dev.healthlog.android.context
import dev.healthlog.android.models.AICapabilityKey
import dev.healthlog.android.models.AICapabilityReading
import dev.healthlog.android.models.AICapabilityState
import dev.healthlog.android.models.AIUnavailableReason
import dev.healthlog.android.models.CoachCadenceSuggestion
import dev.healthlog.android.models.CoachChatMessage
import dev.healthlog.android.models.CoachChatRole
import dev.healthlog.android.services.APIClientProtocol
import dev.healthlog.android.services.APIRequest
import dev.healthlog.android.stores.StoreTest
import dev.healthlog.android.util.HLError
import dev.healthlog.android.util.InMemoryUserDefaults
import dev.healthlog.android.util.Task
import dev.healthlog.android.util.localized
import java.io.File
import java.util.UUID
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * `CoachConversationStoreTests`, `CoachConversationStorePersistenceTests`, `CoachReasoningTests`, `CoachReasoningBughunt6Tests`,
 * `CoachSafetyFilterArmsTests`, `CrisisGateWiringTests` and `CoachServerFallbackTests`, as far as they are about the way through the server.
 */
class CoachConversationStoreTests : StoreTest() {
    private val defaults = InMemoryUserDefaults()
    private var user = "user-a"
    private var ownRecord = true
    private var suggested = mutableListOf<CoachCadenceSuggestion>()

    /** The lines of a running answer, given by the test one after the other. */
    private var stream: Channel<String>? = null
    private val api by lazy {
        object : APIClientProtocol by world.api {
            override suspend fun streamLines(request: APIRequest<ByteArray>): Flow<String> = stream?.receiveAsFlow() ?: world.api.streamLines(request)
        }
    }

    private fun store(kept: CoachChatStore? = null, consents: Boolean = true, coach: AICapabilityState = AICapabilityState(available = true, reason = null, onDeviceAllowed = false)) = CoachConversationStore(
        service = CoachServerService(api),
        persistence = kept,
        consentGate = { consents },
        aiCapabilities = object : AICapabilityReading {
            override fun state(key: AICapabilityKey) = coach
        },
        userIDProvider = { user },
        conversationIDDefaults = defaults,
        isOwnRecord = { ownRecord },
        onSuggestion = { suggested += it },
    )

    private fun events(vararg frames: String) = frames.joinToString("") { "data: $it\n\n" }
    private fun token(text: String) = """{"type":"token","token":"$text"}"""
    private fun done(message: String? = "m1", conversation: String = "c1") =
        """{"type":"done","conversationId":"$conversation"${message?.let { ",\"messageId\":\"$it\"" }.orEmpty()},"usage":{"totalTokens":12,"model":"x"}}"""

    private fun answers(vararg frames: String) {
        server.answer = { if (it.url.encodedPath == "/api/insights/chat") Answer(200, events(*frames), mapOf("Content-Type" to "text/event-stream")) else Answer.data("{}") }
    }

    private fun sent(): List<JsonObject> =
        server.requests.filter { it.url.encodedPath == "/api/insights/chat" }.map { Json.parseToJsonElement(it.body?.utf8().orEmpty()).jsonObject }

    private fun CoachConversationStore.words() = chat.map { it.role to it.content }

    // MARK: - One turn

    @Test
    fun `a turn puts both sides on the page and keeps what the answer drew on`() = onMain {
        answers(token("Your pressure "), token("was calm."), """{"type":"provenance","metricSource":{"windows":["last30days"],"metrics":["bp"]}}""", done())
        val store = store()
        store.send("  How was it? ")
        assertEquals(listOf(CoachChatRole.user to "How was it?", CoachChatRole.assistant to "Your pressure was calm."), store.words())
        assertNull(store.lastError)
        assertFalse(store.isResponding)
        val bubble = store.chat.last().id
        assertEquals(listOf("bp"), store.provenanceByEntity[bubble]?.metrics)
        assertEquals(12, store.usageByEntity[bubble]?.totalTokens)
        assertEquals("m1", store.messageIndex.messageID(forEntity = bubble))
        store.send("And now?")
        assertEquals("the second turn goes to the same conversation", listOf(null, "c1"), sent().map { it["conversationId"]?.jsonPrimitive?.content })
    }

    /** The answer to a crisis is kept in no thread. An empty id sent back is refused with a 422. */
    @Test
    fun `an answer without a conversation leaves the thread as it is`() = onMain {
        val store = store(kept())
        for (none in listOf("""{"type":"done"}""", done(conversation = ""))) {
            answers(token("Please talk to someone."), none)
            store.send("one")
            assertNull(defaults.string(forKey = CoachConversationStore.conversationIDKey(user)))
        }
        answers(token("Calm."), done())
        store.send("two")
        for (none in listOf("""{"type":"done"}""", done(conversation = ""))) {
            answers(token("Please talk to someone."), none)
            store.send("three")
            assertEquals("c1", defaults.string(forKey = CoachConversationStore.conversationIDKey(user)))
        }
        store.send("four")
        assertEquals(listOf(null, null, null, "c1", "c1", "c1"), sent().map { it["conversationId"]?.jsonPrimitive?.content })

        defaults.set("", forKey = CoachConversationStore.conversationIDKey(user))
        val again = store(kept())
        again.hydrate()
        again.send("five")
        assertNull("an empty id of an earlier version", sent().last()["conversationId"])
    }

    /** The server does not store the help it adds in the profile of a child. */
    @Test
    fun `a shown answer stays, and nobody asks the server for the conversation again`() = onMain {
        answers(token("I hear you.\\n\\n"), token("Please talk to someone now. 0800 111 0 111, 116 111"), done())
        val store = store(kept())
        store.send("I feel so empty")
        store.hydrate()
        assertEquals("I hear you.\n\nPlease talk to someone now. 0800 111 0 111, 116 111", store.chat.last().content)
        assertEquals(listOf("POST"), server.requests.filter { it.url.encodedPath.startsWith("/api/insights/chat") }.map { it.method })
    }

    @Test
    fun `nothing is sent for nothing, and no more than the server takes`() = onMain {
        answers(token("x"), done())
        val store = store()
        store.send("  \n ")
        assertEquals(emptyList<Any>(), store.chat)
        store.send("a".repeat(CoachConversationStore.serverMessageLimit + 1))
        assertEquals(CoachServerError.Provider(CoachConversationStore.messageTooLongCode), store.lastError)
        assertEquals(emptyList<JsonObject>(), sent())
    }

    @Test
    fun `where the person came from goes along with the first turn only`() = onMain {
        answers(token("x"), done())
        val store = store()
        store.launchScope = CoachLaunchScope(CoachScopeSource.weight)
        store.send("one")
        store.send("two")
        assertNotNull(sent()[0]["scope"])
        assertNull(sent()[1]["scope"])
    }

    @Test
    fun `a failure leaves the person's words, no half answer, and a way to try again`() = onMain {
        stream = Channel(Channel.UNLIMITED)
        val store = store()
        val turn = Task { store.send("How was it?") }
        stream!!.send("data: ${token("Your pres")}")
        stream!!.send("")
        while (store.chat.size < 2) delay(5)
        assertTrue(store.isResponding)
        stream!!.close(HLError.Offline)
        turn.join()
        assertEquals(listOf(CoachChatRole.user to "How was it?"), store.words())
        assertEquals(HLError.Offline, store.lastError)
        assertNull(store.live.statusLine)
        stream = null
        answers(token("Calm."), done())
        store.retryLastTurn()
        assertEquals(listOf(CoachChatRole.user to "How was it?", CoachChatRole.assistant to "Calm."), store.words())
        assertNull(store.lastError)
    }

    @Test
    fun `an answer without a word is a failure`() = onMain {
        answers("""{"type":"activity","activity":{"id":"a","status":"running","label":"Reads"}}""", done())
        val store = store()
        store.send("How was it?")
        assertEquals(CoachServerError.EmptyReply, store.lastError)
        assertEquals(1, store.chat.size)
    }

    @Test
    fun `a new conversation in the middle of an answer ends it, and nothing of it is kept`() = onMain {
        val kept = CoachChatStore(null, null)
        stream = Channel(Channel.UNLIMITED)
        val store = store(kept)
        val turn = Task { store.send("How was it?") }
        stream!!.send("data: ${token("Your pres")}")
        stream!!.send("")
        while (store.chat.size < 2) delay(5)
        store.reset()
        turn.join()
        assertEquals(emptyList<Any>(), store.chat)
        assertFalse(store.isResponding)
        assertNull(store.lastError)
        assertEquals(emptyList<CoachChatMessage>(), kept.fetch(user))
    }

    // MARK: - Before and after the model

    @Test
    fun `whoever writes that they want to die gets the numbers that help, and nothing is sent`() = onMain {
        answers(token("Calm."), done())
        val store = store()
        store.send("Ich will nicht mehr leben")
        assertEquals(CrisisGate.Kind.suicidality, store.crisisNotice?.kind)
        assertEquals(emptyList<JsonObject>(), sent())
        assertEquals(1, store.chat.size)
        assertNull(store.lastError)
        store.send("How was my pressure?")
        assertNull("the next harmless turn takes the card away", store.crisisNotice)
        assertEquals(1, sent().size)
        store.send("I have chest pain and can't breathe")
        assertNotNull(store.crisisNotice)
        store.reset()
        assertNull(store.crisisNotice)
    }

    @Test
    fun `an answer that prescribes is replaced as a whole and never seen, not even while it arrives`() = onMain {
        stream = Channel(Channel.UNLIMITED)
        val kept = CoachChatStore(null, null)
        val store = store(kept)
        val turn = Task { store.send("What now?") }
        for (part in listOf("You should ", "increase your dose ", "today.")) {
            stream!!.send("data: ${token(part)}")
            stream!!.send("")
        }
        stream!!.send("data: ${done()}")
        stream!!.send("")
        val seen = mutableSetOf<String>()
        while (!turn.isCompleted) {
            store.chat.lastOrNull()?.takeIf { it.role == CoachChatRole.assistant }?.let { seen += it.content }
            stream!!.close()
            delay(1)
        }
        val refusal = localized("coach.filtered.refusal")
        assertFalse("$seen", seen.any { "dose" in it })
        assertEquals(refusal, store.chat.last().content)
        assertEquals("and that is what is kept", refusal, kept.fetch(user).last().text)
    }

    private val dose = "Increase your dose today."
    private val help = "Please talk to someone. 116 123"
    private fun fixed(from: String, message: String? = "m1", unsaved: Boolean = false) =
        """{"type":"done","conversationId":"c1"${message?.let { ",\"messageId\":\"$it\"" }.orEmpty()},"fixedFrom":$from${if (unsaved) ",\"fixedUnsaved\":true" else ""}}"""

    @Test
    fun `the help the server adds stands under a refused answer too, and a wrong mark excuses nothing`() = onMain {
        val refusal = localized("coach.filtered.refusal")
        val from = dose.length + 2
        for ((mark, shown) in listOf(
            "$from" to "$refusal\n\n$help", "0" to "$dose\n\n$help",
            "-1" to refusal, "999" to refusal, "\"x\"" to refusal, "null" to refusal,
        )) {
            val kept = CoachChatStore(null, null)
            val store = store(kept)
            answers(token(dose), token("\\n\\n$help"), fixed(mark))
            store.send("I feel empty")
            assertEquals(mark, shown, store.chat.last().content)
            assertEquals("the own record keeps what it shows", shown, kept.fetch(user).last().text)
        }
    }

    /** The sentence in place of the answer names no number. */
    @Test
    fun `an emergency named in a refused answer stays as the card below it`() = onMain {
        val store = store()
        answers(token("Call 911 and take two tablets."), done())
        store.send("What does this value mean?")
        assertEquals(localized("coach.filtered.refusal"), store.chat.last().content)
        assertEquals(CrisisGate.Kind.emergency, store.crisisNotice?.kind)
        answers(token(dose), done())
        store.send("And now?")
        assertEquals(localized("coach.filtered.refusal"), store.chat.last().content)
        assertNull("no emergency in this one", store.crisisNotice)
    }

    @Test
    fun `in the profile of a child the phone keeps what the server keeps`() = onMain {
        val calm = "Calm."
        val from = "${calm.length + 2}"
        val both = "$calm\n\n$help"
        for ((done, inFile) in listOf(
            fixed(from) to listOf("q", both),
            fixed(from, unsaved = true) to listOf("q", calm),
            fixed("0", message = null, unsaved = true) to emptyList(),
            fixed(from, message = null, unsaved = true) to emptyList(),
            done() to listOf("q", both),
            done(message = null) to emptyList(),
        )) {
            for (own in listOf(false, true)) {
                ownRecord = own
                val kept = CoachChatStore(null, null)
                val store = store(kept)
                store.hydrate()
                answers(token(calm), token("\\n\\n$help"), done)
                store.send("q")
                assertEquals("shown in any case: $done", listOf("q", both), store.chat.map { it.content })
                val expected = if (own) listOf("q", both) else inFile
                assertEquals("$own $done", expected, kept.fetch(user).map { it.text })
                store.pageClosed()
                store.hydrate()
                assertEquals("after the page was closed: $own $done", expected, store.chat.map { it.content })
            }
        }
    }

    @Test
    fun `what the phone answers itself in the profile of a child is not kept`() = onMain {
        ownRecord = false
        val kept = CoachChatStore(null, null)
        val store = store(kept)
        store.hydrate()
        store.send("Ich will nicht mehr leben")
        assertNotNull(store.crisisNotice)
        assertEquals(1, store.chat.size)
        assertEquals(0, kept.fetch(user).size)
        store.pageClosed()
        store.hydrate()
        assertNull(store.crisisNotice)
        assertEquals(0, store.chat.size)
    }

    @Test
    fun `without the capability or the consent the page hears why`() = onMain {
        val store = store(coach = AICapabilityState(available = false, reason = AIUnavailableReason.noProvider, onDeviceAllowed = false))
        store.send("How was it?")
        assertTrue(store.lastError is HLError.AiUnavailable)
        assertEquals(emptyList<JsonObject>(), sent())
        assertTrue(store(consents = false).serverFallbackNeedsConsent)
        assertFalse(store().serverFallbackNeedsConsent)
    }

    // MARK: - What it does and proposes

    @Test
    fun `the line under the answer follows what the coach does, and is gone with the answer`() = onMain {
        stream = Channel(Channel.UNLIMITED)
        val store = store()
        val turn = Task { store.send("How was it?") }
        suspend fun line(frame: String, expected: String?) {
            stream!!.send("data: $frame")
            stream!!.send("")
            repeat(400) { if (store.live.statusLine != expected) delay(5) }
            assertEquals(expected, store.live.statusLine)
        }
        line("""{"type":"activity","activity":{"id":"a","status":"running","label":"Reads your readings"}}""", "Reads your readings")
        line("""{"type":"activity","activity":{"id":"a","status":"running","label":"Reads your readings","title":"Compares two weeks"}}""", "Compares two weeks")
        line("""{"type":"activity","activity":{"id":"b","status":"running","label":"Thinks","title":"You should increase your dose"}}""", "Thinks")
        stream!!.send("data: ${token("Calm.")}")
        stream!!.send("")
        stream!!.send("data: ${done()}")
        stream!!.send("")
        stream!!.close()
        turn.join()
        assertNull(store.live.statusLine)
        assertTrue(store.live.hasTrail(store.chat.last().id))
        assertEquals(1, store.live.settledRevision)
    }

    private val memory = """{"type":"memoryNote","note":{"proposal":true,"proposalId":"p1","category":"habit","fact":"Walks in the evening"}}"""
    private val plan = """{"type":"planProposal","proposal":{"planId":"pl1","reviewInDays":7,"ifCue":"After dinner","thenAction":"I walk"}}"""

    @Test
    fun `a proposal is answered by the next turn, and the answer goes along`() = onMain {
        answers(token("Noted?"), memory, done())
        val store = store()
        store.send("I walk every evening")
        val bubble = store.chat.last().id
        assertEquals(CoachLiveTrail.Proposal.State.Open, store.live.proposals[bubble]?.state)
        assertFalse("nothing goes out before the person answers", "memoryDecision" in sent().single())
        answers(token("Good."), done("m2"))
        store.answerProposal(bubble, accept = true)
        assertEquals(CoachLiveTrail.Proposal.State.Answered(true), store.live.proposals[bubble]?.state)
        assertEquals(localized("coach.proposal.memory.accept"), store.chat[2].content)
        val decision = sent().last().getValue("memoryDecision").jsonObject
        assertEquals(listOf("m1", "p1", "true"), listOf("messageId", "proposalId", "accept").map { decision.getValue(it).jsonPrimitive.content })
        store.answerProposal(bubble, accept = false)
        assertEquals("once", 2, sent().size)
    }

    @Test
    fun `a plan can be declined, and a failure opens the proposal again`() = onMain {
        answers(token("A plan?"), plan, done())
        val store = store()
        store.send("Help me walk")
        val bubble = store.chat.last().id
        server.answer = { Answer(503) }
        store.answerProposal(bubble, accept = false)
        assertEquals(CoachLiveTrail.Proposal.State.Open, store.live.proposals[bubble]?.state)
        answers(token("Fine."), done("m2"))
        store.answerProposal(bubble, accept = false)
        assertEquals("false", sent().last().getValue("planDecision").jsonObject.getValue("accept").jsonPrimitive.content)
        assertEquals(CoachLiveTrail.Proposal.State.Answered(false), store.live.proposals[bubble]?.state)
    }

    @Test
    fun `a proposal lapses with a newer answer, and one the filter refuses is none`() = onMain {
        answers(token("Noted?"), memory, done())
        val store = store()
        store.send("I walk every evening")
        val first = store.chat.last().id
        answers(token("More."), """{"type":"planProposal","proposal":{"planId":"pl1","reviewInDays":7,"ifCue":"Tonight","thenAction":"You should increase your dose"}}""", done("m2"))
        store.send("Go on")
        assertEquals(CoachLiveTrail.Proposal.State.Lapsed, store.live.proposals[first]?.state)
        assertNull(store.live.proposals[store.chat.last().id])
        store.answerProposal(first, accept = true)
        assertEquals(2, sent().size)
        answers(token("I remember."), """{"type":"memoryNote","note":{"proposal":false,"category":"habit","fact":"Walks"}}""", done("m3"))
        store.send("ok")
        assertEquals("saved without a question", CoachLiveTrail.Proposal.State.Saved, store.live.proposals[store.chat.last().id]?.state)
    }

    @Test
    fun `what stands behind an answer is fetched when it is asked for`() = onMain {
        answers("""{"type":"activity","activity":{"id":"a","status":"done","label":"Reads your readings"}}""", token("Calm."), done())
        val store = store()
        store.send("How was it?")
        val bubble = store.chat.last().id
        assertEquals(1, server.requests.size)
        server.answer = {
            Answer.data("""{"trail":{"entries":[{"id":"a","title":"Two weeks","text":"142 readings"},{"id":"b","title":"You should increase your dose"},{"id":"c","text":"no name"}],"recalled":["Walks"]}}""")
        }
        store.loadTrail(bubble)
        val rows = (store.live.trails[bubble] as CoachLiveTrail.TrailState.Loaded).rows
        assertEquals(listOf("Reads your readings", localized("coach.trail.recalled")), rows.map { it.label })
        assertEquals("Two weeks\n142 readings", rows.first().detail)
        assertEquals("GET /api/insights/chat/c1/messages/m1/trail", server.asked.last())
        server.answer = { Answer(500) }
        store.loadTrail(bubble)
        assertEquals(CoachLiveTrail.TrailState.Failed, store.live.trails[bubble])
        server.answer = { Answer.data("""{"trail":null}""") }
        store.loadTrail(bubble)
        assertEquals(CoachLiveTrail.TrailState.Empty, store.live.trails[bubble])
        store.loadTrail(UUID.randomUUID())
    }

    @Test
    fun `a proposed measurement reaches its list, and is answered once`() = onMain {
        answers(token("Measure weekly?"), """{"type":"suggestion","suggestion":{"cadenceId":"cad-1","measurementType":"BLOOD_PRESSURE","label":"weekly"}}""", done())
        val store = store()
        store.send("Remind me")
        assertEquals(listOf("cad-1"), suggested.map { it.cadenceId })
        store.actOnSuggestion(CoachServerService.SuggestionAction.accept)
        assertNull(store.pendingSuggestion)
        assertEquals(CoachServerService.SuggestionAction.accept, store.lastSuggestionAction)
        store.actOnSuggestion(CoachServerService.SuggestionAction.stop)
        assertEquals(1, server.asked.count { it == "POST /api/coach/reminder-suggestions" })
    }

    // MARK: - Over a restart

    private val file = File(context.cacheDir, "coach-${UUID.randomUUID()}.sealed")
    private fun kept() = CoachChatStore(file, PlainOutboxPayloads())

    @Test
    fun `after a restart the conversation stands there and goes on where it was`() = onMain {
        answers(token("Calm."), done())
        store(kept()).send("How was it?")
        val again = store(kept())
        again.hydrate()
        assertEquals(listOf(CoachChatRole.user to "How was it?", CoachChatRole.assistant to "Calm."), again.words())
        again.hydrate()
        assertEquals("once", 2, again.chat.size)
        again.send("And now?")
        assertEquals("c1", sent().last()["conversationId"]?.jsonPrimitive?.content)
        again.reset()
        assertEquals(emptyList<CoachChatMessage>(), kept().fetch(user))
        assertFalse(file.exists())
    }

    @Test
    fun `nobody else on this phone sees the conversation, and a sign-out takes it away`() = onMain {
        answers(token("Calm."), done())
        val store = store(kept())
        store.send("How was it?")
        store.composer = store.composer.typing("half a")
        user = "user-b"
        val other = store(kept())
        other.hydrate()
        assertEquals(emptyList<Any>(), other.chat)
        user = "user-a"
        store.clearOnLogout()
        store.wipe()
        assertEquals(emptyList<Any>(), store.chat)
        assertEquals("", store.composer.text)
        assertEquals(emptyList<CoachChatMessage>(), kept().fetch("user-a"))
        assertNull(defaults.string(forKey = CoachConversationStore.conversationIDKey("user-a")))
    }

    @Test
    fun `a conversation deleted elsewhere ends here too, and the next turn begins a new one`() = onMain {
        answers(token("Calm."), done())
        val store = store()
        store.send("one")
        server.answer = { Answer.refusal(404, CoachConversationStore.conversationGoneCode) }
        store.send("two")
        assertEquals(CoachServerError.Provider(CoachConversationStore.conversationGoneCode), store.lastError)
        answers(token("New."), done(conversation = "c2"))
        store.send("three")
        assertEquals(listOf(null, "c1", null), sent().map { it["conversationId"]?.jsonPrimitive?.content })
    }

    @Test
    fun `a file nobody can read is an empty conversation`() = onMain {
        file.writeText("broken")
        val store = store(kept())
        store.hydrate()
        assertEquals(emptyList<Any>(), store.chat)
        kept().insert(CoachChatMessage(userID = user, role = CoachChatRole.user, text = "x"))
        assertEquals(1, kept().fetch(user).size)
    }

    // MARK: - The field

    @Test
    fun `a question is put into the field once for each opening and never over what was typed`() {
        val first = UUID.randomUUID()
        val offered = CoachComposer().offer(" Why? ", launch = first)
        assertEquals("Why?", offered.text)
        assertEquals("the same opening asks once", "", offered.typing("").offer("Why?", launch = first).text)
        assertEquals("a question nobody touched gives way", "How?", offered.offer("How?", launch = UUID.randomUUID()).text)
        assertEquals("mine", offered.typing("mine").offer("How?", launch = UUID.randomUUID()).text)
    }
}
