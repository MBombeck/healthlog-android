package dev.healthlog.android.designsystem

import org.junit.Assert.assertEquals
import org.junit.Test

/** What each row, value and status is set in. How large it gets is measured by HLBlockSizesTest. */
class HLTargetFormContractTests {
    @Test
    fun `each value size names its fonts through the tokens`() {
        assertEquals(Font.hlSubhead.weight(Font.Weight.semibold), HLValueSize.row.numberFont)
        assertEquals(Font.hlSubhead, HLValueSize.row.unitFont)
        assertEquals(Font.hlMetric(Font.TextStyle.body), HLValueSize.compact.numberFont)
        assertEquals(Font.hlCaption, HLValueSize.compact.unitFont)
        assertEquals(Font.hlMetric(Font.TextStyle.title), HLValueSize.tile.numberFont)
        assertEquals(Font.hlSubhead, HLValueSize.tile.unitFont)
        assertEquals(Font.hlMetric(Font.TextStyle.largeTitle), HLValueSize.hero.numberFont)
        assertEquals(Font.hlSubhead, HLValueSize.hero.unitFont)
    }

    @Test
    fun `every value of a row group has one size and one weight, its title is one weight lighter`() {
        assertEquals(Font.hlSubhead.weight(Font.Weight.semibold), HLRowValue.Emphasis.reading.font)
        assertEquals(HLRowValue.Emphasis.reading.font, HLRowValue.Emphasis.setting.font)
        assertEquals(Font.hlSubhead.weight(Font.Weight.medium), HLRowTitle.font)
        assertEquals(HLText.secondary, HLRowValue.Emphasis.setting.tint)
        assertEquals(HLText.primary, HLRowValue.Emphasis.reading.tint)
        assertEquals(HLTextRole.rowTitle to HLTextRole.rowValue, HLFactRow.labelRole to HLFactRow.valueRole)
        assertEquals(HLSpace.xs, HLFactGroup.spacing)
        assertEquals(Font.hlSubhead, HLEmptyNote.font)
    }

    @Test
    fun `both status forms name their fonts, a neutral status as text is quiet`() {
        assertEquals(Font.hlCaption.weight(Font.Weight.semibold), HLBadge.Form.capsule.titleFont)
        assertEquals(Font.hlCaption.weight(Font.Weight.medium), HLBadge.Form.text.titleFont)
        assertEquals(setOf(Font.hlCaption2.weight(Font.Weight.semibold)), HLBadge.Form.entries.mapTo(mutableSetOf()) { it.iconFont })
        assertEquals(
            listOf(HLText.secondary, HLColor.statusOK, HLColor.statusWarn, HLColor.statusBad, HLText.secondary),
            listOf(HLBadge.Tone.neutral, HLBadge.Tone.success, HLBadge.Tone.warning, HLBadge.Tone.critical, HLBadge.Tone.info).map(::textForeground),
        )
    }

    @Test
    fun `a status pill is a badge in the tone of its state`() {
        val tones = listOf(
            HLStatusPill.State.Connected("Connected"), HLStatusPill.State.Error("Token expired"), HLStatusPill.State.Disconnected("Not connected"),
            HLStatusPill.State.Unknown("Checking"), HLStatusPill.State.Warning("Delayed"),
        ).map { it.tone }
        assertEquals(listOf(HLBadge.Tone.success, HLBadge.Tone.critical, HLBadge.Tone.neutral, HLBadge.Tone.neutral, HLBadge.Tone.warning), tones)
    }

    @Test
    fun `each accessory names one indicator, side facts share one line`() {
        assertEquals(HLRowIndicator.Hidden, HLRowAccessory.None.indicator)
        assertEquals(HLRowIndicator.Disclosure, HLRowAccessory.Chevron.indicator)
        assertEquals(HLRowIndicator.Symbol("arrow.up.right"), HLRowAccessory.External.indicator)
        assertEquals(HLRowIndicator.Expand(true), HLRowAccessory.Expand(true).indicator)
        assertEquals(HLRowIndicator.Hidden, HLRowAccessory.Toggle(true) {}.indicator)
        assertEquals("12 Nov 2026, PDF, 240 KB", HLRowDetail.joined(listOf("12 Nov 2026", null, " PDF ", "", "240 KB")))
        assertEquals(null, HLRowDetail.joined(listOf(null, "")))
        assertEquals(HLLayout.rowIcon to HLSettingsIconChip.maxSide, HLRowGlyph.columnWidth(HLSpace.sm) to HLRowGlyph.columnWidth(HLLayout.readableWidth))
    }
}
