package tech.idct.weighttracker.ui.chart

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.layout
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import tech.idct.weighttracker.domain.Units
import tech.idct.weighttracker.domain.WeightEntry
import tech.idct.weighttracker.domain.WeightUnit
import tech.idct.weighttracker.ui.Against
import tech.idct.weighttracker.ui.Format
import tech.idct.weighttracker.ui.theme.RobotoMono
import tech.idct.weighttracker.ui.theme.WtTheme
import tech.idct.weighttracker.ui.theme.of
import kotlin.math.max
import kotlin.math.roundToInt

/** The day under the finger: its date, its weight, and how it stood. */
@Composable
internal fun ScrubCard(
    entry: WeightEntry,
    against: Against?,
    unit: WeightUnit,
    /** The reading's own place in the chart. */
    reading: Offset,
    chart: IntSize,
) {
    val colors = WtTheme.colors
    val date = entry.date.format(Format.isoDate)
    val weight = Units.formatWithUnit(entry.kg, unit)
    Column(
        modifier = Modifier
            .layout { card, limits ->
                val placed = card.measure(limits.copy(minWidth = 0, minHeight = 0, maxWidth = chart.width))
                layout(0, 0) {
                    placed.place(cardPlace(reading, IntSize(placed.width, placed.height), chart, gap = 8.dp.roundToPx()))
                }
            }
            .testTag("scrub")
            .semantics(mergeDescendants = true) {
                contentDescription = listOfNotNull(date, weight, against?.spoken).joinToString(", ")
            }
            .clip(RoundedCornerShape(9.dp))
            .background(colors.surfaceAlt)
            .padding(horizontal = 10.dp, vertical = 7.dp),
        verticalArrangement = Arrangement.spacedBy(2.dp),
    ) {
        Line(date, 9.5.sp, colors.muted, TextStyle(fontFamily = RobotoMono))
        Line(weight, 14.sp, colors.onSurface, TextStyle(fontWeight = FontWeight.Medium))
        // On a line of its own: beside the weight it was the first to be cut at larger text.
        against?.let {
            Line(it.text, 10.sp, colors.of(it.tone), TextStyle(fontFamily = RobotoMono, fontWeight = FontWeight.Medium))
        }
    }
}

@Composable
private fun Line(text: String, size: TextUnit, color: Color, style: TextStyle) =
    Text(text, style = style, fontSize = size, color = color, maxLines = 1, softWrap = false)

/**
 * The upper left corner of a [card] about [reading]: beside it, right or else left, and above
 * the finger. Where it is too wide for either side it stands over the reading or under it, and
 * nowhere does it leave the [chart].
 */
internal fun cardPlace(reading: Offset, card: IntSize, chart: IntSize, gap: Int): IntOffset {
    val (x, y) = reading.x.roundToInt() to reading.y.roundToInt()
    val beside = listOf(x + gap, x - gap - card.width).firstOrNull { it >= 0 && it + card.width <= chart.width }
    val above = y - gap - card.height
    return IntOffset(
        x = beside ?: (x - card.width / 2).coerceIn(0, max(0, chart.width - card.width)),
        y = if (beside != null || above >= 0) max(0, above) else (y + gap).coerceIn(0, max(0, chart.height - card.height)),
    )
}
