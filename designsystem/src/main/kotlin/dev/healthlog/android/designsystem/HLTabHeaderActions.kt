package dev.healthlog.android.designsystem

import android.content.Intent
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag

/** One action in a tab header or in the bar of a pushed page. Its role fixes its place, so every page puts the same symbol in the same spot. */
class HLTabHeaderAction private constructor(
    val role: Role,
    val systemImage: String,
    /** Already in words, or resolved when it is drawn. */
    private val words: @Composable () -> String,
    val identifier: String?,
    val isSelected: Boolean,
    internal val kind: Kind,
) {
    /** The place in the group, inner to outer. */
    enum class Role {
        /** The (i): what the page shows and where its numbers come from. */
        info,

        /** The page's own setting: a target range, the cards shown. Never "Edit". */
        settings,

        /** The page's content alone on the whole screen. */
        fullScreen,

        /** What the list shows. */
        filter,

        /** Choosing several entries. */
        select,

        /** Searching the record. */
        search,

        /** Sharing the page's object. */
        share,

        /** The coach. */
        coach,

        /** Everything else: edit, export, delete. */
        more,

        /** A new entry, always at the trailing edge. */
        add,
    }

    /** What a tap does. */
    internal sealed interface Kind {
        class Button(val action: () -> Unit) : Kind
        class Menu(val content: MenuContent.() -> Unit) : Kind
        class Info(val content: HLInfoContent) : Kind

        /** A text or a link for the system's share sheet. Swift: `.control(ShareLink)`. */
        class Share(val text: String) : Kind
    }

    val label: String
        @Composable
        get() = words()
    val id: Role get() = role

    companion object {
        const val fullScreenSymbol = "arrow.up.left.and.arrow.down.right"
        const val shareSymbol = "square.and.arrow.up"
        const val searchSymbol = "magnifyingglass"

        /** The (i) of the page. Draws nothing when the content has nothing to say. */
        fun info(content: HLInfoContent, identifier: String) =
            HLTabHeaderAction(Role.info, "info.circle", { localizedString("info.button.a11y %@", content.title) }, identifier, false, Kind.Info(content))

        /** The page's setting. [isSelected] when it is set away from the default. */
        fun settings(label: String, identifier: String? = null, isSelected: Boolean = false, action: () -> Unit) =
            HLTabHeaderAction(Role.settings, "slider.horizontal.3", { label }, identifier, isSelected, Kind.Button(action))

        /** The page's setting as a menu of choices. */
        fun settingsMenu(label: String, identifier: String? = null, isSelected: Boolean = false, menu: MenuContent.() -> Unit) =
            HLTabHeaderAction(Role.settings, "slider.horizontal.3", { label }, identifier, isSelected, Kind.Menu(menu))

        fun fullScreen(label: String, identifier: String? = null, action: () -> Unit) =
            HLTabHeaderAction(Role.fullScreen, fullScreenSymbol, { label }, identifier, false, Kind.Button(action))

        fun coach(identifier: String? = null, action: () -> Unit) =
            HLTabHeaderAction(Role.coach, "sparkles", { localizedString("Ask the coach") }, identifier, false, Kind.Button(action))

        fun add(label: String, identifier: String? = null, action: () -> Unit) =
            HLTabHeaderAction(Role.add, "plus", { label }, identifier, false, Kind.Button(action))

        /** The filter of a list. [isSelected] while a filter is set, so the symbol shows it filled. */
        fun filter(label: String? = null, identifier: String? = null, isSelected: Boolean = false, menu: MenuContent.() -> Unit) =
            HLTabHeaderAction(Role.filter, "line.3.horizontal.decrease", { label ?: localizedString("Filters") }, identifier, isSelected, Kind.Menu(menu))

        fun select(isOn: Boolean, onChange: (Boolean) -> Unit, identifier: String? = null) =
            HLTabHeaderAction(Role.select, "checklist", { localizedString("Select") }, identifier, isOn, Kind.Button { onChange(!isOn) })

        /** The way into the search over the whole record. */
        fun search(label: String, identifier: String? = null, action: () -> Unit) =
            HLTabHeaderAction(Role.search, searchSymbol, { label }, identifier, false, Kind.Button(action))

        /** Sharing a text or a link. A file goes through the page that made it. */
        fun share(text: String, label: String? = null, identifier: String? = null) =
            HLTabHeaderAction(Role.share, shareSymbol, { label ?: localizedString("Share") }, identifier, false, Kind.Share(text))

        /** "More": edit, export, delete and the rest, in one menu. */
        fun more(label: String? = null, identifier: String? = null, menu: MenuContent.() -> Unit) =
            HLTabHeaderAction(Role.more, "ellipsis", { label ?: localizedString("More") }, identifier, false, Kind.Menu(menu))

        /** Edit as the page's only action: the pencil directly. */
        fun edit(identifier: String? = null, action: () -> Unit) =
            HLTabHeaderAction(Role.more, "pencil", { HLControlWord.edit.text }, identifier, false, Kind.Button(action))

        /** Any other button of a page, for example the way to the settings. */
        fun button(role: Role, systemImage: String, label: String, identifier: String? = null, action: () -> Unit) =
            HLTabHeaderAction(role, systemImage, { label }, identifier, false, Kind.Button(action))

        /** A new entry of one of several kinds. */
        fun addMenu(label: String, identifier: String? = null, menu: MenuContent.() -> Unit) =
            HLTabHeaderAction(Role.add, "plus", { label }, identifier, false, Kind.Menu(menu))
    }
}

/** The actions of a tab header, in the order the roles fix: one per role, the first one given wins. */
class HLTabHeaderActions(items: List<HLTabHeaderAction>) {
    constructor(vararg items: HLTabHeaderAction) : this(items.toList())

    val items: List<HLTabHeaderAction> = items.distinctBy { it.role }.sortedBy { it.role }

    companion object {
        val none = HLTabHeaderActions(emptyList())

        /**
         * Which roles show as symbols and which fold into "More". Past [limit]
         * the outer ones keep their symbols and the inner ones go into the
         * menu, which takes the innermost place.
         */
        fun arrangement(
            of: List<HLTabHeaderAction.Role>,
            limit: Int = HLTabHeaderMetrics.maxVisibleActions,
        ): Pair<List<HLTabHeaderAction.Role>, List<HLTabHeaderAction.Role>> {
            val ordered = of.sorted()
            if (ordered.size <= limit) return ordered to emptyList()
            val kept = maxOf(limit - 1, 0)
            return ordered.takeLast(kept) to ordered.dropLast(kept)
        }
    }
}

object HLTabHeaderActionGroup {
    /** The symbol of the folded actions: the bare ellipsis, as in the system bar. */
    const val moreSymbol = "ellipsis"
}

/** The symbols of a typed tab header. The header puts them into its glass group; this only orders them and builds "More". */
@Composable
internal fun HLTabHeaderActionGroup(actions: HLTabHeaderActions) {
    val (visible, folded) = HLTabHeaderActions.arrangement(actions.items.map { it.role })
    var shownInfo by remember { mutableStateOf<HLInfoContent?>(null) }
    if (folded.isNotEmpty()) {
        val entries = actions.items.filter { it.role in folded }.map { it to it.label }
        val share = rememberShare()
        HLIconMenuButton(
            systemImage = HLTabHeaderActionGroup.moreSymbol,
            label = localizedString("More"),
            menu = { for ((item, label) in entries) menuEntry(item, label, share) { shownInfo = it } },
            modifier = Modifier.testTag("hl.tabHeader.more"),
            style = HLIconButtonStyle.bar,
        )
        Sheet(shownInfo, { shownInfo = null }) { HLInfoSheet(it) }
    }
    for (item in actions.items.filter { it.role in visible }) key(item.id) { HeaderSymbol(item) }
}

@Composable
private fun HeaderSymbol(item: HLTabHeaderAction) {
    val modifier = Modifier.hlOptionalIdentifier(item.identifier).hlZoomSource(item.role)
    when (val kind = item.kind) {
        is HLTabHeaderAction.Kind.Button ->
            HLIconButton(item.systemImage, item.label, modifier, HLIconButtonStyle.bar, item.isSelected, action = kind.action)
        is HLTabHeaderAction.Kind.Menu -> HLIconMenuButton(item.systemImage, item.label, kind.content, modifier, HLIconButtonStyle.bar, item.isSelected)
        is HLTabHeaderAction.Kind.Info -> HLInfoButton(kind.content, item.identifier ?: kind.content.identifier, style = HLInfoButton.Style.circle)
        is HLTabHeaderAction.Kind.Share -> {
            val share = rememberShare()
            HLIconButton(item.systemImage, item.label, modifier, HLIconButtonStyle.bar) { share(kind.text) }
        }
    }
}

private fun MenuContent.menuEntry(item: HLTabHeaderAction, label: String, share: (String) -> Unit, showInfo: (HLInfoContent) -> Unit) {
    when (val kind = item.kind) {
        is HLTabHeaderAction.Kind.Button -> Button(label, item.systemImage, identifier = item.identifier, action = kind.action)
        // A menu in a menu: its entries stand under the name of the menu.
        is HLTabHeaderAction.Kind.Menu -> Section(label, kind.content)
        is HLTabHeaderAction.Kind.Info -> if (!kind.content.isEmpty) Button(label, item.systemImage, identifier = item.identifier) { showInfo(kind.content) }
        is HLTabHeaderAction.Kind.Share -> Button(label, item.systemImage, identifier = item.identifier) { share(kind.text) }
    }
}

/** `ShareLink`: the system's share sheet for a text or a link. */
@Composable
private fun rememberShare(): (String) -> Unit {
    val context = LocalContext.current
    return remember(context) {
        { text -> context.startActivity(Intent.createChooser(Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, text), null)) }
    }
}

object HLPageActions {
    /** The add action on its own, the others as one group in their order. */
    fun split(actions: HLTabHeaderActions): Pair<List<HLTabHeaderAction>, HLTabHeaderAction?> =
        actions.items.filter { it.role != HLTabHeaderAction.Role.add } to actions.items.lastOrNull { it.role == HLTabHeaderAction.Role.add }
}

/**
 * `.hlPageActions(_:)`: the actions of a pushed page at the trailing edge of its bar, in the same order as in a tab
 * header. Side by side on one surface: the system puts the glass around everything that stands at one edge.
 */
@Composable
fun HLPageActions(actions: HLTabHeaderActions) {
    if (actions.items.isEmpty()) return
    val (group, primary) = HLPageActions.split(actions)
    Row(Modifier.hlGlassEffect(), verticalAlignment = Alignment.CenterVertically) {
        for (item in group + listOfNotNull(primary)) key(item.id) { HLPageActionItem(item) }
    }
}

/** One symbol in the bar of a pushed page. The system draws it, so it has the ink and the size of the back arrow, at every text size. */
@Composable
private fun HLPageActionItem(item: HLTabHeaderAction) {
    val modifier = Modifier.hlOptionalIdentifier(item.identifier).spoken(item.label, item.isSelected)
    val symbol = @Composable { HLBarSymbol(item.systemImage, filled = item.isSelected) }
    when (val kind = item.kind) {
        is HLTabHeaderAction.Kind.Button -> Button(kind.action, modifier) { symbol() }
        is HLTabHeaderAction.Kind.Menu -> Menu(kind.content, modifier) { symbol() }
        is HLTabHeaderAction.Kind.Info -> HLInfoButton(kind.content, item.identifier ?: kind.content.identifier)
        is HLTabHeaderAction.Kind.Share -> {
            val share = rememberShare()
            Button({ share(kind.text) }, modifier) { symbol() }
        }
    }
}

/** A symbol in the bar of the system, in the middle of its 44 pt. */
@Composable
internal fun HLBarSymbol(systemImage: String, filled: Boolean = false) = Box(Modifier.size(HLLayout.iconButton), contentAlignment = Alignment.Center) {
    Image(systemImage, font = NavigationBarMetrics.symbol, foregroundStyle = SystemColor.label, filled = filled)
}

// omitted: control: Kind.Share, the only control anyone passes
// omitted: hlPageActions: HLPageActions, for the trailing place of HLNavigationPage
// omitted: font hlTitle3 0 of 1: the size of a foreign control; Share is one of ours
// inlined: symbol: HLBarSymbol
// omitted: HLAnchoredAction, HLAnchoredActionModifier, anchored, isPresented, onDismiss, hlAnchored: a popover at the symbol; the page shows the sheet the action asks for
// omitted: anchored, HLAnchoredAction, HLAnchoredActionModifier, isPresented, onDismiss: a popover at the symbol in a regular window of an iPad; here the page opens its sheet
