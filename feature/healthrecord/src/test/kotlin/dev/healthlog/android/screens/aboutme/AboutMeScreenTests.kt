package dev.healthlog.android.screens.aboutme

import dev.healthlog.android.screens.HealthRecordTest
import dev.healthlog.android.util.localized
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Test

/** The texts of `AboutMeScreenTests.swift`. Which rows the page has, and in which order, stands in [AboutMeCapture]. */
class AboutMeScreenTests : HealthRecordTest() {
    @Test
    fun `the footers that only pointed elsewhere are gone`() {
        for (key in listOf("aboutMe.profile.footer", "aboutMe.insurance.footer")) assertEquals(key, localized(key))
    }

    @Test
    fun `every text about the body is there`() {
        val names = listOf("title", "footer", "height", "sex", "dateOfBirth", "age", "weight", "editInProfile")
        for (key in names.map { "aboutMe.body.$it" }) assertNotEquals(key, localized(key))
    }
}
