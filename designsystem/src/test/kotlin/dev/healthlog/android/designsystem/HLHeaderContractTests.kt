package dev.healthlog.android.designsystem

import androidx.compose.ui.unit.dp
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** The rules of headers and rows. What the Swift tests measure in a rendered view, the captures show. */
class HLHeaderContractTests {
    @Test
    fun `a title breaks between its words only`() {
        assertEquals(listOf("Blood", "pressure"), HLTabHeaderTitle.words("Blood pressure"))
        assertEquals(listOf("Medikamente"), HLTabHeaderTitle.words("Medikamente"))
        assertEquals(listOf("Mehr"), HLTabHeaderTitle.words("  Mehr  "))
    }

    @Test
    fun `a section header brings 24 above and 8 below, whatever the container already adds`() {
        val page = HLContainerGap(HLLayout.cardGap, HLLayout.cardGap)
        assertEquals(HLLayout.sectionGapBefore, HLSectionHeaderMetrics.topPadding(page) + HLLayout.cardGap)
        assertEquals(HLLayout.sectionGapAfter, HLSectionHeaderMetrics.bottomPadding(page) + HLLayout.cardGap)
        assertEquals(HLLayout.sectionGapBefore, HLSectionHeaderMetrics.topPadding(HLContainerGap.none))
        assertEquals(HLLayout.sectionGapAfter, HLSectionHeaderMetrics.bottomPadding(HLContainerGap.none))
    }

    @Test
    fun `past three actions the inner ones fold into More`() {
        val roles = listOf(HLTabHeaderAction.Role.add, HLTabHeaderAction.Role.info, HLTabHeaderAction.Role.settings, HLTabHeaderAction.Role.coach)
        val (three, nothing) = HLTabHeaderActions.arrangement(roles.drop(1))
        assertEquals(listOf(HLTabHeaderAction.Role.info, HLTabHeaderAction.Role.settings, HLTabHeaderAction.Role.coach), three)
        assertTrue(nothing.isEmpty())
        val (visible, folded) = HLTabHeaderActions.arrangement(roles)
        assertEquals(listOf(HLTabHeaderAction.Role.coach, HLTabHeaderAction.Role.add), visible)
        assertEquals(listOf(HLTabHeaderAction.Role.info, HLTabHeaderAction.Role.settings), folded)
    }

    @Test
    fun `each role stands once, in the fixed order`() {
        val actions = HLTabHeaderActions(HLTabHeaderAction.add("a") {}, HLTabHeaderAction.coach {}, HLTabHeaderAction.add("b") {})
        assertEquals(listOf(HLTabHeaderAction.Role.coach, HLTabHeaderAction.Role.add), actions.items.map { it.role })
        assertFalse(actions.items.last().isSelected)
    }

    @Test
    fun `a value keeps the line of its neighbour's indicator`() {
        val inset = HLRowMetrics.indicatorGap + 20.dp
        assertEquals(inset, HLRowMetrics.valueTrailingInset(HLRowIndicator.Disclosure, groupHasIndicator = false, slot = 20.dp))
        assertEquals(inset, HLRowMetrics.valueTrailingInset(HLRowIndicator.Hidden, groupHasIndicator = true, slot = 20.dp))
        assertEquals(0.dp, HLRowMetrics.valueTrailingInset(HLRowIndicator.Hidden, groupHasIndicator = false, slot = 20.dp))
    }

    @Test
    fun `row texts are limited below the accessibility sizes`() {
        assertEquals(1, HLRowLineLimits.title(true, DynamicTypeSize.xxxLarge))
        assertEquals(2, HLRowLineLimits.subtitle(true, DynamicTypeSize.large))
        assertNull(HLRowLineLimits.title(true, DynamicTypeSize.accessibility1))
        assertNull(HLRowLineLimits.title(false, DynamicTypeSize.large))
    }

    private fun assertNull(value: Any?) = assertEquals(null, value)
}
