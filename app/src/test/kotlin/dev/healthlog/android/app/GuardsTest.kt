package dev.healthlog.android.app

import dev.healthlog.android.stores.LogoutClearable
import dev.healthlog.android.testing.guards.compiledClasses
import dev.healthlog.android.testing.guards.intolerantEnums
import dev.healthlog.android.testing.guards.storesWithoutLogout
import dev.healthlog.android.util.AppLanguage
import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** Rules for every module at once; the app is the only one that sees them all. */
class GuardsTest {
    private val classes = compiledClasses("dev.healthlog.android").filterNot { ".testing." in it.name }

    /** Stores that keep their content when an account leaves, each with its reason. */
    private val survivesLogout = mapOf(
        "AuthStore" to "it is the one that signs out, and ends as nobody",
        "OnboardingDraftStore" to "what was typed before the sign-in; the next setup begins with resetOnboarding",
        "OutboxStore" to "unsent writes wait for their owner; OutboxQueue.clearAll empties it when nobody will come back",
        "GLP1LocalStore" to "the journals wait for their owner; BodyDataContainer.wipe deletes them with the account",
        "ExportStore" to "it holds nothing; the files it wrote go with ExportStore.removeFiles, which the sign-out calls",
        "AndroidKeychainStore" to "AuthService takes the credentials out; the id of the device stays",
        "AnamnesisFactsStore" to "belongs to its page, and no page outlives the sign-out",
        "LifeCircumstancesStore" to "the same",
        "MovementStore" to "the same",
        "DayWeatherStore" to "the same",
        "EmergencyProfileStore" to "the same",
        "SymptomDefinitionsStore" to "the same",
        "LabScanStore" to "belongs to the sheet of the scan, and no sheet outlives the sign-out",
        "DocumentFactsReviewStore" to "belongs to the sheet of the review, and no sheet outlives the sign-out",
        "CoachChatStore" to "CoachConversationStore.wipe empties its file, which the sign-out waits for",
        "SeizureTimerStore" to "SeizuresStore empties it",
        "LabsChangesDismissStore" to "LabsStore empties it",
        "ThresholdNudgePrefStore" to "the choice for this phone, as on iOS; it holds no value and no marker",
    )

    /** The answers about life circumstances: one nobody can read is left out or says so, and never passes for another, as on iOS. */
    private val lifeAnswers = listOf(
        "LifeSectionKey", "LifeFactKind", "LifeTobaccoProduct", "LifeWorkSituation", "LifeWorkPhysicalNature", "LifeWorkExposure", "LifeDietPattern", "LifeDietSpecific",
        "LifeLatestCaffeine", "LifeHealthGoal", "LifeWeekday", "LifeDerived.PackYears.Status", "LifeDerived.ScreeningHint.HintID", "LifeDerived.ScreeningHint.Status",
    ).associate { "dev.healthlog.android.models.lifecircumstances.$it" to "stands above" }

    /** Enums that may throw on a new value, each with its reason. */
    private val mayThrow = mapOf(
        "dev.healthlog.android.models.ChartContextMedicationMark.Kind" to "a mark of a kind nobody can draw drops alone, as on iOS",
        "dev.healthlog.android.models.ChartContextCyclePhase.Phase" to "the same",
        "dev.healthlog.android.models.RelatedLink.Kind" to "RelatedLinks leaves out a link of a kind it does not know",
        "dev.healthlog.android.models.GlucoseContext" to "MeasurementDTO reads it by hand and keeps the row without it",
        "dev.healthlog.android.models.MetricKind" to "names a request and a row of the app's own cache, the server never fills it",
        "dev.healthlog.android.models.MeasurementSource" to "the same",
        "dev.healthlog.android.models.InjectionSite" to "the wire carries it as text; this is the form of the app's own cache",
        "dev.healthlog.android.models.Weekday" to "the wire carries the days as text and skips a number that is no day; this is the form of the app's own cache",
        "dev.healthlog.android.models.NutrientReferenceDirection" to "NutrientDailySeriesDTO leaves out a reference it cannot place, a guess would colour it wrongly",
        "dev.healthlog.android.models.NutrientTargetDirection" to "NutrientTargetsDTO leaves out that target alone",
        "dev.healthlog.android.models.NutrientWaterWriteMode" to "only ever sent",
        "dev.healthlog.android.models.documents.DocumentFactDecision.Action" to "only ever sent",
        "dev.healthlog.android.models.mentalhealth.MentalHealthInstrument" to "a score never passes for one of another questionnaire, as on iOS",
        "dev.healthlog.android.widgetshared.MedicationIntakeOutcome" to "stands in the app's own ledger only",
        "dev.healthlog.android.cache.ReminderLog.Way" to "stands in the app's own log of the reminders only",
        "dev.healthlog.android.cache.ReminderLog.Cause" to "the same",
        "dev.healthlog.android.cache.ReminderLog.Outcome" to "the same",
        "dev.healthlog.android.models.BloodPressureWeek.Part" to "a week whose next step nobody can place says that it could not be read, as on iOS",
        "dev.healthlog.android.models.BloodPressureWeekStart.FirstDay" to "only ever sent",
        "dev.healthlog.android.repositories.MedicationIngredientsRepository.Source" to "only ever sent",
        "dev.healthlog.android.models.documents.DocumentFactDecision.Action" to "only ever sent",
        "dev.healthlog.android.models.AnamnesisFactKind" to "AnamnesisFactsPayload leaves out a fact of a kind it does not know",
        "dev.healthlog.android.models.HealthKitRecordingMethod" to "read alone only from a reading this app stored; the word of the server goes through ReadingOrigin.of",
    ) + lifeAnswers

    @Test
    fun `account-wipe, every store takes part in the logout`() =
        assertEquals(emptyList<String>(), storesWithoutLogout(classes, LogoutClearable::class.java, survivesLogout))

    @Test
    fun `tolerant, no enum from the server throws on a new value`() {
        val found = intolerantEnums(classes)
        assertEquals(emptyList<String>(), found.filter { it.substringAfterLast(' ') !in mayThrow })
        assertEquals("exempt, but tolerant or gone", emptySet<String>(), mayThrow.keys - found.map { it.substringAfterLast(' ') }.toSet())
    }

    @Test
    fun `the guards see the classes of all modules`() {
        val names = classes.map { it.name }
        assertTrue("$names", "dev.healthlog.android.models.MedicationDoseHistoryRow" in names)
        assertTrue("$names", LogoutClearable::class.java.name in names)
    }

    /**
     * The chart on the whole screen lets the phone turn, and the phone goes dark
     * at sunset. A new activity would close what is open in that moment and
     * forget what was typed.
     */
    @Test
    fun `nothing the phone changes on its own closes the open page`() {
        val handled = Regex("configChanges=\"([^\"]+)\"").find(File("src/main/AndroidManifest.xml").readText())?.groupValues?.get(1).orEmpty().split("|")
        val changes = listOf(
            "orientation", "screenSize", "smallestScreenSize", "screenLayout", "keyboard", "keyboardHidden", "navigation",
            "uiMode", "fontScale", "density", "locale", "layoutDirection", "fontWeightAdjustment",
        )
        assertEquals("missing in configChanges", emptyList<String>(), changes - handled.toSet())
    }

    /** A picked film read whole ends the app: no `catch` for a failed read holds a lack of memory. */
    @Test
    fun `what another app hands over is read with a limit`() {
        val opening = File("..").walkTopDown().onEnter { it.name != "build" && it.name != "test" }
            .filter { it.extension == "kt" && "/src/main/" in it.path && "openInputStream(" in it.readText() }.toList()
        assertTrue("$opening", opening.size >= 3)
        val whole = Regex("""openInputStream\([^)]*\)[^\n]*(readBytes|readAllBytes|readText|source\(\))""")
        assertEquals(emptyList<String>(), opening.filter { whole.containsMatchIn(it.readText()) }.map { it.name })
    }

    /**
     * What is settled comes out of the store, the ledger and the queue. A page that remembers it under keys of its own
     * misses the writer nobody thought of, and names a dose that is done as the next one.
     */
    @Test
    fun `no page keeps the settled doses under keys of its own`() {
        val pages = File("../feature").walk().filter { it.extension == "kt" && "/src/main/" in it.path }.filter { "settledDoses()" in it.readText() }.toList()
        assertTrue("the guard looks at nothing", pages.size > 3)
        val kept = Regex("""remember\([^)]*\)\s*\{(?!\s*derivedStateOf)[^}]*settledDoses\(\)""")
        assertEquals(emptyList<String>(), pages.filter { kept.containsMatchIn(it.readText()) }.map { it.name })
        assertTrue(kept.containsMatchIn("remember(a.b, c) { store.settledDoses() }"))
    }

    /** `PrivacyCoverPolicy`: the phone always covers the app in the overview. */
    @Test
    fun `the overview of the running apps shows nothing`() {
        val activity = File("src/main/kotlin/dev/healthlog/android/app/MainActivity.kt").readText()
        assertTrue("from Android 13 on", "setRecentsScreenshotEnabled(false)" in activity)
        assertTrue("before that", "addFlags(WindowManager.LayoutParams.FLAG_SECURE)" in activity)
    }

    /** The language of the app alone is chosen in the settings of the phone, which only offer what this list names. */
    @Test
    fun `the phone offers every language of the app`() {
        val offered = Regex("<locale android:name=\"([^\"]+)\"").findAll(File("src/main/res/xml/locales_config.xml").readText()).map { it.groupValues[1] }.toSet()
        assertEquals(AppLanguage.entries.map { it.rawValue }.toSet(), offered)
    }

    /**
     * The totals this phone sent belong to it alone (`SentTotals`): carried to a
     * new phone, they would let it lower the days another one counted. Neither a
     * backup nor a device transfer takes anything of the app along.
     */
    @Test
    fun `nothing of the app goes into a backup or to a new phone`() {
        val manifest = File("src/main/AndroidManifest.xml").readText()
        assertTrue("android:allowBackup=\"false\"" in manifest)
        assertTrue("android:dataExtractionRules=\"@xml/data_extraction_rules\"" in manifest)
        val rules = File("src/main/res/xml/data_extraction_rules.xml").readText()
        for (section in listOf("cloud-backup", "device-transfer")) {
            val body = rules.substringAfter("<$section").substringBefore("</$section>")
            for (domain in listOf("root", "file", "database", "sharedpref", "external")) assertTrue("$section $domain", "<exclude domain=\"$domain\" />" in body)
            assertFalse(section, "<include" in body)
        }
    }
}
