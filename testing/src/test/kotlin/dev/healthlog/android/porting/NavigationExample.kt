package dev.healthlog.android.porting

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.lifecycle.viewmodel.navigation3.rememberViewModelStoreNavEntryDecorator
import androidx.navigation3.runtime.entryProvider
import androidx.navigation3.runtime.rememberSaveableStateHolderNavEntryDecorator
import androidx.navigation3.ui.NavDisplay
import java.util.UUID

// region navigation
sealed interface MedicationsRoute {
    data object Root : MedicationsRoute

    /** Pushed twice it has to be two pages, as in a NavigationPath. */
    data class Detail(val id: String, val focus: Focus = Focus.overview, val page: UUID = UUID.randomUUID()) : MedicationsRoute

    enum class Focus { overview, history, compliance }
}

class AppRouter {
    val medsPath = mutableStateListOf<MedicationsRoute>(MedicationsRoute.Root)
}

/** `@State var store: MedicationDetailStore`: lives as long as the page is on the stack. */
class PageModel<Store : Any>(val store: Store) : ViewModel()

@Composable
inline fun <reified Store : Any> rememberPageStore(crossinline create: () -> Store): Store =
    viewModel(key = Store::class.qualifiedName) { PageModel(create()) }.store

@Composable
fun MedicationsStack(router: AppRouter) {
    NavDisplay(
        backStack = router.medsPath,
        onBack = { router.medsPath.removeAt(router.medsPath.lastIndex) },
        entryDecorators = listOf(rememberSaveableStateHolderNavEntryDecorator(), rememberViewModelStoreNavEntryDecorator()),
        entryProvider = entryProvider {
            entry<MedicationsRoute.Root> {
                BasicText("List", Modifier.testTag("list").clickable { router.medsPath += MedicationsRoute.Detail("a") })
            }
            entry<MedicationsRoute.Detail> { route -> MedicationDetail(route, router) }
        },
    )
}

class MedicationDetailStore(val id: String) {
    val instance: UUID = UUID.randomUUID()
}

@Composable
private fun MedicationDetail(route: MedicationsRoute.Detail, router: AppRouter) {
    val store = rememberPageStore { MedicationDetailStore(route.id) }
    var taps by rememberSaveable { mutableIntStateOf(0) }
    Column {
        BasicText("${store.instance} $taps", Modifier.testTag("detail").clickable { taps++ })
        BasicText("Next", Modifier.testTag("next").clickable { router.medsPath += MedicationsRoute.Detail(route.id) })
    }
}
// endregion
