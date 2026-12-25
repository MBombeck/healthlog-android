package dev.healthlog.android.screens.insights

import dev.healthlog.android.repositories.MetricStatusDTO
import org.junit.Assert.assertEquals
import org.junit.Test

class AssessmentCardStateTests {
    private fun answer(text: String? = null, hasProvider: Boolean = true, preparing: Boolean = false, insufficient: Boolean = false) =
        MetricStatusDTO(hasProvider = hasProvider, text = text, cached = false, updatedAt = null, preparing = preparing, insufficient = insufficient)

    private fun state(answer: MetricStatusDTO?, isLoading: Boolean = false, failed: Boolean = false) = AssessmentCard.resolveState(answer, isLoading, failed)

    @Test
    fun `an assessment nobody finished ends in a line, not in a placeholder for ever`() {
        assertEquals(AssessmentCardState.Failed, state(answer(preparing = true), failed = true))
        assertEquals(AssessmentCardState.Loading, state(answer(preparing = true)))
    }

    @Test
    fun `a first read that failed says so, one on its way wins over an old failure`() {
        assertEquals(AssessmentCardState.Failed, state(null, failed = true))
        assertEquals(AssessmentCardState.Loading, state(null, isLoading = true, failed = true))
    }

    @Test
    fun `a text that is there is never hidden by a failure`() =
        assertEquals(AssessmentCardState.Ready("All good.", cached = false, updatedAt = null), state(answer("All good."), failed = true))

    @Test
    fun `without a provider, without an answer and with too few readings nothing is drawn`() {
        assertEquals("the server's sentence about it is not shown", AssessmentCardState.Suppressed, state(answer("Not switched on", hasProvider = false)))
        assertEquals(AssessmentCardState.Suppressed, state(null))
        assertEquals(AssessmentCardState.Suppressed, state(answer(insufficient = true), failed = true))
    }
}
