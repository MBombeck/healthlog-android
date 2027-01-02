package dev.healthlog.android.components

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import dev.healthlog.android.models.DailyAsk
import dev.healthlog.android.repositories.OutboxQueue
import dev.healthlog.android.repositories.unsentEntries
import dev.healthlog.android.util.localized
import dev.healthlog.android.util.tryOrNull

/**
 * Says how many entries are not on the server while nothing sends them, and
 * leads to the card that lists them. It stays as long as there is one: what
 * becomes of each is decided there.
 */
@Composable
fun UnsentEntriesNoticeCard(outbox: OutboxQueue, modifier: Modifier = Modifier, onOpen: () -> Unit) {
    var count by remember(outbox) { mutableIntStateOf(0) }
    LaunchedEffect(outbox) {
        suspend fun read() {
            count = tryOrNull { outbox.unsentEntries().size } ?: count
        }
        read()
        outbox.changes.collect { read() }
    }
    if (count > 0) HomeNoticeCard(UnsentEntriesNoticeCard.ask(count), modifier.testTag("home.unsentEntries"), onAction = onOpen)
}

object UnsentEntriesNoticeCard {
    fun ask(count: Int): DailyAsk = notice(
        "unsent_entries",
        title = localized("med.action_not_saved.title"),
        line = localized("sync.activity.attention.failedWrites %lld", count),
        actionKey = "daily.action.open",
        stays = true,
    )
}
