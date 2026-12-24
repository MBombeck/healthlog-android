package dev.healthlog.android.screens.settings.sub

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/** That the list names every library is checked by `port/licenses.py --check`. */
class SettingsLicensesScreenTests {
    private val assets = File("src/main/assets")
    private val texts = File("../../designsystem/src/main/assets")
    private val packages = ThirdPartyLicenseCatalog.decode(assets.resolve(ThirdPartyLicenseCatalog.resourceName).readBytes())

    @Test
    fun entriesAreComplete() {
        assertTrue(packages.isNotEmpty())
        assertEquals("an identity appears twice", packages.size, packages.map { it.identity }.toSet().size)
        for (item in packages) {
            assertTrue(item.identity, item.name.isNotEmpty() && item.license.isNotEmpty() && item.source.startsWith("https://"))
            assertTrue("${item.identity} carries no full license text", texts.resolve(item.text).readText().length > 200)
        }
    }

    @Test
    fun reflow() {
        val text = """
            The SwiftNIO Project
            ====================

            Permission is hereby granted,
               free of charge, to any person.

            Copyright (c) 2020 A
            Copyright (c) 2021 B
            * first item
              * nested item
            1. Definitions follow
               on two lines.
        """.trimIndent()
        val expected = """
            The SwiftNIO Project
            ====================

            Permission is hereby granted, free of charge, to any person.

            Copyright (c) 2020 A
            Copyright (c) 2021 B
            * first item
              * nested item
            1. Definitions follow on two lines.
        """.trimIndent()
        assertEquals(expected, ThirdPartyLicense.reflowed(text))
    }

    @Test
    fun reflowKeepsEveryWord() {
        val blank = Regex("\\s+")
        for (item in packages) {
            val text = texts.resolve(item.text).readText()
            assertEquals(item.identity, text.trim().split(blank), ThirdPartyLicense.reflowed(text).trim().split(blank))
        }
    }

    @Test
    fun `a licence begins with its first words`() {
        for (item in packages) {
            val shown = ThirdPartyLicense.reflowed(texts.resolve(item.text).readText()).lines()
            assertTrue(item.identity, shown.first().isNotBlank() && shown.last().isNotBlank())
        }
    }

    @Test
    fun brokenFileIsEmpty() {
        assertTrue(ThirdPartyLicenseCatalog.decode("{".encodeToByteArray()).isEmpty())
        assertTrue(ThirdPartyLicenseCatalog.decode("""{"packages":[]}""".encodeToByteArray()).isEmpty())
    }

    @Test
    fun appLicense() {
        assertTrue(HealthLogAppLicense.requiredNotice.startsWith("Required Notice: Copyright"))
        assertTrue(HealthLogAppLicense.sourceCodeURL.startsWith("https://github.com/"))
    }
}
