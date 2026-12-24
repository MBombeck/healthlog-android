package dev.healthlog.android.services

import android.app.Activity
import android.content.ActivityNotFoundException
import android.net.Uri
import android.os.Bundle
import androidx.browser.customtabs.CustomTabsIntent

/** Shows nothing itself: opens the privacy policy, which says what becomes of the health data. */
class HealthPrivacyActivity : Activity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        try {
            CustomTabsIntent.Builder().setShowTitle(true).build().launchUrl(this, Uri.parse(policy))
        } catch (_: ActivityNotFoundException) {
            HLLog.ui.warning("no browser for the privacy policy")
        }
        finish()
    }

    private companion object {
        /** What the app does with the data. What the server does stands on the server. */
        const val policy = "https://healthlog.dev/privacy"
    }
}
