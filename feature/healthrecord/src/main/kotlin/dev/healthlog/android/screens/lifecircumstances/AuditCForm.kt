package dev.healthlog.android.screens.lifecircumstances

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.runtime.Composable
import androidx.compose.runtime.key
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.intl.LocaleList
import dev.healthlog.android.designsystem.Font
import dev.healthlog.android.designsystem.HLButton
import dev.healthlog.android.designsystem.HLButtonPair
import dev.healthlog.android.designsystem.HLChoiceRow
import dev.healthlog.android.designsystem.HLControlWord
import dev.healthlog.android.designsystem.HLFormErrorText
import dev.healthlog.android.designsystem.HLSpace
import dev.healthlog.android.designsystem.HLText
import dev.healthlog.android.designsystem.Text
import dev.healthlog.android.designsystem.localizedString
import dev.healthlog.android.models.lifecircumstances.AuditCInstrument
import dev.healthlog.android.stores.LifeCircumstancesStore
import dev.healthlog.android.util.Task

object AuditCForm {
    /** Tells a screen reader which language to read [text] in. */
    fun spoken(text: String, language: String): AnnotatedString = AnnotatedString(text, SpanStyle(localeList = LocaleList(language)))
}

/** The three questions, in the wording of the server. */
@Composable
internal fun AuditCForm(instrument: AuditCInstrument, store: LifeCircumstancesStore, model: AuditCModel) = Column(
    Modifier.fillMaxWidth(),
    Arrangement.spacedBy(HLSpace.md),
) {
    if (!instrument.validatedLocale) LifeDerivedLine(localizedString("life.auditC.notValidated"), secondary = true, identifier = "life.auditC.notValidated")
    if (instrument.standardDrink.isNotEmpty()) {
        Text(instrument.standardDrink, Modifier.fillMaxWidth().testTag("life.auditC.standardDrink"), Font.hlCaption, HLText.secondary)
    }
    instrument.items.forEachIndexed { index, item -> key(index) { Item(index, item, instrument.locale, model) } }
    if (instrument.attribution.isNotEmpty()) {
        Text(AuditCForm.spoken(instrument.attribution, language = "en"), Modifier.fillMaxWidth().testTag("life.auditC.attribution"), Font.hlCaption, HLText.secondary)
    }
    model.submitError?.let { HLFormErrorText(it, Modifier.testTag("life.auditC.error")) }
    HLButtonPair(
        primary = {
            HLButton(
                localizedString("life.auditC.submit"), Modifier.testTag("life.auditC.submit"), isLoading = model.isSubmitting, enabled = model.isComplete && !model.isSubmitting,
            ) { Task { model.submit(instrument, store) } }
        },
        secondary = {
            HLButton(HLControlWord.cancel.text, Modifier.testTag("life.auditC.cancel"), variant = HLButton.Variant.secondary, enabled = !model.isSubmitting) { model.cancel() }
        },
    )
}

@Composable
private fun Item(index: Int, item: AuditCInstrument.Item, locale: String, model: AuditCModel) = Column(verticalArrangement = Arrangement.spacedBy(HLSpace.xs)) {
    Text(
        AuditCForm.spoken("${index + 1}. ${item.stem}", language = locale), Modifier.fillMaxWidth().semantics { heading() }.testTag("life.auditC.item.$index"),
        Font.hlSubhead.weight(Font.Weight.semibold), HLText.primary,
    )
    for (option in item.options) {
        key(option.id) {
            // omitted: spoken for the answers: a row takes a plain text; the question before it already sets the language
            HLChoiceRow(
                option.label, modifier = Modifier.testTag("life.auditC.item.$index.option.${option.value}"), isSelected = model.answer(index) == option.value,
                enabled = !model.isSubmitting,
            ) { model.select(option.value, item = index) }
        }
    }
}
// inlined: itemView, optionRow, submitRow: the parts of the form
// inlined: easeInOut 0.2: LifeFold around the form
