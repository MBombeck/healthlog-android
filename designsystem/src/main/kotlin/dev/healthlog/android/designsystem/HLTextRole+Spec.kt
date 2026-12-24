// Written by port/tokens.py from HLTextRole.swift. Do not edit.
package dev.healthlog.android.designsystem

import androidx.compose.ui.unit.dp
import dev.healthlog.android.designsystem.HLTextRoleSpec.Design
import dev.healthlog.android.designsystem.HLTextRoleSpec.Tone
import dev.healthlog.android.designsystem.HLTextRoleSpec.Weight

enum class HLTextRole {
    pageTitle,
    pageSubtitle,
    columnHeader,
    areaHeader,
    groupHeader,
    tableColumnTitle,
    objectName,
    cardTitle,
    homeCardTitle,
    tileLabel,
    heroValue,
    tileValue,
    compactValue,
    valueUnit,
    compactUnit,
    rowTitle,
    rowSubtitle,
    rowValue,
    rowStatus,
    factLabel,
    factValue,
    prose,
    fieldText,
    note,
    footnote,
    chartAxis,
    chartUnit,
    chartMark,
    emptyTitle,
    emptyMessage,
}

/** What the role sets, at the text size "Large". */
val HLTextRole.spec: HLTextRoleSpec
    get() = when (this) {
        HLTextRole.pageTitle -> HLTextRoleSpec(Font.TextStyle.largeTitle, Weight.bold, Tone.primary, before = HLLayout.pageTop, after = HLSpace.xxs)
        HLTextRole.pageSubtitle -> HLTextRoleSpec(Font.TextStyle.subheadline, Weight.regular, Tone.secondary, before = HLSpace.xxs)
        HLTextRole.columnHeader -> HLTextRoleSpec(Font.TextStyle.headline, Weight.semibold, Tone.primary, before = 0.dp, after = HLSpace.xxs)
        HLTextRole.areaHeader -> HLTextRoleSpec(Font.TextStyle.headline, Weight.semibold, Tone.primary, before = HLLayout.sectionGapBefore, after = HLLayout.sectionGapAfter)
        HLTextRole.groupHeader -> HLTextRoleSpec(Font.TextStyle.footnote, Weight.semibold, Tone.secondary, before = HLLayout.sectionGapBefore, after = HLLayout.sectionGapAfter)
        HLTextRole.tableColumnTitle -> HLTextRoleSpec(Font.TextStyle.footnote, Weight.semibold, Tone.secondary, before = HLLayout.sectionGapBefore, after = HLLayout.sectionGapAfter)
        HLTextRole.objectName -> HLTextRoleSpec(Font.TextStyle.headline, Weight.semibold, Tone.primary, before = HLLayout.cardInset, after = HLSpace.md)
        HLTextRole.cardTitle -> HLTextRoleSpec(Font.TextStyle.subheadline, Weight.semibold, Tone.primary, before = HLLayout.cardInset, after = HLSpace.md)
        HLTextRole.homeCardTitle -> HLTextRoleSpec(Font.TextStyle.headline, Weight.semibold, Tone.primary, before = HLLayout.cardInset, after = HLLayout.homeCardHeadingGap)
        HLTextRole.tileLabel -> HLTextRoleSpec(Font.TextStyle.caption, Weight.semibold, Tone.secondary, before = HLLayout.cardInset, after = HLSpace.xs)
        HLTextRole.heroValue -> HLTextRoleSpec(Font.TextStyle.largeTitle, Weight.bold, Tone.primary, design = Design.rounded, fixedDigits = true, before = HLLayout.cardInset, after = HLSpace.xs)
        HLTextRole.tileValue -> HLTextRoleSpec(Font.TextStyle.title, Weight.bold, Tone.primary, design = Design.rounded, fixedDigits = true, before = HLSpace.xs, after = HLSpace.sm)
        HLTextRole.compactValue -> HLTextRoleSpec(Font.TextStyle.body, Weight.bold, Tone.primary, design = Design.rounded, fixedDigits = true)
        HLTextRole.valueUnit -> HLTextRoleSpec(Font.TextStyle.subheadline, Weight.regular, Tone.secondary)
        HLTextRole.compactUnit -> HLTextRoleSpec(Font.TextStyle.caption, Weight.regular, Tone.secondary)
        HLTextRole.rowTitle -> HLTextRoleSpec(Font.TextStyle.subheadline, Weight.medium, Tone.primary)
        HLTextRole.rowSubtitle -> HLTextRoleSpec(Font.TextStyle.caption, Weight.regular, Tone.secondary, before = HLSpace.xxs)
        HLTextRole.rowValue -> HLTextRoleSpec(Font.TextStyle.subheadline, Weight.semibold, Tone.primary, fixedDigits = true)
        HLTextRole.rowStatus -> HLTextRoleSpec(Font.TextStyle.caption, Weight.regular, Tone.secondary)
        HLTextRole.factLabel -> HLTextRoleSpec(Font.TextStyle.subheadline, Weight.regular, Tone.secondary)
        HLTextRole.factValue -> HLTextRoleSpec(Font.TextStyle.subheadline, Weight.regular, Tone.primary)
        HLTextRole.prose -> HLTextRoleSpec(Font.TextStyle.subheadline, Weight.regular, Tone.primary)
        HLTextRole.fieldText -> HLTextRoleSpec(Font.TextStyle.body, Weight.regular, Tone.primary)
        HLTextRole.note -> HLTextRoleSpec(Font.TextStyle.footnote, Weight.regular, Tone.secondary, before = HLSpace.xs)
        HLTextRole.footnote -> HLTextRoleSpec(Font.TextStyle.caption, Weight.regular, Tone.tertiary, before = HLSpace.xs)
        HLTextRole.chartAxis -> HLTextRoleSpec(Font.TextStyle.caption, Weight.regular, Tone.secondary)
        HLTextRole.chartUnit -> HLTextRoleSpec(Font.TextStyle.caption, Weight.semibold, Tone.secondary)
        HLTextRole.chartMark -> HLTextRoleSpec(Font.TextStyle.caption2, Weight.medium, Tone.secondary)
        HLTextRole.emptyTitle -> HLTextRoleSpec(Font.TextStyle.headline, Weight.semibold, Tone.primary)
        HLTextRole.emptyMessage -> HLTextRoleSpec(Font.TextStyle.subheadline, Weight.regular, Tone.secondary)
    }
