package dev.healthlog.android.app

import android.database.sqlite.SQLiteDatabase
import android.os.ParcelFileDescriptor
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isEnabled
import androidx.compose.ui.test.isHeading
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextInput
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import dev.healthlog.android.designsystem.R
import dev.healthlog.android.services.KeychainKey
import dev.healthlog.android.stores.WebLoginAvailability
import java.io.File
import java.net.HttpURLConnection
import java.net.URL
import java.time.Instant
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/**
 * The installed app against a real HealthLog server without an account, on an
 * emulator: the first account with its setup token, the medical notice, a
 * medication through its form while the phone turns dark, a dose, a blood
 * pressure, signing out and what is left then, signing in with the password,
 * and the session after a restart. With the real Keystore, the real databases
 * and a real network.
 *
 * `.github/workflows/server.yml` starts both and passes `server` and `setupToken`.
 */
@RunWith(AndroidJUnit4::class)
class RealServerTest {
    @get:Rule
    val compose = createAndroidComposeRule<MainActivity>()

    private val arguments = InstrumentationRegistry.getArguments()
    private val app get() = compose.activity.application as HealthLogApplication

    private fun waitFor(tag: String) = compose.waitUntil("$tag; error: ${app.container.authStore.lastError?.localizedDescription}", 60_000) {
        compose.onAllNodesWithTag(tag).fetchSemanticsNodes().isNotEmpty()
    }

    /** As a person taps: not before the control takes it. The form of a dose reads the doses of the day first. */
    private fun tap(tag: String) {
        waitFor(tag)
        compose.waitUntil("$tag takes a tap", 60_000) { compose.onAllNodes(hasTestTag(tag) and isEnabled()).fetchSemanticsNodes().isNotEmpty() }
        compose.onNodeWithTag(tag).performClick()
    }

    private fun type(label: String, text: String) = compose.onNode(hasSetTextAction() and hasContentDescription(label)).performTextInput(text)

    private fun shell(command: String) =
        InstrumentationRegistry.getInstrumentation().uiAutomation.executeShellCommand(command).let { ParcelFileDescriptor.AutoCloseInputStream(it).use { out -> out.readBytes() } }

    /**
     * The setup behind the sign-in, whichever pages this server and this phone
     * ask for: everything is left for later, only whose record it is has to be
     * said. Ends where [until] shows.
     */
    private fun walkSetup(until: String) {
        val answers = listOf(
            "onboarding.healthKit.skip", "onboarding.notifications.skip", "onboarding.aiSource.skip", "onboarding.anamnesis.skip",
            "onboarding.baselineProfile.skip", "setup.step.skip",
        )
        fun isShown(tag: String) = compose.onAllNodesWithTag(tag).fetchSemanticsNodes().isNotEmpty()
        repeat(12) {
            compose.waitUntil("the next page of the setup", 60_000) { isShown(until) || isShown("setup.who.me") || answers.any(::isShown) }
            if (isShown(until)) return
            val page = titles()
            if (isShown("setup.who.me")) {
                tap("setup.who.me")
                tap("setup.step.continue")
            } else {
                tap(answers.first(::isShown))
            }
            // The page stays until the server has the answer. A second tap would hit it while it leaves.
            compose.waitUntil("the setup goes on after $page", 60_000) { titles() != page }
        }
        throw AssertionError("the setup does not end")
    }

    private fun titles() = compose.onAllNodes(isHeading()).fetchSemanticsNodes().flatMap { it.config.getOrNull(SemanticsProperties.Text).orEmpty() }.map { it.text }

    /** Past the app: what the server holds, and a reading this app cannot enter yet. */
    private fun ask(method: String, path: String, body: String? = null): String {
        val request = URL(checkNotNull(arguments.getString("server")) + path).openConnection() as HttpURLConnection
        request.requestMethod = method
        request.setRequestProperty("Authorization", "Bearer " + app.container.keychain.getString(KeychainKey.authToken))
        if (body != null) {
            request.doOutput = true
            request.setRequestProperty("Content-Type", "application/json")
            request.outputStream.use { it.write(body.toByteArray()) }
        }
        val answer = (if (request.responseCode < 400) request.inputStream else request.errorStream)?.use { it.readBytes().decodeToString() }.orEmpty()
        assertTrue("$method $path: ${request.responseCode} $answer", request.responseCode < 300)
        return answer
    }

    /** Dark at sunset and a larger text while a form is half filled: nothing typed is lost. */
    private fun addMedication() {
        tap("medications.header.addButton")
        waitFor("hl.sheet.confirm")
        // A field is called by its placeholder, as on iOS.
        val name = compose.activity.getString(R.string.med_form_name_placeholder)
        val dose = compose.activity.getString(R.string.med_form_dose_placeholder)
        type(name, MEDICATION)
        shell("cmd uimode night yes")
        shell("settings put system font_scale 1.15")
        compose.waitForIdle()
        compose.waitUntil("the name is still there", 20_000) { compose.onAllNodes(hasSetTextAction() and hasText(MEDICATION)).fetchSemanticsNodes().isNotEmpty() }
        shell("settings put system font_scale 1.0")
        type(dose, "10 mg")
        tap("hl.sheet.confirm")
        compose.waitUntil("the medication is in the list", 30_000) { app.container.medicationsStore.medications.any { it.name == MEDICATION } }
        assertTrue(MEDICATION in ask("GET", "/api/medications"))
    }

    private fun logDose() {
        val id = app.container.medicationsStore.medications.single { it.name == MEDICATION }.id
        tap("plus.circle")
        tap("capture.picker.row.medication")
        // Its dose is at eight. While that one is due the sheet asks for it at once, at any other time the form is behind a button.
        fun isShown(tag: String) = compose.onAllNodesWithTag(tag).fetchSemanticsNodes().isNotEmpty()
        compose.waitUntil("the sheet for a dose", 60_000) { isShown("meds.quick.commit") || isShown("meds.quick.freelog") }
        // The sheet opens the only dose that is due by itself.
        compose.waitForIdle()
        if (isShown("meds.quick.commit")) {
            tap("meds.quick.commit")
        } else {
            tap("meds.quick.freelog")
            waitFor("med.intake_form.time")
            tap("med.intake_form.save")
        }
        compose.waitUntil("the server has the dose", 30_000) { "\"takenAt\":\"" in ask("GET", "/api/medications/$id/intake?limit=5") }
    }

    private fun readBloodPressure() {
        val at = Instant.now().minusSeconds(3600)
        ask("POST", "/api/measurements", """[{"type":"BLOOD_PRESSURE_SYS","value":128,"unit":"mmHg","measuredAt":"$at"},{"type":"BLOOD_PRESSURE_DIA","value":82,"unit":"mmHg","measuredAt":"$at"}]""")
        tap("sparkles")
        tap("insights.tabStrip.pill.bloodPressure")
        compose.waitUntil("the reading is on the page", 60_000) { compose.onAllNodes(hasText("128/82", substring = true), useUnmergedTree = true).fetchSemanticsNodes().isNotEmpty() }
    }

    /** Rows of the two databases, and every file of the app that names something of the account. */
    private fun left(traces: List<String>): List<String> {
        val rows = listOf("HealthLogCache", "HealthLogOutbox").flatMap { name ->
            SQLiteDatabase.openDatabase(app.getDatabasePath(name).path, null, SQLiteDatabase.OPEN_READWRITE).use { base ->
                val tables = base.rawQuery("SELECT name FROM sqlite_master WHERE type='table' AND name NOT LIKE 'sqlite_%' AND name NOT IN ('room_master_table','android_metadata')", null)
                    .use { found -> buildList { while (found.moveToNext()) add(found.getString(0)) } }
                assertTrue("$name has tables", tables.isNotEmpty())
                tables.mapNotNull { table ->
                    val count = base.rawQuery("SELECT count(*) FROM \"$table\"", null).use { it.moveToFirst(); it.getInt(0) }
                    "$count rows in $name.$table".takeIf { count > 0 }
                }
            }
        }
        val folder = File(app.applicationInfo.dataDir)
        val files = folder.walk().onEnter { it.name != "databases" && it.name != "code_cache" }.filter { it.isFile }.flatMap { file ->
            val text = file.readText(Charsets.ISO_8859_1)
            traces.filter { it in text }.map { "${file.relativeTo(folder)} names $it" }
        }
        return rows + files
    }

    @Test
    fun theWayThroughTheApp() {
        tap("onboarding.welcome.cta")
        waitFor("onboarding.serverCustom")
        compose.onNodeWithTag("onboarding.serverCustom").performTextInput(checkNotNull(arguments.getString("server")))
        tap("onboarding.serverURLContinue")
        tap("onboarding.trustboundary.confirm")

        waitFor("onboarding.registerCTA")
        // The question whether an account exists has to be answered before the form asks for the token.
        compose.waitUntil("the server asks for its setup token", 30_000) { app.container.onboardingDraft.setupRequired }
        compose.onNodeWithTag("onboarding.registerCTA").performScrollTo().performClick()
        waitFor("onboarding.registrationSubmit")
        type("Email", EMAIL)
        type("Username", "tester")
        compose.onNode(hasSetTextAction() and hasContentDescription("Password", substring = true)).performTextInput(PASSWORD)
        compose.onNodeWithTag("onboarding.registration.setupToken").performScrollTo().performTextInput(checkNotNull(arguments.getString("setupToken")))
        compose.onNodeWithTag("onboarding.registrationSubmit").performScrollTo().performClick()

        walkSetup(until = "disclaimer.ack.confirm")
        tap("disclaimer.ack.confirm")
        waitFor("house")
        assertTrue(app.container.keychain.getString(KeychainKey.authToken) != null)
        tap("pills")
        waitFor("medications.empty")
        addMedication()
        logDose()
        readBloodPressure()

        val traces = listOf(MEDICATION, EMAIL, "tester", app.container.medicationsStore.medications.single().id, checkNotNull(app.container.keychain.getString(KeychainKey.authToken)))
        compose.waitUntil("the answers are stored", 30_000) { left(traces).isNotEmpty() }
        tap("ellipsis")
        tap("more.toolbar.gear")
        tap("settings.hub.account")
        tap("more.row.sign_out")
        tap("logout.confirm.signOut")
        waitFor("onboarding.welcome.cta")
        assertNull(app.container.keychain.getString(KeychainKey.authToken))
        assertNull(app.container.settingsStore.profile)
        assertTrue(app.container.medicationsStore.medications.isEmpty() && app.container.medicationsStore.todayIntakes.isEmpty())
        // The databases are emptied behind the page.
        compose.waitUntil("nothing is left: ${left(traces)}", 15_000) { left(traces).isEmpty() }

        // The address is still known, so only the account is asked for.
        tap("onboarding.welcome.cta")
        tap("onboarding.serverURLContinue")
        tap("onboarding.trustboundary.confirm")
        // This server offers its own page in the browser; the password is behind the link.
        compose.waitUntil("the ways in are known", 30_000) {
            listOf("onboarding.webLoginFallback", "onboarding.passwordLoginCTA").any { compose.onAllNodesWithTag(it).fetchSemanticsNodes().isNotEmpty() } &&
                app.container.onboardingDraft.webLoginAvailability != WebLoginAvailability.probing
        }
        if (compose.onAllNodesWithTag("onboarding.webLoginFallback").fetchSemanticsNodes().isNotEmpty()) tap("onboarding.webLoginFallback")
        waitFor("onboarding.passwordLoginCTA")
        type("Email", EMAIL)
        type("Password", PASSWORD)
        compose.onNodeWithTag("onboarding.passwordLoginCTA").performScrollTo().performClick()
        // The notice was confirmed on the server, so it does not come again. The account is set up, this phone may still owe its own pages.
        walkSetup(until = "house")
        compose.waitUntil("the profile is loaded", 30_000) { app.container.settingsStore.profile != null }
        assertEquals("tester", app.container.settingsStore.profile?.username)
        compose.waitUntil("the server still has the medication", 30_000) { app.container.medicationsStore.medications.any { it.name == MEDICATION } }

        // A new window finds the session.
        compose.activityRule.scenario.recreate()
        waitFor("house")
    }

    private companion object {
        const val EMAIL = "tester@example.org"
        const val PASSWORD = "correct horse battery"
        const val MEDICATION = "Lisinopril"
    }
}
