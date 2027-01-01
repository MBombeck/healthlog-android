package dev.healthlog.android.designsystem

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import dev.healthlog.android.testing.capture.CaptureVariant
import dev.healthlog.android.testing.capture.ScreenCapture
import dev.healthlog.android.util.HLClock
import org.junit.Assert.assertEquals
import org.junit.Test

/** On a narrow phone a name, a dose, a date and a time take another line. None of them ends in dots, at any text size. */
class NothingCutTest(variant: CaptureVariant) : ScreenCapture(variant, size = IntSize(360, 740)) {
    @Test
    fun `names, doses, dates and times are shown in full`() {
        val kinds = listOf("Alle paar Wochen an bestimmten Tagen", "Täglich")
        val screen = capture("nothing-cut") {
            val now = HLClock.now()
            Column(Modifier.verticalScroll(rememberScrollState()).padding(HLLayout.pageMargin), Arrangement.spacedBy(HLSpace.md)) {
                HLCard(layout = HLCardLayout.rows) {
                    HLRow("Metoprololsuccinat retard 47,5 mg Tabletten", detail = "Dazu 4 Einheiten in abgelaufenen Packungen", value = "Bis 15. Jan. 2027")
                    HLSettingsRow("pills", "Dosis geändert", trailing = { HLSettingsRowValueText("Mo., 30. Nov. 2026, 08:00") })
                    Picker("Wie oft", kinds, kinds.first(), {}, { it })
                    MenuPicker("Wie oft", kinds, kinds.first(), {}, { it })
                    DatePicker(now, {}) { Text("Zeitpunkt", HLTextRole.rowTitle) }
                }
                HLUndoToast("Metoprololsuccinat retard 47,5 mg als genommen erfasst", 5, {}, {})
                NavigationBar("Zeitpunkte der Erinnerungen", 0.dp, 0.dp, leading = { BackButton {} }, trailing = { BackButton {} })
            }
        }
        assertEquals(emptyList<String>(), screen.texts.filter { it.cut }.map { it.text })
    }
}
