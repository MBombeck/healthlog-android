package dev.healthlog.android.designsystem

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics

/** The heading of a card on the start page: the card's name and nothing else, never smaller than the text under it. */
@Composable
fun HLHomeCardHeading(title: String, modifier: Modifier = Modifier) = Text(title, HLTextRole.homeCardTitle, modifier.fillMaxWidth().semantics { heading() })

/**
 * A start page card's heading over its content, the one place the room between
 * them is set. A card that stands a ring beside its text aligns both to the
 * top. Goes inside an [HLCard], which brings the surface and the inset.
 */
@Composable
fun HLHomeCardStack(title: String, modifier: Modifier = Modifier, content: @Composable ColumnScope.() -> Unit) =
    Column(modifier.fillMaxWidth(), Arrangement.spacedBy(HLLayout.homeCardHeadingGap)) {
        HLHomeCardHeading(title)
        content()
    }

object HLHomeRowLabels {
    /** The face of the meta line. */
    val metaRole = HLTextRole.note

    /** The face of the title. */
    val titleRole = HLTextRole.rowTitle
}

/** A row of a start page card ("To do today", the ask card): the title over one meta line, both on the card's reading edge, no symbol in front. */
@Composable
fun HLHomeRowLabels(title: String, meta: String?, modifier: Modifier = Modifier, titleLineLimit: Int? = null, metaLineLimit: Int? = null) =
    Column(modifier.fillMaxWidth(), Arrangement.spacedBy(HLRowMetrics.labelSpacing)) {
        Text(title, HLHomeRowLabels.titleRole, lineLimit = titleLineLimit)
        if (!meta.isNullOrEmpty()) Text(meta, HLHomeRowLabels.metaRole, lineLimit = metaLineLimit)
    }
// inlined: HLHeadingLine: Text(text, role) sets a heading role on its one line
