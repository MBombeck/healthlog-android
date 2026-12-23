package dev.healthlog.android.services

import android.app.Application
import android.content.Intent
import android.net.Uri
import androidx.test.core.app.ApplicationProvider
import dev.healthlog.android.util.URL
import dev.healthlog.android.util.absoluteString
import dev.healthlog.android.util.url
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.android.controller.ActivityController
import org.robolectric.annotation.Config

/** One visit to the browser, from the tap to the answer. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [28, 36])
class WebAuthenticationActivityTest {
    private val application: Application = ApplicationProvider.getApplicationContext()
    private val page = checkNotNull(url("https://health.example.org/api/auth/native/login?code_challenge=abc"))
    private val answers = mutableListOf<URL?>()

    private fun begin(): Pair<WebAuthenticationSession, ActivityController<WebAuthenticationActivity>> {
        val session = SystemWebAuthenticationSessionFactory(application).makeSession(page, "healthlog") { answers += it }
        assertTrue(session.start())
        val intent = checkNotNull(shadowOf(application).nextStartedActivity)
        assertEquals(WebAuthenticationActivity::class.java.name, intent.component?.className)
        return session to Robolectric.buildActivity(WebAuthenticationActivity::class.java, intent).setup()
    }

    @Test
    fun `the page opens in the browser`() {
        val (_, activity) = begin()
        val opened = checkNotNull(shadowOf(activity.get()).nextStartedActivity)
        assertEquals(Intent.ACTION_VIEW, opened.action)
        assertEquals(page.absoluteString, opened.dataString)
        assertFalse(activity.get().isFinishing)
        assertEquals(emptyList<URL?>(), answers)
    }

    @Test
    fun `coming back with an address hands it on, once`() {
        val (_, activity) = begin()
        activity.pause()
        val callback = Intent(Intent.ACTION_VIEW, Uri.parse("healthlog://login-callback?code=hlh_1"))
            .setClass(application, WebAuthenticationCallbackActivity::class.java)
        val receiver = Robolectric.buildActivity(WebAuthenticationCallbackActivity::class.java, callback).setup().get()
        assertTrue(receiver.isFinishing)
        activity.newIntent(checkNotNull(shadowOf(receiver).nextStartedActivity)).resume()
        assertEquals(listOf(url("healthlog://login-callback?code=hlh_1")), answers)
        assertTrue(activity.get().isFinishing)
        activity.pause().resume()
        assertEquals(1, answers.size)
    }

    @Test
    fun `coming back with nothing means the page was closed`() {
        val (_, activity) = begin()
        activity.pause().resume()
        assertEquals(1, answers.size)
        assertNull(answers.single())
        assertTrue(activity.get().isFinishing)
    }

    @Test
    fun `a visit that was called off says nothing more`() {
        val (session, activity) = begin()
        session.cancel()
        activity.pause().resume()
        assertEquals(emptyList<URL?>(), answers)
    }

    @Test
    fun `the address of the app leads to the receiver`() {
        val intent = Intent(Intent.ACTION_VIEW, Uri.parse("healthlog://login-callback?code=x")).addCategory(Intent.CATEGORY_BROWSABLE)
        val found = application.packageManager.resolveActivity(intent, 0)
        assertNotNull(found)
        assertEquals(WebAuthenticationCallbackActivity::class.java.name, found?.activityInfo?.name)
    }
}
