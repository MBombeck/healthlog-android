package dev.healthlog.android.services

import android.app.Activity
import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import androidx.browser.customtabs.CustomTabsIntent
import dev.healthlog.android.util.URL
import dev.healthlog.android.util.absoluteString

/** One visit to the browser. [start] answers false when there is none to go to. */
interface WebAuthenticationSession {
    fun start(): Boolean
    fun cancel()
}

/** Builds the session. A test puts its own in. */
fun interface WebAuthenticationSessionCreating {
    /** [completionHandler] gets the address, or null when the person closed the page. Once, on the main thread. */
    fun makeSession(url: URL, callbackURLScheme: String, completionHandler: (callbackURL: URL?) -> Unit): WebAuthenticationSession
}

/** Custom Tabs instead of `ASWebAuthenticationSession`. */
class SystemWebAuthenticationSessionFactory(private val context: Context) : WebAuthenticationSessionCreating {
    override fun makeSession(url: URL, callbackURLScheme: String, completionHandler: (callbackURL: URL?) -> Unit): WebAuthenticationSession =
        SystemWebAuthenticationSession(context.applicationContext, url, completionHandler)
}

private class SystemWebAuthenticationSession(
    private val context: Context,
    private val url: URL,
    private val completionHandler: (callbackURL: URL?) -> Unit,
) : WebAuthenticationSession {
    override fun start(): Boolean {
        WebAuthenticationActivity.pending = completionHandler
        val intent = Intent(context, WebAuthenticationActivity::class.java)
            .setData(Uri.parse(url.absoluteString))
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        return try {
            context.startActivity(intent)
            true
        } catch (_: ActivityNotFoundException) {
            WebAuthenticationActivity.pending = null
            false
        }
    }

    override fun cancel() {
        if (WebAuthenticationActivity.pending === completionHandler) WebAuthenticationActivity.pending = null
    }
}

/**
 * Stands below the browser page and shows nothing. Android does not say when a
 * browser page is closed. But then this one comes to the front again, and when
 * nothing came back with it, the person closed it.
 */
class WebAuthenticationActivity : Activity() {
    private var hasOpenedBrowser = false

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        hasOpenedBrowser = savedInstanceState?.getBoolean(OPENED) ?: false
    }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        outState.putBoolean(OPENED, hasOpenedBrowser)
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
    }

    override fun onResume() {
        super.onResume()
        val target = intent.data
        when {
            // From the callback below.
            intent.getBooleanExtra(IS_CALLBACK, false) -> finish(with = target?.toString()?.let { dev.healthlog.android.util.url(it) })
            hasOpenedBrowser || target == null -> finish(with = null)
            else -> {
                hasOpenedBrowser = true
                try {
                    CustomTabsIntent.Builder().setShowTitle(true).build().launchUrl(this, target)
                } catch (_: ActivityNotFoundException) {
                    finish(with = null)
                }
            }
        }
    }

    private fun finish(with: URL?) {
        val completionHandler = pending
        pending = null
        finish()
        completionHandler?.invoke(with)
    }

    companion object {
        /** One visit at a time. Empty after the process was gone: then there is nobody to tell. */
        internal var pending: ((callbackURL: URL?) -> Unit)? = null
        private const val OPENED = "opened"
        internal const val IS_CALLBACK = "isCallback"
    }
}

/** Where `healthlog://` leads. Hands the address on and closes the browser page above [WebAuthenticationActivity]. */
class WebAuthenticationCallbackActivity : Activity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        startActivity(
            Intent(this, WebAuthenticationActivity::class.java)
                .setData(intent.data)
                .putExtra(WebAuthenticationActivity.IS_CALLBACK, true)
                .addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP),
        )
        finish()
    }
}

// omitted: presentationContextProvider, prefersEphemeralWebBrowserSession: Custom Tabs open over the app by themselves and share the browser's sign-ins
