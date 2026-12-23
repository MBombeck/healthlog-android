package dev.healthlog.android.designsystem

import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics

// HLRangeOption and HLTimeRange, the periods themselves, are in :core.
// omitted: Style, style, inline: the bare segments are the only form left

/** The bare segments of a period control. A detail page hosts them in the floating capsule ([HLFloatingPeriodControl]). */
@Composable
fun <Option : HLRangeOption> HLRangePicker(options: List<Option>, selection: Option, onSelect: (Option) -> Unit, modifier: Modifier = Modifier) {
    val spoken = localizedString("Select time range")
    SegmentedPicker(
        options,
        selection,
        onSelect,
        label = { it.label },
        modifier = modifier.semantics { contentDescription = spoken },
        spokenLabel = { it.rangeAccessibilityLabel },
    )
}

// omitted: haptic: SegmentedPicker ticks
// omitted: t_time_range_58ac: the hidden name of the picker; the segments are read as "Select time range"
