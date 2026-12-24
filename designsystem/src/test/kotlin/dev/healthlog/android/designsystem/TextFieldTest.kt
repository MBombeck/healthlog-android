package dev.healthlog.android.designsystem

import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.KeyboardType
import org.junit.Assert.assertEquals
import org.junit.Test

class TextFieldTest {
    @Test
    fun `a field that says nothing begins its sentences with a capital`() {
        assertEquals(KeyboardCapitalization.Sentences, KeyboardOptions.Default.capitalized().capitalization)
        val next = KeyboardOptions(autoCorrectEnabled = false, imeAction = ImeAction.Next).capitalized()
        assertEquals(KeyboardOptions(capitalization = KeyboardCapitalization.Sentences, autoCorrectEnabled = false, imeAction = ImeAction.Next), next)
    }

    @Test
    fun `a field for something else keeps what it says`() {
        for (options in listOf(
            KeyboardOptions(capitalization = KeyboardCapitalization.None),
            KeyboardOptions(capitalization = KeyboardCapitalization.Characters),
            KeyboardOptions(keyboardType = KeyboardType.Decimal),
            KeyboardOptions(keyboardType = KeyboardType.Password, autoCorrectEnabled = false),
        )) {
            assertEquals(options, options.capitalized())
        }
    }
}
