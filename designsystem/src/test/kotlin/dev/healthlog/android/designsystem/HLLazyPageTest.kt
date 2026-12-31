package dev.healthlog.android.designsystem

import androidx.compose.foundation.layout.height
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.ComposeContentTestRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.unit.dp
import dev.healthlog.android.testing.capture.CaptureVariant
import dev.healthlog.android.testing.capture.ScreenCapture
import org.junit.Assert.assertEquals
import org.junit.Assume.assumeTrue
import org.junit.Before
import org.junit.Test

/** What comes into a lazy page after its rows, for example a card whose answer took longer. */
class HLLazyPageTest(private val variant: CaptureVariant) : ScreenCapture(variant) {
    private var hasCard by mutableStateOf(false)
    private var gap by mutableStateOf(0.dp)
    private val list = LazyListState()

    @Before
    fun once() = assumeTrue(variant == CaptureVariant.englishDark)

    private fun onPage(steps: ComposeContentTestRule.() -> Unit) = drive({
        HLLazyPage(state = list, spacing = gap) {
            if (hasCard) item(key = "card") { HLLazyBlock(Modifier.height(200.dp).testTag("card")) {} }
            items(30, key = { it }) { HLLazyBlock(Modifier.height(80.dp).testTag("row$it")) {} }
        }
    }, steps)

    private fun ComposeContentTestRule.top(tag: String) = onNodeWithTag(tag).fetchSemanticsNode().positionInRoot.y

    @Test
    fun `a page at its top shows what comes in above the first row`() = onPage {
        val first = top("row0")
        hasCard = true
        onNodeWithTag("card").assertIsDisplayed()
        assertEquals("where the first row stood", first, top("card"), 0.5f)
    }

    @Test
    fun `a page somebody has scrolled stays with the row they read`() = onPage {
        runOnIdle { list.requestScrollToItem(10) }
        val read = top("row9")
        hasCard = true
        assertEquals(read, top("row9"), 0.5f)
    }

    @Test
    fun `the first row stands as high with a gap between the rows as without`() = onPage {
        val first = top("row0")
        gap = 12.dp
        assertEquals(first, top("row0"), 0.5f)
    }
}
