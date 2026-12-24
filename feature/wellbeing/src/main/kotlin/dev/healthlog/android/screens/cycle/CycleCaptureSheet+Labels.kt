package dev.healthlog.android.screens.cycle

import dev.healthlog.android.models.cycle.CycleCervicalMucus
import dev.healthlog.android.models.cycle.CycleCervixFirmness
import dev.healthlog.android.models.cycle.CycleCervixOpening
import dev.healthlog.android.models.cycle.CycleCervixPosition
import dev.healthlog.android.models.cycle.CycleContraceptiveKind
import dev.healthlog.android.models.cycle.CycleFlowLevel
import dev.healthlog.android.models.cycle.CycleOvulationTest
import dev.healthlog.android.models.cycle.CycleTestResult

internal fun CycleCaptureSheet.flowLabel(level: CycleFlowLevel): String = when (level) {
    CycleFlowLevel.none -> "cycle.flow.none"
    CycleFlowLevel.spotting -> "cycle.flow.spotting"
    CycleFlowLevel.light -> "cycle.flow.light"
    CycleFlowLevel.medium -> "cycle.flow.medium"
    CycleFlowLevel.heavy -> "cycle.flow.heavy"
}

internal fun CycleCaptureSheet.ovulationLabel(test: CycleOvulationTest): String = when (test) {
    CycleOvulationTest.negative -> "cycle.ovulation.negative"
    CycleOvulationTest.positiveLHSurge -> "cycle.ovulation.positive"
    CycleOvulationTest.estrogenSurge -> "cycle.ovulation.estrogen"
    CycleOvulationTest.indeterminate -> "cycle.ovulation.indeterminate"
}

internal fun CycleCaptureSheet.mucusLabel(mucus: CycleCervicalMucus): String = when (mucus) {
    CycleCervicalMucus.dry -> "cycle.mucus.dry"
    CycleCervicalMucus.sticky -> "cycle.mucus.sticky"
    CycleCervicalMucus.creamy -> "cycle.mucus.creamy"
    CycleCervicalMucus.watery -> "cycle.mucus.watery"
    CycleCervicalMucus.eggWhite -> "cycle.mucus.eggWhite"
}

internal fun CycleCaptureSheet.cervixPositionLabel(value: CycleCervixPosition): String = when (value) {
    CycleCervixPosition.low -> "cycle.cervix.position.low"
    CycleCervixPosition.high -> "cycle.cervix.position.high"
}

internal fun CycleCaptureSheet.cervixFirmnessLabel(value: CycleCervixFirmness): String = when (value) {
    CycleCervixFirmness.firm -> "cycle.cervix.firmness.firm"
    CycleCervixFirmness.soft -> "cycle.cervix.firmness.soft"
}

internal fun CycleCaptureSheet.cervixOpeningLabel(value: CycleCervixOpening): String = when (value) {
    CycleCervixOpening.closed -> "cycle.cervix.opening.closed"
    CycleCervixOpening.open -> "cycle.cervix.opening.open"
}

internal fun CycleCaptureSheet.testResultLabel(value: CycleTestResult): String = when (value) {
    CycleTestResult.negative -> "cycle.capture.test.negative"
    CycleTestResult.positive -> "cycle.capture.test.positive"
    CycleTestResult.indeterminate -> "cycle.capture.test.indeterminate"
}

internal fun CycleCaptureSheet.contraceptiveLabel(value: CycleContraceptiveKind): String = when (value) {
    CycleContraceptiveKind.none -> "cycle.capture.contraceptive.none"
    CycleContraceptiveKind.unspecified -> "cycle.capture.contraceptive.unspecified"
    CycleContraceptiveKind.implant -> "cycle.capture.contraceptive.implant"
    CycleContraceptiveKind.injection -> "cycle.capture.contraceptive.injection"
    CycleContraceptiveKind.iud -> "cycle.capture.contraceptive.iud"
    CycleContraceptiveKind.intravaginalRing -> "cycle.capture.contraceptive.ring"
    CycleContraceptiveKind.oral -> "cycle.capture.contraceptive.oral"
    CycleContraceptiveKind.patch -> "cycle.capture.contraceptive.patch"
    CycleContraceptiveKind.emergency -> "cycle.capture.contraceptive.emergency"
}

// omitted: bbtFormatted, cycle.capture.bbt.value: only a test reads it on iOS
// inlined: flowLabels: the picker takes the labels of its options
