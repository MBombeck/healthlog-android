package dev.healthlog.android.services

import android.app.Activity
import dev.healthlog.android.stores.AppContainer

/**
 * The application, as far as an alarm, a button in a notification or a job of
 * the background needs it. They start the process without a page.
 */
interface HealthLogHost {
    /** Built at the first call. Not before the phone was unlocked once: the keys and the databases are closed until then. */
    val container: AppContainer

    /** The page a tap on a notification opens. */
    val mainActivity: Class<out Activity>

    /** What is planned or answered has changed. Comes from any thread. */
    fun dosesChanged() {}
}
