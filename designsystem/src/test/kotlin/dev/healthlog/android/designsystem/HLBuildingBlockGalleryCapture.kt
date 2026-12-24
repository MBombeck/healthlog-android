package dev.healthlog.android.designsystem

import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTouchInput
import dev.healthlog.android.testing.capture.CaptureVariant
import dev.healthlog.android.testing.capture.ScreenCapture
import org.junit.Assert.assertTrue
import org.junit.Test

/** Every building block in every state, for `BuildingBlockGalleryScreenshotTest` of iOS. */
class HLBuildingBlockGalleryCapture(variant: CaptureVariant) : ScreenCapture(variant) {
    private fun page(page: HLBuildingBlockGallery.Page) {
        val screen = capture("blocks-${page.name}") { HLBuildingBlockGallery(page) }
        assertTrue(screen.elements.any { it.id == HLBuildingBlockGallery.readyIdentifier })
    }

    /** The part of a page that does not fit on the screen. */
    private fun end(page: HLBuildingBlockGallery.Page) {
        capture("blocks-${page.name}-end", before = { onNodeWithTag(HLBuildingBlockGallery.endIdentifier).performScrollTo() }) { HLBuildingBlockGallery(page) }
    }

    private fun sheet(page: HLSheetGallery.Page) {
        capture("sheet-${page.name}") {
            HLBuildingBlockGallery(HLBuildingBlockGallery.Page.rows)
            HLSheetGallery(page) {}
        }
    }

    @Test fun type() = page(HLBuildingBlockGallery.Page.type)

    @Test fun typeEnd() = end(HLBuildingBlockGallery.Page.type)

    @Test fun symbols() = page(HLBuildingBlockGallery.Page.symbols)

    @Test fun buttons() = page(HLBuildingBlockGallery.Page.buttons)

    @Test fun buttonsEnd() = end(HLBuildingBlockGallery.Page.buttons)

    @Test fun deleting() = page(HLBuildingBlockGallery.Page.deleting)

    @Test fun rows() = page(HLBuildingBlockGallery.Page.rows)

    @Test fun rowsEnd() = end(HLBuildingBlockGallery.Page.rows)

    @Test fun lists() = page(HLBuildingBlockGallery.Page.lists)

    @Test fun history() = page(HLBuildingBlockGallery.Page.history)

    @Test fun historyEnd() = end(HLBuildingBlockGallery.Page.history)

    @Test fun glyphs() = page(HLBuildingBlockGallery.Page.glyphs)

    @Test fun glyphsEnd() = end(HLBuildingBlockGallery.Page.glyphs)

    @Test fun actions() = page(HLBuildingBlockGallery.Page.actions)

    @Test fun values() = page(HLBuildingBlockGallery.Page.values)

    @Test fun valuesEnd() = end(HLBuildingBlockGallery.Page.values)

    @Test fun empty() = page(HLBuildingBlockGallery.Page.empty)

    @Test fun blocks() = page(HLBuildingBlockGallery.Page.blocks)

    @Test fun blocksEnd() = end(HLBuildingBlockGallery.Page.blocks)

    @Test fun fields() = page(HLBuildingBlockGallery.Page.fields)

    @Test fun banners() = page(HLBuildingBlockGallery.Page.banners)

    @Test fun bannersEnd() = end(HLBuildingBlockGallery.Page.banners)

    @Test fun loading() = page(HLBuildingBlockGallery.Page.loading)

    @Test fun failed() = page(HLBuildingBlockGallery.Page.failed)

    @Test fun header() = page(HLBuildingBlockGallery.Page.header)

    @Test fun headerEnd() = end(HLBuildingBlockGallery.Page.header)

    @Test fun chart() = page(HLBuildingBlockGallery.Page.chart)

    @Test fun chartEnd() = end(HLBuildingBlockGallery.Page.chart)

    @Test fun parts() = page(HLBuildingBlockGallery.Page.parts)

    @Test fun partsEnd() = end(HLBuildingBlockGallery.Page.parts)

    @Test fun accesses() = page(HLBuildingBlockGallery.Page.accesses)

    @Test fun accessesEnd() = end(HLBuildingBlockGallery.Page.accesses)

    @Test fun heatmaps() = page(HLBuildingBlockGallery.Page.heatmaps)

    @Test fun heatmapsEnd() = end(HLBuildingBlockGallery.Page.heatmaps)

    @Test fun rings() = page(HLBuildingBlockGallery.Page.rings)

    @Test fun ringsEnd() = end(HLBuildingBlockGallery.Page.rings)

    @Test fun tiles() = page(HLBuildingBlockGallery.Page.tiles)

    @Test fun tilesEnd() = end(HLBuildingBlockGallery.Page.tiles)

    @Test fun readings() = page(HLBuildingBlockGallery.Page.readings)

    @Test fun readingsEnd() = end(HLBuildingBlockGallery.Page.readings)

    @Test fun plainSheet() = sheet(HLSheetGallery.Page.plain)

    @Test fun actionSheet() = sheet(HLSheetGallery.Page.action)

    @Test fun mediumSheet() = sheet(HLSheetGallery.Page.medium)

    @Test fun infoSheet() = sheet(HLSheetGallery.Page.info)

    @Test fun formSheet() = sheet(HLSheetGallery.Page.form)

    // What opens over a page.

    @Test
    fun menu() {
        capture("blocks-menu", before = { onNodeWithTag("blocks.menu").performClick() }) { HLBuildingBlockGallery(HLBuildingBlockGallery.Page.deleting) }
    }

    @Test
    fun question() {
        val screen = capture("blocks-question", before = { onNodeWithTag("blocks.delete.row").performClick() }) {
            HLBuildingBlockGallery(HLBuildingBlockGallery.Page.deleting)
        }
        assertTrue(screen.elements.any { it.id == HLConfirmDestructive.cancelIdentifier })
    }

    @Test
    fun unsavedSheetAsksFirst() {
        val screen = capture("sheet-discard", before = { onNodeWithTag(HLSheetBar.closeIdentifier).performClick() }) { HLSheetGallery(HLSheetGallery.Page.action) {} }
        assertTrue(screen.elements.any { it.id == HLConfirmDestructive.confirmIdentifier || it.actionable && it.role == "button" && it.id != HLSheetBar.closeIdentifier })
    }

    @Test
    fun choice() {
        capture("sheet-form-choice", before = { onNodeWithText("mg").performClick() }) { HLSheetGallery(HLSheetGallery.Page.form) {} }
    }

    @Test
    fun calendar() {
        capture("sheet-form-calendar", before = { onAllNodesWithText("2026", substring = true)[0].performClick() }) { HLSheetGallery(HLSheetGallery.Page.form) {} }
    }

    @Test
    fun wheels() {
        capture("sheet-form-wheels", before = { onAllNodesWithText("10:41", substring = true)[0].performClick() }) { HLSheetGallery(HLSheetGallery.Page.form) {} }
    }

    /** The page hangs on the finger past its start. */
    @Test
    fun rubberBand() {
        val screen = capture("blocks-overscroll", before = {
            onNodeWithTag(HLBuildingBlockGallery.readyIdentifier).performTouchInput {
                down(center)
                repeat(10) { moveBy(Offset(0f, 60f)) }
            }
        }) { HLBuildingBlockGallery(HLBuildingBlockGallery.Page.lists) }
        assertTrue(screen.elements.isNotEmpty())
    }
}
