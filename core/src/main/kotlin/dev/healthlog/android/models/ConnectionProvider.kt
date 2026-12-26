package dev.healthlog.android.models

import dev.healthlog.android.util.RawRepresentable
import dev.healthlog.android.util.URL
import dev.healthlog.android.util.absoluteString
import dev.healthlog.android.util.appendingPathComponent
import dev.healthlog.android.util.url

/**
 * A source the server fetches from, with what the app acts on: how it is
 * connected, which routes it has and with which method. One table for all of
 * them; the page, the store and the requests follow from it. The raw value is
 * the key of the server, the same in `/api/<key>/…`, in the overview and in
 * `/settings/integrations#<key>`.
 *
 * WHOOP is not in it: it signs in with a one-time ticket, which the server has
 * for no other source.
 */
enum class ConnectionProvider(override val rawValue: String) : RawRepresentable {
    withings("withings"),
    googleHealth("google-health"),
    garmin("garmin"),
    oura("oura"),
    polar("polar"),
    strava("strava"),
    fitbit("fitbit"),
    nightscout("nightscout"),
    dawarich("dawarich"),
    ;

    // MARK: - How it is connected

    sealed interface Setup {
        /** The person signs in at the service in the browser. [sharedApp]: the server may have an app registered for everybody; otherwise each person registers their own first. */
        data class SignIn(val sharedApp: Boolean) : Setup

        /** The person enters what the service or their own instance gave them, in this order. */
        data class Details(val fields: List<Field>) : Setup
    }

    /** One thing the form asks for. */
    sealed interface Field {
        data object Address : Field
        data class Key(val isOptional: Boolean) : Field

        /** Garmin does not say how long a key lasts, so the server can only warn in time when the person picks it. */
        data object Validity : Field

        /** Garmin runs a service of its own for accounts in China. */
        data object Region : Field
    }

    val setup: Setup
        get() = when (this) {
            withings, googleHealth -> Setup.SignIn(sharedApp = false)
            oura, polar, strava, fitbit -> Setup.SignIn(sharedApp = true)
            garmin -> Setup.Details(listOf(Field.Key(isOptional = false), Field.Validity, Field.Region))
            dawarich -> Setup.Details(listOf(Field.Address, Field.Key(isOptional = false)))
            nightscout -> Setup.Details(listOf(Field.Address, Field.Key(isOptional = true)))
        }

    /** Empty for a source with a sign-in. */
    val fields: List<Field>
        get() = (setup as? Setup.Details)?.fields.orEmpty()

    val usesSignIn: Boolean
        get() = setup is Setup.SignIn

    /** As the service writes it, never translated. */
    val displayName: String
        get() = when (this) {
            withings -> "Withings"
            googleHealth -> "Google Health"
            garmin -> "Garmin"
            oura -> "Oura"
            polar -> "Polar"
            strava -> "Strava"
            fitbit -> "Fitbit"
            nightscout -> "Nightscout"
            dawarich -> "Dawarich"
        }

    // MARK: - Routes

    val basePath: String
        get() = "/api/$rawValue"

    /** The live test. Withings and Google Health have theirs under `/api/integrations/`; that of Fitbit is gone. */
    val testPath: String?
        get() = when (this) {
            withings, googleHealth -> "/api/integrations/$rawValue/test"
            garmin, oura, polar, strava, nightscout, dawarich -> "$basePath/test"
            fitbit -> null
        }

    /** The route behind "resume". For the others connecting again lifts the pause, see `ConnectionStore.nextStep`. */
    val resumePath: String?
        get() = when (this) {
            withings, googleHealth -> "/api/integrations/$rawValue/resume"
            garmin, oura, polar, strava, fitbit, nightscout, dawarich -> null
        }

    /**
     * Where a sign-in starts: the entry of this source in the settings of the
     * web, never `/api/<key>/connect` itself. That route needs a session of
     * the browser, and a person who signed in to the app has none there; the
     * settings page asks them to sign in and then offers the same connect.
     */
    fun signInPage(on: URL): URL? =
        if (usesSignIn) url("${on.appendingPathComponent("settings/integrations").absoluteString}#$rawValue") else null

    /** The address a person gives the service when they register an app of their own: where it sends the browser back to. */
    fun returnAddress(on: URL): URL? = if (usesSignIn) on.appendingPathComponent("api/$rawValue/callback") else null

    /** The setup guide, the page the web links to. */
    val guideURL: String?
        get() = if (this == fitbit) null else "https://docs.healthlog.dev/guides/connect-$rawValue/"

    /** Where the service hands out the key, when that is one fixed page. */
    val keyPageURL: String?
        get() = if (this == garmin) "https://connect.garmin.com/app/settings/personalApiToken" else null
}
