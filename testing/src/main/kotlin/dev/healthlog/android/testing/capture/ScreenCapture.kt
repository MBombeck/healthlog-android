package dev.healthlog.android.testing.capture

import android.app.Application
import android.content.ComponentName
import android.content.pm.ActivityInfo
import android.graphics.BitmapFactory
import android.view.View
import androidx.activity.ComponentActivity
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.platform.UriHandler
import androidx.compose.ui.semantics.SemanticsNode
import androidx.compose.ui.test.ComposeUiTestConfig
import androidx.compose.ui.test.isRoot
import androidx.compose.ui.test.junit4.ComposeContentTestRule
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.unit.IntSize
import androidx.core.graphics.Insets
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import androidx.test.core.app.ApplicationProvider
import com.github.takahirom.roborazzi.ExperimentalRoborazziApi
import com.github.takahirom.roborazzi.captureScreenRoboImage
import dev.healthlog.android.designsystem.HLEnvironment
import dev.healthlog.android.designsystem.HLGlassAudit
import dev.healthlog.android.designsystem.HLMissingSymbols
import dev.healthlog.android.designsystem.IcuFormats
import dev.healthlog.android.designsystem.LocalHLDrawsBlur
import dev.healthlog.android.designsystem.ResourceCatalogue
import dev.healthlog.android.util.HLClock
import dev.healthlog.android.util.InMemoryUserDefaults
import dev.healthlog.android.util.LocaleFormats
import dev.healthlog.android.util.Localized
import dev.healthlog.android.util.ProfileTimeZoneBox
import java.io.File
import java.time.Instant
import java.time.ZoneId
import java.util.Locale
import java.util.TimeZone
import kotlin.concurrent.thread
import kotlin.coroutines.CoroutineContext
import kotlin.coroutines.EmptyCoroutineContext
import kotlin.time.Duration
import kotlinx.serialization.ExperimentalSerializationApi
import kotlinx.serialization.json.Json
import org.junit.Rule
import org.junit.rules.ExternalResource
import org.junit.rules.RuleChain
import org.junit.rules.TestRule
import org.junit.runner.RunWith
import org.junit.runners.model.Statement
import org.robolectric.ParameterizedRobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/**
 * Renders a screen in the four variants and writes picture and tree:
 *
 * ```
 * class MedicationsScreenCapture(variant: CaptureVariant) : ScreenCapture(variant) {
 *     @Test fun list() = capture("medications-list") { MedicationsScreen(…) }
 * }
 * ```
 *
 * `build/outputs/captures/medications-list/germanLight.png` and `.json`, and so
 * on. CI keeps the folder as an artifact. Use the name of the iOS capture.
 *
 * @param size of the screen in dp; only a page that is laid beside a picture from another phone names one
 * @param effectContext what every animation runs in; a `MotionDurationScale` of 0 is a phone whose owner removed animations
 */
@RunWith(ParameterizedRobolectricTestRunner::class)
@Config(sdk = [ScreenCapture.SDK])
@GraphicsMode(GraphicsMode.Mode.NATIVE)
abstract class ScreenCapture(
    private val variant: CaptureVariant,
    effectContext: CoroutineContext = EmptyCoroutineContext,
    private val size: IntSize = IntSize(CaptureVariant.WIDTH, CaptureVariant.HEIGHT),
) {
    private val compose = createAndroidComposeRule(ComponentActivity::class.java, ComposeUiTestConfig(effectContext, testTimeout = Duration.INFINITE))

    /** How high the keyboard stands, in dp. */
    private var keyboard = 0

    /** How high the three buttons of older Android versions stand, in dp. 0 is the handle of the gesture. Set before the content is shown. */
    protected var buttonStrip = 0

    @get:Rule
    val rules: RuleChain = RuleChain.outerRule { test, _ -> Watched(test) }.around(Phone(variant, size)).around(compose).around(TestRule { test, _ -> Probed(test) })

    /** Every address the screen opened in the browser. */
    protected val openedAddresses = mutableListOf<String>()

    /** Shows the content from its beginning, as if nobody had been here. */
    private var showing by mutableIntStateOf(0)
    private var last: Pair<String, ComposeContentTestRule.() -> Unit>? = null

    /**
     * @param moment the time the iOS capture was taken; every clock in the app shows it
     * @param before what to tap or scroll before the picture is taken
     */
    @OptIn(ExperimentalRoborazziApi::class)
    protected fun capture(
        name: String,
        moment: Instant = MOMENT,
        zone: ZoneId = ZONE,
        before: ComposeContentTestRule.() -> Unit = {},
        content: @Composable () -> Unit,
    ): CapturedScreen {
        val window = show(moment, zone, content)
        compose.before()
        compose.settle()
        if (!name.endsWith("-loading")) compose.finishLoading()

        val density = window.resources.displayMetrics.density
        val screen = CapturedScreen(
            name = name,
            variant = variant,
            moment = moment.toString(),
            zone = zone.id,
            width = size.width,
            height = size.height,
            fontScale = window.resources.configuration.fontScale,
            elements = elements(roots(merged = true), density),
            texts = texts(roots(merged = false), density),
        )
        val target = File("build/outputs/captures/$name/${variant.name}.png")
        target.parentFile?.mkdirs()
        captureScreenRoboImage(target)
        if (screen.texts.isNotEmpty() && isBlank(target)) throw AssertionError("$target is blank, but the tree has ${screen.texts.size} texts")
        if (compose.runOnIdle { HLGlassAudit.blind() } > 0) throw AssertionError("$name has glass that looks at nothing: mark the content behind it with hlGlassSource")
        if (HLMissingSymbols.isNotEmpty()) throw AssertionError("not in port/symbols/map.txt: $HLMissingSymbols")
        File(target.path.removeSuffix("png") + "json").writeText(json.encodeToString(CapturedScreen.serializer(), screen) + "\n")
        last = name to before
        return screen
    }

    /** Compose gives a page a minute to come to rest and then says only that it did not. Shortly before, this prints what every thread is doing. */
    private class Watched(private val test: Statement) : Statement() {
        override fun evaluate() {
            val watch = thread(isDaemon = true) {
                runCatching {
                    repeat(3) {
                        Thread.sleep(if (it == 0) 50_000 else 2_000)
                        System.err.println(Thread.getAllStackTraces().entries.joinToString("\n\n", "still not at rest:\n") { (thread, stack) -> "$thread ${thread.state}\n    " + stack.joinToString("\n    ") })
                    }
                }
            }
            try { test.evaluate() } finally { watch.interrupt() }
        }
    }

    /**
     * After the test, so nothing it asserts is disturbed: does everything on the
     * screen answer a finger, and does the page stay quiet while it moves? In
     * one variant, and only where `-Phealthlog.probes=true` asks for it. A probe
     * never fails a test, `port/probes.py` reads what it wrote.
     */
    private inner class Probed(private val test: Statement) : Statement() {
        override fun evaluate() {
            test.evaluate()
            val (name, before) = last ?: return
            if (variant != CaptureVariant.englishDark || System.getProperty("healthlog.probes") != "true") return
            val density = compose.activity.resources.displayMetrics.density
            val prober = ScreenProber(
                compose, compose.activity, density,
                showAgain = {
                    compose.runOnUiThread { showing += 1 }
                    compose.settle()
                    compose.before()
                    compose.settle()
                },
                opened = { openedAddresses.size },
            )
            write(runCatching { prober.run(name) }.getOrElse { ScreenProbe(name, 0, null, emptyList(), stopped = "the probe itself failed: $it") })
        }
    }

    private fun write(probe: ScreenProbe) {
        val target = File("build/outputs/captures/${probe.name}/probe/touch.json")
        target.parentFile?.mkdirs()
        target.writeText(json.encodeToString(ScreenProbe.serializer(), probe) + "\n")
    }

    /** What ran, and how often, during the [frames] of a motion the test drives itself. For `port/probes.py`, like the rest. */
    protected fun quiet(name: String, frames: Int, runs: Map<String, Int>) =
        write(ScreenProbe(name, frames, runs.filterValues { it >= frames / 2 }, emptyList(), stopped = null))

    /** Shows [content] on the phone of a capture and takes no picture: for a test that only taps its way through. */
    protected fun drive(content: @Composable () -> Unit, steps: ComposeContentTestRule.() -> Unit) {
        show(MOMENT, ZONE, content)
        compose.steps()
    }

    private fun show(moment: Instant, zone: ZoneId, content: @Composable () -> Unit): View {
        HLClock.hold(moment, zone)
        TimeZone.setDefault(TimeZone.getTimeZone(zone))
        compose.activity.enableEdgeToEdge()
        val window = compose.activity.findViewById<View>(android.R.id.content)
        ViewCompat.setOnApplyWindowInsetsListener(window) { _, _ -> phoneInsets(window.resources.displayMetrics.density, keyboard, buttonStrip) }
        // The whole window: a view that is only as large as its content cuts off what lies beside it.
        val browser = object : UriHandler {
            override fun openUri(uri: String) {
                openedAddresses += uri
            }
        }
        // The renderer of the test draws no blur: what cannot blur shows its solid stand-in instead of a sharp page behind a bar.
        compose.setContent {
            CompositionLocalProvider(LocalHLDrawsBlur provides false) {
                HLEnvironment {
                    CompositionLocalProvider(LocalUriHandler provides browser) { Box(Modifier.fillMaxSize()) { key(showing) { content() } } }
                }
            }
        }
        compose.runOnUiThread { ViewCompat.dispatchApplyWindowInsets(window, WindowInsetsCompat.CONSUMED) }
        // Before the first step: a page that still grows moves what a tap or a scroll is about to reach.
        compose.settle()
        return window
    }

    /** Puts a keyboard of [height] dp over the lower edge of the window [view] stands in, 0 takes it away. [view] is the `LocalView` of the content. */
    protected fun showKeyboard(height: Int, view: View) {
        keyboard = height
        compose.runOnUiThread { ViewCompat.dispatchApplyWindowInsets(view, phoneInsets(view.resources.displayMetrics.density, height, buttonStrip)) }
        compose.waitForIdle()
    }

    private fun roots(merged: Boolean): List<SemanticsNode> =
        compose.onAllNodes(isRoot(), useUnmergedTree = !merged).fetchSemanticsNodes(atLeastOneRootRequired = true)

    companion object {
        /** The newest Android version Robolectric has. */
        const val SDK = 36

        val MOMENT: Instant = Instant.parse("2026-11-30T09:41:00Z")
        val ZONE: ZoneId = ZoneId.of("Europe/Berlin")

        @OptIn(ExperimentalSerializationApi::class)
        private val json = Json {
            prettyPrint = true
            prettyPrintIndent = "  "
            explicitNulls = false
        }

        @JvmStatic
        @ParameterizedRobolectricTestRunner.Parameters(name = "{0}")
        fun variants(): List<Array<Any>> = chosen().map { arrayOf<Any>(it) }

        /** All four, or the ones `-Phealthlog.variants=germanLight,englishDark` names. */
        private fun chosen(): List<CaptureVariant> =
            System.getProperty("healthlog.variants").orEmpty().split(",").filter(String::isNotBlank).map(CaptureVariant::valueOf).ifEmpty { CaptureVariant.entries }
    }
}

private fun isBlank(picture: File): Boolean {
    val bitmap = BitmapFactory.decodeFile(picture.path)
    val pixels = IntArray(bitmap.width * bitmap.height)
    bitmap.getPixels(pixels, 0, bitmap.width, 0, 0, bitmap.width, bitmap.height)
    return pixels.all { it == pixels[0] }
}

private fun phoneInsets(density: Float, keyboard: Int, buttons: Int): WindowInsetsCompat {
    fun pixels(dp: Int) = (dp * density).toInt()
    return WindowInsetsCompat.Builder()
        .setInsets(WindowInsetsCompat.Type.statusBars(), Insets.of(0, pixels(CaptureVariant.TOP_INSET), 0, 0))
        .setInsets(WindowInsetsCompat.Type.navigationBars(), Insets.of(0, 0, 0, pixels(maxOf(CaptureVariant.BOTTOM_INSET, buttons))))
        .setInsets(WindowInsetsCompat.Type.tappableElement(), Insets.of(0, 0, 0, pixels(buttons)))
        .setInsets(WindowInsetsCompat.Type.ime(), Insets.of(0, 0, 0, pixels(keyboard)))
        .build()
}

/** Turns the test device into the phone of [variant] and undoes everything afterwards. */
private class Phone(private val variant: CaptureVariant, private val size: IntSize) : ExternalResource() {
    private val zone = TimeZone.getDefault()
    private val formats = LocaleFormats.current
    private val catalogue = Localized.catalogue
    private val account = ProfileTimeZoneBox.shared

    // Not in before(): a class derived from ScreenCapture builds its world first. An account that has named no zone
    // takes the one of the machine, and keeps it for every capture after it.
    init {
        TimeZone.setDefault(TimeZone.getTimeZone(ScreenCapture.ZONE))
        ProfileTimeZoneBox.shared = ProfileTimeZoneBox(InMemoryUserDefaults())
    }

    override fun before() {
        RuntimeEnvironment.setQualifiers(variant.qualifiers(size))
        RuntimeEnvironment.setFontScale(variant.fontScale)
        Locale.setDefault(variant.locale)
        LocaleFormats.current = IcuFormats
        // An empty activity to draw in, so no module needs a test manifest.
        val application = ApplicationProvider.getApplicationContext<Application>()
        Localized.catalogue = ResourceCatalogue { application.resources }
        shadowOf(application.packageManager).addOrUpdateActivity(
            ActivityInfo().apply {
                packageName = application.packageName
                name = ComponentName(application, ComponentActivity::class.java).className
                theme = android.R.style.Theme_Material_Light_NoActionBar
            },
        )
    }

    override fun after() {
        LocaleFormats.current = formats
        Localized.catalogue = catalogue
        TimeZone.setDefault(zone)
        ProfileTimeZoneBox.shared = account
        HLClock.release()
    }
}
