package dev.healthlog.android.screens.illness

import dev.healthlog.android.repositories.IllnessRepository
import dev.healthlog.android.stores.AppContainer
import dev.healthlog.android.stores.IllnessStore

/** A store without the container's own, for a test of a page. */
object IllnessScreenFactory {
    fun makeStore(container: AppContainer): IllnessStore =
        IllnessStore(repository = IllnessRepository(api = container.api, outbox = container.outbox), undo = container.undoCoordinator)
}
