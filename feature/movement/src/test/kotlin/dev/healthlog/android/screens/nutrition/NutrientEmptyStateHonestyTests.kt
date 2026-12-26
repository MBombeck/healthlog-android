package dev.healthlog.android.screens.nutrition

import dev.healthlog.android.screens.RuleTest
import dev.healthlog.android.util.localized
import java.util.Locale
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** From `NutrientEmptyStateHonestyTests.swift`: the words in German and in English. */
abstract class NutrientEmptyStateHonestyTests(language: Locale) : RuleTest(language) {
    private val texts by lazy { listOf("title", "subtitle", "moduleOff.title", "moduleOff.message", "moduleOff.action").associateWith { localized("nutrients.list.empty.$it") } }

    @Test
    fun `the states say different things, and preparing says nothing`() {
        val moduleOff = checkNotNull(NutrientEmptyState.moduleOff.presentationDescriptor())
        val noData = checkNotNull(NutrientEmptyState.noData.presentationDescriptor())
        assertNotEquals(moduleOff.titleKey, noData.titleKey)
        assertNotEquals(moduleOff.messageKey, noData.messageKey)
        assertNull(NutrientEmptyState.preparing.presentationDescriptor())
    }

    @Test
    fun `only the module can be switched on from here`() {
        assertEquals(NutrientEmptyState.PrimaryAction.enableModule, NutrientEmptyState.moduleOff.presentationDescriptor()?.primaryAction)
        assertNull(NutrientEmptyState.noData.presentationDescriptor()?.primaryAction)
        assertNull(NutrientEmptyState.noData.presentationDescriptor()?.actionKey)
    }

    @Test
    fun `the switch comes before the first read, and that before an empty list`() {
        assertEquals(NutrientEmptyState.moduleOff, NutrientEmptyState.resolve(isModuleEnabled = false, isPreparingHealthKitAccess = true))
        assertEquals(NutrientEmptyState.preparing, NutrientEmptyState.resolve(isModuleEnabled = true, isPreparingHealthKitAccess = true))
        assertEquals(NutrientEmptyState.noData, NutrientEmptyState.resolve(isModuleEnabled = true, isPreparingHealthKitAccess = false))
    }

    @Test
    fun `it names the store of this phone, sends nobody to the settings and blames nobody`() {
        for ((key, text) in texts) {
            assertFalse("$key: $text", text.isBlank() || "nutrients." in text)
            assertFalse("$key: $text", "Apple" in text || "iPhone" in text)
            for (word in forbidden) assertFalse("$key: $word", word in text.lowercase())
            assertFalse(key, Regex("""\b20\d{2}\b""").containsMatchIn(text))
        }
        for (key in listOf("subtitle", "moduleOff.message")) assertTrue(texts[key], "Health Connect" in texts.getValue(key))
        assertTrue(texts.getValue("moduleOff.action").length <= 40)
    }

    @Test
    fun `the days that were looked at stand behind the sentence`() {
        val plain = NutrientEmptyStateView.message("nutrients.list.empty.subtitle", null)
        val counted = NutrientEmptyStateView.message("nutrients.list.empty.subtitle", 90)
        assertEquals(texts["subtitle"], plain)
        assertTrue(counted, counted.startsWith("$plain ") && "90" in counted)
    }

    private companion object {
        val forbidden = listOf(
            "verweigert", "abgelehnt", "verboten", "keine berechtigung", "nicht erlaubt", "kein zugriff", "denied", "refused", "not permitted", "no permission", "not authorised", "not authorized",
            "einstellungen", "unter mehr", "in settings", "go to", "head to", "under more",
            "du hast", "leider", "vergessen", "you forgot", "you have not", "unfortunately", "demnächst", "in kürze", "kommt bald", "coming soon", "shortly",
        )
    }
}

class NutrientEmptyStateGermanTests : NutrientEmptyStateHonestyTests(Locale.GERMANY)

class NutrientEmptyStateEnglishTests : NutrientEmptyStateHonestyTests(Locale.US)
