package dev.healthlog.android.screens.nutrition

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import dev.healthlog.android.designsystem.HLButton
import dev.healthlog.android.designsystem.HLEmptyState
import dev.healthlog.android.designsystem.ProgressView
import dev.healthlog.android.designsystem.localizedString
import dev.healthlog.android.util.RawRepresentable
import dev.healthlog.android.util.Task
import dev.healthlog.android.util.localized

/**
 * What an empty list of nutrients can honestly say. Health data the phone may
 * not read looks the same as none, so no case claims that a permission is
 * missing.
 */
enum class NutrientEmptyState(override val rawValue: String) : RawRepresentable {
    /** The module is off. The only one the person can change, so the only one with a button. */
    moduleOff("moduleOff"),

    /** The first question for the health data and its first read are under way: the page keeps loading. */
    preparing("preparing"),

    noData("noData"),
    ;

    enum class PrimaryAction(override val rawValue: String) : RawRepresentable { enableModule("enableModule") }

    data class Descriptor(val icon: String, val titleKey: String, val messageKey: String, val actionKey: String?, val primaryAction: PrimaryAction?)

    fun presentationDescriptor(): Descriptor? = when (this) {
        preparing -> null
        moduleOff -> Descriptor(
            icon = "leaf",
            titleKey = "nutrients.list.empty.moduleOff.title",
            messageKey = "nutrients.list.empty.moduleOff.message",
            actionKey = "nutrients.list.empty.moduleOff.action",
            primaryAction = PrimaryAction.enableModule,
        )
        noData -> Descriptor(icon = "leaf", titleKey = "nutrients.list.empty.title", messageKey = "nutrients.list.empty.subtitle", actionKey = null, primaryAction = null)
    }

    companion object {
        /** [isModuleEnabled]: the switch is on and the server did not refuse the read. */
        fun resolve(isModuleEnabled: Boolean, isPreparingHealthKitAccess: Boolean): NutrientEmptyState = when {
            !isModuleEnabled -> moduleOff
            isPreparingHealthKitAccess -> preparing
            else -> noData
        }
    }
}

/** Its button switches the module on and asks for the health data, right here. */
@Composable
fun NutrientEmptyStateView(
    state: NutrientEmptyState,
    /** The days that were looked at. Null leaves the sentence out. */
    windowDays: Int? = null,
    onEnableModule: suspend () -> Unit,
) {
    val descriptor = state.presentationDescriptor()
    if (descriptor == null) {
        Box(Modifier.fillMaxWidth(), Alignment.Center) { ProgressView() }
        return
    }
    var isEnabling by remember { mutableStateOf(false) }
    val action: (@Composable () -> Unit)? = descriptor.actionKey?.let { key ->
        {
            HLButton(localizedString(key), Modifier.testTag("nutrients.optIn.enable"), systemImage = "checkmark.circle", variant = HLButton.Variant.secondary, isLoading = isEnabling) {
                isEnabling = true
                Task {
                    try {
                        onEnableModule()
                    } finally {
                        isEnabling = false
                    }
                }
            }
        }
    }
    HLEmptyState(descriptor.icon, localizedString(descriptor.titleKey), message = NutrientEmptyStateView.message(descriptor.messageKey, windowDays), actions = action)
}

object NutrientEmptyStateView {
    fun message(key: String, windowDays: Int?): String = listOfNotNull(localized(key), windowDays?.let { localized("nutrients.list.empty.window %lld", it) }).joinToString(" ")
}
