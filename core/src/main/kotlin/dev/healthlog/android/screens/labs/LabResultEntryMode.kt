package dev.healthlog.android.screens.labs

import dev.healthlog.android.util.RawRepresentable

/** A result is a number, or a word ("negativ"). A form sends one of the two, never an empty number for a word. */
enum class LabResultType(override val rawValue: String) : RawRepresentable { numeric("numeric"), qualitative("qualitative") }
