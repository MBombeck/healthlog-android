package dev.healthlog.android.stores

/** Many requests meet the same dead session. The session is taken down once. */
class UnauthorizedHandlerRef {
    private var handler: (suspend () -> Unit)? = null
    private var fired = false

    @Synchronized
    fun set(handler: suspend () -> Unit) {
        this.handler = handler
        fired = false
    }

    suspend fun invoke() {
        take()?.invoke()
    }

    @Synchronized
    private fun take(): (suspend () -> Unit)? = handler.takeIf { !fired }?.also { fired = true }

    @Synchronized
    fun reset() {
        fired = false
    }
}
