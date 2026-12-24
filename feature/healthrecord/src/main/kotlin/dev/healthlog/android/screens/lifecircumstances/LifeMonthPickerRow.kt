package dev.healthlog.android.screens.lifecircumstances

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.EaseInOut
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.onClick
import dev.healthlog.android.designsystem.HLAccent
import dev.healthlog.android.designsystem.HLDateFormat
import dev.healthlog.android.designsystem.HLLinkButton
import dev.healthlog.android.designsystem.HLRowButton
import dev.healthlog.android.designsystem.HLRowValue
import dev.healthlog.android.designsystem.HLText
import dev.healthlog.android.designsystem.MonthWheels
import dev.healthlog.android.designsystem.Text
import dev.healthlog.android.designsystem.hlAnimation
import dev.healthlog.android.designsystem.localizedString
import dev.healthlog.android.designsystem.monthYear
import dev.healthlog.android.models.lifecircumstances.LifeTobaccoDetail
import dev.healthlog.android.models.lifecircumstances.LifeYearMonth
import java.time.YearMonth

object LifeMonthPickerRow {
    val thisMonth: LifeYearMonth get() = LifeYearMonth.of()

    /** Nobody stopped in a month that is still to come. */
    fun clamped(year: Int, month: Int, now: LifeYearMonth = thisMonth): LifeYearMonth? = LifeYearMonth.of(year, month)?.let { minOf(it, now) }
}

/** When someone stopped, as a month: the row unfolds into wheels. */
@Composable
internal fun LifeMonthPickerRow(
    label: String,
    value: LifeYearMonth?,
    onChange: (LifeYearMonth?) -> Unit,
    identifier: String,
    earliestYear: Int = LifeTobaccoDetail.earliestStartYear,
) = Column(Modifier.fillMaxWidth()) {
    var isExpanded by rememberSaveable { mutableStateOf(false) }
    val display = value?.let { HLDateFormat.monthYear(it.date()) } ?: localizedString("life.noAnswer")
    val hint = localizedString("life.quitMonth.hint")
    val toggle = {
        if (!isExpanded && value == null) onChange(LifeMonthPickerRow.thisMonth)
        isExpanded = !isExpanded
    }
    HLRowButton(
        toggle,
        Modifier.testTag(identifier).clearAndSetSemantics {
            contentDescription = "$label, $display"
            onClick(label = hint) {
                toggle()
                true
            }
        },
    ) {
        LifeAdaptiveRow(label) {
            Text(display, font = HLRowValue.Emphasis.setting.font, foregroundStyle = if (isExpanded) HLAccent.userBrandTint else HLText.secondary)
        }
    }
    LifeFold(isExpanded) {
        val now = LifeMonthPickerRow.thisMonth
        val shown = value ?: now
        MonthWheels(
            YearMonth.of(shown.year, shown.month), YearMonth.of(earliestYear, 1), YearMonth.of(now.year, now.month), LocalConfiguration.current.locales[0],
        ) { onChange(LifeMonthPickerRow.clamped(year = it.year, month = it.monthValue)) }
        HLLinkButton(localizedString("life.noAnswer"), Modifier.testTag("$identifier.clear")) {
            onChange(null)
            isExpanded = false
        }
    }
}

/** `withHLAnimation(.easeInOut(duration: 0.2))` around something that unfolds. */
@Composable
internal fun LifeFold(isOpen: Boolean, content: @Composable ColumnScope.() -> Unit) = AnimatedVisibility(
    isOpen,
    enter = fadeIn(hlAnimation(tween(200, easing = EaseInOut))) + expandVertically(hlAnimation(tween(200, easing = EaseInOut))),
    exit = fadeOut(hlAnimation(tween(200, easing = EaseInOut))) + shrinkVertically(hlAnimation(tween(200, easing = EaseInOut))),
) { Column(Modifier.fillMaxWidth(), content = content) }
// inlined: wheels, monthBinding, yearBinding, monthName: MonthWheels
// inlined: size 160, life_month, life_year: the wheels of the calendar, which are as high as they need and say what stands on them
