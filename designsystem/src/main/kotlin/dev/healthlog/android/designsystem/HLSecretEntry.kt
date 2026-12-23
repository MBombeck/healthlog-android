package dev.healthlog.android.designsystem

import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.KeyboardType

/**
 * `.hlSecretEntry()`: the keyboard of a secure field that is not a sign-in (an
 * access header, an API key). No capitals, no correction. Such a field says
 * nothing about its content, so no password manager offers to save it.
 */
val hlSecretEntry = KeyboardOptions(capitalization = KeyboardCapitalization.None, autoCorrectEnabled = false, keyboardType = KeyboardType.Password)
