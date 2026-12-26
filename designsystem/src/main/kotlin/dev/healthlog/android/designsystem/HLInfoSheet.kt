package dev.healthlog.android.designsystem

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import dev.healthlog.android.medicalsources.MedicalSource
import dev.healthlog.android.medicalsources.MedicalSourceCatalog
import dev.healthlog.android.medicalsources.MedicalSourceTopic
import dev.healthlog.android.medicalsources.methodologyKey
import dev.healthlog.android.medicalsources.sources
import dev.healthlog.android.util.localized

/**
 * What a screen's (i) explains: what the screen shows, one section per card
 * with a method or terms of its own, the references behind all of it and the
 * public guide to read more.
 */
data class HLInfoContent(
    /** The sheet's title, usually the screen's own. */
    val title: String,
    /** Accessibility identifier of the sheet's page. */
    val identifier: String,
    /** One plain paragraph about the screen or the metric. */
    val about: String? = null,
    /** The citation topic behind [about]. Its references lead the list. */
    val topic: MedicalSourceTopic? = null,
    val sections: List<Section> = emptyList(),
    /** A concept of [HLLearnLinks] for the "Learn more" row. */
    val learnMoreConcept: String? = null,
) {
    /** One explained card or term. With a [topic] it adds that topic's references to the list. */
    data class Section(val title: String, val paragraphs: List<String>, val topic: MedicalSourceTopic? = null) {
        val id: String get() = title

        companion object {
            /** A card whose method the catalogue already explains, with an optional lead in the screen's words. Null for a topic without a method. */
            fun method(topic: MedicalSourceTopic, title: String? = null, lead: String? = null): Section? {
                val key = MedicalSourceCatalog.methodologyKey(topic) ?: return null
                val titleKey = key.replace("sources.method.", "sources.methodTitle.")
                return Section(title ?: localized(titleKey), listOfNotNull(lead, localized(key)), topic)
            }
        }
    }

    val id: String get() = identifier

    /** Every topic whose references the sheet lists, in order, once each. */
    val referenceTopics: List<MedicalSourceTopic>
        get() = (listOf(topic) + sections.map { it.topic }).filterNotNull().distinct()

    val references: List<MedicalSource>
        get() = referenceTopics.flatMap { MedicalSourceCatalog.sources(it) }.distinctBy { it.id }

    // omitted: dynamicReferences: the assessment reports of GLP-1 drugs, come with their catalogue

    /** Medical content carries the footer "general information, not an assessment of you"; a glossary does not. */
    val isMedical: Boolean get() = referenceTopics.isNotEmpty()

    val showsHubLink: Boolean get() = referenceTopics.any { it.showsHubLink }

    /** Nothing to explain: the (i) draws nothing rather than open an empty sheet. */
    val isEmpty: Boolean
        get() = about == null && sections.isEmpty() && references.isEmpty() && learnMoreConcept?.let(HLLearnLinks::guide) == null

    companion object {
        /** The sheet behind [HLSourcesLink]: the topic's method, then its references. */
        fun sources(topic: MedicalSourceTopic): HLInfoContent = HLInfoContent(
            title = localized("sources.sheet.title"),
            identifier = "sources.sheet.${topic.accessibilitySuffix}",
            topic = topic,
            sections = listOfNotNull(
                MedicalSourceCatalog.methodologyKey(topic)?.let { Section(localized("sources.sheet.methodTitle"), listOf(localized(it))) },
            ),
        )
    }
}

/**
 * The pages pushed inside a sheet (`hlInsideSheetStack`): an (i) or a "Sources"
 * control there puts its page into this stack instead of stacking a second
 * sheet on top of the sheet.
 */
class HLSheetStack {
    /** Without a [title] the page brings its own bar, see [pushPage]. */
    internal class Page(val title: String?, val content: @Composable () -> Unit) {
        /** What the page put into its bar with [HlConfirmBar]. */
        var bar: HLSheetPageBar? by mutableStateOf(null)
    }

    internal val pages = mutableStateListOf<Page>()

    /**
     * Whether a page lies over the content of the sheet. The content stays below
     * it here; on iOS it goes, and its `.task` runs once more when it is back.
     */
    val isCovered: Boolean get() = pages.isNotEmpty()

    fun push(title: String, content: @Composable () -> Unit) {
        pages += Page(title, content)
    }

    /** A page that also stands on a stack of its own elsewhere: an [HLNavigationPage] with its bar. It leaves with [LocalDismiss]. */
    fun pushPage(content: @Composable () -> Unit) {
        pages += Page(null, content)
    }

    fun pop() {
        pages.removeLastOrNull()
    }

    /** `HLPushedInput.isHeld`: a page holds input, or saves it, right now. The sheet below must not go with it. */
    val holdsInput: Boolean get() = pages.any { it.bar?.holdsBack == true }

    /** The way back of the system. It cannot ask, so while there is something to lose the page does. */
    internal fun back() {
        val bar = pages.lastOrNull()?.bar
        if (bar?.holdsBack == true) bar.onBack() else pop()
    }
}

/** The bar of a page pushed inside a sheet: its confirm, and whether going back would lose input. */
internal class HLSheetPageBar(val holdsBack: Boolean, val onBack: () -> Unit, val leading: @Composable () -> Unit, val trailing: @Composable () -> Unit)

/** The page of an [HLSheetStack] this is read in. */
internal val LocalHLSheetPage = compositionLocalOf<HLSheetStack.Page?> { null }

/** Null outside a sheet. */
val LocalHlSheetStack = compositionLocalOf<HLSheetStack?> { null }

// omitted: hlInsideSheetStack, hlSheetStack: LocalHlSheetStack, provided by HLSheetScaffold

object HLInfoSheet {
    /** The scaffold's action: close only. */
    val action: HLSheetAction = HLSheetAction.none
}

/** The info sheet, as tall as its text: two short cards never open a full-height sheet. */
@Composable
fun HLInfoSheet(content: HLInfoContent) {
    var contentHeight by remember { mutableStateOf(0.dp) }
    HLSheetScaffold(content.title, size = HLSheetSize.content(measuredHeight = contentHeight), action = HLInfoSheet.action) {
        HLInfoPage(content) { contentHeight = it }
    }
}

object HLInfoPage {
    /** The sign of a link that leaves the app: the bare arrow, never the boxed one. */
    const val externalSymbol = "arrow.up.right"
}

/** The page itself: sheet content, or pushed as it is into a sheet's own stack. Links open in the browser. */
@Composable
fun HLInfoPage(content: HLInfoContent, onHeight: (Dp) -> Unit = {}) {
    val browser = LocalUriHandler.current
    val density = LocalDensity.current
    Box(Modifier.fillMaxWidth().testTag(content.identifier).hlGlassSource().verticalScroll(rememberScrollState()), contentAlignment = Alignment.TopCenter) {
        Column(
            Modifier
                .onSizeChanged { onHeight(with(density) { it.height.toDp() }) }
                .padding(LocalSafeAreaInsets.current)
                .padding(horizontal = HLSpace.lg, vertical = HLSpace.xl)
                .widthIn(max = HLLayout.readableWidth)
                .fillMaxWidth(),
            verticalArrangement = Arrangement.spacedBy(HLSpace.xl),
        ) {
            if (content.about != null) SectionCard(localizedString("info.sheet.about"), listOf(content.about))
            for (section in content.sections) SectionCard(section.title, section.paragraphs)
            if (content.references.isNotEmpty()) {
                CardChrome(HLSpace.md) {
                    Text(localizedString("sources.sheet.referencesTitle"), HLTextRole.cardTitle, Modifier.semantics { heading() })
                    for (source in content.references) HLSourceRow(source.name, source.year, source.caveatKey, source.url)
                }
            }
            // omitted: hubLink: the page of all references belongs to the settings, no page of the proof has the assistant's topic
            val guide = content.learnMoreConcept?.let(HLLearnLinks::guide)
            if (guide != null) {
                val spoken = localizedString("learnMore.a11y %@", guide.localizedTitle)
                Button({ browser.openUri(guide.localizedURL) }, Modifier.testTag("learnMore.${guide.slug}").semantics { contentDescription = spoken }) {
                    Box(Modifier.fillMaxWidth().hlCardSurface().padding(horizontal = HLSpace.lg, vertical = HLSpace.sm)) {
                        RowLabel("book", localizedString("common.learnMore"), HLInfoPage.externalSymbol)
                    }
                }
            }
            if (content.isMedical) Text(localizedString("sources.sheet.footer"), HLTextRole.footnote)
        }
    }
}

@Composable
private fun CardChrome(spacing: Dp, content: @Composable () -> Unit) =
    Column(Modifier.fillMaxWidth().hlCardSurface().padding(HLSpace.lg), verticalArrangement = Arrangement.spacedBy(spacing)) { content() }

@Composable
private fun SectionCard(title: String, paragraphs: List<String>) = CardChrome(HLSpace.sm) {
    Text(title, HLTextRole.cardTitle, Modifier.semantics { heading() })
    for (paragraph in paragraphs) Text(paragraph, font = Font.hlBody, foregroundStyle = HLText.primary)
}

@Composable
private fun RowLabel(systemImage: String, title: String, trailing: String) {
    Row(Modifier.fillMaxWidth().heightIn(min = HLHitTarget.minimum), horizontalArrangement = Arrangement.spacedBy(HLSpace.md), verticalAlignment = Alignment.CenterVertically) {
        HlInfoIconColumn(Modifier.clearAndSetSemantics {}) { Image(systemImage, font = Font.hlIcon(HLIconSize.md), foregroundStyle = HLText.secondary) }
        Text(title, HLTextRole.prose, Modifier.weight(1f))
        Image(trailing, Modifier.clearAndSetSemantics {}, Font.hlIcon(HLIconSize.sm), HLText.tertiary)
    }
}

object HLSourceRow {
    /** The year beside the name, unless the name already carries it. */
    fun visibleYear(name: String, year: Int?): Int? = if (year == null || year.toString() in name) null else year
}

/** One reference: its name as it is, the year, a caveat in the reader's language, the link. */
@Composable
fun HLSourceRow(name: String, year: Int?, caveatKey: String?, url: String, modifier: Modifier = Modifier) {
    val browser = LocalUriHandler.current
    val spoken = localizedString("sources.sheet.openLink")
    Button(
        { browser.openUri(url) },
        modifier.testTag("sources.ref.${name.lowercase().replace(" ", "-")}").semantics {
            contentDescription = spoken
            stateDescription = name
        },
    ) {
        Row(Modifier.fillMaxWidth().heightIn(min = HLHitTarget.minimum), horizontalArrangement = Arrangement.spacedBy(HLSpace.md)) {
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(HLSpace.xxs)) {
                Row(horizontalArrangement = Arrangement.spacedBy(HLSpace.xs)) {
                    Text(name, HLTextRole.rowTitle, Modifier.weight(1f, fill = false).alignByBaseline())
                    HLSourceRow.visibleYear(name, year)?.let { Text(it.toString(), Modifier.alignByBaseline(), HLTextRole.footnote.font.monospacedDigit(), HLTextRole.footnote.color) }
                }
                if (caveatKey != null) Text(localizedString(caveatKey), HLTextRole.rowSubtitle)
            }
            Image(HLInfoPage.externalSymbol, font = Font.hlIcon(HLIconSize.sm), foregroundStyle = HLText.primary)
        }
    }
}
// inlined: hlSheetContentHeight: the page reports its height through onHeight
// inlined: HLSpace.lg 3 of 4: CardChrome is the card of the text and of the sources
