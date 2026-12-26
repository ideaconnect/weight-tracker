package tech.idct.weighttracker.widget

import android.content.Context
import android.content.Intent
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.unit.dp
import androidx.glance.GlanceId
import androidx.glance.GlanceModifier
import androidx.glance.GlanceTheme
import androidx.glance.LocalContext
import androidx.glance.LocalSize
import androidx.glance.action.clickable
import androidx.glance.appwidget.GlanceAppWidget
import androidx.glance.appwidget.GlanceAppWidgetReceiver
import androidx.glance.appwidget.SizeMode
import androidx.glance.appwidget.action.actionStartActivity
import androidx.glance.appwidget.provideContent
import androidx.glance.background
import androidx.glance.layout.Alignment
import androidx.glance.layout.Box
import androidx.glance.layout.Column
import androidx.glance.layout.Row
import androidx.glance.layout.Spacer
import androidx.glance.layout.fillMaxHeight
import androidx.glance.layout.fillMaxSize
import androidx.glance.layout.fillMaxWidth
import androidx.glance.layout.height
import androidx.glance.layout.padding
import androidx.glance.layout.size
import androidx.glance.layout.width
import androidx.glance.text.TextAlign
import kotlinx.coroutines.flow.flowOf
import tech.idct.weighttracker.MainActivity
import tech.idct.weighttracker.R
import tech.idct.weighttracker.domain.Units
import tech.idct.weighttracker.ui.Format
import tech.idct.weighttracker.ui.Tile

/** What a chart needs to be a chart: room for its dates and three weights above them. */
internal const val MIN_CHART_DP = 60f

/** Where a tap on the launcher leads: the app, or the paywall from a locked widget. */
internal fun launchIntent(context: Context, locked: Boolean): Intent =
    Intent(context, MainActivity::class.java).apply {
        action = Intent.ACTION_VIEW
        flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP
        putExtra(MainActivity.EXTRA_ROUTE, if (locked) MainActivity.ROUTE_PAYWALL else MainActivity.ROUTE_HOME)
    }

/**
 * The widget sizes of section 8. All sit behind the one-time purchase; a
 * widget placed while locked renders a small locked state with a tap-to-unlock
 * action rather than stale data.
 */
abstract class BaseWeightWidget(
    /** What to draw in the gallery. A widget on a launcher has none and reads the database. */
    private val shown: WidgetData?,
) : GlanceAppWidget() {

    /**
     * Exact, and not Responsive, though Responsive is the obvious answer to the
     * launcher in [Cell]'s note: it ships a layout per declared rung and lets the host
     * pick by the bounds it measured itself, so a launcher that lies about the cell
     * cannot mislead it. It was tried, and it made every device worse.
     *
     * The host picks the largest declared rung that fits inside the real cell, and a
     * rung is never the cell: a 4x2 at 386x213 dp composes for the 330x160 rung, so
     * the chart is drawn for a box two thirds the height of the one it is put in and
     * the ImageView stretches the difference. Stretched gridlines are nothing, but
     * stretched figures are the axis labels reading as though they were squeezed. That
     * was on every device, in exchange for a launcher-specific fault on one.
     *
     * Exact reports the true cell wherever the launcher is honest — which is the case
     * that has to be right — so the pictures are drawn at exactly the size they are
     * put in, and nothing is scaled at all. Where the launcher is not honest, the
     * report is a floor: [Cell.scale] never reads it downwards, the layout still fills
     * the real cell because it fills with weights, and only the pictures inside it are
     * scaled up by however much the launcher understated.
     */
    override val sizeMode: SizeMode = SizeMode.Exact

    /** The widget of a plan with a line, a ring or a bar to draw. */
    @Composable
    internal abstract fun Content(data: WidgetData, look: WidgetLook)

    /**
     * What a widget of this size shows instead of its picture.
     *
     * The design box is the widget's own, not a shared one. A single box was tried
     * and it typeset a 4x2 as though it were a doubled 2x1: the scale came out at
     * 2.05, the note at 24 sp effective, and "Unlock for the chart" no longer fitted
     * across a cell with room to spare for it. Type follows the cell through the
     * same arithmetic as the unlocked layout or it does not follow it at all.
     */
    internal abstract val brief: BriefDesign

    override suspend fun provideGlance(context: Context, id: GlanceId) {
        val initial = shown ?: WidgetData.load(context)
        val updates = if (shown == null) WidgetData.flow(context) else flowOf(shown)
        provideContent {
            // Collected inside the composition on purpose: Glance recomposes a live
            // session instead of calling provideGlance again, so anything captured
            // outside would go stale until the session expired.
            val data by updates.collectAsState(initial = initial)
            GlanceTheme { Card(data) }
        }
    }

    @Composable
    private fun Card(data: WidgetData) {
        val look = WidgetLook.of(data)
        val size = LocalSize.current
        Box(
            modifier = GlanceModifier
                .fillMaxSize()
                .card(
                    look.colour { background },
                    corner(size.width.value, size.height.value),
                    R.drawable.widget_card,
                )
                .clickable(actionStartActivity(launchIntent(LocalContext.current, locked = !data.unlocked)))
                .padding(horizontal = padH(size.width.value).dp, vertical = padV(size.height.value).dp),
            contentAlignment = Alignment.Center,
        ) {
            when {
                !data.unlocked -> LockedState(data, look, brief)
                !data.hasPlan -> NoPlanState(data, look, brief)
                data.overWithoutGoal -> OverState(data, look, brief)
                else -> Content(data, look)
            }
        }
    }
}

// ---- 2x2 progress ring -----------------------------------------------------

/**
 * The 2x2's ring and the lines under it.
 *
 * The percentage is the widget, and it is as large as its ring. What the lines take in height
 * the ring loses, so a line that would leave the percentage smaller than itself is not there.
 */
internal class RingLayout private constructor(private val c: Cell, val under: List<Part>) {

    private val lines = under.map { c.type.fit(listOf(it), c.lineWidth) }

    val gap = if (under.isEmpty()) 0f else c.space(6f)

    /**
     * One size for both lines: the one the longer of them fits the width at, and a little less
     * where that keeps them under the percentage.
     */
    private val k = (lines.minOfOrNull { it.k } ?: 1f).let { own ->
        generateSequence(own) { it - 0.01f }
            .takeWhile { it >= own * Keep.IF_ROOM.floor }
            .firstOrNull(::underPercent) ?: own
    }

    val ring = ring(k)

    /** The height of the percentage's type, in dp. */
    val percentDp = percentDp(k)

    private val fits = lines.zip(under).all { (line, part) -> part in line && line(part).legible } && underPercent(k)

    private fun ring(k: Float) =
        minOf(c.width, c.height - gap - under.sumOf { c.lineH(it.sp * k).toDouble() }.toFloat()).coerceAtLeast(16f)

    private fun percentDp(k: Float) = ring(k) * WidgetPainter.percentShare(c.type.scale)

    private fun underPercent(k: Float) = under.all { percentDp(k) >= c.type.size(it.sp * k) }

    fun line(part: Part) = Line(k, mapOf(part to part.texts.first()), c.type)

    companion object {
        fun of(c: Cell, left: Part, energy: Part?): RingLayout =
            listOf(listOfNotNull(left, energy), listOf(left), emptyList())
                .map { RingLayout(c, it) }
                .first { it.fits }

        fun left(c: Cell, text: String) = Part(text, c.text(12f), Keep.IF_LEGIBLE)
        fun energy(c: Cell, text: String) = Part(text, c.text(10.5f), Keep.IF_LEGIBLE)
    }
}

class RingWidget(shown: WidgetData? = null) : BaseWeightWidget(shown) {

    override val brief = BriefDesign("the ring", 96f, 104f, weightSp = 18f, noteSp = 12f)

    @Composable
    override fun Content(data: WidgetData, look: WidgetLook) {
        val stats = data.stats!!
        val c = cell(designWidthDp = 96f, designHeightDp = 104f)
        val left = RingLayout.left(c, Format.remaining(stats, data.unit))
        val energy = Format.kcalCompact(stats)?.let { RingLayout.energy(c, it) }
        val layout = RingLayout.of(c, left, energy)
        val render = Render(layout.ring, layout.ring, pixelsPerDp())

        Column(
            modifier = GlanceModifier.fillMaxSize(),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            // The ring takes what the lines leave as a weight, so a cell larger than the one
            // reported gives it the difference instead of leaving a hole.
            Picture(
                look,
                // Not decorative. This ring's percentage is painted into the
                // bitmap and appears nowhere else on the widget, so a null
                // description left the whole 2x2 saying only how much was left.
                description = listOfNotNull(
                    spokenStatus(stats, data, energyShown = energy in layout.under),
                    Format.remaining(stats, data.unit).takeIf { left !in layout.under },
                ).joinToString(", "),
                modifier = GlanceModifier.fillMaxWidth().defaultWeight(),
            ) { palette ->
                WidgetPainter.ring(
                    sizePx = render.width,
                    progress = stats.progress,
                    palette = palette,
                    label = Format.percent(stats),
                    caption = "of plan",
                    density = render.scale,
                    fontScale = c.type.scale,
                )
            }
            if (layout.under.isNotEmpty()) Spacer(GlanceModifier.height(layout.gap.dp))
            layout.under.forEach { part ->
                Figure(
                    layout.line(part), part,
                    if (part === energy) look.kcalColour(stats) else look.colour { muted },
                    spoken = if (part === energy) Format.spokenKcal(stats) else null,
                )
            }
        }
    }
}

class RingWidgetReceiver : GlanceAppWidgetReceiver() {
    override val glanceAppWidget: GlanceAppWidget = RingWidget()
}

// ---- 4x2 progress bar ------------------------------------------------------

class BarWidget(shown: WidgetData? = null) : BaseWeightWidget(shown) {

    override val brief = BriefDesign("the bar", 190f, 78f, weightSp = 24f, noteSp = 14f)

    @Composable
    override fun Content(data: WidgetData, look: WidgetLook) {
        val stats = data.stats!!
        val c = cell(designWidthDp = 190f, designHeightDp = 78f)
        val gap = c.space(10f)
        // The bar takes a share of a tall cell's slack, up to double its own weight, so
        // the row it sits in reads as part of the design rather than as a line adrift
        // in the middle of it.
        val slack = c.height - c.lineH(c.text(24f)) - c.lineH(c.text(11f))
        val trackH = c.stroke(8f) + (slack * 0.06f).coerceIn(0f, c.stroke(8f))
        val k = c.squeeze { c.lineH(c.text(24f) * it) + (gap * 2f + trackH) * it + c.lineH(c.text(11f) * it) }

        val weight = Part(Units.format(stats.currentKg, data.unit), c.text(24f) * k, Keep.ALWAYS, medium = true)
        val unit = Part(data.unit.label, c.text(12f) * k, Keep.IF_LEGIBLE, gap = 6f)
        val energy = Part(
            Format.kcalCompact(stats).orEmpty(), c.text(11f) * k, Keep.IF_ROOM, gap = c.space(6f),
        )
        val percent = Part(
            Format.percent(stats), c.text(12.5f) * k, Keep.IF_LEGIBLE, medium = true, gap = c.space(6f),
        )
        val header = c.type.fit(
            listOfNotNull(weight, unit, energy.takeIf { stats.hasKcal }, percent), c.lineWidth,
        )

        fun end(kg: Float, gap: Float = 0f) = Part(
            listOf(Units.formatWithUnit(kg, data.unit), Units.format(kg, data.unit)),
            c.text(11f) * k, Keep.IF_LEGIBLE, gap = gap, floor = 0.8f,
        )
        val start = end(stats.startKg)
        val left = Part(Format.remaining(stats, data.unit), c.text(11f) * k, Keep.ALWAYS, gap = c.space(6f))
        val goal = end(stats.targetKg, gap = c.space(6f))
        val footer = c.type.fit(listOf(start, left, goal), c.lineWidth)

        val muted = look.colour { muted }
        // Header at the top, footer at the bottom, bar between them: the slack goes
        // into the gaps rather than into a margin at each end, so the design fills the
        // cell however tall the cell turns out to be.
        Column(modifier = GlanceModifier.fillMaxSize()) {
            Row(modifier = GlanceModifier.fillMaxWidth(), verticalAlignment = Alignment.Bottom) {
                Figure(header, weight, look.colour { onSurface })
                Gap(header, unit)
                Figure(header, unit, muted)
                Push(header, energy)
                Figure(header, energy, look.kcalColour(stats), spoken = Format.spokenKcal(stats))
                Push(header, percent)
                Figure(
                    header, percent, look.colour { accent },
                    spoken = spokenStatus(stats, data, energyShown = energy in header),
                )
            }
            Spacer(GlanceModifier.height((gap * k).dp))
            Spacer(GlanceModifier.defaultWeight())
            ProgressTrack(stats.progress, look, c.width, trackH * k)
            Spacer(GlanceModifier.defaultWeight())
            Spacer(GlanceModifier.height((gap * k).dp))
            // The three end weights are placed rather than labelled: left is where
            // the plan began, right is where it is going. Read out in order they are
            // three bare numbers, so each says which one it is.
            Row(modifier = GlanceModifier.fillMaxWidth()) {
                Figure(
                    footer, start, muted,
                    spoken = "started at ${Units.formatWithUnit(stats.startKg, data.unit)}",
                )
                Spacer(GlanceModifier.defaultWeight())
                Figure(footer, left, muted)
                Spacer(GlanceModifier.defaultWeight())
                Figure(footer, goal, muted, spoken = Format.spokenGoal(stats, data.unit))
            }
        }
    }
}

class BarWidgetReceiver : GlanceAppWidgetReceiver() {
    override val glanceAppWidget: GlanceAppWidget = BarWidget()
}

// ---- 4x2 chart -------------------------------------------------------------

/**
 * The header of the 4x2 and the height it leaves the chart.
 *
 * The chart is what this widget is for, so the header gives way to it. Where two lines would
 * leave the plot under [MIN_CHART_DP], which is any 4x2 on a launcher that reports the bare
 * minimum, the figures share one line and the chart itself names the goal, on its axis or at
 * its edge. Anywhere else the type shrinks a little before the chart gets less than three
 * fifths of the height.
 */
internal class ChartHeader(
    private val c: Cell,
    weight: String,
    unit: String,
    week: String,
    goal: String,
    energy: String?,
) {
    private val twoLines = height(c.text(20f), c.text(11f), 2)
    val oneLine = c.height - twoLines - c.space(8f) < MIN_CHART_DP

    private val k = if (oneLine) 1f else ((c.height * 0.4f - c.space(8f)) / twoLines).coerceIn(0.75f, 1f)
    private val bigSp = if (oneLine) 16f else c.text(20f) * k
    private val smallSp = c.text(11f) * k
    val gap = if (oneLine) 4f else c.space(8f)

    val weight = Part(weight, bigSp, Keep.ALWAYS, medium = true)
    val unit = Part(unit, smallSp, Keep.IF_LEGIBLE, gap = 6f)
    val week = Part(week, smallSp, Keep.IF_LEGIBLE, medium = true, gap = c.space(8f))
    val goal = Part(goal, smallSp, if (oneLine) Keep.IF_ROOM else Keep.ALWAYS, gap = c.space(8f))
    val energy = Part(energy.orEmpty(), smallSp, Keep.IF_ROOM, gap = c.space(6f))

    val first = c.type.fit(
        listOfNotNull(this.weight, this.unit, this.goal.takeIf { oneLine }, this.week), c.lineWidth,
    )

    /** The second line stands under the week, so it has the room the weight leaves. */
    private val beside = c.lineWidth - c.type.fit(listOf(this.weight, this.unit), c.lineWidth).width * first.k -
        c.space(8f)
    val second = if (oneLine) null else c.type.fit(
        listOfNotNull(this.goal, this.energy.takeIf { energy != null }), beside,
    )

    /** The energy figure on a line of its own, where the chart can spare it one. */
    val third = if (oneLine || energy == null || this.energy in second!!) null else {
        c.type.fit(listOf(this.energy), beside)
            .takeIf { this.energy in it }
            ?.takeIf { c.height - height(bigSp, smallSp, 3) - gap >= maxOf(MIN_CHART_DP, c.height * 0.55f) }
    }

    val energyShown = third != null || second?.contains(this.energy) == true

    /** Where the goal is not in the header, the chart has to say it. */
    val goalOnChart = oneLine && this.goal !in first

    val height = height(bigSp, smallSp, if (oneLine) 1 else if (third != null) 3 else 2)
    val chart = (c.height - height - gap).coerceAtLeast(24f)

    private fun height(big: Float, small: Float, lines: Int) = maxOf(c.lineH(big), c.lineH(small) * lines)
}

class ChartWidget(shown: WidgetData? = null) : BaseWeightWidget(shown) {

    override val brief = BriefDesign("the chart", 175f, 86f, weightSp = 20f, noteSp = 13f)

    @Composable
    override fun Content(data: WidgetData, look: WidgetLook) {
        val stats = data.stats!!
        val c = cell(designWidthDp = 175f, designHeightDp = 86f)
        val h = ChartHeader(
            c,
            weight = Units.format(stats.currentKg, data.unit),
            unit = data.unit.label,
            week = Format.weekLine(stats, data.unit),
            goal = Format.goalLabel(stats.targetKg, data.unit),
            energy = Format.kcalCompact(stats),
        )
        val muted = look.colour { muted }
        val weekSpoken = Format.spokenWeekChange(stats, data.unit)
        val goalSpoken = Format.spokenGoal(stats, data.unit)
        // What the line has no room for is still said, by what is left on it.
        val unprinted = listOfNotNull(
            weekSpoken.takeIf { h.week !in h.first },
            goalSpoken.takeIf { h.goalOnChart },
            Format.spokenKcal(stats).takeIf { !h.energyShown },
        )

        Column(modifier = GlanceModifier.fillMaxSize()) {
            // The header's height is imposed rather than measured, so that what is left
            // for the chart is exactly [ChartHeader.chart] — the size its picture was drawn
            // at. Left to wrap, the row comes out a few dp under the estimate and the
            // ImageView stretches the picture by the difference, which is only ever visible
            // in the axis figures.
            Row(
                modifier = GlanceModifier.fillMaxWidth().height(h.height.dp),
                verticalAlignment = Alignment.Bottom,
            ) {
                Figure(
                    h.first, h.weight, look.colour { onSurface },
                    spoken = spokenWeight(stats.currentKg, data.unit, unprinted),
                )
                Gap(h.first, h.unit)
                Figure(h.first, h.unit, muted)
                Spacer(GlanceModifier.defaultWeight())
                val week = @Composable {
                    Figure(
                        h.first, h.week, look.colour { of(Format.weekTone(stats, data.unit)) },
                        spoken = weekSpoken,
                    )
                }
                if (h.oneLine) {
                    Figure(h.first, h.goal, muted, spoken = goalSpoken)
                    Gap(h.first, h.week)
                    week()
                } else {
                    Column(horizontalAlignment = Alignment.End) {
                        week()
                        Row {
                            Figure(h.second!!, h.goal, muted, spoken = goalSpoken)
                            Gap(h.second, h.energy)
                            Figure(h.second, h.energy, look.kcalColour(stats), spoken = Format.spokenKcal(stats))
                        }
                        h.third?.let {
                            Figure(it, h.energy, look.kcalColour(stats), spoken = Format.spokenKcal(stats))
                        }
                    }
                }
            }
            Spacer(GlanceModifier.height(h.gap.dp))
            Chart(data, look, c.width, h.chart, nameGoal = h.goalOnChart)
        }
    }
}

/**
 * A widget's chart, taking the remainder of the cell and scaled into it without ever being
 * distorted.
 *
 * Because every row around it is given the height it was counted as rather than left to
 * measure itself, that remainder is [heightDp] to the pixel wherever the launcher reports its
 * cells honestly: the box and the picture are then the same shape and the same size, and
 * nothing is scaled at all. Where the launcher understates the cell the box comes out taller
 * than the picture was drawn for, and the whole picture is enlarged to the width and centred,
 * which costs a band above and below. Filling the box instead would stretch the figures on
 * the axes, and axis figures stretched by half are the squashed type this went looking for.
 */
@Composable
private fun androidx.glance.layout.ColumnScope.Chart(
    data: WidgetData,
    look: WidgetLook,
    widthDp: Float,
    heightDp: Float,
    nameGoal: Boolean = false,
) {
    val stats = data.stats!!
    val context = LocalContext.current
    val render = Render(widthDp, heightDp, pixelsPerDp())
    val frame = chartFrame(context, stats, data)
    Picture(
        look,
        description = spokenChart(frame, stats, data),
        modifier = GlanceModifier.fillMaxWidth().defaultWeight(),
    ) { palette ->
        WidgetPainter.sparkline(
            widthPx = render.width,
            heightPx = render.height,
            frame = frame,
            stats = stats,
            palette = palette,
            density = render.scale,
            // A line with no scale beside it is just a squiggle.
            axes = WidgetPainter.Axes(
                data.unit,
                textSp = 9.5f,
                typeface = WidgetPainter.mono(context),
                goalTypeface = WidgetPainter.monoMedium(context),
                nameGoal = nameGoal,
                fontScale = context.resources.configuration.fontScale,
            ),
        )
    }
}

class ChartWidgetReceiver : GlanceAppWidgetReceiver() {
    override val glanceAppWidget: GlanceAppWidget = ChartWidget()
}

// ---- 4x4 chart + stats -----------------------------------------------------

/**
 * What the 4x4 has room for beside its chart.
 *
 * Every row but the chart has a known height, so the chart takes the remainder. When that is
 * not enough for a plot the energy line goes first, and then the three figures, which leave
 * it so much that the energy line is back.
 */
internal class BigLayout(private val c: Cell, tiles: List<Tile>, energy: String?) {

    val gap = c.space(12f)
    val track = c.stroke(6f)
    val headerH = c.lineH(c.text(26f))
    val tilePad = c.space(10f)

    val energy = Part(energy.orEmpty(), c.text(11f), Keep.IF_LEGIBLE)
    val energyLine = c.type.fit(listOf(this.energy), c.lineWidth)
    val energyH = c.lineH(c.text(11f))
    val energyGap = c.space(6f)

    /** A third of the row, less a tile's own padding and what the hairlines between them take. */
    private val tileRoom = (c.width - 2f) / 3f - TILE_PAD_H * 2f - 1f
    val labels = tiles.map { Part(it.label, c.text(10f), Keep.ALWAYS) }
    val values = tiles.map {
        Part(listOf(it.value, it.short).distinct(), c.text(13.5f), Keep.ALWAYS, medium = true, floor = 0.7f)
    }
    val labelLines = alike(labels)
    val valueLines = alike(values)
    val tileH = c.lineH(c.text(10f) * labelLines.first().k) + TILE_GAP +
        c.lineH(c.text(13.5f) * valueLines.first().k) + tilePad * 2f

    /** Each in its own tile, and all in the size of the one that had to shrink the most. */
    private fun alike(parts: List<Part>): List<Line> {
        val own = parts.map { c.type.fit(listOf(it), tileRoom) }
        val k = own.minOf { it.k }
        return own.zip(parts) { line, part -> Line(k, mapOf(part to line.text(part)!!), c.type) }
    }

    private fun chartWith(energy: Boolean, tiles: Boolean) = c.height - headerH - gap * 2f - track -
        (if (energy) energyH + energyGap else 0f) - (if (tiles) tileH + gap else 0f)

    private val wanted = energy != null && this.energy in energyLine
    private val chosen = listOf(true to true, false to true, true to false, false to false)
        .filter { (energy, _) -> wanted || !energy }
        .let { options -> options.firstOrNull { (e, t) -> chartWith(e, t) >= MIN_CHART_DP } ?: options.last() }

    val energyShown = chosen.first
    val tilesShown = chosen.second
    val chart = chartWith(energyShown, tilesShown).coerceAtLeast(24f)

    companion object {
        const val TILE_PAD_H = 6f
        const val TILE_GAP = 2f
    }
}

class BigWidget(shown: WidgetData? = null) : BaseWeightWidget(shown) {

    override val brief = BriefDesign("the chart", 215f, 238f, weightSp = 26f, noteSp = 16f)

    @Composable
    override fun Content(data: WidgetData, look: WidgetLook) {
        val stats = data.stats!!
        val c = cell(designWidthDp = 215f, designHeightDp = 238f)
        val tiles = Format.tiles(stats, data.unit)
        // A quarter-width tile cannot hold "370 kcal", so the energy figure is a
        // full-width line under the chart instead — the same place the app puts it.
        val b = BigLayout(c, tiles, Format.kcalCompact(stats))
        val unprinted = listOfNotNull(Format.spokenKcal(stats).takeIf { !b.energyShown }) +
            if (b.tilesShown) emptyList() else tiles.map { "${it.label} ${it.spoken}" }

        // Every row but the chart is given the height it was counted as. See [Chart].
        Column(modifier = GlanceModifier.fillMaxSize()) {
            Header(data, look, c, b, unprinted)
            Spacer(GlanceModifier.height(b.gap.dp))
            Chart(data, look, c.width, b.chart)
            if (b.energyShown) {
                Spacer(GlanceModifier.height(b.energyGap.dp))
                Figure(
                    b.energyLine, b.energy, look.kcalColour(stats),
                    modifier = GlanceModifier.fillMaxWidth().height(b.energyH.dp),
                    align = TextAlign.Center,
                    spoken = Format.spokenKcal(stats),
                )
            }
            Spacer(GlanceModifier.height(b.gap.dp))
            ProgressTrack(stats.progress, look, c.width, b.track)
            if (!b.tilesShown) return@Column
            Spacer(GlanceModifier.height(b.gap.dp))
            Row(modifier = GlanceModifier.fillMaxWidth().height(b.tileH.dp)) {
                tiles.forEachIndexed { i, tile ->
                    if (i > 0) Spacer(GlanceModifier.width(1.dp))
                    Box(modifier = GlanceModifier.defaultWeight().fillMaxHeight()) { StatTile(tile, i, look, b) }
                }
            }
        }
    }

    @Composable
    private fun Header(data: WidgetData, look: WidgetLook, c: Cell, b: BigLayout, unprinted: List<String>) {
        val stats = data.stats!!
        val weight = Part(Units.format(stats.currentKg, data.unit), c.text(26f), Keep.ALWAYS, medium = true)
        val unit = Part(data.unit.label, c.text(12f), Keep.IF_LEGIBLE, gap = 6f)
        val chip = Part(
            Format.aheadChip(stats, data.unit), c.text(12f), Keep.IF_LEGIBLE,
            medium = true, gap = CHIP_PAD_H * 2f + 6f,
        )
        val line = c.type.fit(listOfNotNull(weight, unit, chip.takeIf { stats.scheduleStarted }), c.lineWidth)
        Row(
            modifier = GlanceModifier.fillMaxWidth().height(b.headerH.dp),
            verticalAlignment = Alignment.Bottom,
        ) {
            Figure(
                line, weight, look.colour { onSurface },
                spoken = spokenWeight(stats.currentKg, data.unit, unprinted),
            )
            Gap(line, unit)
            Figure(line, unit, look.colour { muted })
            Spacer(GlanceModifier.defaultWeight())
            if (chip in line) {
                Box(
                    modifier = GlanceModifier
                        .card(look.colour { surfaceAlt }, 11f, R.drawable.widget_chip)
                        .padding(horizontal = CHIP_PAD_H.dp, vertical = 3.dp)
                ) {
                    Figure(
                        line, chip, look.colour { accent },
                        // "−0.4 vs plan" is 0.4 kg *ahead*: the sign belongs to
                        // the weight and not to the verdict, which is exactly the
                        // reading a symbol cannot carry.
                        spoken = Format.planVerdict(stats, data.unit),
                    )
                }
            }
        }
    }

    /**
     * Centred both ways. Three tiles side by side are read as a row of three
     * figures, not as three paragraphs: ragged left edges under a centred chart
     * made the widget look assembled rather than laid out.
     */
    @Composable
    private fun StatTile(tile: Tile, i: Int, look: WidgetLook, b: BigLayout) {
        Column(
            modifier = GlanceModifier
                .fillMaxSize()
                .background(look.colour { surfaceAlt })
                .padding(horizontal = BigLayout.TILE_PAD_H.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Figure(
                b.labelLines[i], b.labels[i], look.colour { muted },
                modifier = GlanceModifier.fillMaxWidth(), align = TextAlign.Center,
            )
            Spacer(GlanceModifier.height(BigLayout.TILE_GAP.dp))
            Figure(
                b.valueLines[i], b.values[i], look.colour { tile.tone?.let(::of) ?: onSurface },
                modifier = GlanceModifier.fillMaxWidth(), align = TextAlign.Center,
                // A tile drops what its label says for room, and a reader has no column
                // heading to borrow it back from.
                spoken = tile.spoken,
            )
        }
    }

    private companion object {
        const val CHIP_PAD_H = 9f
    }
}

class BigWidgetReceiver : GlanceAppWidgetReceiver() {
    override val glanceAppWidget: GlanceAppWidget = BigWidget()
}

// ---- glance, wide ----------------------------------------------------------

/**
 * §8's lock-screen glance, in the width a launcher usually hands a 4x1: the ring and
 * the figures on one line, and the plan's progress bar filling the row beneath rather
 * than leaving the space empty. The bar repeats the ring, so it is what makes way where the
 * two lines of figures would be too small beside it.
 */
internal class GlanceLayout(private val c: Cell, weight: String, left: String, energy: String?, percent: String) {

    val track = c.stroke(6f)
    val gap = c.space(6f)

    private val weightSp = c.text(15f)
    private val subSp = c.text(SUB_SP)
    private val overTrack = c.height - track - gap
    val trackShown = linesIn(overTrack) >= Keep.ALWAYS.floor

    private val row = if (trackShown) overTrack else c.height
    private val k = linesIn(row)

    // The ring shares the row with the two lines beside it and is the shorter of
    // the two, so it is sized against them rather than against the cell.
    val ring = minOf(row, c.space(44f)).coerceAtLeast(12f)

    val weight = Part(weight, weightSp * k, Keep.ALWAYS, medium = true)
    val percent = Part(percent, weightSp * k, Keep.IF_LEGIBLE, medium = true, gap = c.space(10f))
    val left = Part(left, subSp * k, Keep.ALWAYS)

    /** In a tall cell the type has grown, and gives that up again before this has to go. */
    val energy = Part(
        energy.orEmpty(), subSp * k, Keep.IF_ROOM, gap = c.space(6f),
        floor = (SUB_SP / (subSp * k)).coerceIn(Keep.IF_LEGIBLE.floor, Keep.IF_ROOM.floor),
    )

    private val room = c.lineWidth - ring - RING_GAP
    val top = c.type.fit(listOf(this.weight, this.percent), room)

    /** The percentage stands beside both lines, so the second has what it leaves. */
    val under = c.type.fit(
        listOfNotNull(this.left, this.energy.takeIf { energy != null }),
        if (this.percent in top) room - this.percent.gap - c.type.width(percent, top.sp(this.percent), medium = true)
        else room,
    )

    private fun linesIn(height: Float) = c.squeeze(height) { c.lineH(weightSp * it) + c.lineH(subSp * it) }

    companion object {
        const val SUB_SP = 11.5f
        const val RING_GAP = 12f
    }
}

class GlanceWidget(shown: WidgetData? = null) : BaseWeightWidget(shown) {

    override val brief = BriefDesign("the glance", 165f, 44f, weightSp = 15f, noteSp = 11.5f, maxScale = 1.7f)

    @Composable
    override fun Content(data: WidgetData, look: WidgetLook) {
        val stats = data.stats!!
        val c = cell(designWidthDp = 165f, designHeightDp = 44f, maxScale = 1.7f)
        val g = GlanceLayout(
            c,
            weight = Units.formatWithUnit(stats.currentKg, data.unit),
            left = Format.remaining(stats, data.unit),
            energy = Format.kcalCompact(stats),
            percent = Format.percent(stats),
        )

        Column(
            modifier = GlanceModifier.fillMaxSize(),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Row(
                modifier = GlanceModifier.fillMaxWidth().defaultWeight(),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                SmallRing(stats.progress, look, g.ring)
                Spacer(GlanceModifier.width(GlanceLayout.RING_GAP.dp))
                Column {
                    Figure(g.top, g.weight, look.colour { onSurface })
                    Row {
                        Figure(g.under, g.left, look.colour { muted })
                        Gap(g.under, g.energy)
                        Figure(g.under, g.energy, look.kcalColour(stats), spoken = Format.spokenKcal(stats))
                    }
                }
                Spacer(GlanceModifier.defaultWeight())
                Figure(
                    g.top, g.percent, look.colour { accent },
                    spoken = spokenStatus(stats, data, energyShown = g.energy in g.under),
                )
            }
            if (g.trackShown) {
                Spacer(GlanceModifier.height(g.gap.dp))
                ProgressTrack(stats.progress, look, c.width, g.track)
            }
        }
    }
}

/** The ring of both glances. The percentage it shows is written beside it. */
@Composable
private fun SmallRing(progress: Float, look: WidgetLook, diameterDp: Float) {
    val render = Render(diameterDp, diameterDp, pixelsPerDp())
    Picture(look, description = null, modifier = GlanceModifier.size(diameterDp.dp)) { palette ->
        WidgetPainter.ring(render.width, progress, palette, strokeFraction = 0.118f)
    }
}

class GlanceWidgetReceiver : GlanceAppWidgetReceiver() {
    override val glanceAppWidget: GlanceAppWidget = GlanceWidget()
}

// ---- glance, compact -------------------------------------------------------

/**
 * A 2x1: the ring, and beside it the weight over the percentage.
 *
 * It is the one widget whose type is decided by the width and not the height, because the
 * column beside the ring is whatever the ring leaves. The ring says the percentage a second
 * time, so when the figures come out too small the caption loses its words first, then the
 * ring its size, and then one of the two goes. The weight stays to the last.
 */
internal class CompactLayout private constructor(
    private val c: Cell,
    val ring: Float,
    weight: String,
    caption: String?,
) {
    private val weightSp = c.text(15f)
    private val subSp = c.text(11.5f)
    private val tall = c.squeeze { c.lineH(weightSp * it) + if (caption == null) 0f else c.lineH(subSp * it) }

    val weight = Part(weight, weightSp * tall, Keep.ALWAYS, medium = true)
    val caption = Part(caption.orEmpty(), subSp * tall, Keep.ALWAYS)

    private val room = c.lineWidth - if (ring == 0f) 0f else ring + RING_GAP
    private val wide = listOfNotNull(this.weight, this.caption.takeIf { caption != null })
        .map { c.type.fit(listOf(it), room) }

    /** One factor for both lines. */
    private val k = wide.minOf { it.k }
    val lines = wide.zip(listOf(this.weight, this.caption)) { line, part ->
        Line(k, mapOf(part to line.text(part)!!), c.type) to part
    }

    private val legible = tall >= Keep.ALWAYS.floor && lines.all { (line, _) -> line.legible } &&
        tall * k >= Keep.ALWAYS.floor

    companion object {
        const val RING_GAP = 10f

        fun of(c: Cell, weight: String, percent: String, caption: String): CompactLayout {
            val whole = minOf(c.height, c.space(44f)).coerceAtLeast(12f)
            val small = whole * 2f / 3f
            val options = listOf(
                whole to caption, whole to percent, small to percent, 0f to caption, 0f to percent,
                whole to null, small to null, 0f to null,
            )
            return options.asSequence()
                .map { (ring, text) -> CompactLayout(c, ring, weight, text) }
                .firstOrNull { it.legible } ?: CompactLayout(c, 0f, weight, null)
        }
    }
}

/**
 * The same glance at half the width, for anyone who would rather not give a whole row
 * to it. Ring, weight, percentage — nothing that needs the space the wide one uses.
 */
class GlanceCompactWidget(shown: WidgetData? = null) : BaseWeightWidget(shown) {

    override val brief = BriefDesign("the glance", 122f, 36f, weightSp = 15f, noteSp = 11.5f, maxScale = 1.7f)

    @Composable
    override fun Content(data: WidgetData, look: WidgetLook) {
        val stats = data.stats!!
        val g = CompactLayout.of(
            cell(designWidthDp = 122f, designHeightDp = 36f, maxScale = 1.7f),
            weight = Units.formatWithUnit(stats.currentKg, data.unit),
            percent = Format.percent(stats),
            caption = Format.spokenProgress(stats),
        )
        val status = spokenStatus(stats, data, energyShown = false)
        val alone = g.lines.size == 1

        Row(modifier = GlanceModifier.fillMaxSize(), verticalAlignment = Alignment.CenterVertically) {
            if (g.ring > 0f) {
                SmallRing(stats.progress, look, g.ring)
                Spacer(GlanceModifier.width(CompactLayout.RING_GAP.dp))
            }
            Column {
                g.lines.forEach { (line, part) ->
                    val isWeight = part === g.weight
                    Figure(
                        line, part, look.colour { if (isWeight) onSurface else accent },
                        spoken = when {
                            !isWeight -> status
                            alone -> Units.formatWithUnit(stats.currentKg, data.unit) + ", " + status
                            else -> null
                        },
                    )
                }
            }
        }
    }
}

class GlanceCompactWidgetReceiver : GlanceAppWidgetReceiver() {
    override val glanceAppWidget: GlanceAppWidget = GlanceCompactWidget()
}
