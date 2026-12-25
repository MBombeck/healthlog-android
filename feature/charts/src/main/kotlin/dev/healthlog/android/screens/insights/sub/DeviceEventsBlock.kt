package dev.healthlog.android.screens.insights.sub

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import dev.healthlog.android.designsystem.HLBlockFailure
import dev.healthlog.android.designsystem.HLBlockLoading
import dev.healthlog.android.designsystem.HLCard
import dev.healthlog.android.designsystem.HLEmptyNote
import dev.healthlog.android.designsystem.HLSourcesLink
import dev.healthlog.android.designsystem.HLSpace
import dev.healthlog.android.designsystem.HLTextRole
import dev.healthlog.android.designsystem.Text
import dev.healthlog.android.designsystem.localizedString
import dev.healthlog.android.medicalsources.MedicalSourceTopic
import dev.healthlog.android.models.MetricKind
import dev.healthlog.android.models.RhythmEventsDTO
import dev.healthlog.android.models.deviceEventType
import dev.healthlog.android.screens.mood.filter
import dev.healthlog.android.stores.ChartDetailRange
import dev.healthlog.android.stores.RhythmEventsStore
import dev.healthlog.android.stores.load
import dev.healthlog.android.util.HLClock
import dev.healthlog.android.util.HlFreshTask
import dev.healthlog.android.util.LoadFreshness
import dev.healthlog.android.util.addingTimeInterval
import java.time.Instant

/** The page of a notice has no value to chart: it lists the days it came. */
@Composable
fun DeviceEventsBlock(kind: MetricKind, eventType: String, range: ChartDetailRange, store: RhythmEventsStore) =
    HLCard(localizedString("Device health notifications"), Modifier.testTag("insights.deviceEvents")) {
        Column(verticalArrangement = Arrangement.spacedBy(HLSpace.md)) {
            val events = DeviceEventsBlock.events(store.events, eventType, range, HLClock.now())
            when {
                events.isNotEmpty() -> for (event in events.take(DeviceEventsBlock.rowLimit)) DeviceEventRow(event, leadsWithDay = true)
                store.response == null && store.error != null -> HLBlockFailure { store.load() }
                store.response == null && store.isLoading -> HLBlockLoading(rows = 1)
                else -> HLEmptyNote(localizedString("insights.deviceEvents.emptyRange"), Modifier.testTag(DeviceEventsBlock.emptyIdentifier))
            }
            if (kind == MetricKind.hypertensionEvent) HypertensionNoticeNote() else DeviceEventsDisclaimer()
        }
    }

object DeviceEventsBlock {
    const val rowLimit = 10
    const val emptyIdentifier = "insights.deviceEvents.empty"

    fun events(events: List<RhythmEventsDTO.Event>, type: String, range: ChartDetailRange, now: Instant): List<RhythmEventsDTO.Event> {
        val start = now.addingTimeInterval(-range.rawValue * 86_400.0)
        return events.filter { it.type == type && it.occurredAt >= start }.sortedByDescending { it.occurredAt }
    }
}

/** What a notice about high blood pressure is and is not. */
@Composable
fun HypertensionNoticeNote() = Column(verticalArrangement = Arrangement.spacedBy(HLSpace.xs)) {
    Text(localizedString("sources.method.hypertensionNotification"), HLTextRole.note, Modifier.fillMaxWidth().testTag("insights.hypertensionNotice.note"))
    HLSourcesLink(MedicalSourceTopic.Metric(MetricKind.hypertensionEvent))
}

@Composable
internal fun DeviceEventsLoad(kind: MetricKind, store: RhythmEventsStore, freshness: LoadFreshness) {
    if (!DeviceEventsLoad.reads(kind)) return
    HlFreshTask(kind, freshness) {
        store.load()
        LoadFreshness.arrived(store.error)
    }
}

internal object DeviceEventsLoad {
    fun reads(kind: MetricKind): Boolean = kind == MetricKind.bloodPressure || kind.deviceEventType != null
}
// inlined: topic, content: the composables above
