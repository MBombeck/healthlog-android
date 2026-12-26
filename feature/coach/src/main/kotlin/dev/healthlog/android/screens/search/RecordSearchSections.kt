package dev.healthlog.android.screens.search

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.runtime.Composable
import androidx.compose.runtime.key
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import dev.healthlog.android.designsystem.HLAsyncListSkeletonRows
import dev.healthlog.android.designsystem.HLDateFormat
import dev.healthlog.android.designsystem.HLEmptyNote
import dev.healthlog.android.designsystem.HLEmptyState
import dev.healthlog.android.designsystem.HLErrorState
import dev.healthlog.android.designsystem.HLInlineProgress
import dev.healthlog.android.designsystem.HLLoadMoreRow
import dev.healthlog.android.designsystem.HLRowGlyph
import dev.healthlog.android.designsystem.HLRowLayout
import dev.healthlog.android.designsystem.HLSectionHeader
import dev.healthlog.android.designsystem.HLTabHeaderAction
import dev.healthlog.android.designsystem.HlRowLink
import dev.healthlog.android.designsystem.Section
import dev.healthlog.android.designsystem.localizedString
import dev.healthlog.android.stores.RecordSearchGroup
import dev.healthlog.android.stores.RecordSearchHit
import dev.healthlog.android.stores.RecordSearchKind
import dev.healthlog.android.stores.RecordSearchPage
import dev.healthlog.android.stores.RecordSearchStore
import dev.healthlog.android.stores.RecordSearchText
import dev.healthlog.android.util.CalendarDate
import dev.healthlog.android.util.localized
import java.time.ZoneOffset

/** The answer to the search: the groups in the order of the server, or what there is to say instead. */
@Composable
internal fun RecordSearchSections(store: RecordSearchStore, open: (RecordSearchPage) -> Unit) {
    when (val phase = store.phase) {
        RecordSearchStore.Phase.Idle -> Unit
        RecordSearchStore.Phase.Searching -> HLAsyncListSkeletonRows()
        RecordSearchStore.Phase.Waiting -> Box(Modifier.fillMaxWidth(), Alignment.Center) { HLInlineProgress(localizedString("search.waiting"), Modifier.testTag("search.waiting")) }
        RecordSearchStore.Phase.Failed ->
            if (store.isRefused) HLEmptyState(HLTabHeaderAction.searchSymbol, localizedString("search.unavailable")) else HLErrorState(retry = { store.retry() })
        is RecordSearchStore.Phase.Loaded -> {
            if (phase.answer.groups.isEmpty()) HLEmptyState(HLTabHeaderAction.searchSymbol, localizedString("No matches"), Modifier.testTag("search.noMatches"))
            for (group in phase.answer.groups) key(group.kind) { Group(store, group, open) }
            if (store.isCutShort(phase.answer)) HLEmptyNote(localizedString("search.narrow"))
        }
    }
}

/** Fainter while its hits belong to the word before. */
@Composable
private fun Group(store: RecordSearchStore, group: RecordSearchGroup, open: (RecordSearchPage) -> Unit) =
    Section(Modifier.alpha(if (store.showsEarlierWord) 0.7f else 1f), header = { HLSectionHeader(RecordSearchWording.title(of = group.kind)) }) {
        for (hit in store.shownHits(of = group)) {
            val page = hit.page ?: continue
            key(hit.id) { HlRowLink({ open(page) }, Modifier.testTag("search.hit.${hit.kind.rawValue}")) { RecordSearchRow(hit) } }
        }
        val isLoading = store.isLoadingMore(of = group)
        if (isLoading || store.canShowMore(of = group)) HLLoadMoreRow(hasMore = true, isLoading = isLoading) { store.showMore(of = group) }
    }

@Composable
internal fun RecordSearchRow(hit: RecordSearchHit) =
    HLRowLayout(RecordSearchWording.title(of = hit), subtitle = RecordSearchWording.detail(of = hit), leading = { HLRowGlyph(RecordSearchWording.symbol(of = hit.kind)) })

/** What a kind is called and what a hit says about itself. The words of the record are never changed. */
object RecordSearchWording {
    private class Naming(val title: String, val symbol: String)

    private val names: Map<RecordSearchKind, Naming> = mapOf(
        RecordSearchKind.visit to Naming("visits.title", "calendar.badge.clock"),
        RecordSearchKind.condition to Naming("illness.journal.title", "heart.text.square"),
        RecordSearchKind.document to Naming("documents.list.title", "doc.text"),
        RecordSearchKind.vaccination to Naming("vaccinations.title", "syringe"),
        RecordSearchKind.lab to Naming("labs.list.title", "testtube.2"),
        RecordSearchKind.imaging to Naming("imaging.title", "viewfinder"),
        RecordSearchKind.medication to Naming("Medications", "pills"),
        RecordSearchKind.symptom to Naming("timeline.choices.symptoms", "heart.text.square"),
        RecordSearchKind.workout to Naming("Workouts", "figure.run"),
        RecordSearchKind.note to Naming("Notes", "note.text"),
    )

    /** Every kind this app has a word for. */
    val named: Set<RecordSearchKind> get() = names.keys

    fun title(of: RecordSearchKind): String = localized(names[of]?.title ?: "search.other")
    fun symbol(of: RecordSearchKind): String = names[of]?.symbol ?: HLTabHeaderAction.searchSymbol

    /** Its own name. A note has none and takes that of the entry it was written on. */
    fun title(of: RecordSearchHit): AnnotatedString {
        of.title?.takeIf { it.text.isNotEmpty() }?.let { return it.emphasised }
        return AnnotatedString(
            when (of.source) {
                "mood" -> localized("Mood")
                "measurement" -> localized("Measurements")
                else -> title(of = of.kind)
            },
        )
    }

    /** The day, and then why it was found: the text with the word in it when neither name nor facts show it, else the facts. */
    fun detail(of: RecordSearchHit): AnnotatedString? {
        val isExplained = of.title?.isMarked == true || of.context.any { it.isMarked }
        val snippet = of.snippet
        val parts = listOfNotNull(day(of.day)?.let(::AnnotatedString)) +
            if (snippet != null && !isExplained) listOf(snippet.startingNearMatch().emphasised) else of.context.filter { it.text.isNotEmpty() }.map { it.emphasised }
        if (parts.isEmpty()) return null
        return buildAnnotatedString {
            for ((index, part) in parts.withIndex()) {
                if (index > 0) append(", ")
                append(part)
            }
        }
    }

    /** A day of the record is the same day in every zone. */
    private fun day(raw: String?): String? {
        if (raw.isNullOrEmpty()) return null
        val day = CalendarDate.components(raw) ?: return raw
        return HLDateFormat.current().formatDate(day.atStartOfDay(ZoneOffset.UTC).toInstant(), HLDateFormat.Style.abbreviated, ZoneOffset.UTC)
    }
}

/** The found words by weight, not by colour. */
internal val RecordSearchText.emphasised: AnnotatedString
    get() = buildAnnotatedString {
        append(text)
        for (mark in marks) addStyle(SpanStyle(fontWeight = FontWeight.Bold), mark.first, mark.last + 1)
    }

// omitted: Opening, action, isNamed: the rows always push; the sidebar of the iPad picks instead
// inlined: note, row: the parts above
// inlined: opening, push, HLRowButton, HLRow: RecordSearchRow
