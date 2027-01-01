package dev.healthlog.android.models

import dev.healthlog.android.services.HTTPMethod
import dev.healthlog.android.util.URLRequest
import dev.healthlog.android.util.url
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** The names of server 1.51: declared in one place, never shown raw. What a page does with them is tested with the page. */
class NewNamesForOlderAppsTests {
    private val names = listOf("insights.readiness-night-parts", "nutrients.meal-codes", "medication.topical", "sleep.pap-nights", "health-connect.screen-time")
    private val keys = ServerFeatureKeys.joined(names)

    @Test
    fun `a read names what the app can show, and nothing on a server without the keys`() {
        assertNull(DeclaredNewNames.readValue(null))
        assertNull(DeclaredNewNames.readValue("daily.asks"))
        val named = DeclaredNewNames.readValue(keys)!!.split(',')
        assertEquals(names, named.takeLast(names.size))
        assertFalse("sleep_rating" in named || "bp_week_offer" in named)
        val one = DeclaredNewNames.readValue("nutrients.meal-codes")!!
        assertTrue(one.endsWith(",nutrients.meal-codes") && "readiness" !in one)
    }

    @Test
    fun `every read carries the line, a write never gets it from here`() {
        for (method in HTTPMethod.entries) {
            val request = URLRequest(checkNotNull(url("https://test.healthlog.local/api/a-route-of-tomorrow")))
            DeclaredNewNames.declare(request, method, featureKeys = keys)
            assertEquals(method.rawValue, method == HTTPMethod.get, request.value(HeroItemKind.declaredHeader) != null)
        }
    }

    @Test
    fun `a stored answer from before the declaration is not read again`() {
        assertEquals("", DeclaredNewNames.cacheMark(ServerFeatureKey.readinessNightParts, featureKeys = null))
        assertTrue(DeclaredNewNames.cacheMark(ServerFeatureKey.readinessNightParts, featureKeys = keys).isNotEmpty())
        assertEquals("a key the app does not declare changes no row", "", DeclaredNewNames.cacheMark(ServerFeatureKey.dailyAsks, featureKeys = "daily.asks"))
    }

    @Test
    fun `what the person entered stays, readable, a name nobody gave is no row`() {
        assertEquals("Night shift", ServerName.readable("mood.tag.night_shift"))
        assertEquals("Some future name", ServerName.readable("SOME_FUTURE_NAME"))
        assertNull(ServerName.shown(own = null, label = "  "))
        assertEquals("Skin load", ServerName.shown(own = "", label = "Skin load"))
        assertNull(ServerName.kind("SOME_FUTURE_NAME"))
        assertEquals(MetricKind.restingHeartRate, ServerName.kind("RESTING_HEART_RATE"))
        for (type in listOf("PAP_USAGE", "PAP_AHI", "PAP_LEAK", "PAP_PRESSURE", "SCREEN_TIME", "SCREEN_TIME_EVENING", "PHONE_UNLOCKS")) assertEquals(type, ServerName.kind(type)?.availabilitySummaryKey)
    }

    @Test
    fun `a tag or a group this app has no words for carries the ones of the server, else its key`() {
        fun tag(label: String? = null, key: String = "k", labelKey: String = "mood.tag.night_shift") = MoodTagDTO(key, labelKey, icon = null, label = label).localizedLabel
        assertEquals("Nightshift", tag(label = "Nightshift"))
        assertEquals("Night shift", tag())
        assertEquals("Late walk", tag(key = "late_walk", labelKey = ""))
        fun group(label: String?, labelKey: String?) = MoodTagCategoryDTO("home_office", labelKey, label, icon = null, tags = emptyList()).localizedLabel
        assertEquals("Work from home", group("Work from home", "mood.category.home_office"))
        assertEquals("Home office", group(null, "mood.category.home_office"))
        assertEquals("Home office", group(null, null))
    }
}
