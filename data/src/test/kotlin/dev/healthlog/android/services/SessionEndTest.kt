package dev.healthlog.android.services

import dev.healthlog.android.Answer
import dev.healthlog.android.TestServer
import dev.healthlog.android.World
import java.time.Duration
import java.time.Instant
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** The day a sign-in ends for good: the word of the server where it says one, else what its rotations give away. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class SessionEndTest {
    @get:Rule
    val server = TestServer()

    private val now = Instant.parse("2026-12-01T08:00:00Z")
    private val world by lazy { World(server) }
    private val said get() = AuthService.sessionEndingSoon(world.keychain, now)

    private fun day(days: Long): Instant = now + Duration.ofDays(days)

    private fun rotate(expires: Instant, ends: Instant? = null) = runBlocking {
        val end = ends?.let { ""","sessionEndsAt":"$it"""" }.orEmpty()
        server.answer = { Answer.data("""{"token":"bearer-2","refreshToken":"refresh-2","refreshTokenExpiresAt":"$expires"$end}""") }
        assertEquals(RefreshOutcome.refreshed, world.auth.refresh())
    }

    @Test
    fun `the end the server says is known from the first rotation on`() {
        rotate(expires = day(10), ends = day(10))
        assertEquals(day(10), said)
        // Not only once it stops moving the expiry.
        rotate(expires = day(9), ends = day(13))
        assertEquals(day(13), said)
        rotate(expires = day(60), ends = day(170))
        assertNull(said)
    }

    @Test
    fun `an older server gives it away by an expiry that stands still`() {
        rotate(expires = day(10))
        assertNull(said)
        rotate(expires = day(10))
        assertEquals(day(10), said)
        rotate(expires = day(12))
        assertNull(said)
    }

    @Test
    fun `an end left from an earlier pair counts no more`() {
        rotate(expires = day(10), ends = day(10))
        val left = checkNotNull(world.keychain.getString(KeychainKey.refreshTokenExpiryStalled))
        rotate(expires = day(60))
        world.keychain.setString(left, KeychainKey.refreshTokenExpiryStalled)
        assertNull(said)
    }
}
