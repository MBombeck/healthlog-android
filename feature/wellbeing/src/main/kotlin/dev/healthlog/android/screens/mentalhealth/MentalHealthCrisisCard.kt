package dev.healthlog.android.screens.mentalhealth

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.runtime.Composable
import androidx.compose.runtime.key
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.unit.dp
import dev.healthlog.android.designsystem.Divider
import dev.healthlog.android.designsystem.Font
import dev.healthlog.android.designsystem.HLCard
import dev.healthlog.android.designsystem.HLCardLabel
import dev.healthlog.android.designsystem.HLColor
import dev.healthlog.android.designsystem.HLSpace
import dev.healthlog.android.designsystem.HLText
import dev.healthlog.android.designsystem.HLTextLink
import dev.healthlog.android.designsystem.HLTextRole
import dev.healthlog.android.designsystem.Text
import dev.healthlog.android.designsystem.localizedString
import dev.healthlog.android.models.mentalhealth.CrisisResource
import dev.healthlog.android.models.mentalhealth.CrisisResourceSet
import dev.healthlog.android.util.localized
import dev.healthlog.android.util.trimmingWhitespaces
import java.util.Locale

internal object MentalHealthCrisisCard {
    private const val namePrefix = "mentalHealth.crisisResource."

    /** Null for an offer a newer server knows and this app does not: its numbers show without a name, never a key. */
    fun name(`for`: String): String? {
        val key = "$namePrefix$`for`.name"
        return localized(key).takeIf { it != key }
    }

    /** What a tap opens: a number is called, an address opened. Null for a sentence, like the text to a short number. */
    fun link(`for`: String): String? {
        val trimmed = `for`.trimmingWhitespaces()
        if (trimmed.isEmpty()) return null
        if (trimmed.all { it in "0123456789 -" } && trimmed.first().isDigit() && trimmed.last().isDigit()) return "tel:" + trimmed.filter { it.isDigit() }
        if (' ' in trimmed) return null
        val host = trimmed.substringBefore('/')
        val path = if ('/' in trimmed) trimmed.substringAfter('/') else null
        val isHost = '.' in host && !host.startsWith('.') && !host.endsWith('.') && host.all { it.isPlain() || it in ".-" }
        if (!isHost || path != null && !path.all { it.isPlain() || it in ".-/_~" }) return null
        return "https://" + host.lowercase(Locale.ROOT) + (if (path == null) "" else "/$path")
    }

    private fun Char.isPlain() = this in 'a'..'z' || this in 'A'..'Z' || this in '0'..'9'
}

/** Where help is, right away: the emergency number, and who to talk to. It stands above everything else of a result. */
@Composable
fun MentalHealthCrisisCard(crisis: CrisisResourceSet, modifier: Modifier = Modifier) {
    val accent = HLColor.statusWarn
    HLCard(
        localizedString("mentalHealth.crisis.title"),
        // A quiet line at the edge, no alarm.
        modifier.drawWithContent {
            drawContent()
            val inset = HLSpace.sm.toPx()
            drawRoundRect(accent, Offset(0f, inset), Size(3.dp.toPx(), size.height - 2 * inset), CornerRadius(2.dp.toPx()))
        },
    ) {
        Column(Modifier.fillMaxWidth(), Arrangement.spacedBy(HLSpace.md)) {
            Text(localizedString("mentalHealth.crisis.intro"), font = Font.hlSubhead, foregroundStyle = HLText.secondary)
            Text(localizedString("mentalHealth.crisis.ifDanger", crisis.emergencyNumber), font = Font.hlSubhead.weight(Font.Weight.semibold), foregroundStyle = HLText.primary)
            Divider()
            HLCardLabel(localizedString("mentalHealth.crisis.resourcesTitle"))
            for (resource in crisis.resources) key(resource.id) { ResourceRow(resource) }
        }
    }
}

@Composable
private fun ResourceRow(resource: CrisisResource) = Column(Modifier.fillMaxWidth(), Arrangement.spacedBy(HLSpace.xs)) {
    MentalHealthCrisisCard.name(resource.id)?.let { Text(it, HLTextRole.rowTitle) }
    for (contact in resource.contacts) {
        val link = MentalHealthCrisisCard.link(contact)
        if (link != null) HLTextLink(contact, destination = link, font = Font.hlSubhead) else Text(contact, font = Font.hlSubhead, foregroundStyle = HLText.secondary)
    }
}

// inlined: ifDangerText, contactView, resourceRow: in the card
// omitted: onAppear, noteHardMoment: it keeps the question for a review in the App Store away for a week; this app never asks for one
// inlined: HLSpace.md 1 of 2: the rows stand in the column of the card, which has the same gap
