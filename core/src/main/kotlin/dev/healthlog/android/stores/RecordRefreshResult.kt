package dev.healthlog.android.stores

/**
 * What the read of one record came to. A page asks for its record itself: the
 * list it may have come from can be older, or was never read. `RecordUnreadState` shows it.
 */
enum class RecordRefreshResult {
    read,

    /** The server has none like it, and it has left the list. */
    gone,

    /** Nothing is known about it. It can be asked again. */
    failed,
}
