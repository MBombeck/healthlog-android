package dev.healthlog.android.models

/** The word someone types before everything goes. A keyboard without umlauts may spell them out. */
object DeleteConfirmationPhrase {
    fun matches(typed: String, required: String): Boolean = typed == required || typed == transliterated(required)

    fun transliterated(phrase: String): String = buildString { for (character in phrase) append(spelled[character] ?: character) }

    private val spelled = mapOf('Ä' to "AE", 'Ö' to "OE", 'Ü' to "UE", 'ä' to "ae", 'ö' to "oe", 'ü' to "ue", 'ß' to "ss", 'ẞ' to "SS")
}
