package dev.healthlog.android.screens.medications

import android.graphics.Bitmap
import dev.healthlog.android.models.AICapabilityState
import dev.healthlog.android.models.AIUnavailableReason
import dev.healthlog.android.models.AIUsageLevel
import dev.healthlog.android.models.AccountAccess
import dev.healthlog.android.models.AccountAccessEntry
import dev.healthlog.android.models.AccountRecordKind
import dev.healthlog.android.models.EmptyPayload
import dev.healthlog.android.models.MedicationIngredient
import dev.healthlog.android.repositories.AIRunsRepository
import dev.healthlog.android.repositories.MedicationIngredientsRepository
import dev.healthlog.android.repositories.SupplementLabelReadFailure
import dev.healthlog.android.services.APIClientProtocol
import dev.healthlog.android.services.APIRequest
import dev.healthlog.android.services.HTTPMethod
import dev.healthlog.android.testing.AppWords
import dev.healthlog.android.util.HLError
import dev.healthlog.android.util.HTTPURLResponse
import dev.healthlog.android.util.hlJson
import dev.healthlog.android.util.localized
import java.io.ByteArrayOutputStream
import java.util.Locale
import kotlin.random.Random
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.setMain
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/** The form of a composition, and the photo of a label that fills it. */
@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class SupplementCompositionEditTests {
    @get:Rule
    val words = AppWords()

    private val german = Locale.GERMANY
    private val vitaminD = MedicationIngredient(nutrient = "vitamin_d", amountPerUnit = 25.0, unit = "ug", enteredAmount = 1000.0, enteredUnit = "IU", label = "Vitamin D")

    /** Has the catalogue; the rest answers as a test says. */
    private class Server : APIClientProtocol {
        val sent = mutableListOf<APIRequest<*>>()
        var save: () -> String = { """{"ingredients":[],"recompute":{"queued":true}}""" }
        var extract: () -> Pair<Int, String> = { 202 to """{"runId":"run-1","status":"QUEUED","pollAfterMs":0}""" }
        var run = ""

        override suspend fun <T : Any> send(request: APIRequest<T>): T {
            if (request.path != CATALOG_PATH) sent += request
            val answer = when {
                request.path == CATALOG_PATH -> CATALOG
                request.path.startsWith("/api/ai-runs") -> run
                else -> save()
            }
            return hlJson.decodeFromString(request.response, answer)
        }

        override suspend fun sendVoid(request: APIRequest<EmptyPayload>) = Unit
        override suspend fun download(request: APIRequest<ByteArray>): Pair<ByteArray, HTTPURLResponse> {
            sent += request
            val (status, body) = extract()
            return """{"data":$body,"error":null}""".encodeToByteArray() to HTTPURLResponse(null, status)
        }

        fun finished(status: String, result: String = "null", error: String = "null") {
            run = """{"id":"run-1","kind":"SUPPLEMENT_LABEL_EXTRACT","documentId":null,"status":"$status","result":$result,"error":$error,
                "createdAt":"2026-11-05T09:00:00.000Z","startedAt":null,"finishedAt":null,"queuedForMs":null,"retryAfterMs":0}"""
        }
    }

    private val server = Server()

    @Before
    fun useMain() = Dispatchers.setMain(Dispatchers.Unconfined)

    @After
    fun releaseMain() = Dispatchers.resetMain()

    private suspend fun model(lines: List<MedicationIngredient> = listOf(vitaminD)) = MedicationCompositionEditorModel(
        "med", lines, MedicationIngredientsRepository(server, AIRunsRepository(server, sleep = {})), locale = german,
    ).also { it.loadCatalog() }

    private fun body(request: APIRequest<*>): JsonObject = Json.parseToJsonElement(checkNotNull(request.body).decodeToString()).jsonObject
    private val jpeg = byteArrayOf(0xFF.toByte(), 0xD8.toByte(), 0xFF.toByte(), 0)

    @Test
    fun `the catalogue builds the form, water and broken entries are left out`() = runBlocking {
        val catalog = checkNotNull(model().catalog)
        assertEquals(listOf("vitamin_d", "magnesium", "dha"), catalog.ingredientEntries.map { it.code })
        assertEquals(listOf("ug", "mg", "IU"), catalog.entry("vitamin_d")?.offeredUnits)
        assertEquals("a broken unit costs only itself", listOf("mg"), catalog.entry("dha")?.offeredUnits)
    }

    @Test
    fun `a stored line opens as it was entered, and unchanged it saves nothing`() = runBlocking {
        val model = model()
        val row = model.rows.single()
        assertEquals(listOf("vitamin_d", "1000", "IU"), listOf(row.nutrient, row.amountText, row.unit))
        assertFalse(model.hasChanges || model.canSave)
    }

    @Test
    fun `a save sends what was typed, and a second try has the same key`() = runBlocking {
        val model = model()
        model.addRow()
        val row = model.rows.last().id
        model.choose("magnesium", row)
        assertEquals("the unit comes with the nutrient", "mg", model.rows.last().unit)
        assertFalse("no amount yet", model.canSave)
        model.setAmount("1,5", row)
        assertEquals("a nutrient is offered once", setOf("vitamin_d"), model.takenCodes(except = row))
        val answer = server.save
        server.save = { throw HLError.Server(500, null, "x") }
        assertFalse(model.save())
        assertEquals(localized("medications.composition.edit.error.generic"), model.saveError)
        server.save = answer
        assertTrue(model.save())
        assertEquals(2, server.sent.size)
        assertTrue(server.sent.all { it.method == HTTPMethod.put && it.path == "/api/medications/med/ingredients" })
        assertEquals(1, server.sent.map { it.idempotencyKey }.toSet().size)
        assertEquals("\"MANUAL\"", "${body(server.sent[1])["source"]}")
        val lines = body(server.sent[1]).getValue("ingredients").jsonArray.map { it.jsonObject }
        assertEquals("1.5", "${lines[1]["amount"]}")
        assertEquals(setOf("nutrient", "amount", "unit"), lines[1].keys)
    }

    @Test
    fun `forty rows and no more, and none at all clears the composition`() = runBlocking {
        val model = model()
        repeat(45) { model.addRow() }
        assertTrue(model.rows.size == 40 && !model.canAddRow)
        model.rows.forEach { model.remove(it.id) }
        assertTrue(model.canSave && model.save())
        assertEquals("[]", "${body(server.sent.single())["ingredients"]}")
    }

    @Test
    fun `a unit the server refuses is marked with those it takes`() = runBlocking {
        val model = model()
        val row = model.rows.single().id
        model.setUnit("old", row)
        server.save = { throw HLError.Server(422, "medications.ingredients.unitMismatch", "x") }
        assertFalse(model.save())
        assertEquals(listOf("ug", "mg", "IU"), model.rows.single().allowedUnits)
        model.setUnit("ug", row)
        assertNull(model.rows.single().allowedUnits)
    }

    @Test
    fun `every refusal of a save has its sentence`() = runBlocking {
        val model = model()
        model.setAmount("2000", model.rows.single().id)
        val sentences = mapOf(
            HLError.Server(422, "medications.ingredients.invalid", "x") to localized("medications.composition.edit.error.invalid"),
            HLError.Server(403, "sharing.access.denied", "x") to localized("medications.composition.edit.error.notAllowed"),
            HLError.Server(404, "medications.notFound", "x") to localized("medications.composition.edit.error.gone"),
            HLError.Offline to localized("medications.composition.edit.error.offline"),
        )
        for ((refusal, sentence) in sentences) {
            server.save = { throw refusal }
            assertFalse(model.save())
            assertEquals(sentence, model.saveError)
        }
    }

    @Test
    fun `a label fills the form and is stored only by a save`() = runBlocking {
        val model = model()
        server.finished(
            "SUCCEEDED",
            """{"ingredients":[{"nutrient":"vitamin_d","amount":1000,"unit":"IU","confidence":"high","printedText":"Vitamin D3 1000 IE"},
            {"nutrient":"magnesium","amount":187.5,"unit":"mg","confidence":"low","printedText":"Magnesium 375 mg"},
            {"nutrient":"unobtainium","amount":5,"unit":"mg","confidence":"high","printedText":"Something 5 mg"}],
            "unmatched":[{"printedText":"Cellulose"}],"servingNote":"per 2 capsules"}""",
        )
        model.readLabel { jpeg }
        assertNull(model.labelError)
        assertEquals(listOf("1000" to false, "187,5" to true), model.rows.map { it.amountText to it.needsCheck })
        assertEquals(listOf("Cellulose", "Something 5 mg"), model.proposal?.unmatched)
        assertTrue(server.sent.none { it.method == HTTPMethod.put })
        assertTrue(model.save())
        assertEquals("\"LABEL_AI\"", "${body(server.sent.last())["source"]}")
    }

    @Test
    fun `a reading that is refused leaves the form and says why`() = runBlocking {
        val model = model()
        val reasons = mapOf(
            HLError.Server(422, SupplementLabelReadFailure.fileTypeCode, "x") to "fileType", HLError.Server(413, SupplementLabelReadFailure.fileTooLargeCode, "x") to "fileTooLarge",
            HLError.Server(403, "consent.ai.required", "x") to "unavailable", HLError.Server(503, "aiRuns.readerBusy", "x") to "busy", HLError.Offline to "offline",
        )
        for ((refusal, reason) in reasons) {
            server.extract = { throw refusal }
            model.readLabel { jpeg }
            assertEquals(SupplementLabelReadFailure.of(refusal)?.sentence, model.labelError)
            assertEquals(reason, SupplementLabelReadFailure.of(refusal)?.reason?.name)
            assertEquals("the form stays", 1, model.rows.size)
        }
        assertEquals(reasons.size, reasons.keys.map { SupplementLabelReadFailure.of(it)?.sentence }.toSet().size)
    }

    @Test
    fun `a run that failed says so, one at the budget has the sentence of the budget`() = runBlocking {
        val model = model()
        for ((code, reason) in mapOf("medications.ingredients.extract.failed" to "failed", "medications.ingredients.extract.budgetExceeded" to "budgetExceeded", "aiRuns.workerUnavailable" to "busy")) {
            server.finished("FAILED", error = """{"code":"$code","message":"x","status":422}""")
            model.readLabel { jpeg }
            assertEquals(SupplementLabelReadFailure.of(HLError.Server(422, code, "x"))?.sentence, model.labelError)
            assertEquals(reason, SupplementLabelReadFailure.of(HLError.Server(422, code, "x"))?.reason?.name)
            assertNull(model.proposal)
        }
    }

    @Test
    fun `a picture is made smaller until it fits, and only a JPEG goes out`() {
        val noise = Bitmap.createBitmap(IntArray(600 * 600) { Random(it).nextInt() or (0xFF shl 24) }, 600, 600, Bitmap.Config.ARGB_8888)
        val png = ByteArrayOutputStream().also { noise.compress(Bitmap.CompressFormat.PNG, 100, it) }.toByteArray()
        val small = MedicationIngredientsRepository.labelJPEG(png, limit = 60_000)
        assertTrue("${small.size}", small.size <= 60_000 && small[0] == 0xFF.toByte() && small[1] == 0xD8.toByte())
        assertEquals(SupplementLabelReadFailure.unreadable, runCatching { MedicationIngredientsRepository.labelJPEG("no image".encodeToByteArray()) }.exceptionOrNull())
    }

    @Test
    fun `the photo is for one's own record, the form for who may manage it`() {
        val entries = hlJson.decodeFromString<List<AccountAccessEntry>>(
            """[{"accountId":"a-1","username":"writer","level":"write","recordKind":"shared","sections":["medications"],"canWrite":true},
            {"accountId":"a-2","username":"manager","level":"manage","recordKind":"shared","sections":null,"canWrite":true}]""",
        )
        val (writer, manager) = entries.map { AccountAccess(accounts = entries, active = it, recordKind = AccountRecordKind.shared, canSwitch = true) }
        val own = AccountAccess.ownerOnly
        assertTrue(MedicationCompositionAccess.canEdit(own) && MedicationCompositionAccess.canEdit(manager) && !MedicationCompositionAccess.canEdit(writer))
        val on = AICapabilityState(available = true, reason = null, onDeviceAllowed = false)
        fun photo(access: AccountAccess, state: AICapabilityState = on, reports: Boolean = true, usage: AIUsageLevel = AIUsageLevel.standard) =
            MedicationCompositionAccess.offersLabelPhoto(access, reports, state, usage)
        assertTrue(photo(own))
        assertFalse(photo(manager) || photo(own, usage = AIUsageLevel.frugal) || photo(own, reports = false))
        assertFalse(photo(own, AICapabilityState(available = false, reason = AIUnavailableReason.usageLevel, onDeviceAllowed = false)))
    }

    @Test
    fun `an amount is typed with a comma or a dot, never with groups`() {
        val typed = mapOf("1,5" to 1.5, "1.5" to 1.5, "1.000,5" to null, "abc" to null, "" to null)
        for ((text, amount) in typed) assertEquals(text, amount, MedicationCompositionEditorModel.parseAmount(text, german))
        assertNotNull(MedicationCompositionEditorModel.parseAmount("25", german))
    }

    @Test
    fun `an empty composition is offered to vitamins and supplements`() {
        assertTrue(MedicationCompositionAccess.offersEmptyComposition("SUPPLEMENT") && MedicationCompositionAccess.offersEmptyComposition("VITAMIN"))
        assertFalse(MedicationCompositionAccess.offersEmptyComposition("CARDIO") || MedicationCompositionAccess.offersEmptyComposition(null))
    }

    private companion object {
        const val CATALOG_PATH = "/api/nutrients/catalog"
        const val CATALOG = """{"entries":[
            {"code":"vitamin_d","unit":"ug","labelKey":"k","label":"Vitamin D","syncable":true,"inputUnits":[{"unit":"ug","factorToCanonical":1},
            {"unit":"mg","factorToCanonical":1000},{"unit":"IU","factorToCanonical":0.025}],"upperLimit":null},
            {"code":"magnesium","unit":"mg","labelKey":"k","label":"Magnesium","syncable":true,"inputUnits":[{"unit":"mg","factorToCanonical":1},{"unit":"g","factorToCanonical":1000}],"upperLimit":null},
            {"code":"dha","unit":"mg","labelKey":"k","label":"DHA","syncable":false,"inputUnits":[{"unit":"mg","factorToCanonical":1},{"broken":true}],"upperLimit":null},
            {"code":"water","unit":"ml","labelKey":"k","label":"Water","syncable":true,"inputUnits":[{"unit":"ml","factorToCanonical":1}],"upperLimit":null},{"label":"no code"}]}"""
    }
}
