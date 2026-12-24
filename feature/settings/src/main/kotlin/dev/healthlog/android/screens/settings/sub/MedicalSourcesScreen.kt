package dev.healthlog.android.screens.settings.sub

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.IntSize
import dev.healthlog.android.designsystem.HLCard
import dev.healthlog.android.designsystem.HLCardLayout
import dev.healthlog.android.designsystem.HLLearnLinks
import dev.healthlog.android.designsystem.HLNavigationPage
import dev.healthlog.android.designsystem.HLPage
import dev.healthlog.android.designsystem.HLRow
import dev.healthlog.android.designsystem.HLRowAccessory
import dev.healthlog.android.designsystem.HLRowButton
import dev.healthlog.android.designsystem.HLSourceRow
import dev.healthlog.android.designsystem.HLSpace
import dev.healthlog.android.designsystem.HLTextRole
import dev.healthlog.android.designsystem.Text
import dev.healthlog.android.designsystem.hlAnimation
import dev.healthlog.android.designsystem.localizedString
import dev.healthlog.android.designsystem.swiftUISpring
import dev.healthlog.android.medicalsources.MedicalSource
import dev.healthlog.android.medicalsources.MedicalSourceCatalog
import dev.healthlog.android.medicalsources.MedicalSourceID
import dev.healthlog.android.medicalsources.allMethodologyKeys
import dev.healthlog.android.models.ServerFeatureKey
import dev.healthlog.android.models.ServerFeatureKeys
import dev.healthlog.android.util.RawRepresentable

/** Every method and every reference the app relies on, in groups, each with the way to the original. */
@Composable
fun MedicalSourcesScreen(onBack: () -> Unit) = HLNavigationPage(onBack, Modifier.testTag("sources.hub"), localizedString("sources.hub.title")) {
    HLPage {
        MethodsSection()
        for (group in MedicalSourcesGroup.entries) ReferencesSection(group)
        HLCard(localizedString("sources.hub.learnTitle")) {
            for (guide in HLLearnLinks.guides) HLSourceRow(guide.localizedTitle, year = null, caveatKey = null, url = guide.localizedURL)
        }
        Text(localizedString("sources.sheet.footer"), HLTextRole.footnote)
    }
}

@Composable
private fun MethodsSection() {
    var expanded by rememberSaveable { mutableStateOf(emptyList<String>()) }
    HLCard(localizedString("sources.hub.methodsTitle"), layout = HLCardLayout.rows) {
        for ((titleKey, bodyKey) in MedicalSourceCatalog.allMethodologyKeys) {
            val isOpen = bodyKey in expanded
            Column {
                HLRowButton({ expanded = if (isOpen) expanded - bodyKey else expanded + bodyKey }, Modifier.testTag("sources.hub.method.$bodyKey")) {
                    HLRow(localizedString(titleKey), accessory = HLRowAccessory.Expand(isOpen))
                }
                // `.default`: a spring without a bounce, 0.55 s.
                val fade = hlAnimation(swiftUISpring<Float>(response = 0.55, dampingFraction = 1.0, visibilityThreshold = 0.01f))
                val size = hlAnimation(swiftUISpring<IntSize>(response = 0.55, dampingFraction = 1.0))
                AnimatedVisibility(isOpen, enter = fadeIn(fade) + expandVertically(size), exit = fadeOut(fade) + shrinkVertically(size)) {
                    Text(localizedString(bodyKey), HLTextRole.note, Modifier.padding(top = HLSpace.xs))
                }
            }
        }
    }
}

@Composable
private fun ReferencesSection(group: MedicalSourcesGroup) {
    val items = group.references()
    HLCard(localizedString(group.titleKey), Modifier.testTag("sources.hub.group.${group.rawValue}")) {
        for (source in items) HLSourceRow(source.name, source.year, source.caveatKey, source.url)
    }
}

/** Swift: `MedicalSourcesScreen.Group`. Every source belongs to exactly one. */
enum class MedicalSourcesGroup(override val rawValue: String) : RawRepresentable {
    guidelines("guidelines"),
    ranges("ranges"),
    questionnaires("questionnaires"),
    pharmacology("pharmacology"),
    methods("methods"),
    devices("devices"),
    other("other"),
    ;

    val id: String
        get() = rawValue

    val titleKey: String
        get() = "sources.hub.group.$rawValue"

    fun contains(id: MedicalSourceID): Boolean = of(id) == this

    /** The references of a group. The one behind the blood pressure week alone is listed with the server that has the week. */
    fun references(hasBloodPressureWeek: Boolean = ServerFeatureKeys.isOpen(ServerFeatureKey.bloodPressureWeek)): List<MedicalSource> =
        MedicalSourceCatalog.all.filter { contains(it.id) && (it.id != MedicalSourceID.esh2021HomeBloodPressure || hasBloodPressureWeek) }

    companion object {
        fun of(id: MedicalSourceID): MedicalSourcesGroup = when (id) {
            MedicalSourceID.esh2023Hypertension, MedicalSourceID.accAha2017Bp, MedicalSourceID.esc2024Bp, MedicalSourceID.escEsh2018Pwv,
            MedicalSourceID.ada2024Glycemic, MedicalSourceID.ispad2022Pediatric, MedicalSourceID.whoIdf2006Glucose, MedicalSourceID.who2000Bmi,
            MedicalSourceID.who2011Waist, MedicalSourceID.who2020PhysicalActivity, MedicalSourceID.aasm2015AdultSleep,
            MedicalSourceID.hirshkowitz2015NsfSleep, MedicalSourceID.cdc2024Sleep, MedicalSourceID.bts2017EmergencyOxygen,
            MedicalSourceID.niceNg115Copd, MedicalSourceID.rcp2017News2, MedicalSourceID.escEas2019Dyslipidaemia, MedicalSourceID.eas2022Lpa,
            MedicalSourceID.kdigo2012Ckd, MedicalSourceID.jonklaas2014AtaThyroid, MedicalSourceID.holick2011VitaminD, MedicalSourceID.pearson2003Crp,
            MedicalSourceID.who2020Ferritin, MedicalSourceID.who2024Haemoglobin, MedicalSourceID.acogCo6512015, MedicalSourceID.who2018Noise,
            MedicalSourceID.escNaspe1996Hrv, MedicalSourceID.trinka2015StatusEpilepticus, MedicalSourceID.niceNg217Epilepsies,
            MedicalSourceID.beniczky2025IlaeSeizures, MedicalSourceID.cdcSeizureFirstAid, MedicalSourceID.esh2021HomeBloodPressure,
            -> guidelines
            MedicalSourceID.abimLabReferenceRanges, MedicalSourceID.harris2004Omega3Index, MedicalSourceID.matthews1985HomaIr,
            MedicalSourceID.efsaDrv, MedicalSourceID.aceBodyFatStandards, MedicalSourceID.vatImagingThreshold,
            -> ranges
            MedicalSourceID.kroenke2001Phq9, MedicalSourceID.spitzer2006Gad7, MedicalSourceID.topp2015Who5, MedicalSourceID.espie2014Sci,
            -> questionnaires
            MedicalSourceID.frid2016InjectionTechnique,
            -> pharmacology
            MedicalSourceID.benjaminiHochberg1995, MedicalSourceID.roenneberg2003Mctq, MedicalSourceID.wittmann2006SocialJetlag,
            MedicalSourceID.phillips2017Sri,
            -> methods
            MedicalSourceID.appleEcg, MedicalSourceID.appleIrregularRhythm, MedicalSourceID.appleWalkingSteadiness, MedicalSourceID.appleSleepApnea,
            MedicalSourceID.fda2024PulseOx, MedicalSourceID.appleHypertension,
            -> devices
            MedicalSourceID.stepsSaintMaurice2020, MedicalSourceID.tudorLocke2011Steps, MedicalSourceID.cdcNhanes, MedicalSourceID.aha2024Rhr,
            MedicalSourceID.statpearlsPulseOx, MedicalSourceID.statpearlsPulsePressure, MedicalSourceID.statpearlsMap,
            MedicalSourceID.jgim2019Temperature, MedicalSourceID.alaRespiratoryRate, MedicalSourceID.watson1980Tbw,
            MedicalSourceID.icrp89ReferenceMan, MedicalSourceID.wilcox2000FertileWindow, MedicalSourceID.nes2011FitnessAge,
            MedicalSourceID.leong2015Grip, MedicalSourceID.ats2002SixMinuteWalk, MedicalSourceID.studenski2011GaitSpeed,
            -> other
        }
    }
}

// omitted: isTabRoot: a tab of the side bar on a wide window, there is none here
// omitted: icon: no card shows it, on iOS either
// omitted: expandedMethods, toggle: MedicalSourcesGroup and the parts above
// inlined: Group, learnSection: MedicalSourcesGroup and the parts above
// omitted: HLTabHeader: the title of the page in a side bar; on a phone it is always pushed and the bar names it
