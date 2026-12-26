package dev.healthlog.android.screens.onboarding

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import androidx.test.core.app.ApplicationProvider
import com.google.zxing.BarcodeFormat
import com.google.zxing.qrcode.QRCodeWriter
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** Where the text of a server link comes from. What it means is decided by `ServerLink`. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class ServerLinkIntakeTests {
    private val context = ApplicationProvider.getApplicationContext<Context>()

    /** The brightness of a camera picture that shows [text], with rows longer than the picture as cameras hand them out. */
    private fun picture(text: String, size: Int = 240, stride: Int = 256): ByteArray {
        val code = QRCodeWriter().encode(text, BarcodeFormat.QR_CODE, size, size)
        return ByteArray(stride * size) { index -> if (index % stride < size && code[index % stride, index / stride]) 0 else -1 }
    }

    @Test
    fun `a code in the picture hands over its text`() {
        val link = "https://health.example/auth/login?invite=abc"
        assertEquals(link, ServerLinkIntake.code(picture(link), rowStride = 256, width = 240, height = 240))
    }

    @Test
    fun `a picture without a code is no text and no crash`() {
        assertNull(ServerLinkIntake.code(ByteArray(256 * 240) { -1 }, rowStride = 256, width = 240, height = 240))
        val torn = picture("https://health.example").also { it.fill(-1, 256 * 120) }
        assertNull(ServerLinkIntake.code(torn, rowStride = 256, width = 240, height = 240))
    }

    @Test
    fun `the clipboard hands over its words, an empty one nothing`() {
        assertNull(ServerLinkIntake.clipboardText(context))
        val clipboard = context.getSystemService(ClipboardManager::class.java)
        clipboard.setPrimaryClip(ClipData.newPlainText("", " "))
        assertNull(ServerLinkIntake.clipboardText(context))
        clipboard.setPrimaryClip(ClipData.newPlainText("", "https://health.example"))
        assertEquals("https://health.example", ServerLinkIntake.clipboardText(context))
    }
}
