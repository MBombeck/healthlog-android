package dev.healthlog.android.screens.search

import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.ComposeContentTestRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.text.font.FontWeight
import dev.healthlog.android.screens.CoachWorld
import dev.healthlog.android.screens.tapTag
import dev.healthlog.android.screens.waitFor
import dev.healthlog.android.screens.waitForTag
import dev.healthlog.android.stores.RecordSearchHit
import dev.healthlog.android.stores.RecordSearchKind
import dev.healthlog.android.stores.RecordSearchPage
import dev.healthlog.android.stores.RecordSearchStore
import dev.healthlog.android.stores.RecordSearchText
import dev.healthlog.android.testing.capture.CaptureVariant
import dev.healthlog.android.testing.capture.ScreenCapture
import dev.healthlog.android.util.localized
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Test

private const val HITS = """{"groups":[
  {"kind":"visit","more":true,"hits":[
    {"id":"visit:1","kind":"visit","title":{"text":"MRT Schulter","marks":[[4,12]]},"context":[{"text":"Facharzt","marks":[]}],"snippet":null,"day":"2026-03-03","path":"/checkups?visit=enc_1","source":null}]},
  {"kind":"condition","more":false,"hits":[
    {"id":"condition:1","kind":"condition","title":{"text":"Schulterschmerzen links","marks":[[0,8]]},"context":[],"snippet":null,"day":"2026-02-20","path":"/illness/ep_1","source":null}]},
  {"kind":"medication","more":false,"hits":[
    {"id":"medication:1","kind":"medication","title":{"text":"Ibuprofen","marks":[]},"context":[{"text":"400 mg","marks":[]}],"snippet":{"text":"Nur wenn die Schulter nachts zieht","marks":[[13,21]]},"day":null,"path":"/medications/med_1","source":null}]},
  {"kind":"note","more":false,"hits":[
    {"id":"note:1","kind":"note","title":null,"context":[],"snippet":{"text":"Nach dem Aufstehen hat heute wieder die Schulter gezogen","marks":[[40,48]]},"day":"2026-03-05","path":"/mood?from=2026-03-05&to=2026-03-05","source":"mood"}]}
],"truncated":false}"""

/** The search over the whole record in each of its states, and what its rows say. The rules of the store: `RecordSearchTests` in :data. */
class RecordSearchCapture(private val variant: CaptureVariant) : ScreenCapture(variant) {
    private val opened = mutableListOf<RecordSearchPage>()

    private fun store(answer: String?, silent: Boolean = false): RecordSearchStore {
        val key = "POST /api/search"
        val answers = if (answer == null) CoachWorld.account else CoachWorld.account + (key to answer)
        return CoachWorld(answers, if (silent) setOf(key) else emptySet()).container.recordSearchStore
    }

    private fun page(name: String, store: RecordSearchStore, before: ComposeContentTestRule.() -> Unit = {}) =
        capture(name, before = before) { RecordSearchScreen(store, open = { opened += it }, onBack = {}) }

    private fun ComposeContentTestRule.search(words: String = "Schulter") {
        waitForTag("search.field")
        onNodeWithTag("search.field").performTextInput(words)
    }

    @Test
    fun idle() {
        page("search-idle", store(null)) { waitFor(hasText(localized("search.scope"))) }
    }

    @Test
    fun hits() {
        val screen = page("search-hits", store(HITS)) {
            search()
            waitForTag("search.hit.note")
        }
        assertEquals(4, screen.elements.count { it.id.orEmpty().startsWith("search.hit.") })
    }

    @Test
    fun loading() {
        page("search-loading", store(HITS, silent = true)) { search() }
    }

    @Test
    fun noMatches() {
        page("search-no-matches", store("""{"groups":[],"truncated":false}""")) {
            search("xylophon")
            waitForTag("search.noMatches")
        }
    }

    /** A server without the search, or a record shared in parts: nothing to try again. */
    @Test
    fun failed() {
        page("search-failed", store(null)) {
            search()
            waitFor(hasText(localized("Try again")))
        }
    }

    @Test
    fun `a tap opens the page of the hit`() {
        assumeTrue(variant == CaptureVariant.englishDark)
        drive({ RecordSearchScreen(store(HITS), open = { opened += it }, onBack = {}) }) {
            search()
            tapTag("search.hit.condition")
        }
        assertEquals("ep_1", (opened.single() as RecordSearchPage.Record).link.recordID)
    }

    @Test
    fun `a hit names itself, a note says what it was written on, and the passage stands where nothing else shows the word`() {
        val visit = RecordSearchHit(
            id = "1", kind = RecordSearchKind.visit, title = RecordSearchText.of("MRT Schulter", 4 to 12), day = "2026-03-03", path = "/checkups?visit=a",
            context = listOf(RecordSearchText.of("Facharzt"), RecordSearchText.of("Dr. Weber")), snippet = RecordSearchText.of("Schulter", 0 to 8),
        )
        val title = RecordSearchWording.title(of = visit)
        assertEquals("MRT Schulter", title.text)
        val mark = title.spanStyles.single()
        assertEquals("Schulter", title.text.substring(mark.start, mark.end))
        assertEquals(FontWeight.Bold, mark.item.fontWeight)
        assertTrue(checkNotNull(RecordSearchWording.detail(of = visit)).text.endsWith("Facharzt, Dr. Weber"))

        val note = RecordSearchHit(id = "2", kind = RecordSearchKind.note, title = null, path = "/mood", source = "mood", snippet = RecordSearchText.of("Nach dem Aufstehen hat heute wieder die Schulter gezogen", 40 to 48))
        assertEquals(localized("Mood"), RecordSearchWording.title(of = note).text)
        assertEquals("…wieder die Schulter gezogen", RecordSearchWording.detail(of = note)?.text)
    }

    @Test
    fun `every kind the server names today has a name and a symbol of its own`() {
        val kinds = listOf("visit", "condition", "document", "vaccination", "lab", "imaging", "medication", "symptom", "workout", "note").map(::RecordSearchKind)
        assertEquals(kinds.toSet(), RecordSearchWording.named)
        assertEquals(kinds.size, kinds.map { RecordSearchWording.title(of = it) }.toSet().size)
        assertNotNull(RecordSearchWording.symbol(of = RecordSearchKind("future")))
        assertEquals(localized("search.other"), RecordSearchWording.title(of = RecordSearchKind("future")))
    }
}
