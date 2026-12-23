package dev.healthlog.android.screens.shared

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import dev.healthlog.android.designsystem.HLButton
import dev.healthlog.android.designsystem.HLCard
import dev.healthlog.android.designsystem.HLCardLayout
import dev.healthlog.android.designsystem.HLControlWord
import dev.healthlog.android.designsystem.HLDateFormat
import dev.healthlog.android.designsystem.HLEmptyNote
import dev.healthlog.android.designsystem.HLRow
import dev.healthlog.android.designsystem.HLRowGlyph
import dev.healthlog.android.designsystem.HLSpace
import dev.healthlog.android.designsystem.HlRowLink
import dev.healthlog.android.designsystem.localizedString
import dev.healthlog.android.models.RelatedLink
import dev.healthlog.android.util.CalendarDate
import dev.healthlog.android.util.HLError
import dev.healthlog.android.util.Task
import dev.healthlog.android.util.localized
import java.time.Instant
import java.time.OffsetDateTime
import java.time.ZoneOffset
import kotlin.coroutines.cancellation.CancellationException

/** What the server relates to a record, at the end of its page. Nothing without any: what a person may not see never arrives. */
@Composable
fun RelatedRecordsSection(links: List<RelatedLink>, /** Null for a kind whose page is not here: its row is not a link. */ open: (RelatedLink) -> (() -> Unit)?) {
    if (links.isEmpty()) return
    HLCard(localizedString("related.title"), layout = HLCardLayout.rows) { for (link in links) key(link.id) { RelatedRecordRow(link, open(link)) } }
}

@Composable
fun RelatedRecordRow(link: RelatedLink, onOpen: (() -> Unit)?) {
    val tag = Modifier.testTag("related.row.${link.kind.rawValue}")
    val spoken = RelatedRecordFormat.spokenLabel(link)
    val label = @Composable { modifier: Modifier ->
        HLRow(
            link.label,
            modifier.semantics { contentDescription = spoken },
            detail = RelatedRecordFormat.date(link.date, link.kind),
            leading = { HLRowGlyph(link.kind.icon) },
        )
    }
    if (onOpen != null) HlRowLink(onOpen, tag) { label(Modifier) } else label(tag)
}

object RelatedRecordFormat {
    /**
     * Every date comes as an instant, but some stand for a day: a vaccination,
     * and for a medication, a document and a lab value one that is an anchor.
     * Those show the day they name in every zone. A visit and an episode are
     * moments. What cannot be read is shown as it came.
     */
    fun date(raw: String?, kind: RelatedLink.Kind): String? {
        if (raw.isNullOrEmpty()) return null
        val instant = runCatching { OffsetDateTime.parse(raw).toInstant() }.getOrNull()
            ?: return CalendarDate.components(raw)?.let { day(it.atStartOfDay(ZoneOffset.UTC).toInstant()) } ?: raw
        return if (isCalendarDate(instant, kind)) day(instant) else HLDateFormat.date(instant)
    }

    private fun day(anchor: Instant): String = HLDateFormat.current().formatDate(anchor, HLDateFormat.Style.abbreviated, ZoneOffset.UTC)

    fun isCalendarDate(instant: Instant, kind: RelatedLink.Kind): Boolean = when (kind) {
        RelatedLink.Kind.vaccination -> true
        RelatedLink.Kind.medication, RelatedLink.Kind.document, RelatedLink.Kind.labResult -> CalendarDate.isAnchor(instant)
        RelatedLink.Kind.encounter, RelatedLink.Kind.conditionEpisode -> false
    }

    /** The kind, the name, the date. */
    fun spokenLabel(link: RelatedLink): String =
        listOf(kindName(link.kind), link.label, date(link.date, link.kind)).filter { !it.isNullOrEmpty() }.joinToString(", ")

    fun kindName(kind: RelatedLink.Kind): String = when (kind) {
        RelatedLink.Kind.labResult -> localized("related.kind.labResult")
        RelatedLink.Kind.encounter -> localized("related.kind.encounter")
        RelatedLink.Kind.document -> localized("related.kind.document")
        RelatedLink.Kind.conditionEpisode -> localized("related.kind.conditionEpisode")
        RelatedLink.Kind.medication -> localized("related.kind.medication")
        RelatedLink.Kind.vaccination -> localized("related.kind.vaccination")
    }
}

/** The list for a page whose own read does not carry it. No list, no section; only a failure that is worth another try says so. */
class RelatedRecordsModel {
    sealed interface State {
        data object Idle : State
        data class Loaded(val links: List<RelatedLink>) : State
        data object Failed : State
    }

    var state: State by mutableStateOf(State.Idle)
        private set
    private var fetch: (suspend () -> List<RelatedLink>?)? = null

    suspend fun load(fetch: suspend () -> List<RelatedLink>?) {
        this.fetch = fetch
        reload()
    }

    suspend fun reload() {
        val fetch = fetch ?: return
        state = try {
            State.Loaded(fetch().orEmpty())
        } catch (cancellation: CancellationException) {
            throw cancellation
        } catch (error: Exception) {
            stateAfter(error) ?: return
        }
    }

    companion object {
        /** Null keeps what is there. Offline the foot of the page says it already, and a refusal is no failure. */
        fun stateAfter(error: Exception): State? = when {
            error is HLError.Canceled -> null
            error is HLError.Offline || error is HLError.Unauthorized || error is HLError.ModuleDisabled -> State.Loaded(emptyList())
            error is HLError.Server && (error.status == 403 || error.status == 404) -> State.Loaded(emptyList())
            else -> State.Failed
        }
    }
}

@Composable
fun RelatedRecordsLoadedSection(model: RelatedRecordsModel, open: (RelatedLink) -> (() -> Unit)?) {
    when (val state = model.state) {
        RelatedRecordsModel.State.Idle -> Unit
        is RelatedRecordsModel.State.Loaded -> RelatedRecordsSection(state.links, open)
        RelatedRecordsModel.State.Failed -> HLCard(localizedString("related.title")) {
            Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(HLSpace.sm)) {
                HLEmptyNote(localizedString("related.loadFailed"))
                HLButton(HLControlWord.retry.text, Modifier.testTag("related.retry"), variant = HLButton.Variant.secondary) { Task { model.reload() } }
            }
        }
    }
}
// inlined: RelatedRecordDestination: the page around it opens the record
