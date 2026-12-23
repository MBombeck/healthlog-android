package dev.healthlog.android.app

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import dev.healthlog.android.designsystem.HLBuildingBlockGallery
import dev.healthlog.android.designsystem.HLBuildingBlockGalleryIndex
import dev.healthlog.android.designsystem.HLEnvironment
import dev.healthlog.android.designsystem.HLSheetGallery

/** Every building block on a device: a page each, or one page directly with `--es page buttons`. */
class GalleryActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        val first = HLBuildingBlockGallery.Page.entries.firstOrNull { it.name == intent.getStringExtra(HLBuildingBlockGallery.launchArgument) }
        setContent {
            HLEnvironment {
                var page by rememberSaveable { mutableStateOf(first) }
                var sheet by rememberSaveable { mutableStateOf<HLSheetGallery.Page?>(null) }
                BackHandler(enabled = page != null) { page = null }
                val shown = page
                if (shown == null) {
                    HLBuildingBlockGalleryIndex(onOpen = { page = it }, onOpenSheet = { sheet = it })
                } else {
                    HLBuildingBlockGallery(shown, onBack = { page = null })
                }
                HLSheetGallery(sheet, onDismiss = { sheet = null })
            }
        }
    }
}
