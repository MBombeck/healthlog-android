package dev.healthlog.android.designsystem

/** The server names the icon of a badge as its web app does, by the Lucide name. A name without a row here shows a question mark, on purpose: an empty circle nobody would notice. */
object LucideToSF {
    private val sfSymbolByLucideName: Map<String, String> = mapOf(
        "Activity" to "waveform.path.ecg",
        "AlertTriangle" to "exclamationmark.triangle.fill",
        "Bug" to "ladybug.fill",
        "CalendarCheck" to "calendar.badge.checkmark",
        "CalendarDays" to "calendar",
        "CalendarRange" to "calendar.badge.clock",
        "ClipboardCheck" to "checklist.checked",
        "FileText" to "doc.text.fill",
        "Fingerprint" to "touchid",
        "Flame" to "flame.fill",
        "Heart" to "heart.fill",
        "KeyRound" to "key.fill",
        "Languages" to "character.bubble.fill",
        "LogIn" to "arrow.right.circle.fill",
        "Moon" to "moon.fill",
        "MoonStar" to "moon.stars.fill",
        "Pill" to "pill.fill",
        "Scale" to "scalemass.fill",
        "ShieldCheck" to "checkmark.shield.fill",
        "SkipForward" to "forward.fill",
        "Smile" to "face.smiling.fill",
        "Sparkles" to "sparkles",
        "Sun" to "sun.max.fill",
        "Target" to "target",
        "Trophy" to "trophy.fill",
        "UserCheck" to "person.crop.circle.badge.checkmark",
        // The card of a hidden badge.
        "HelpCircle" to "questionmark.circle.fill",
    )
    private val byLowercasedName = sfSymbolByLucideName.mapKeys { it.key.lowercase() }

    val knownLucideNames: List<String> = sfSymbolByLucideName.keys.toList()

    fun map(lucideName: String): String = byLowercasedName[lucideName.lowercase()] ?: "questionmark.circle"
}

// inlined: init: `Image(LucideToSF.map(name))`
