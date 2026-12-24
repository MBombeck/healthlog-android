package dev.healthlog.android.stores

/** A page about mood, mental health or cycle. Swift has `SettingsRoute.cycle` and `MentalWellbeingRoute` for two of them and pushes the others by a flag. */
enum class WellbeingRoute { cycle, mentalWellbeing, mood, moodHistory }
