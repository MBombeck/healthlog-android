package dev.healthlog.android.screens.insights

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class InsightsAvailabilityStatementTests {
    private fun statement(of: InsightsAvailabilityStatement.Resolution, empty: Boolean) = InsightsAvailabilityStatement.statement(`for` = of, latchedKindsAreEmpty = empty)

    @Test
    fun `a strip that knows no metric says why`() {
        assertEquals(InsightsAvailabilityStatement.Statement.loading, statement(InsightsAvailabilityStatement.Resolution.pending, empty = true))
        assertEquals(InsightsAvailabilityStatement.Statement.unavailable, statement(InsightsAvailabilityStatement.Resolution.unresolved, empty = true))
    }

    @Test
    fun `an account without a reading is no failure, and a strip with a metric needs no word`() {
        assertNull(statement(InsightsAvailabilityStatement.Resolution.resolved, empty = true))
        for (resolution in InsightsAvailabilityStatement.Resolution.entries) assertNull(statement(resolution, empty = false))
    }
}
