package dev.healthlog.android.screens.insights.sub

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.isTraversalGroup
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import dev.healthlog.android.designsystem.HLCard
import dev.healthlog.android.designsystem.HLDisclosureChevron
import dev.healthlog.android.designsystem.HLErrorState
import dev.healthlog.android.designsystem.HLHitTarget
import dev.healthlog.android.designsystem.HLLinkButton
import dev.healthlog.android.designsystem.HLRow
import dev.healthlog.android.designsystem.HLRowAccessory
import dev.healthlog.android.designsystem.HLRowButton
import dev.healthlog.android.designsystem.HLSourcesLink
import dev.healthlog.android.designsystem.HLSpace
import dev.healthlog.android.designsystem.HLTextRole
import dev.healthlog.android.designsystem.Text
import dev.healthlog.android.designsystem.localizedString
import dev.healthlog.android.medicalsources.MedicalSourceTopic
import dev.healthlog.android.models.DiscoveredCorrelation
import dev.healthlog.android.models.MetricKind
import dev.healthlog.android.models.NutrientCode
import dev.healthlog.android.models.NutrientDisplay
import dev.healthlog.android.models.ServerName
import dev.healthlog.android.screens.insights.InsightsTabSlug
import dev.healthlog.android.screens.mood.filter
import dev.healthlog.android.util.HLNumberFormat
import dev.healthlog.android.util.localized
import kotlin.math.min

/** The relationships the server found, folded away at first. What the person has set aside stands in a group of its own. */
@Composable
fun InsightsCorrelationsDiscoveryBlock(
    pairs: List<DiscoveredCorrelation>,
    /** How many the server looked at. */
    pairsTested: Int,
    dismissedPairs: List<DiscoveredCorrelation> = emptyList(),
    onSetDismissed: ((DiscoveredCorrelation, Boolean) -> Unit)? = null,
    pendingIDs: Set<String> = emptySet(),
    /** Set when a statement could not be saved. */
    actionError: String? = null,
    onSelectMetric: ((MetricKind) -> Unit)? = null,
    loadFailed: Boolean = false,
    onRetry: (suspend () -> Unit)? = null,
    initiallyExpanded: Boolean = InsightsCorrelationsDiscoveryBlock.isInitiallyExpanded,
) {
    val named = pairs.filter(InsightsCorrelationsDiscoveryBlock::isNameable)
    if (named.isEmpty() && dismissedPairs.isEmpty()) {
        if (loadFailed) HLErrorState(onRetry, Modifier.testTag("insights.correlations.discovery.loadFailed"), localizedString("insights.correlations.loadFailed"))
        return
    }
    var isExpanded by rememberSaveable { mutableStateOf(initiallyExpanded) }
    var showsDismissed by rememberSaveable { mutableStateOf(false) }
    var expandedPairID by rememberSaveable { mutableStateOf<String?>(null) }
    val state = InsightsCorrelationsDiscoveryBlock.disclosureAccessibilityValue(isExpanded)
    val card = @Composable { pair: DiscoveredCorrelation ->
        PairCard(pair, expandedPairID == pair.id, { expandedPairID = if (expandedPairID == pair.id) null else pair.id }, onSelectMetric) {
            if (onSetDismissed != null && pair.isDismissable) {
                HLLinkButton(
                    localizedString(if (pair.isDismissed) "Relevant after all" else "Not relevant for me"), Modifier.testTag("insights.correlations.discovery.relevance"),
                    systemImage = if (pair.isDismissed) "arrow.uturn.backward" else "eye.slash", alignment = HLLinkButton.Alignment.leading, enabled = pair.id !in pendingIDs,
                ) { onSetDismissed(pair, !pair.isDismissed) }
            }
        }
    }
    Column(Modifier.fillMaxWidth().testTag("insights.correlations.discovery"), Arrangement.spacedBy(HLSpace.sm)) {
        HLRowButton({ isExpanded = !isExpanded }, Modifier.testTag("insights.correlations.discovery.disclosure").semantics { stateDescription = state }) {
            Row(Modifier.fillMaxWidth().heightIn(min = HLHitTarget.minimum), Arrangement.spacedBy(HLSpace.sm), Alignment.CenterVertically) {
                Text(localizedString("Relationships in your data"), HLTextRole.objectName, Modifier.weight(1f))
                HLDisclosureChevron(expanded = isExpanded)
            }
        }
        if (!isExpanded) return@Column
        if (named.isNotEmpty()) {
            Text(InsightsCorrelationsDiscoveryBlock.footer(pairsTested), HLTextRole.footnote, Modifier.testTag("insights.correlations.discovery.footer"))
        }
        for (pair in named) key(pair.id) { card(pair) }
        actionError?.let { Text(it, HLTextRole.rowSubtitle, Modifier.testTag("insights.correlations.discovery.actionError")) }
        if (dismissedPairs.isNotEmpty()) {
            HLRowButton({ showsDismissed = !showsDismissed }, Modifier.testTag("insights.correlations.discovery.dismissedToggle")) {
                HLRow(localizedString("Set aside as not relevant (%lld)", dismissedPairs.size), accessory = HLRowAccessory.Expand(showsDismissed))
            }
            if (showsDismissed) for (pair in dismissedPairs) key(pair.id) { card(pair) }
        }
    }
}

/** What goes with what, the server's reading of it, and the way to its details. */
@Composable
private fun PairCard(
    pair: DiscoveredCorrelation,
    isOpen: Boolean,
    onToggle: () -> Unit,
    onSelectMetric: ((MetricKind) -> Unit)?,
    relevance: @Composable () -> Unit,
) {
    val label = InsightsCorrelationsDiscoveryBlock.accessibilityLabel(pair)
    // What is set aside recedes, it is not gone.
    HLCard(modifier = Modifier.alpha(if (pair.isDismissed) 0.6f else 1f).semantics { contentDescription = label; isTraversalGroup = true }) {
        Column(Modifier.fillMaxWidth(), Arrangement.spacedBy(HLSpace.xs)) {
            Text(InsightsCorrelationsDiscoveryBlock.headline(pair), HLTextRole.rowTitle)
            if (pair.interpretation.isNotEmpty()) Text(pair.interpretation, HLTextRole.factLabel)
            HLRowButton(onToggle, Modifier.testTag("insights.correlations.discovery.followUp")) {
                HLRow(localizedString("insights.correlations.followUp"), accessory = HLRowAccessory.Expand(isOpen))
            }
            HLSourcesLink(MedicalSourceTopic.Correlations)
            if (isOpen) InsightsCorrelationFollowUpSection(pair, onSelectMetric, relevance)
        }
    }
}

object InsightsCorrelationsDiscoveryBlock {
    const val isInitiallyExpanded = false

    /** What tends to go with what. Never a cause. */
    fun headline(`for`: DiscoveredCorrelation): String {
        val behaviour = behaviourLabel(`for`)
        val outcome = outcomeLabel(`for`)
        val more = `for`.direction == DiscoveredCorrelation.Direction.positive
        return when {
            `for`.lagDays == 0 && `for`.behaviour.startsWith("INDOOR_") ->
                localized(if (more) "insights.correlation.headline.overnight.more %@ %@" else "insights.correlation.headline.overnight.less %@ %@", behaviour, outcome)
            `for`.lagDays == 0 ->
                localized(if (more) "insights.correlation.headline.sameDay.more %@ %@" else "insights.correlation.headline.sameDay.less %@ %@", behaviour, outcome)
            else ->
                localized(if (more) "More %@ tends to go with more %@ the next day" else "More %@ tends to go with less %@ the next day", behaviour, outcome)
        }
    }

    /** How many days, how strong, and the server's word for it if it has one. */
    fun statLine(`for`: DiscoveredCorrelation): String {
        val r = HLNumberFormat.decimal(`for`.r, fractionDigits = 2)
        val strength = `for`.strength ?: return localized("insights.correlation.statLine.noTier %lld %@", `for`.n, r)
        return localized("Based on %lld days · r = %@ (%@)", `for`.n, r, strengthLabel(strength))
    }

    fun footer(pairsTested: Int): String = localized("From %lld relationships checked. These are associations, not causes.", pairsTested)

    fun strengthLabel(strength: DiscoveredCorrelation.Strength): String = localized(
        when (strength) {
            DiscoveredCorrelation.Strength.weak -> "weak"
            DiscoveredCorrelation.Strength.moderate -> "moderate"
            DiscoveredCorrelation.Strength.strong -> "strong"
        },
    )

    fun accessibilityLabel(`for`: DiscoveredCorrelation): String = "${headline(`for`)}. ${statLine(`for`)}."

    // From `InsightsCorrelationsDiscoveryBlock+Channels.swift`.

    fun disclosureAccessibilityValue(isExpanded: Boolean): String = localized(if (isExpanded) "Expanded" else "Collapsed")

    /** The channels the server sends, each with a name in the texts of the app. */
    private val serverChannels = setOf(
        "WEIGHT", "BLOOD_GLUCOSE", "BLOOD_PRESSURE_SYS", "BLOOD_PRESSURE_DIA", "ACTIVITY_STEPS", "SLEEP_DURATION", "HEART_RATE_VARIABILITY", "RESTING_HEART_RATE",
        "TIME_IN_DAYLIGHT", "MOOD", "PULSE", "MEDICATION_COMPLIANCE", "SYMPTOM_SEVERITY", "ENV_TEMP_MEAN", "ENV_TEMP_MIN", "ENV_SUNSHINE", "ENV_DAYLIGHT", "ENV_PRECIP",
        "ENV_PRESSURE_MEAN", "ENV_PRESSURE_DELTA", "ENV_PM25", "ENV_OZONE_8H", "ENV_POLLEN_MAX", "HRV_RMSSD", "HYDRATION", "CAFFEINE", "ENERGY_BALANCE", "ALCOHOL",
        "WORKOUT_MINUTES", "TRAINING_LOAD", "EXERCISE_MINUTES", "STAND_MINUTES", "MINDFUL_MINUTES", "STATE_OF_MIND_VALENCE", "INDOOR_CO2", "INDOOR_TEMPERATURE",
        "INDOOR_HUMIDITY",
    )

    private val legacyChannelKeys = mapOf(
        "STEPS" to "steps",
        "ACTIVE_ENERGY" to "active energy",
        "STAND_HOURS" to "stand hours",
        "SLEEP_EFFICIENCY" to "sleep efficiency",
        "RESPIRATORY_RATE" to "respiratory rate",
        "BODY_MASS" to "body weight",
        "VO2_MAX" to "cardio fitness",
        "WATER" to "water intake",
    )

    private const val factorPrefix = "FACTOR:"
    private const val nutrientPrefix = "NUTRIENT:"

    private fun catalogKey(`for`: String): String? = if (`for` in serverChannels) "insights.correlation.channel.$`for`" else legacyChannelKeys[`for`]

    fun label(`for`: String): String {
        if (`for`.startsWith(factorPrefix)) {
            return localized("insights.correlation.channelFactor %@", `for`.removePrefix(factorPrefix).replace('_', ' ').replace('-', ' ').lowercase())
        }
        if (`for`.startsWith(nutrientPrefix)) {
            val code = `for`.removePrefix(nutrientPrefix)
            return localized("insights.correlation.channelNutrient %@", nutrient(code)?.let(NutrientDisplay::name) ?: prettify(code))
        }
        return catalogKey(`for`)?.let { localized(it) } ?: prettify(`for`)
    }

    private fun nutrient(code: String): NutrientCode? = NutrientCode.entries.firstOrNull { it.rawValue == code }

    /** `SOME_CHANNEL` reads "some channel". */
    fun prettify(raw: String): String = raw.split('_').filter { it.isNotEmpty() }.joinToString(" ") { it.lowercase() }

    fun behaviourLabel(`for`: DiscoveredCorrelation): String = channelLabel(`for`.behaviourLabel, channel = `for`.behaviour)

    fun outcomeLabel(`for`: DiscoveredCorrelation): String = channelLabel(`for`.outcomeLabel, channel = `for`.outcome)

    /** Whether both sides have a name. A pair without one is not shown. */
    fun isNameable(pair: DiscoveredCorrelation): Boolean = isNameable(pair.behaviour, pair.behaviourLabel) && isNameable(pair.outcome, pair.outcomeLabel)

    private fun isNameable(channel: String, label: String?): Boolean {
        if (catalogKey(channel) != null || ServerName.shown(own = null, label = label) != null) return true
        if (!channel.startsWith(nutrientPrefix)) return channel.startsWith(factorPrefix)
        return (nutrient(channel.removePrefix(nutrientPrefix)) ?: NutrientCode.unknown) != NutrientCode.unknown
    }

    /** The app's own name first, then the one of the server. */
    fun channelLabel(serverLabel: String?, channel: String): String {
        val trimmed = serverLabel?.trim().orEmpty()
        return when {
            catalogKey(channel) != null || trimmed.isEmpty() -> label(channel)
            trimmed.lowercase() == "environment: daylight" -> localized("Daylight")
            else -> trimmed
        }
    }

    private val drillInKinds = mapOf(
        "ACTIVITY_STEPS" to MetricKind.steps,
        "WEIGHT" to MetricKind.weight,
        "HRV_RMSSD" to MetricKind.hrv,
        "BLOOD_PRESSURE_SYS" to MetricKind.bloodPressure,
        "BLOOD_PRESSURE_DIA" to MetricKind.bloodPressure,
        "BLOOD_GLUCOSE" to MetricKind.glucose,
        "PULSE" to MetricKind.pulse,
        "MOOD" to MetricKind.mood,
        "STEPS" to MetricKind.steps,
        "ACTIVE_ENERGY" to MetricKind.activeEnergy,
        "TIME_IN_DAYLIGHT" to MetricKind.timeInDaylight,
        "SLEEP_DURATION" to MetricKind.sleep,
        "SLEEP_EFFICIENCY" to MetricKind.sleepEfficiency,
        "RESTING_HEART_RATE" to MetricKind.restingHeartRate,
        "HEART_RATE_VARIABILITY" to MetricKind.hrv,
        "RESPIRATORY_RATE" to MetricKind.respiratoryRate,
        "BODY_MASS" to MetricKind.weight,
        "VO2_MAX" to MetricKind.vo2Max,
    )

    /** The page of a channel. Null where the insights have none. */
    fun drillInKind(`for`: String): MetricKind? = drillInKinds[`for`]?.takeIf { it == MetricKind.mood || InsightsTabSlug.slug(forKind = it) != null }

    /** The pages of a pair, each once. */
    fun drillIns(`for`: DiscoveredCorrelation): List<MetricKind> = listOf(`for`.behaviour, `for`.outcome).mapNotNull(::drillInKind).distinct()
}

// inlined: dismissedSection, card, relevanceButton, followUpLink, followUpLabel, dismissLabel, restoreLabel, dismissedToggleLabel, localizedFormat: in the block and its card
// omitted: launchScope, scopeSource, scopeSources: the scope of a question to the coach, with it
// omitted: onAskCoach: no page of iOS hands it in
// inlined: HLSpace.sm 2 of 6: one column holds the parts the iPhone nests
