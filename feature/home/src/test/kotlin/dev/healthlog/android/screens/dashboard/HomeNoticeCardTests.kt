package dev.healthlog.android.screens.dashboard

import dev.healthlog.android.components.MfaEnrollmentGraceCard
import dev.healthlog.android.components.SessionEndingNoticeCard
import dev.healthlog.android.components.mayBePutAway
import dev.healthlog.android.screens.RuleTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** From `HomeNoticeCardTests.swift`, for the notices this app has. How wide their labels are is in the captures of the start page. */
class HomeNoticeCardTests : RuleTest() {
    private val standing by lazy { listOf(MfaEnrollmentGraceCard.required(since = now), MfaEnrollmentGraceCard.required(since = null)) }
    private val notices by lazy { standing + MfaEnrollmentGraceCard.grace(until = now) }
    private val ending by lazy { SessionEndingNoticeCard.ask(endsAt = now) }

    @Test
    fun `what guards something stays, the rest goes with a pull`() =
        assertEquals(listOf(false, false, true), notices.map { it.mayBePutAway })

    @Test
    fun `the asks of today and a notice are two groups`() {
        assertEquals(listOf("dashboard.asks", "dashboard.notice"), listOf(TodayAsksGroup.asks, TodayAsksGroup.notice).map { it.identifier })
    }

    @Test
    fun `a title and a line of its own, at most two sentences and two buttons`() {
        for (ask in notices + ending) {
            val body = checkNotNull(ask.body)
            assertTrue(ask.title, ask.title.isNotEmpty() && ".body" !in ask.title && body.isNotEmpty() && body != ask.title)
            assertTrue(body, Regex("""[^\s.!?]+[.!?](?=\s|$)""").findAll(body).count() <= 2)
            assertTrue(ask.actions.size <= 2)
            assertTrue(ask.actions.all { it.labelKey in listOf("daily.action.setUp", "daily.action.signIn", "daily.action.later") })
        }
    }

    @Test
    fun `a notice is never drawn as one about safety, and only the end of a session has a later`() {
        for (ask in notices + ending) assertFalse(TodayAsksPresentation.isSafety(ask))
        for (ask in notices) assertNull(TodayAskRoute.laterAction(of = ask))
        assertNotNull(TodayAskRoute.laterAction(of = ending))
    }
}
