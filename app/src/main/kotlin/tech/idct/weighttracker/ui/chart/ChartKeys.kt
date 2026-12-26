package tech.idct.weighttracker.ui.chart

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.layout.SubcomposeLayout
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import tech.idct.weighttracker.domain.ChartLayer
import tech.idct.weighttracker.domain.ChartRange
import tech.idct.weighttracker.domain.ChartScale
import tech.idct.weighttracker.domain.PlanMath
import tech.idct.weighttracker.domain.PlanStats
import tech.idct.weighttracker.domain.Units
import tech.idct.weighttracker.domain.WeightUnit
import tech.idct.weighttracker.ui.Format
import tech.idct.weighttracker.ui.components.WtChip
import tech.idct.weighttracker.ui.theme.WtTheme
import kotlin.math.abs
import kotlin.math.max

// What stands under the chart: the ranges, what the fingers do, and what each line is.

/**
 * What the fingers do on the chart, or how to take back what they have done. [zoom] is null
 * while the chart shows a range as it is.
 */
internal fun chartHint(zoom: Float?): String = when {
    zoom == null -> "drag to scrub · pinch to zoom"
    abs(zoom - 1f) < 0.05f -> "moved · two fingers pan · tap a range to reset"
    else -> "${ChartScale.label(zoom)}× · two fingers pan · tap a range to reset"
}

/** The hint at its longest. */
private val hints = listOf(null, 1f, 88.8f).map(::chartHint)

/** Without a plan there is no whole plan to show, and the chip is for all there is. */
private fun ChartRange.label(planned: Boolean) = if (this == ChartRange.PLAN && !planned) "All" else label
private fun ChartRange.spoken(planned: Boolean) = if (this == ChartRange.PLAN && !planned) "all weights" else spoken

@Composable
private fun RangeChips(shown: ChartRange, planned: Boolean, onRange: (ChartRange) -> Unit) {
    Row(horizontalArrangement = Arrangement.spacedBy(2.dp)) {
        ChartRange.entries.forEach { range ->
            WtChip(
                label = range.label(planned),
                selected = range == shown,
                onClick = { onRange(range) },
                // "7d" is read out as "seven d". The chip is a control, and a control should
                // say what it does.
                modifier = Modifier
                    .testTag("range-${range.name}")
                    .semantics { contentDescription = range.spoken(planned) },
            )
        }
    }
}

/**
 * The ranges, and the hint beside them where all of it fits into the height of the chips, else
 * under them. Room is kept for the longest of the hints, so a pinch moves nothing on the page.
 */
@Composable
internal fun RangesAndHint(shown: ChartRange, planned: Boolean, zoom: Float?, onRange: (ChartRange) -> Unit) {
    val measurer = rememberTextMeasurer()
    val style = TextStyle(fontSize = 10.5.sp, lineHeight = 13.sp)
    val hint = chartHint(zoom)
    SubcomposeLayout(Modifier.fillMaxWidth().padding(horizontal = 8.dp)) { constraints ->
        val width = constraints.maxWidth
        val chips = subcompose("ranges") { RangeChips(shown, planned, onRange) }.first()
            .measure(Constraints(maxWidth = width))
        fun tallest(room: Int) =
            hints.maxOf { measurer.measure(it, style, constraints = Constraints(maxWidth = room)).size.height }

        val room = width - chips.width - 8.dp.roundToPx()
        val beside = room > 0 && tallest(room) <= chips.height
        val text = subcompose("hint") {
            Text(
                text = hint,
                style = style,
                color = WtTheme.colors.muted,
                textAlign = if (beside) TextAlign.End else TextAlign.Start,
                modifier = Modifier.testTag("hint").semantics {
                    // The dots are separators to the eye and punctuation to a reader.
                    contentDescription = hint.replace(" · ", ", ").replace("×", " times zoom")
                },
            )
        }.first().measure(Constraints(maxWidth = if (beside) room else width))
        val height = if (beside) chips.height else chips.height + tallest(width) + 6.dp.roundToPx()
        layout(width, height) {
            chips.place(0, 0)
            if (beside) text.place(width - text.width, (max(chips.height, text.height) - text.height) / 2)
            else text.place(0, chips.height)
        }
    }
}

/**
 * What each mark on the chart is, for those that are on it. Amber means only one thing, so the
 * readings say it out loud. It wraps: all of it does not fit across a small phone.
 */
@Composable
internal fun ChartLegend(layers: Set<ChartLayer>, stats: PlanStats?, unit: WeightUnit) {
    val colors = WtTheme.colors
    val accent = WtTheme.accent
    FlowRow(
        modifier = Modifier.fillMaxWidth().padding(horizontal = 8.dp, vertical = 4.dp).testTag("legend"),
        horizontalArrangement = Arrangement.spacedBy(13.dp),
        verticalArrangement = Arrangement.spacedBy(3.dp),
    ) {
        LegendItem(Format.actualLine(stats)) { Box(Modifier.width(14.dp).height(2.dp).background(accent)) }
        if (ChartLayer.PLAN in layers) LegendItem("Plan") { LineSwatch(colors.muted, dash = 3f, gap = 3f) }
        if (ChartLayer.GOAL in layers) LegendItem("Goal") { LineSwatch(colors.muted, dash = 3f, gap = 3f) }
        if (ChartLayer.TREND in layers) LegendItem("Trend") { LineSwatch(colors.trend, dash = 1.5f, gap = 2.5f) }
        if (ChartLayer.TODAY in layers) LegendItem("Today") { Box(Modifier.width(2.dp).height(11.dp).background(accent)) }
        if (ChartLayer.BAND in layers) LegendItem("±${Units.format(PlanMath.TOLERANCE_KG, unit)} band") {
            Box(
                Modifier
                    .width(14.dp)
                    .height(7.dp)
                    .clip(RoundedCornerShape(2.dp))
                    .background(accent.copy(alpha = 0.22f))
            )
        }
    }
}

/** A dashed or dotted swatch, so Plan and Trend read as the lines they mark. */
@Composable
private fun LineSwatch(color: Color, dash: Float, gap: Float) {
    Canvas(Modifier.width(14.dp).height(2.dp)) {
        drawLine(
            color = color,
            start = Offset(0f, size.height / 2f),
            end = Offset(size.width, size.height / 2f),
            strokeWidth = 1.5.dp.toPx(),
            pathEffect = PathEffect.dashPathEffect(floatArrayOf(dash * density, gap * density)),
        )
    }
}

@Composable
private fun LegendItem(label: String, swatch: @Composable () -> Unit) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        swatch()
        Text(
            label,
            style = TextStyle(fontSize = 10.5.sp),
            color = WtTheme.colors.muted,
            modifier = Modifier.semantics {
                contentDescription = label.replace("±", "plus or minus ").replace(" · ", ", ")
            },
        )
    }
}
