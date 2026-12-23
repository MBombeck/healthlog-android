package dev.healthlog.android.designsystem

import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import dev.healthlog.android.util.RawRepresentable

/** A settings row: symbol chip, title, one line under it, one accessory at the right. The caller brings the tap. */
@Composable
fun HLSettingsRow(
    icon: String,
    title: String,
    modifier: Modifier = Modifier,
    iconTint: Color = HLAccent.userBrandTint,
    subtitle: String? = null,
    trailing: (@Composable () -> Unit)? = null,
) = HLRowLayout(
    title = title,
    modifier = modifier,
    subtitle = subtitle,
    leading = { HLSettingsIconChip(icon, iconTint) },
    trailing = trailing,
)

/** The trailing part of a row that shows one value: "Height, 175 cm". */
@Composable
fun HLSettingsRowValueText(value: String, modifier: Modifier = Modifier) =
    Text(value, modifier, HLRowValue.Emphasis.setting.font, HLRowValue.Emphasis.setting.tint, lineLimit = 1)

object HLSettingsActionRow {
    enum class Role { standard, destructive }

    /** The promise of the row, and with it its accessory: a caller cannot choose a sign that says something else. */
    enum class Presents(override val rawValue: String) : RawRepresentable {
        // omitted: Push: a push is one of these cases here, its action adds the route
        /** Opens a page: chevron. */
        push("push"),

        /** Opens a sheet for editing: chevron. */
        sheet("sheet"),

        /** Creates something in a sheet: the plus in front, nothing at the right. */
        create("create"),

        /** The share sheet. */
        share("share"),

        /** Leaves the app. */
        `external`("external"),

        /** Acts at once or asks first. No sign, because the row leads nowhere. */
        confirm("confirm"),
    }

    /** The sign in front of a row that creates something. */
    const val createSymbol = "plus"

    fun indicator(presents: Presents): HLRowIndicator = when (presents) {
        Presents.push, Presents.sheet -> HLRowIndicator.Disclosure
        Presents.share -> HLRowIndicator.Symbol("square.and.arrow.up")
        Presents.external -> HLRowIndicator.Symbol(HLRowIndicator.externalSymbol)
        Presents.create, Presents.confirm -> HLRowIndicator.Hidden
    }

    /** The sign at the right where it is no chevron. */
    fun trailingSymbol(presents: Presents): String? = (indicator(presents) as? HLRowIndicator.Symbol)?.name

    fun leadingSymbol(icon: String?, presents: Presents): String? = icon ?: if (presents == Presents.create) createSymbol else null

    // omitted: isLink: Android's screen reader has no word for a control that is a link; the external sign stays
}

/** The tappable row of a card: the row draws its accessory from what it [presents]. */
@Composable
fun HLSettingsActionRow(
    title: String,
    presents: HLSettingsActionRow.Presents,
    modifier: Modifier = Modifier,
    icon: String? = null,
    subtitle: String? = null,
    role: HLSettingsActionRow.Role = HLSettingsActionRow.Role.standard,
    labelTintOverride: Color? = null,
    enabled: Boolean = true,
    trailing: (@Composable () -> Unit)? = null,
    action: () -> Unit,
) {
    val destructive = role == HLSettingsActionRow.Role.destructive
    val symbol = HLSettingsActionRow.leadingSymbol(icon, presents)
    Button(action, modifier, enabled) {
        HLRowLayout(
            title = title,
            subtitle = subtitle,
            indicator = HLSettingsActionRow.indicator(presents),
            configuration = HLRowConfiguration.action(
                titleTint = labelTintOverride ?: if (destructive) HLColor.statusBad else HLText.primary,
                indicatorTint = labelTintOverride ?: HLText.tertiary,
            ),
            leading = if (symbol == null) null else { { HLSettingsIconChip(symbol, if (destructive) HLColor.statusBad else HLAccent.userBrandTint) } },
            trailing = trailing,
        )
    }
}
