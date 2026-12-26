package dev.healthlog.android.screens.insights

import dev.healthlog.android.models.InsightsLayout
import dev.healthlog.android.models.InsightsLayoutTile
import dev.healthlog.android.models.InsightsLayoutTileId
import dev.healthlog.android.models.MetricKind
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Which page belongs to which group, and that the strip and the pager go through the same order. */
class InsightsCategoryGroupsTests {
    private fun page(kind: MetricKind) = InsightsTabSelection.Metric(kind)
    private fun page(special: InsightsSpecialPage) = InsightsTabSelection.Special(special)
    private val overview = InsightsTabSelection.Overview

    private fun selection(slug: String): InsightsTabSelection =
        InsightsTabSlug.metricKind(forSlug = slug)?.let(::page) ?: checkNotNull(InsightsSpecialPage.page(forSlug = slug)?.let(::page)) { "$slug has no page" }

    private fun flat(vararg slugs: String, without: MetricKind? = null, recovery: List<MetricKind> = emptyList()): List<InsightsTabSelection> {
        val tiles = (listOf(InsightsLayoutTileId.overview) + slugs).mapIndexed { order, slug -> InsightsLayoutTile(slug, visible = true, order = order) }
        return InsightsTabSelection.ordered(
            InsightsLayout(tiles = tiles),
            availableKinds = slugs.mapNotNull { InsightsTabSlug.metricKind(forSlug = it) }.toSet() - setOfNotNull(without),
            availableSpecials = slugs.mapNotNull { InsightsSpecialPage.page(forSlug = it) }.toSet(),
            recoveryKinds = recovery,
        )
    }

    private fun strip(vararg slugs: String) = InsightsStripEntry.strip(from = flat(*slugs))

    private fun expanded(strip: List<InsightsStripEntry>) = strip.flatMap {
        when (it) {
            is InsightsStripEntry.Page -> listOf(it.selection)
            is InsightsStripEntry.Group -> it.members
        }
    }

    private fun single(selection: InsightsTabSelection) = InsightsStripEntry.Page(selection)

    @Test
    fun `every grouped address opens a page, and belongs to the group of that page`() {
        for ((slug, category) in InsightsCategoryGroups.slugToCategory) assertEquals(slug, category, InsightsCategoryGroups.category(`for` = selection(slug)))
    }

    /** The table of the web, `SUB_PAGE_GROUP`, by its addresses. */
    @Test
    fun `the groups are those of the web`() {
        val web = mapOf(
            InsightsMetricCategory.vitals to "oxygen body-temperature respiratory-rate pain",
            InsightsMetricCategory.body to "bmi body-water bone-mass fat-free-mass fat-mass muscle-mass visceral-fat lean-body-mass waist waist-to-height",
            InsightsMetricCategory.activity to "steps active-energy workouts flights-climbed walking-distance walking-steadiness walking-heart-rate walking-asymmetry " +
                "double-support-time step-length walking-speed cardio-fitness falls six-minute-walk stair-ascent-speed stair-descent-speed grip-strength",
            InsightsMetricCategory.heart to "pulse resting-pulse hrv pulse-wave-velocity vascular-age cardio-recovery",
            InsightsMetricCategory.hearing to "environmental-audio headphone-audio audio-events",
            InsightsMetricCategory.environment to "daylight",
            InsightsMetricCategory.metabolic to "blood-glucose skin-temperature wrist-temperature",
        ).mapValues { it.value.split(" ").toSet() }
        val here = InsightsCategoryGroups.slugToCategory.entries.groupBy({ it.value }, { it.key }).mapValues { it.value.toSet() }
        assertEquals(web, here)
    }

    @Test
    fun `the five pages most people open stand by themselves`() {
        val pinned = listOf(
            page(MetricKind.bloodPressure), page(MetricKind.weight), page(MetricKind.sleep), page(InsightsSpecialPage.medications), page(InsightsSpecialPage.mood),
        )
        assertEquals(pinned.toSet(), InsightsCategoryGroups.pinnedSlugs.map(::selection).toSet())
        for (selection in pinned + page(MetricKind.breathingDisturbances)) assertNull("$selection", InsightsCategoryGroups.category(`for` = selection))
        assertEquals(InsightsMetricCategory.activity, InsightsCategoryGroups.category(`for` = page(InsightsSpecialPage.workouts)))
    }

    @Test
    fun `the recovery is a group of the pager and none of the lists of measurements`() {
        assertEquals(InsightsMetricCategory.recovery, InsightsCategoryGroups.category(`for` = page(MetricKind.dayStrain)))
        assertNull(InsightsCategoryGroups.category(`for` = MetricKind.dayStrain))
    }

    @Test
    fun `a group is one pill where its first page stood, in the order of the swipe`() {
        assertEquals(
            listOf(
                single(overview), single(page(MetricKind.weight)),
                InsightsStripEntry.Group(InsightsMetricCategory.heart, listOf(page(MetricKind.hrv), page(MetricKind.pulse))), single(page(MetricKind.glucose)),
            ),
            strip("weight", "hrv", "pulse", "blood-glucose"),
        )
        assertEquals(
            InsightsStripEntry.Group(InsightsMetricCategory.body, listOf(page(MetricKind.muscleMass), page(MetricKind.bodyWater), page(MetricKind.fatMass))),
            strip("muscle-mass", "body-water", "fat-mass")[1],
        )
    }

    @Test
    fun `a group of one is a plain pill, a group of none is no pill`() {
        assertEquals(listOf(single(overview), single(page(MetricKind.timeInDaylight))), strip("daylight"))
        assertEquals(listOf(single(overview), single(page(MetricKind.weight)), single(page(MetricKind.bloodPressure))), strip("weight", "blood-pressure"))
    }

    private val mixed = listOf(
        arrayOf("weight", "hrv", "body-water", "oxygen", "skin-temperature", "fat-mass", "walking-speed", "blood-glucose"),
        arrayOf("steps", "weight", "workouts", "hrv", "walking-speed"),
        arrayOf("hrv", "weight", "pulse", "sleep"),
    )

    @Test
    fun `the strip opened up is the order of the pager, whatever the layout mixes`() {
        for (slugs in mixed) {
            val pages = flat(*slugs)
            assertEquals(pages, expanded(InsightsStripEntry.strip(from = pages)))
            assertEquals("none is lost, none comes twice", slugs.map(::selection).toSet() + overview to slugs.size + 1, pages.toSet() to pages.size)
            for (category in InsightsMetricCategory.entries) {
                val places = pages.indices.filter { InsightsCategoryGroups.category(`for` = pages[it]) == category }
                assertTrue("$category at $places", places.isEmpty() || places == (places.first()..places.last()).toList())
            }
        }
    }

    @Test
    fun `one page further the capsule moves by one pill at most and never back`() {
        for (slugs in mixed) {
            val pages = flat(*slugs)
            val strip = InsightsStripEntry.strip(from = pages)
            val pills = pages.map { page -> strip.indexOfFirst { it.hosts(page) } }
            assertEquals(strip.indices.toList(), pills.distinct())
            assertTrue("$pills", pills.zipWithNext().all { (here, next) -> next - here in 0..1 })
        }
    }

    @Test
    fun `a page without data leaves no hole, and the recovery stands behind the overview`() {
        val pages = flat("oxygen", "hrv", "resting-pulse", "pulse", "weight", without = MetricKind.restingHeartRate, recovery = listOf(MetricKind.recoveryScore))
        assertEquals(
            listOf(overview, page(MetricKind.recoveryScore), page(MetricKind.spo2), page(MetricKind.hrv), page(MetricKind.pulse), page(MetricKind.weight)), pages,
        )
        assertEquals(pages, expanded(InsightsStripEntry.strip(from = pages)))
    }

    @Test
    fun `members gather where the first of them stood, a second pass changes nothing`() {
        val steps = page(MetricKind.steps)
        val workouts = page(InsightsSpecialPage.workouts)
        val given = listOf(overview, steps, page(MetricKind.bmi), workouts, page(MetricKind.walkingSpeed))
        val gathered = InsightsTabSelection.categoryContiguous(given)
        assertEquals(listOf(overview, steps, workouts, page(MetricKind.walkingSpeed), page(MetricKind.bmi)), gathered)
        assertEquals(gathered, InsightsTabSelection.categoryContiguous(gathered))
        val alone = listOf(overview, page(MetricKind.weight), page(InsightsSpecialPage.mood), page(MetricKind.sleep), page(InsightsSpecialPage.medications))
        assertEquals(alone, InsightsTabSelection.categoryContiguous(alone))
    }
}
