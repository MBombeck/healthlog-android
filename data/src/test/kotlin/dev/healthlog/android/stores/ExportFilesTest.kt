package dev.healthlog.android.stores

import java.io.File
import java.time.Duration
import java.time.Instant
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

/** An exported file holds the whole record in plain text. It must not stay on the phone for as long as somebody is signed in. */
class ExportFilesTest {
    @get:Rule
    val folder = TemporaryFolder()

    private val now = Instant.parse("2026-12-24T09:00:00Z")

    private fun file(name: String, age: Duration): File =
        folder.newFile(name).apply { setLastModified(now.minus(age).toEpochMilli()) }

    @Test
    fun `what was exported more than a day ago goes, whatever it is`() {
        val names = listOf(
            "healthlog-measurements-user-1-2026-12-23.csv", "healthlog-mood-2026-12-23.csv", "healthlog-medications-2026-12-23.csv",
            "healthlog-export-2026-12-23.json", "healthlog-backup-2026-12-23.hlx",
        )
        for (name in names) file(name, age = Duration.ofHours(25))
        file("healthlog-export-2026-12-24.json", age = Duration.ofHours(23))
        file("somebody-elses.txt", age = Duration.ofHours(25))
        ExportStore.sweepOldFiles(folder.root, now)
        assertEquals(setOf("healthlog-export-2026-12-24.json", "somebody-elses.txt"), folder.root.list().orEmpty().toSet())
    }

    @Test
    fun `a shared original of the vault goes after a day under whatever name it had`() {
        val shared = folder.newFolder(ExportStore.documentsFolder)
        for ((name, hours) in mapOf("Befund.pdf" to 25L, "Laborbericht.pdf" to 1L)) File(shared, name).apply { writeText("x") }.setLastModified(now.minus(Duration.ofHours(hours)).toEpochMilli())
        ExportStore.sweepOldFiles(folder.root, now)
        assertEquals(listOf("Laborbericht.pdf"), shared.list().orEmpty().toList())
    }

    @Test
    fun `without anything exported there is nothing to do`() = ExportStore.sweepOldFiles(File(folder.root, "none"), now)
}
