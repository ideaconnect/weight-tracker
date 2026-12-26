package tech.idct.weighttracker.ui.chart

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.layout.layout
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.toSize
import tech.idct.weighttracker.domain.ChartFrame
import tech.idct.weighttracker.domain.ChartRange
import tech.idct.weighttracker.domain.PlanStats
import tech.idct.weighttracker.domain.WeightEntry
import tech.idct.weighttracker.domain.WeightUnit
import tech.idct.weighttracker.domain.Win
import tech.idct.weighttracker.ui.Format
import tech.idct.weighttracker.ui.theme.WtTheme
import java.time.LocalDate
import kotlin.math.min

/**
 * The chart is the top of the home screen and the reason the app exists (section 6): the
 * readings, and the plan they are measured against where there is one.
 *
 * What it shows is [ChartFrame]'s to say, where it stands [ChartPainter]'s, and what the
 * fingers do [chartGestures]'. Here is what is chosen, and what is remembered.
 */
@Composable
fun WeightChart(
    entries: List<WeightEntry>,
    /** Null while there are weights and no goal. */
    stats: PlanStats?,
    unit: WeightUnit,
    today: LocalDate,
    modifier: Modifier = Modifier,
) {
    val density = LocalDensity.current
    val window = LocalWindowInfo.current.containerSize
    val readableDays = readableDays(window.width / density.density)
    val frame = remember(stats, entries, today, readableDays) { ChartFrame(stats, entries, today, readableDays) }

    // The chip the reader tapped, or null for whichever range the chart opens on. It is kept
    // on a visit to another tab. A new plan is a new chart, so it does not outlive the plan it
    // was made on, and neither does a window that was pinched or panned to.
    var chosen by key(stats?.startDate, stats?.targetKg) { rememberSaveable { mutableStateOf<ChartRange?>(null) } }
    var moved by remember(stats?.plan, frame.startDate) { mutableStateOf<Win?>(null) }
    // The gestures outlive a change of plan, and `moved` does not.
    val moveTo by rememberUpdatedState<(Win) -> Unit> { moved = it }
    var scrubDay by remember { mutableStateOf<Float?>(null) }
    var size by remember { mutableStateOf(IntSize.Zero) }

    val range = chosen ?: frame.opening
    val rangeWin = remember(frame, range) { frame.window(range) }
    val win = moved?.let(frame::clamp) ?: rangeWin

    val measurer = rememberTextMeasurer()
    val inks = ChartInks(WtTheme.colors, WtTheme.accent)
    val painter = remember(frame, win, unit, inks, density) {
        ChartPainter(frame, win, stats, unit, inks, measurer, density)
    }
    val plot = if (size == IntSize.Zero) null else painter.plot(size.toSize())
    val chart = rememberUpdatedState(plot?.let { frame to it })
    val scrubbed = scrubDay?.let { frame.nearest(it, win) }
    val description = Format.chartDescription(
        stats = stats,
        unit = unit,
        from = frame.firstDate(win),
        to = frame.lastDate(win),
        today = today.takeIf { frame.today in win },
        goalInFrame = frame.weights(win).goal,
        weighedIn = frame.readings.any { (day, _) -> day in win },
    )

    Column(modifier = modifier) {
        Box {
            Canvas(
                Modifier
                    .chartSize(tallest = window.height * 3 / 5)
                    .onSizeChanged { size = it }
                    .testTag("chart")
                    .semantics { contentDescription = description }
                    .chartGestures(chart = { chart.value }, onScrub = { scrubDay = it }, onWindow = { moveTo(it) })
            ) {
                with(painter) { paint(scrubbed) }
            }
            if (scrubbed != null && plot != null) {
                val (day, entry) = scrubbed
                ScrubCard(
                    entry = entry,
                    against = Format.against(stats, entry, unit),
                    unit = unit,
                    reading = Offset(plot.x(day.toFloat()), plot.y(entry.kg)),
                    chart = size,
                )
            }
        }
        RangesAndHint(
            shown = range,
            planned = stats != null,
            zoom = if (moved == null) null else rangeWin.width / win.width,
            onRange = {
                chosen = it
                moved = null
            },
        )
        ChartLegend(frame.layers(win), stats, unit)
    }
}

/** The prototype's shape, and never so tall that the window cannot show all of it. */
private fun Modifier.chartSize(tallest: Int): Modifier = layout { chart, constraints ->
    val width = constraints.maxWidth
    val height = min((width * ChartDesign.HEIGHT / ChartDesign.WIDTH).toInt(), tallest)
    val placed = chart.measure(Constraints.fixed(width, height))
    layout(width, height) { placed.place(0, 0) }
}
