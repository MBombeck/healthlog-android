package dev.healthlog.android.screens.personalrecords

import android.graphics.Bitmap
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.graphics.rememberGraphicsLayer
import androidx.compose.ui.layout.layout
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import dev.healthlog.android.designsystem.Font
import dev.healthlog.android.designsystem.HLColor
import dev.healthlog.android.designsystem.HLDateFormat
import dev.healthlog.android.designsystem.HLSpace
import dev.healthlog.android.designsystem.HLText
import dev.healthlog.android.designsystem.HLTextRoleSpec.Design
import dev.healthlog.android.designsystem.Image
import dev.healthlog.android.designsystem.RoundedRectangle
import dev.healthlog.android.designsystem.ShareLink
import dev.healthlog.android.designsystem.Text
import dev.healthlog.android.designsystem.localizedString
import dev.healthlog.android.designsystem.opacity
import dev.healthlog.android.designsystem.primaryOnExport
import dev.healthlog.android.models.PersonalRecord
import dev.healthlog.android.models.UnitPreferences
import dev.healthlog.android.models.displayValue
import dev.healthlog.android.services.ReportFiles
import dev.healthlog.android.util.rounded
import java.io.ByteArrayOutputStream
import java.io.File
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

object RecordShareImage {
    /** The edge of the square, in pixels of the picture. */
    const val side = 1080

    /** The picture as a file other apps may be handed. */
    internal suspend fun write(image: Bitmap, directory: File = ReportFiles.directory): File {
        val png = withContext(Dispatchers.Default) { ByteArrayOutputStream().also { image.compress(Bitmap.CompressFormat.PNG, 100, it) }.toByteArray() }
        return ReportFiles.write(png, "record.png", directory)
    }
}

/** Draws the picture of [record] out of sight and hands it to the share sheet of the system. */
@Composable
internal fun RecordShareSheet(record: PersonalRecord, units: UnitPreferences, onComplete: () -> Unit) {
    val context = LocalContext.current
    RecordPicture(record, units) { picture ->
        ShareLink.file(context, RecordShareImage.write(picture))
        onComplete()
    }
}

/** Takes no room on the page, and hands the picture on once it is drawn. */
@Composable
internal fun RecordPicture(record: PersonalRecord, units: UnitPreferences, use: suspend (Bitmap) -> Unit) {
    val layer = rememberGraphicsLayer()
    // An empty layer has no picture to give, so it waits for the drawing and not for a number of frames.
    val drawn = remember(record) { CompletableDeferred<Unit>() }
    LaunchedEffect(record) {
        drawn.await()
        use(layer.toImageBitmap().asAndroidBitmap())
    }
    val side = IntSize(RecordShareImage.side, RecordShareImage.side)
    Box(
        Modifier
            .clearAndSetSemantics {}
            .layout { measurable, _ ->
                val picture = measurable.measure(Constraints.fixed(side.width, side.height))
                layout(0, 0) { picture.place(0, 0) }
            }
            .drawWithContent {
                layer.record(size = side) { this@drawWithContent.drawContent() }
                drawn.complete(Unit)
            },
    ) { RecordShareSurface(record, units) }
}

/** A square with fixed sizes: a picture has no text size of its own. */
@Composable
internal fun RecordShareSurface(record: PersonalRecord, units: UnitPreferences) = CompositionLocalProvider(LocalDensity provides Density(1f, 1f)) {
    val tint = HLText.primaryOnExport
    val ink = HLColor.recordHeroInk
    val scrim = HLColor.recordHeroScrim
    val faded = ink.opacity(0.85)
    Column(
        Modifier
            .size(RecordShareImage.side.dp)
            .clip(RoundedRectangle(48.dp))
            .drawBehind { drawRect(HeroRecordCard.gradient(tint, 0.4f, scrim.copy(alpha = 0.92f), size)) }
            .padding(64.dp),
        Arrangement.spacedBy(24.dp),
    ) {
        Row(horizontalArrangement = Arrangement.spacedBy(HLSpace.sm), verticalAlignment = Alignment.CenterVertically) {
            Image("rosette", font = Font.system(42.dp, Font.Weight.semibold), foregroundStyle = ink)
            Text("HealthLog", font = Font.system(28.dp, Font.Weight.semibold, Font.Design.rounded), foregroundStyle = faded)
        }
        Spacer(Modifier.weight(1f))
        Text(record.slotLabel.uppercase(), font = Font.system(24.dp, Font.Weight.semibold, Font.Design.rounded), foregroundStyle = faded)
        Text(
            HeroRecordCard.number(record.base.displayValue(units)), font = Font.system(140.dp, Font.Weight.bold, Font.Design.rounded).monospacedDigit(), foregroundStyle = ink,
            lineLimit = 1, minimumScaleFactor = 0.5f,
        )
        Text(record.base.displayUnit(units), font = Font.system(32.dp, Font.Weight.semibold, Font.Design.rounded), foregroundStyle = faded)
        Spacer(Modifier.weight(1f))
        Text(
            localizedString("Personal record · %@", HLDateFormat.date(record.base.achievedAt, style = HLDateFormat.Style.long)),
            font = Font.system(22.dp, Font.Weight.medium), foregroundStyle = faded,
        )
    }
}

// inlined: Surface, render: RecordShareSurface and RecordShareSheet, a page has to draw it
// omitted: completionHandler, makeUIViewController, updateUIViewController, image, renderer: the share sheet of the system does not say when it closes
// inlined: tint, metricLabel, formattedValue, dateLabel: in the picture
