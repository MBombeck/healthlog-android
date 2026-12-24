package dev.healthlog.android.models

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class DeleteConfirmationPhraseTests {
    @Test
    fun germanSpellings() {
        assertTrue(DeleteConfirmationPhrase.matches("LÖSCHEN", required = "LÖSCHEN"))
        assertTrue(DeleteConfirmationPhrase.matches("LOESCHEN", required = "LÖSCHEN"))
        for (typed in listOf("LOSCHEN", "löschen", "loeschen", "LÖSCHEN ", "")) assertFalse(typed, DeleteConfirmationPhrase.matches(typed, required = "LÖSCHEN"))
    }

    @Test
    fun englishUnchanged() {
        assertTrue(DeleteConfirmationPhrase.matches("DELETE", required = "DELETE"))
        assertFalse(DeleteConfirmationPhrase.matches("delete", required = "DELETE"))
        assertFalse(DeleteConfirmationPhrase.matches("DELETEE", required = "DELETE"))
    }
}
