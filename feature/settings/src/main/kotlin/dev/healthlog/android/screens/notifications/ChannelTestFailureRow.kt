package dev.healthlog.android.screens.notifications

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.semantics
import dev.healthlog.android.designsystem.Font
import dev.healthlog.android.designsystem.HLFormErrorText
import dev.healthlog.android.designsystem.HLSpace
import dev.healthlog.android.designsystem.HLText
import dev.healthlog.android.designsystem.Text
import dev.healthlog.android.designsystem.TextSelection
import dev.healthlog.android.models.NotificationChannelTestFailure
import dev.healthlog.android.models.NotificationChannelTestFailure.Reason
import dev.healthlog.android.util.localized

/** Why a test did not arrive, with the words of the service itself below. */
@Composable
internal fun ChannelTestFailureRow(failure: NotificationChannelTestFailure, identifier: String) =
    Column(Modifier.testTag(identifier).semantics(mergeDescendants = true) {}, Arrangement.spacedBy(HLSpace.xxs)) {
        HLFormErrorText(ChannelTestFailureRow.sentence(failure))
        failure.upstreamBody?.let { answer -> TextSelection { Text(answer, font = Font.hlCaption.monospaced(), foregroundStyle = HLText.secondary) } }
    }

object ChannelTestFailureRow {
    fun sentence(`for`: NotificationChannelTestFailure): String {
        val reason = reasonText(`for`.reason)
        `for`.upstreamStatus?.let { return reason + " " + localized("notifications.channel.testFailure.httpStatus %lld", it) }
        `for`.smtpCode?.let { return reason + " " + localized("notifications.channel.testFailure.smtpCode %lld", it) }
        return reason
    }

    fun reasonText(reason: Reason): String = when (reason) {
        Reason.credentialsRejected -> localized("notifications.channel.testFailure.credentialsRejected")
        Reason.endpointNotFound -> localized("notifications.channel.testFailure.endpointNotFound")
        Reason.rateLimited -> localized("notifications.channel.testFailure.rateLimited")
        Reason.upstreamError -> localized("notifications.channel.testFailure.upstreamError")
        Reason.upstreamRejected -> localized("notifications.channel.testFailure.upstreamRejected")
        Reason.redirected -> localized("notifications.channel.testFailure.redirected")
        Reason.timeout -> localized("notifications.channel.testFailure.timeout")
        Reason.connectionFailed -> localized("notifications.channel.testFailure.connectionFailed")
        Reason.privateOriginNotApproved -> localized("notifications.channel.testFailure.privateOriginNotApproved")
        Reason.privateOriginNotGrantable -> localized("notifications.channel.testFailure.privateOriginNotGrantable")
        Reason.unknown -> localized("notifications.channel.testFailure.unknown")
    }
}
