package dev.healthlog.android.screens.onboarding

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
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
import dev.healthlog.android.designsystem.hlOnboardingColumn
import dev.healthlog.android.models.AccountDeletionCopy
import dev.healthlog.android.stores.AuthStore

/** Until when the deleted account can be called back. It stands under the sign-in until someone closes it. */
@Composable
fun AccountDeletionReceiptNote(authStore: AuthStore, modifier: Modifier = Modifier) {
    val receipt = authStore.deletionReceipt ?: return
    HLCard(modifier = modifier.hlOnboardingColumn().padding(horizontal = HLLayout.pageMargin)) {
        Row(horizontalArrangement = Arrangement.spacedBy(HLSpace.sm), verticalAlignment = Alignment.CenterVertically) {
            Text(AccountDeletionCopy.receiptMessage(receipt), Modifier.weight(1f).testTag("account.deleted.receipt"), Font.hlCaption, HLText.secondary)
            HLDismissButton(Modifier.testTag("account.deleted.receipt.ok")) { authStore.deletionReceipt = null }
        }
    }
}
