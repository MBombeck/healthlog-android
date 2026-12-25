package dev.healthlog.android.screens.settings.sub

import dev.healthlog.android.models.HeroItemKind
import dev.healthlog.android.models.ServerFeatureKey
import dev.healthlog.android.screens.dashboard.TodayHomeD
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** The switches of what may ask: which stand there, and what a save sends. That a kind of a later server stays is kept by the layout. */
class AskFeatureOfferTests {
    private val asksOnly = "daily.asks"
    private val wallet = "daily.asks\ndaily.ask-emergency-wallet"
    private val stored = HeroItemKind.entries - HeroItemKind.sleepRating

    /** The save of the page: the result of the sheet, held to what this server takes. */
    private fun sent(selection: Set<HeroItemKind>, offered: List<HeroItemKind>, featureKeys: String, before: List<HeroItemKind> = stored) =
        TodayHomeD.sendable(HeroItemKindSelectionSheet.saved(selection, offered, before), featureKeys, before.map { it.rawValue })

    @Test
    fun `the switch of the offers stands only with its key, never in worth a look`() {
        assertEquals(ServerFeatureKey.dailyAskEmergencyWallet.rawValue, "daily.ask-emergency-wallet")
        assertEquals(6 to HeroItemKind.featureOffer, TodayHomeD.offeredAskKinds(wallet).let { it.size to it.last() })
        assertFalse(HeroItemKind.featureOffer in TodayHomeD.offeredAskKinds(asksOnly) || HeroItemKind.featureOffer in TodayHomeD.offeredAskKinds(null))
        assertFalse(HeroItemKind.featureOffer in HeroItemKind.railKinds)
    }

    @Test
    fun `what a sheet does not show it sends back as it was`() {
        val rail = sent(HeroItemKind.railKinds.toSet() - HeroItemKind.milestone, HeroItemKind.railKinds, asksOnly)
        assertEquals(stored - HeroItemKind.milestone, rail)
        for (keys in listOf(wallet, asksOnly)) {
            val offered = TodayHomeD.offeredAskKinds(keys)
            assertEquals(stored - HeroItemKind.syncIssue, sent(offered.toSet() - HeroItemKind.syncIssue, offered, keys))
        }
    }

    @Test
    fun `an offer that is switched off goes, and never reaches a server that does not know it`() {
        val offered = TodayHomeD.offeredAskKinds(wallet)
        assertEquals(stored - HeroItemKind.featureOffer, sent(offered.toSet() - HeroItemKind.featureOffer, offered, wallet))
        val old = stored - HeroItemKind.featureOffer
        assertEquals(old, TodayHomeD.sendable(old + HeroItemKind.featureOffer, asksOnly, old.map { it.rawValue }))
        assertTrue("nothing is a choice", sent(emptySet(), HeroItemKind.entries, wallet).isEmpty())
    }
}
