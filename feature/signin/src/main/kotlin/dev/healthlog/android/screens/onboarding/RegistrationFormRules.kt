package dev.healthlog.android.screens.onboarding

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import dev.healthlog.android.designsystem.Font
import dev.healthlog.android.designsystem.HLSpace
import dev.healthlog.android.designsystem.HLText
import dev.healthlog.android.designsystem.SecureField
import dev.healthlog.android.designsystem.Text
import dev.healthlog.android.designsystem.hlFieldPlate
import dev.healthlog.android.designsystem.hlSecretEntry
import dev.healthlog.android.designsystem.localizedString
import dev.healthlog.android.util.HLError
import dev.healthlog.android.util.localized
import dev.healthlog.android.util.trimmingWhitespacesAndNewlines
import java.text.BreakIterator

/** What the server would refuse, checked before it costs one of five attempts in a quarter of an hour. The server stays the judge. */
object RegistrationFormRules {
    const val passwordMinLength = 12
    val usernameLength = 3..30

    /** Belongs to the profiles somebody else looks after. */
    const val managedUsernamePrefix = "managed-"

    enum class Issue { email, username, password, setupToken }

    fun normalizedUsername(raw: String): String = raw.trimmingWhitespacesAndNewlines()

    fun isValidUsername(raw: String): Boolean {
        val name = normalizedUsername(raw)
        if (characterCount(name) !in usernameLength || name.lowercase().startsWith(managedUsernamePrefix)) return false
        return name.all { it in 'a'..'z' || it in 'A'..'Z' || it in '0'..'9' || it == '_' || it == '-' }
    }

    /** The first field the server would refuse, in the order of the form. */
    fun firstIssue(email: String, username: String, password: String, setupRequired: Boolean = false, setupToken: String = ""): Issue? = when {
        !RegistrationEmailValidator.isValid(email) -> Issue.email
        !isValidUsername(username) -> Issue.username
        characterCount(password) < passwordMinLength -> Issue.password
        setupRequired && setupToken.trimmingWhitespacesAndNewlines().isEmpty() -> Issue.setupToken
        else -> null
    }

    fun message(`for`: Issue): String = when (`for`) {
        Issue.email -> localized("onboarding.registration.email.invalid")
        Issue.username -> localized("onboarding.registration.usernameInvalid")
        Issue.password -> localized("onboarding.registration.passwordTooShortCount %lld", passwordMinLength)
        Issue.setupToken -> localized("onboarding.registration.setup.required")
    }

    /** The first account of a server, without its setup token or with a wrong one. */
    fun isSetupRequiredRefusal(error: HLError?): Boolean =
        error is HLError.Server && error.status == 403 && error.code == "auth.register.setup_required"

    /** `String.count`: what a person calls a letter. */
    private fun characterCount(text: String): Int {
        val letters = BreakIterator.getCharacterInstance().apply { setText(text) }
        return generateSequence { letters.next().takeIf { it != BreakIterator.DONE } }.count()
    }
}

/** Asked for only where the server says so. A secret: never logged, sent once. */
@Composable
internal fun RegistrationSetupTokenField(token: String, onChange: (String) -> Unit) {
    Column(verticalArrangement = Arrangement.spacedBy(HLSpace.sm)) {
        Text(localizedString("onboarding.registration.setup.body"), font = Font.hlFootnote, foregroundStyle = HLText.secondary)
        Text(localizedString("onboarding.registration.setup.tokenLabel"), font = Font.hlCaption, foregroundStyle = HLText.secondary)
        SecureField(
            localizedString("onboarding.registration.setup.tokenLabel"), token, onChange,
            Modifier.hlFieldPlate().testTag("onboarding.registration.setupToken"), Font.hlHeadline, keyboardOptions = hlSecretEntry,
        )
    }
}
