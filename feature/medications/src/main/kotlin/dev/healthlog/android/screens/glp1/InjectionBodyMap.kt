package dev.healthlog.android.screens.glp1

import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import dev.healthlog.android.designsystem.Button
import dev.healthlog.android.designsystem.HLChartLegend
import dev.healthlog.android.designsystem.HLColor
import dev.healthlog.android.designsystem.HLHitTarget
import dev.healthlog.android.designsystem.HLOpacity
import dev.healthlog.android.designsystem.HLSpace
import dev.healthlog.android.designsystem.HLSurface
import dev.healthlog.android.designsystem.HLText
import dev.healthlog.android.designsystem.R
import dev.healthlog.android.designsystem.localizedString
import dev.healthlog.android.designsystem.opacity
import dev.healthlog.android.models.InjectionSite
import dev.healthlog.android.models.serverCases

object InjectionBodyMap {
    /** Where a site lies on the picture, as shares of its width and height. The person is seen from the front, their left at the left. */
    val positions: Map<InjectionSite, Offset> = mapOf(
        InjectionSite.armLeft to Offset(0.262f, 0.360f),
        InjectionSite.armRight to Offset(0.738f, 0.360f),
        InjectionSite.abdomenLeftUpper to Offset(0.435f, 0.405f),
        InjectionSite.abdomenRightUpper to Offset(0.565f, 0.405f),
        InjectionSite.abdomenLeftLower to Offset(0.435f, 0.475f),
        InjectionSite.abdomenRightLower to Offset(0.565f, 0.475f),
        InjectionSite.thighLeft to Offset(0.405f, 0.608f),
        InjectionSite.thighRight to Offset(0.595f, 0.608f),
    )

    /** The offered ones that have a place on the picture. */
    fun markedSites(available: List<InjectionSite>): List<InjectionSite> = InjectionSite.serverCases.filter { it in available && it in positions }

    internal val bodyHeight = 340.dp
    internal val bodyWidth = bodyHeight * (153f / 300f)
    internal val dotSize = 18.dp
}

/** The body with the sites a medication may go into: the last one, the one that follows in the rotation, and the one picked. */
@Composable
fun InjectionBodyMap(
    available: List<InjectionSite>,
    lastUsed: InjectionSite?,
    suggested: InjectionSite?,
    selected: InjectionSite?,
    onSelect: (InjectionSite) -> Unit,
) = Column(Modifier.fillMaxWidth(), Arrangement.spacedBy(HLSpace.sm), Alignment.CenterHorizontally) {
    val spoken = localizedString("Body overview")
    // The picture shows a body, not a text: it does not turn around with the direction of the language.
    CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
        Box(Modifier.size(InjectionBodyMap.bodyWidth, InjectionBodyMap.bodyHeight).semantics { contentDescription = spoken }) {
            Image(
                painterResource(R.drawable.injection_body), null, Modifier.fillMaxSize(), contentScale = ContentScale.Fit, colorFilter = ColorFilter.tint(HLText.tertiary),
            )
            for (site in InjectionBodyMap.markedSites(available)) {
                val point = InjectionBodyMap.positions.getValue(site)
                val half = HLHitTarget.minimum / 2
                Dot(
                    site, selected == site, suggested == site, lastUsed == site,
                    Modifier.offset(InjectionBodyMap.bodyWidth * point.x - half, InjectionBodyMap.bodyHeight * point.y - half),
                ) { onSelect(site) }
            }
        }
    }
    HLChartLegend(
        listOf(
            HLChartLegend.Item(
                HLChartLegend.Mark.Custom {
                    val ring = HLText.secondary
                    Spacer(Modifier.fillMaxSize().drawBehind { ring(ring, dashed = true) })
                },
                localizedString("med.injection.legend.recommended"),
            ),
            HLChartLegend.Item(
                HLChartLegend.Mark.Custom {
                    val warn = HLColor.statusWarn
                    Spacer(
                        Modifier.fillMaxSize().drawBehind {
                            drawCircle(warn.opacity(HLOpacity.surfaceTintWeak))
                            ring(warn)
                        },
                    )
                },
                localizedString("med.injection.legend.last_used"),
            ),
        ),
    )
}

@Composable
private fun Dot(site: InjectionSite, isSelected: Boolean, isSuggested: Boolean, isLast: Boolean, modifier: Modifier, onSelect: () -> Unit) {
    val hint = localizedString(
        when {
            isSuggested -> "Empfohlene Stelle laut Rotationsplan"
            isLast -> "Last used site"
            else -> "Double-tap to select"
        },
    )
    val name = site.localizedLabel
    Button(
        onSelect,
        modifier.size(HLHitTarget.minimum).testTag("glp1.site.${site.rawValue}").semantics {
            contentDescription = if (isSuggested || isLast) "$name, $hint" else name
            this.selected = isSelected
        },
    ) {
        val fill = when {
            isSelected -> HLText.primary
            isSuggested -> HLSurface.tertiary
            isLast -> HLColor.statusWarn.opacity(HLOpacity.surfaceTintWeak)
            else -> HLSurface.secondary
        }
        val stroke = if (isLast) HLColor.statusWarn else HLText.tertiary
        val dashed = HLText.secondary
        Box(Modifier.fillMaxSize(), Alignment.Center) {
            if (isSuggested && !isSelected) Spacer(Modifier.size(InjectionBodyMap.dotSize + 12.dp).drawBehind { ring(dashed, dashed = true) })
            Spacer(
                Modifier.size(InjectionBodyMap.dotSize).drawBehind {
                    drawCircle(fill)
                    if (!isSelected) ring(stroke)
                },
            )
        }
    }
}

/** `Circle().strokeBorder(lineWidth: 1.5)` */
private fun DrawScope.ring(color: Color, dashed: Boolean = false) {
    val width = 1.5.dp.toPx()
    val dash = if (dashed) PathEffect.dashPathEffect(floatArrayOf(3.dp.toPx(), 3.dp.toPx())) else null
    drawCircle(color, size.minDimension / 2 - width / 2, style = Stroke(width, pathEffect = dash))
}

// inlined: bodyGraphic, legend, fill, stroke, strokeWidth, hint: stand where they are used
