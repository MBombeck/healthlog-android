package dev.healthlog.android.screens.onboarding

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import dev.healthlog.android.designsystem.Font
import dev.healthlog.android.designsystem.HLCard
import dev.healthlog.android.designsystem.HLDismissButton
import dev.healthlog.android.designsystem.HLLayout
import dev.healthlog.android.designsystem.HLSpace
import dev.healthlog.android.designsystem.HLText
import dev.healthlog.android.designsystem.Text
import dev.healthlog.android.models.AccountDeletionCopy
import dev.healthlog.android.stores.AuthStore

/** After an account was deleted: until when it can be brought back, or that it is gone. The pages of the account close with it, so the sign-in says it. */
@Composable
internal fun AccountDeletionReceiptNote(authStore: AuthStore, modifier: Modifier = Modifier) {
    val receipt = authStore.deletionReceipt ?: return
    HLCard(modifier = modifier.padding(horizontal = HLLayout.pageMargin)) {
        Row(Modifier.fillMaxWidth(), Arrangement.spacedBy(HLSpace.sm), Alignment.CenterVertically) {
            Text(
                AccountDeletionCopy.receiptMessage(receipt), Modifier.weight(1f).testTag("account.deleted.receipt"),
                font = Font.hlCaption, foregroundStyle = HLText.secondary,
            )
            HLDismissButton(modifier = Modifier.testTag("account.deleted.receipt.ok")) { authStore.deletionReceipt = null }
        }
    }
}
