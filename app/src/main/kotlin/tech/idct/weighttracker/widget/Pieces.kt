package tech.idct.weighttracker.widget

import android.content.Context
import android.graphics.Bitmap
import android.os.Build
import androidx.compose.runtime.Composable
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.glance.ColorFilter
import androidx.glance.GlanceModifier
import androidx.glance.Image
import androidx.glance.ImageProvider
import androidx.glance.LocalContext
import androidx.glance.LocalSize
import androidx.glance.appwidget.AndroidRemoteViews
import androidx.glance.appwidget.cornerRadius
import androidx.glance.background
import androidx.glance.layout.ContentScale
import androidx.glance.layout.RowScope
import androidx.glance.layout.Spacer
import androidx.glance.layout.fillMaxWidth
import androidx.glance.layout.height
import androidx.glance.layout.width
import androidx.glance.semantics.contentDescription
import androidx.glance.semantics.semantics
import androidx.glance.text.FontWeight
import androidx.glance.text.Text
import androidx.glance.text.TextAlign
import androidx.glance.text.TextStyle
import androidx.glance.unit.ColorProvider
import tech.idct.weighttracker.R
import tech.idct.weighttracker.domain.ChartFrame
import tech.idct.weighttracker.domain.PlanStats
import tech.idct.weighttracker.domain.Units
import tech.idct.weighttracker.domain.WeightUnit
import tech.idct.weighttracker.ui.Format
import tech.idct.weighttracker.ui.chart.readableDays

/** What the six widgets are put together from. */

@Composable
internal fun cell(designWidthDp: Float, designHeightDp: Float, maxScale: Float = 2.2f): Cell {
    val size = LocalSize.current
    return Cell(
        size.width.value, size.height.value, designWidthDp, designHeightDp,
        PhoneType(LocalContext.current), maxScale,
    )
}

@Composable
internal fun pixelsPerDp(): Float = LocalContext.current.resources.displayMetrics.density

/** [part] as [line] has it: its text, its size, or nothing where the line gave it up. */
@Composable
internal fun Figure(
    line: Line,
    part: Part,
    colour: ColorProvider,
    modifier: GlanceModifier = GlanceModifier,
    align: TextAlign? = null,
    /** What it means, where it is written too tight to be read out. */
    spoken: String? = null,
) {
    val text = line.text(part) ?: return
    Text(
        text,
        style = TextStyle(
            color = colour,
            fontSize = line.sp(part).sp,
            fontWeight = if (part.medium) FontWeight.Medium else null,
            textAlign = align,
        ),
        maxLines = 1,
        modifier = if (spoken == null) modifier else modifier.semantics { contentDescription = spoken },
    )
}

/** The space in front of [part], if it is there: as wide as it was counted. */
@Composable
internal fun Gap(line: Line, part: Part) {
    if (part in line) Spacer(GlanceModifier.width(part.gap.dp))
}

/** And one that takes whatever the row has left. */
@Composable
internal fun RowScope.Push(line: Line, part: Part) {
    if (part in line) Spacer(GlanceModifier.defaultWeight())
}

/** A painted picture, in the colours [look] is sent in. */
@Composable
internal fun Picture(
    look: WidgetLook,
    description: String?,
    modifier: GlanceModifier,
    /** Stretched to its box, rather than whole and centred in it. */
    stretched: Boolean = false,
    paint: (WidgetPalette) -> Bitmap,
) {
    val night = look.night
    if (night != null && Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
        val layout = if (stretched) R.layout.widget_picture_fill else R.layout.widget_picture_fit
        AndroidRemoteViews(
            dayAndNightPicture(LocalContext.current, layout, paint(look.palette), paint(night), description),
            modifier,
        )
    } else {
        Image(
            provider = ImageProvider(paint(look.palette)),
            contentDescription = description,
            modifier = modifier,
            contentScale = if (stretched) ContentScale.FillBounds else ContentScale.Fit,
        )
    }
}

/**
 * The progress bar, as a picture. It is a bitmap rather than a box inside a box
 * because Glance has no fractional width, and the dp arithmetic that stood in for one
 * was measured against a cell width the launcher may have understated.
 */
@Composable
internal fun ProgressTrack(progress: Float, look: WidgetLook, widthDp: Float, heightDp: Float) {
    val render = Render(widthDp, heightDp.coerceAtLeast(3f), pixelsPerDp())
    Picture(
        look, description = null, stretched = true,
        modifier = GlanceModifier.fillMaxWidth().height(heightDp.dp),
    ) { WidgetPainter.track(render.width, render.height, progress, it) }
}

/**
 * A rounded surface. Before Android 12 a view in a launcher has no corners of its own, so
 * there it is a [shape] with the corners drawn in, tinted.
 */
internal fun GlanceModifier.card(
    colour: ColorProvider,
    radiusDp: Float,
    shape: Int,
    sdk: Int = Build.VERSION.SDK_INT,
): GlanceModifier =
    if (sdk >= Build.VERSION_CODES.S) background(colour).cornerRadius(radiusDp.dp)
    else background(ImageProvider(shape), ContentScale.FillBounds, ColorFilter.tint(colour))

/**
 * The percentage and the verdict together, for whichever element on a widget is
 * carrying the status colour: on a launcher that colour is the whole message and
 * a screen reader receives none of it. The energy figure follows where the widget had no
 * room to print it.
 */
internal fun spokenStatus(stats: PlanStats, data: WidgetData, energyShown: Boolean) = listOfNotNull(
    Format.spokenProgress(stats),
    Format.planVerdict(stats, data.unit),
    if (energyShown) null else Format.spokenKcal(stats),
).joinToString(", ")

/** What a widget had no room to print, said with the weight that is always there. */
internal fun spokenWeight(kg: Float, unit: WeightUnit, unprinted: List<String>): String? =
    if (unprinted.isEmpty()) null
    else (listOf(Units.formatWithUnit(kg, unit)) + unprinted).joinToString(", ")

/**
 * The days a widget's chart is about. It is given the width of the phone and not of the cell,
 * as the home chart is, so both open on the same days.
 */
internal fun chartFrame(context: Context, stats: PlanStats, data: WidgetData): ChartFrame = ChartFrame(
    stats, data.entries, data.today,
    readableDays(context.resources.configuration.smallestScreenWidthDp.toFloat()),
)

/** The chart's own summary, of the window that the painter draws. */
internal fun spokenChart(frame: ChartFrame, stats: PlanStats, data: WidgetData): String {
    val win = frame.sparkline
    return Format.chartDescription(
        stats = stats,
        unit = data.unit,
        from = frame.firstDate(win),
        to = frame.lastDate(win),
        today = data.today.takeIf { frame.today in win },
        goalInFrame = frame.weights(win).goal,
    )
}

/** Muted for a figure, amber for the words that replace it. */
internal fun WidgetLook.kcalColour(stats: PlanStats): ColorProvider =
    colour { if (stats.kcalOutOfReach) behindColor else muted }
