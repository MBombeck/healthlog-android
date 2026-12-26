package dev.healthlog.android.services

import dev.healthlog.android.stores.OnboardingDraftStore
import dev.healthlog.android.util.AppEnvironment.URLValidationError
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Test
import java.net.URI

/** A pasted or scanned link becomes a server address and, from an invite link, a token. */
class ServerLinkTests {
    private val token = "hlv_" + "a1".repeat(32)
    private val home = "https://health.example.com"

    private fun url(text: String) = URI(text)

    @Test
    fun `every page of a server gives its origin`() {
        val links = mapOf(
            home to home,
            "$home/" to home,
            "https://Health.Example.com/dashboard?tab=1#top" to home,
            "$home:8443/auth/login" to "$home:8443",
            "$home:443/" to home,
            "HTTPS://HEALTH.EXAMPLE.COM/" to home,
            "health.example.com" to home,
            "  $home\n" to home,
            "Hier ist mein Server: $home/ bis gleich" to home,
        )
        for ((raw, address) in links) assertEquals(raw, ServerLink(address), ServerLink.parsing(raw))
    }

    @Test
    fun `every invite shape the web hands out carries the token`() {
        for (page in listOf("auth/register?invite=$token", "invite/$token", "invite?token=$token")) {
            assertEquals(page, ServerLink(home, token), ServerLink.parsing("$home/$page"))
        }
    }

    @Test
    fun `a damaged token or another page leaves only the address`() {
        for (page in listOf("auth/register?invite=hlv_123", "auth/login?invite=$token")) {
            assertEquals(page, ServerLink(home), ServerLink.parsing("$home/$page"))
        }
    }

    @Test
    fun `anything that is not https is turned away`() {
        for (raw in listOf("http://health.example.com", "ftp://health.example.com", "healthlog://invite?token=$token")) {
            assertThrows(raw, URLValidationError.InsecureScheme::class.java) { ServerLink.parsing(raw) }
        }
    }

    @Test
    fun `text that names no server is turned away`() {
        for (raw in listOf("", "   \n", "just some words", "mailto:someone@example.com", "https://name:word@health.example.com", "WIFI:T:WPA;S:Home;P:word;;")) {
            assertThrows(raw, URLValidationError::class.java) { ServerLink.parsing(raw) }
        }
    }

    @Test
    fun `the token belongs to the server it came with`() {
        val link = ServerLink.parsing("$home/invite/$token")
        assertEquals(token, link.inviteToken(forConfirmed = url("https://HEALTH.example.com/")))
        assertNull(link.inviteToken(forConfirmed = url("https://other.example.com")))
        assertNull(link.inviteToken(forConfirmed = url("$home:8443")))
    }

    @Test
    fun `the confirmed server hands the invite on, another one drops it`() {
        val draft = OnboardingDraftStore()
        draft.server = draft.server.copy(link = ServerLink(home, "t"))
        assertNull("nothing before the confirmation", draft.inviteToken)
        draft.applyLinkedInvite(confirmed = url(home))
        assertEquals("t", draft.inviteToken)
        draft.applyLinkedInvite(confirmed = url("https://other.example.com"))
        assertNull(draft.inviteToken)

        draft.applyLinkedInvite(confirmed = url(home))
        draft.server = draft.server.copy(link = ServerLink("https://other.example.com"))
        draft.applyLinkedInvite(confirmed = url("https://other.example.com"))
        assertNull("a plain link after an invite link", draft.inviteToken)
    }

    @Test
    fun `an invite that came another way survives a pasted address`() {
        val draft = OnboardingDraftStore()
        draft.inviteToken = "deep"
        draft.server = draft.server.copy(link = ServerLink(home))
        draft.applyLinkedInvite(confirmed = url(home))
        assertEquals("deep", draft.inviteToken)
    }

    @Test
    fun `starting over forgets the link`() {
        val draft = OnboardingDraftStore()
        draft.server = draft.server.copy(link = ServerLink(home, "t"))
        draft.applyLinkedInvite(confirmed = url(home))
        draft.resetOnboarding()
        assertNull(draft.inviteToken)
        assertNull(draft.server.link)
    }
}
