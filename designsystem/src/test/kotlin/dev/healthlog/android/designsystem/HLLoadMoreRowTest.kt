package dev.healthlog.android.designsystem

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.junit4.ComposeContentTestRule
import androidx.compose.ui.unit.dp
import dev.healthlog.android.testing.capture.CaptureVariant
import dev.healthlog.android.testing.capture.ScreenCapture
import org.junit.Assert.assertEquals
import org.junit.Assume.assumeTrue
import org.junit.Before
import org.junit.Test

/** The end of a list that asks for the next page by itself, against a server that has none to give. */
class HLLoadMoreRowTest(private val variant: CaptureVariant) : ScreenCapture(variant) {
    private var asked = 0
    private var isLoading by mutableStateOf(false)
    private var rows by mutableIntStateOf(25)

    /** What stands above the row. */
    private var above by mutableStateOf(100.dp)

    @Before
    fun once() = assumeTrue(variant == CaptureVariant.germanLight)

    private fun list(steps: ComposeContentTestRule.() -> Unit) {
        capture("harness-load-more", before = steps) {
            Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState())) {
                Spacer(Modifier.height(above))
                HLLoadMoreRow(hasMore = true, isLoading = isLoading, trigger = HLLoadMoreRow.Trigger.onAppear, rows = rows) { asked += 1 }
            }
        }
    }

    private fun ComposeContentTestRule.change(body: () -> Unit) {
        runOnIdle(body)
        waitForIdle()
    }

    @Test
    fun `a page that failed is asked for again only when the row comes back into sight`() = list {
        assertEquals(1, asked)
        change { isLoading = true }
        change { isLoading = false }
        assertEquals(1, asked)
        change { above = 5000.dp }
        assertEquals(1, asked)
        change { above = 100.dp }
        assertEquals(2, asked)
    }

    @Test
    fun `a short page that leaves the row in sight is followed by the next`() = list {
        change { isLoading = true }
        change {
            rows = 26
            isLoading = false
        }
        assertEquals(2, asked)
    }

    @Test
    fun `nobody asks while a page is on its way`() {
        isLoading = true
        list { assertEquals(0, asked) }
    }
}
