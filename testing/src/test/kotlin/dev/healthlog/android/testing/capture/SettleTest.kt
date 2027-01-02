package dev.healthlog.android.testing.capture

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.BasicText
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.unit.dp
import dev.healthlog.android.designsystem.ProgressView
import dev.healthlog.android.testing.server.answersUnderWay
import dev.healthlog.android.testing.server.testClient
import java.util.concurrent.CountDownLatch
import java.util.concurrent.atomic.AtomicBoolean
import kotlin.concurrent.thread
import kotlin.time.Duration
import kotlin.time.Duration.Companion.milliseconds
import kotlin.time.Duration.Companion.seconds
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.Protocol
import okhttp3.Request
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Assume.assumeTrue
import org.junit.Before
import org.junit.Test

/** A slow machine answers late. The picture is taken after that, and not while the page still asks. */
class SettleTest(private val variant: CaptureVariant) : ScreenCapture(variant) {
    @Before
    fun once() = assumeTrue(variant == CaptureVariant.englishDark)

    private fun page(shows: String, limit: Duration = 30.seconds, read: () -> Unit = {}, answer: () -> Unit) {
        val isAsked = AtomicBoolean()
        var asks by mutableStateOf(false)
        val client = testClient().addInterceptor { chain ->
            isAsked.set(true)
            answer()
            Response.Builder().request(chain.request()).protocol(Protocol.HTTP_1_1).code(200).message("").body("answered".toResponseBody()).build()
        }.build()
        drive({
            var text by remember { mutableStateOf("asking") }
            LaunchedEffect(asks) {
                if (asks) text = withContext(Dispatchers.IO) { client.newCall(Request.Builder().url("https://world/slow").build()).execute().use { it.body.string() }.also { read() } }
            }
            BasicText(text)
        }) {
            // Only now: the page has settled once before it was shown here, and that wait has the usual limit.
            runOnUiThread { asks = true }
            waitUntil(10_000) {
                waitForIdle()
                isAsked.get()
            }
            settle(limit)
            onNodeWithText(shows).assertExists()
        }
    }

    @Test
    fun `a page is quiet once its answer is there`() = page(shows = "answered") {
        val end = System.nanoTime() + 500_000_000
        while (System.nanoTime() < end) Thread.onSpinWait()
    }

    /** The answer has come, and the app still reads it on a thread of its own. */
    @Test
    fun `a page is quiet once its answer is read`() = page(
        shows = "answered",
        read = {
            val end = System.nanoTime() + 500_000_000
            while (System.nanoTime() < end) Thread.onSpinWait()
        },
    ) {}

    /** The page looks from its own thread, while answers begin and end on others. */
    @Test
    fun `an answer that ends during a look does no harm`() {
        val client = testClient().addInterceptor { Response.Builder().request(it.request()).protocol(Protocol.HTTP_1_1).code(200).message("").body("".toResponseBody()).build() }.build()
        val isOver = AtomicBoolean()
        val asking = thread { while (!isOver.get()) client.newCall(Request.Builder().url("https://world/quick").build()).execute().close() }
        try {
            repeat(50_000) { answersUnderWay() }
        } finally {
            isOver.set(true)
            asking.join()
        }
    }

    /** The next question goes out when the page already moves, and its answer lies above the place. */
    @Test
    fun `a page that grows after the scroll still shows the place`() {
        val client = testClient().addInterceptor {
            val end = System.nanoTime() + 300_000_000
            while (System.nanoTime() < end) Thread.onSpinWait()
            Response.Builder().request(it.request()).protocol(Protocol.HTTP_1_1).code(200).message("").body("".toResponseBody()).build()
        }.build()
        drive({
            val scroll = rememberScrollState()
            var isLonger by remember { mutableStateOf(false) }
            if (scroll.value > 0) LaunchedEffect(Unit) {
                withContext(Dispatchers.IO) { client.newCall(Request.Builder().url("https://world/next").build()).execute().close() }
                isLonger = true
            }
            Column(Modifier.fillMaxSize().verticalScroll(scroll)) {
                Spacer(Modifier.height(if (isLonger) 2_000.dp else 1_000.dp))
                BasicText("the place")
                Spacer(Modifier.height(1_000.dp))
            }
        }) {
            scrollTo(onNodeWithText("the place"))
            onNodeWithText("the place").assertIsDisplayed()
        }
    }

    @Test
    fun `a picture waits until what has come is shown`() {
        val screen = capture("example-read-slowly") {
            var isRead by remember { mutableStateOf(false) }
            LaunchedEffect(Unit) {
                withContext(Dispatchers.IO) { Thread.sleep(500) }
                isRead = true
            }
            if (isRead) BasicText("read") else ProgressView()
        }
        assertEquals(listOf("read"), screen.texts.map { it.text })
    }

    @Test
    fun `an answer held back on purpose is not waited for`() {
        val never = CountDownLatch(1)
        try {
            page(shows = "asking") { never.await() }
        } finally {
            never.countDown()
        }
    }

    @Test
    fun `an answer that does not come fails the test by its name`() {
        val isOver = AtomicBoolean()
        val failure = assertThrows(IllegalStateException::class.java) {
            page(shows = "asking", limit = 300.milliseconds) { while (!isOver.get()) Thread.onSpinWait() }
        }
        isOver.set(true)
        assertEquals("still under way after 300ms: GET /slow", failure.message)
    }
}
