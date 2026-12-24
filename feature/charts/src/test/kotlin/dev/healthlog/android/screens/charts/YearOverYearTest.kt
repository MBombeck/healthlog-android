package dev.healthlog.android.screens.charts

import android.app.Application
import android.content.ComponentName
import android.content.pm.ActivityInfo
import androidx.activity.ComponentActivity
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.test.core.app.ApplicationProvider
import dev.healthlog.android.designsystem.HLEnvironment
import dev.healthlog.android.designsystem.IcuFormats
import dev.healthlog.android.designsystem.ResourceCatalogue
import dev.healthlog.android.models.EmptyPayload
import dev.healthlog.android.models.HLUnitPreference
import dev.healthlog.android.models.MetricKind
import dev.healthlog.android.models.UnitPreferences
import dev.healthlog.android.repositories.MeasurementsRepository
import dev.healthlog.android.repositories.MetricInsightsRepository
import dev.healthlog.android.services.APIClientProtocol
import dev.healthlog.android.services.APIRequest
import dev.healthlog.android.stores.ChartDetailStore
import dev.healthlog.android.stores.load
import dev.healthlog.android.testing.capture.ScreenCapture
import dev.healthlog.android.util.HLClock
import dev.healthlog.android.util.HLError
import dev.healthlog.android.util.HTTPURLResponse
import dev.healthlog.android.util.LocaleFormats
import dev.healthlog.android.util.Localized
import dev.healthlog.android.util.hlJson
import java.util.Locale
import org.junit.After
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.ExternalResource
import org.junit.rules.RuleChain
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

/** "1 year ago" on an account in Fahrenheit: a difference has no zero point to add. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [ScreenCapture.SDK], qualifiers = "w402dp-h874dp-xhdpi")
class YearOverYearTest {
    private val compose = createAndroidComposeRule<ComponentActivity>()

    @get:Rule
    val rules: RuleChain = RuleChain.outerRule(EmptyActivity()).around(compose)
    private val language = Locale.getDefault()

    @Before
    fun english() {
        Locale.setDefault(Locale.US)
        LocaleFormats.current = IcuFormats
        Localized.catalogue = ResourceCatalogue { ApplicationProvider.getApplicationContext<Application>().resources }
        HLClock.hold(ScreenCapture.MOMENT, ScreenCapture.ZONE)
    }

    @After
    fun release() {
        HLClock.release()
        Locale.setDefault(language)
    }

    /** A month at [now] degrees Celsius, the same month a year ago at 36.5. */
    private class Warm(private val now: Double) : APIClientProtocol {
        override suspend fun <T : Any> send(request: APIRequest<T>): T = hlJson.decodeFromString(
            request.response,
            when (request.path) {
                "/api/measurements" ->
                    """{"measurements":[{"id":"t1","userId":"user","type":"BODY_TEMPERATURE","value":$now,"unit":"celsius","source":"MANUAL",
                    "measuredAt":"2026-11-30T07:00:00Z","createdAt":"2026-11-30T07:00:00Z","updatedAt":"2026-11-30T07:00:00Z"}]}"""
                "/api/insights/comprehensive" ->
                    """{"summaries":{"BODY_TEMPERATURE":{"count":40,"latest":$now,"avg30":$now,"avg30LastYear":36.5}}}"""
                else -> throw HLError.Server(404, null, "not found")
            },
        )

        override suspend fun sendVoid(request: APIRequest<EmptyPayload>) = Unit
        override suspend fun download(request: APIRequest<ByteArray>): Pair<ByteArray, HTTPURLResponse> = throw HLError.Offline
    }

    private fun shows(now: Double, spoken: String) {
        val api = Warm(now)
        val store = ChartDetailStore(MetricKind.bodyTemperature, MeasurementsRepository(api), MetricInsightsRepository(api), resolveLocale = { "en" })
        compose.setContent {
            LaunchedEffect(Unit) { store.load() }
            HLEnvironment { HeroStrip(store, UnitPreferences.standard.copy(system = HLUnitPreference.imperial)) }
        }
        compose.waitUntil("the row of last year", 20_000) { compose.onAllNodes(hasContentDescription("1 year ago", substring = true)).fetchSemanticsNodes().isNotEmpty() }
        compose.onNode(hasContentDescription(spoken)).assertExists()
    }

    @Test
    fun `a tenth warmer is a fifth of a degree`() = shows(36.6, "1 year ago: 97.7 °F, change 0.2 °F")

    @Test
    fun `a tenth colder keeps its sign`() = shows(36.4, "1 year ago: 97.7 °F, change -0.2 °F")

    /** So the module needs no test manifest. */
    private class EmptyActivity : ExternalResource() {
        override fun before() {
            val application = ApplicationProvider.getApplicationContext<Application>()
            shadowOf(application.packageManager).addOrUpdateActivity(
                ActivityInfo().apply {
                    packageName = application.packageName
                    name = ComponentName(application, ComponentActivity::class.java).className
                    theme = android.R.style.Theme_Material_Light_NoActionBar
                },
            )
        }
    }
}
