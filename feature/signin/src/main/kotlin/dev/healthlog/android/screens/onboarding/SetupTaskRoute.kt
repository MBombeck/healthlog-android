package dev.healthlog.android.screens.onboarding

/** Where a row of the setup card leads. [SetupTaskPerformer] performs it. The web opens the page where the task is done; the app opens its own page for the same job. */
sealed interface SetupTaskRoute {
    /** "Continue setting up": the setup flow at the server's current step. */
    data object ResumeFlow : SetupTaskRoute

    /** A page on the server: the current step of the flow has no native screen, or the app has no page for the job. */
    data class Web(val path: String) : SetupTaskRoute

    /** The medication list, whose "+" adds the first one. */
    data object Medications : SetupTaskRoute

    /** Settings, Security: passkeys and the second factor. */
    data object Security : SetupTaskRoute

    /** "About me": height, day of birth, sex. */
    data object AboutMe : SetupTaskRoute

    /** The capture picker, for the first measurement. */
    data object Capture : SetupTaskRoute

    /** Settings, Integrations. */
    data object Integrations : SetupTaskRoute

    /** Settings, Notifications. */
    data object Notifications : SetupTaskRoute

    /** Settings, Assistant: the switch of the Coach, or the place for a key of one's own. */
    data object Assistant : SetupTaskRoute

    companion object {
        const val webSetupPath = "/onboarding"
        const val webAccessPath = "/settings/access"

        /** Null for an id this build does not know. [resumesNatively] says whether the current step of the flow has a native screen on this device. */
        fun resolve(taskID: String, resumesNatively: Boolean): SetupTaskRoute? = when (taskID) {
            "resume" -> if (resumesNatively) ResumeFlow else Web(path = webSetupPath)
            "medication" -> Medications
            "second-factor" -> Security
            "about-you" -> AboutMe
            "reading" -> Capture
            "source" -> Integrations
            "second-channel" -> Notifications
            "coach" -> Assistant
            // The app has no page that creates a managed profile.
            "managed-profile" -> Web(path = webAccessPath)
            else -> null
        }
    }
}

/** Performs a [SetupTaskRoute]. [openPage] is the shell's: it knows which of these pages this app has. */
class SetupTaskPerformer(private val onResumeFlow: () -> Unit, private val openWeb: (String) -> Unit, private val openPage: (SetupTaskRoute) -> Unit) {
    fun perform(route: SetupTaskRoute) = when (route) {
        SetupTaskRoute.ResumeFlow -> onResumeFlow()
        is SetupTaskRoute.Web -> openWeb(route.path)
        SetupTaskRoute.Medications, SetupTaskRoute.Security, SetupTaskRoute.AboutMe, SetupTaskRoute.Capture,
        SetupTaskRoute.Integrations, SetupTaskRoute.Notifications, SetupTaskRoute.Assistant,
        -> openPage(route)
    }
}

// omitted: router: openPage, because some of these pages still open in the browser
