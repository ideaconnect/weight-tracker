package tech.idct.weighttracker.widget

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.DashPathEffect
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.graphics.Typeface
import android.util.TypedValue
import androidx.compose.ui.geometry.Size
import androidx.core.content.res.ResourcesCompat
import tech.idct.weighttracker.R
import tech.idct.weighttracker.domain.ChartFrame
import tech.idct.weighttracker.domain.ChartLayer
import tech.idct.weighttracker.domain.ChartScale
import tech.idct.weighttracker.domain.PlanMath
import tech.idct.weighttracker.domain.PlanStats
import tech.idct.weighttracker.domain.Point
import tech.idct.weighttracker.domain.Units
import tech.idct.weighttracker.domain.WeightUnit
import tech.idct.weighttracker.ui.Format
import tech.idct.weighttracker.ui.chart.DateKind
import tech.idct.weighttracker.ui.chart.Plot
import tech.idct.weighttracker.ui.chart.dateLabels
import tech.idct.weighttracker.ui.chart.needsTwoDateRows
import tech.idct.weighttracker.ui.chart.placePointer
import java.util.concurrent.ConcurrentHashMap
import kotlin.math.max

/**
 * Glance lays out with RemoteViews, which cannot draw arbitrary paths, so the ring,
 * the progress track and the sparklines are painted into bitmaps here and shown as
 * images.
 *
 * Everything here fills the bitmap it is given and carries its own type, so a widget
 * can hand the picture to an ImageView and let the launcher scale it to the cell it
 * really has. That matters because some launchers — HyperOS is the one this was found
 * on — never tell a widget how big its cell became, and a layout that sizes itself in
 * dp from that figure draws a small design in the middle of a large cell.
 */
object WidgetPainter {

    /** What the 2x2's percentage is of its ring, at the default text size, and the caption's. */
    private const val PERCENT_SHARE = 0.215f
    private const val CAPTION_SHARE = 0.102f

    /** The figures in a ring follow the reader's text size until "100%" fills it. */
    private fun ringType(fontScale: Float) = fontScale.coerceIn(1f, 1.3f)

    /** The height of the percentage as a share of the ring it stands in. */
    fun percentShare(fontScale: Float) = PERCENT_SHARE * ringType(fontScale)

    /**
     * The 2x2 and lock-screen rings: progress swept clockwise from twelve o'clock,
     * with the percentage inside it.
     *
     * The figures are painted into the bitmap rather than laid over it, so they keep
     * their proportion to the ring at whatever size the image is finally drawn.
     */
    fun ring(
        sizePx: Int,
        progress: Float,
        palette: WidgetPalette,
        label: String? = null,
        caption: String? = null,
        strokeFraction: Float = 0.079f,
        /** Pixels per dp in the bitmap, so a type size can be judged in dp. */
        density: Float = 1f,
        fontScale: Float = 1f,
    ): Bitmap {
        val size = max(1, sizePx)
        val bitmap = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bitmap)
        val strokePx = size * strokeFraction
        val inset = strokePx / 2f
        val rect = RectF(inset, inset, size - inset, size - inset)

        val track = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE
            strokeWidth = strokePx
            color = palette.surfaceAlt
        }
        canvas.drawArc(rect, 0f, 360f, false, track)

        if (progress > 0f) {
            val arc = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                style = Paint.Style.STROKE
                strokeWidth = strokePx
                strokeCap = Paint.Cap.ROUND
                color = palette.accent
            }
            canvas.drawArc(rect, -90f, 360f * progress.coerceIn(0f, 1f), false, arc)
        }

        if (label != null) {
            val labelPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color = palette.onSurface
                textSize = size * percentShare(fontScale)
                textAlign = Paint.Align.CENTER
                typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
            }
            val captionPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color = palette.muted
                textSize = size * CAPTION_SHARE * ringType(fontScale)
                textAlign = Paint.Align.CENTER
            }
            // Below this the caption is a smudge rather than a word, and the ring is
            // better off carrying the percentage alone. Judged in dp: the text size is
            // a fraction of a bitmap measured in pixels, so comparing it to a bare 7
            // asks "is the ring at least 68.6 px across", which is 23 dp on a 3x screen
            // — a caption 2 dp tall, kept — and 46 dp on a 1.5x one, where a legible
            // caption is dropped. Both faults hide on whichever screen you look at.
            val shownCaption = caption?.takeIf { captionPaint.textSize >= 7f * density }
            val labelH = -labelPaint.ascent() + labelPaint.descent()
            val captionH = if (shownCaption != null) -captionPaint.ascent() + captionPaint.descent() else 0f
            val top = size / 2f - (labelH + captionH) / 2f
            canvas.drawText(label, size / 2f, top - labelPaint.ascent(), labelPaint)
            if (shownCaption != null) {
                canvas.drawText(
                    shownCaption,
                    size / 2f,
                    top + labelH - captionPaint.ascent(),
                    captionPaint,
                )
            }
        }
        return bitmap
    }

    /**
     * The pill progress bar of sections 6 and 12.
     *
     * Glance has no fractional width, so this used to be a track with an explicitly
     * sized child, measured in dp against the size the launcher reported. On a
     * launcher that reports a cell smaller than the one it gave, a finished plan drew
     * a bar that stopped short of the end. A bitmap has no such doubt: the fill is a
     * fraction of the picture, and the picture is stretched to whatever the track
     * really turns out to be.
     */
    fun track(widthPx: Int, heightPx: Int, progress: Float, palette: WidgetPalette): Bitmap {
        val w = max(1, widthPx)
        val h = max(1, heightPx)
        val bitmap = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bitmap)
        val r = h / 2f
        canvas.drawRoundRect(
            RectF(0f, 0f, w.toFloat(), h.toFloat()), r, r,
            Paint(Paint.ANTI_ALIAS_FLAG).apply { color = palette.surfaceAlt },
        )
        val fill = w * progress.coerceIn(0f, 1f)
        if (fill > 0.5f) {
            canvas.drawRoundRect(
                RectF(0f, 0f, max(fill, h.toFloat()), h.toFloat()), r, r,
                Paint(Paint.ANTI_ALIAS_FLAG).apply { color = palette.accent },
            )
        }
        return bitmap
    }

    /**
     * Gridlines and labels for the bigger widgets. A bare sparkline on a 4x4 tile is a
     * squiggle with no scale to read it against; §6 gives the full chart weight labels
     * in a left gutter and dates underneath, and at this size the widget can afford
     * the same. [maxTicks] and [maxDates] are budgets: the labels land on round
     * weights and calendar boundaries, as many as fit.
     *
     * [nameGoal] is for a widget with no room to print the goal beside its chart: the way to
     * one that is out of view is then written larger.
     *
     * The goal's figure is in [goalTypeface], as on the home chart.
     *
     * The figures follow the reader's text size as far as the chart can carry them, see
     * [figureDp]. How big the cell is changes nothing: the home screen sets its scales at a
     * flat 9.5 sp too, and type that tracked the box made the two look like different products.
     */
    class Axes(
        val unit: WeightUnit,
        val textSp: Float,
        val typeface: Typeface,
        val goalTypeface: Typeface = typeface,
        val nameGoal: Boolean = false,
        val fontScale: Float = 1f,
    ) {
        /** The size of a figure that may take [share] of a chart [heightDp] tall. */
        fun figureDp(heightDp: Float, share: Float) =
            (textSp * fontScale).coerceAtMost(maxOf(textSp, heightDp * share))
    }

    /** What of a chart's height one line of its scales may take, once it is larger than usual. */
    private const val SCALE_SHARE = 0.13f

    /** And the goal, where the chart is the only place on the widget that says it. */
    private const val GOAL_SHARE = 0.2f

    /**
     * §12's Roboto Mono, the face the home screen's chart sets its figures in. The
     * widget used Typeface.MONOSPACE, which is whatever the platform calls monospace
     * and is not that font — the single biggest reason the two charts did not look
     * like each other. Cached because a widget redraw should not read a font file.
     */
    fun mono(context: Context): Typeface = face(context, R.font.robotomono_regular)

    fun monoMedium(context: Context): Typeface = face(context, R.font.robotomono_medium)

    private val faces = ConcurrentHashMap<Int, Typeface>()

    private fun face(context: Context, font: Int): Typeface = faces.getOrPut(font) {
        runCatching { ResourcesCompat.getFont(context, font) }.getOrNull() ?: Typeface.MONOSPACE
    }

    /**
     * The width a line of Glance [androidx.glance.text.Text] will take, in dp.
     *
     * Glance cannot measure text, so whether a row of labels fits has to be settled
     * before the layout runs, and the widgets settled it with em counts written as dp
     * — `subSp * 13f`, `c.text(190f)`. Those are the horizontal twin of the bug
     * `Cell.lineH` fixed for columns: type is asked for in sp, the host multiplies it
     * by the reader's text setting, and a row measured in bare dp runs its labels
     * together by exactly that factor. At 1.3x the 4x2's header became one word and
     * the 2x1's "43% of plan" was ellipsised on the strips with the most room for it.
     *
     * Paint measures the face Glance lays out, at the size it will really be, so the
     * question is answered rather than estimated.
     */
    fun textWidthDp(context: Context, text: String, sp: Float, medium: Boolean = false): Float {
        return typeAt(context, sp, medium).measureText(text) / context.resources.displayMetrics.density
    }

    /**
     * The height of such a line, in dp: from the top of its box to the bottom, as a TextView
     * lays it out, and a pixel for the rounding. A row given less loses the tails of its letters.
     */
    fun lineHeightDp(context: Context, sp: Float): Float {
        val line = typeAt(context, sp, medium = false).fontMetricsInt
        return (line.bottom - line.top + 1) / context.resources.displayMetrics.density
    }

    /** From Android 14 on, large type grows less than small type does, so Android does the sum. */
    private fun pixels(context: Context, sp: Float) =
        TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_SP, sp, context.resources.displayMetrics)

    fun typeSizeDp(context: Context, sp: Float) = pixels(context, sp) / context.resources.displayMetrics.density

    private fun typeAt(context: Context, sp: Float, medium: Boolean) = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        textSize = pixels(context, sp)
        typeface = if (medium) mediumFace else Typeface.DEFAULT
    }

    /**
     * Glance's [androidx.glance.text.FontWeight.Medium] is the system's
     * sans-serif-medium. Resolved on first use, as [mono] is: nothing in this object
     * should ask the platform for a face until something actually draws with it.
     */
    private val mediumFace: Typeface by lazy { Typeface.create("sans-serif-medium", Typeface.NORMAL) }

    /**
     * The 4x2 and 4x4 sparklines: the same layers as the home screen's chart, in the
     * same order — gridlines, tolerance band, plan line, trend projection, actual
     * weights and their points — over the window [ChartFrame] opens the home chart on.
     * A widget cannot be panned, so that window is the only one it has. Where its labels go
     * is asked of the same functions as well, see `ui/chart/ChartLabels.kt`.
     */
    fun sparkline(
        widthPx: Int,
        heightPx: Int,
        frame: ChartFrame,
        stats: PlanStats,
        palette: WidgetPalette,
        density: Float = 1f,
        axes: Axes? = null,
    ): Bitmap {
        val bitmap = Bitmap.createBitmap(max(1, widthPx), max(1, heightPx), Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bitmap)
        val plan = stats.plan
        val padX = 3f * density
        val padY = 5f * density
        val dotR = 2.6f * density

        val win = frame.sparkline
        val layers = frame.layers(win)
        val plotted = frame.readings.filter { (day, _) -> day in win }

        // The floor is the lowest weight drawn and carries no padding under it: padding
        // there leaves the plan line ending in mid-air over a strip of empty plot. It is found
        // in the display unit, because it is also the lowest figure. The headroom keeps the
        // topmost dot whole.
        val weights = frame.weights(win)
        val lo = if (axes == null) weights.lo else
            Units.fromDisplay(ChartScale.bottom(Units.toDisplay(weights.lo, axes.unit)), axes.unit)
        val hi = weights.hi + max(0.2f, (weights.hi - weights.lo) * 0.04f)

        // Axes claim a left gutter for the weight labels and a strip underneath for
        // the dates; without them the plot uses the whole bitmap as before.
        val labelPx = (axes?.figureDp(heightPx / density, SCALE_SHARE) ?: 0f) * density
        // On the first day of a plan the latest reading stands on the axis, and its dot, larger
        // than the others, reached into the figure beside it.
        val figureGap = (if (plotted.lastOrNull()?.first?.toFloat() == win.x0) 5.5f else 3f) * density
        val gutterL = if (axes != null) labelPx * 3.2f + figureGap - 3f * density else 0f
        // The gutter starts below the goal ring's lower half, not at the axis: the
        // ring is drawn centred on the axis, and the target's date directly under it
        // had its last digit behind the ring on every launcher. Larger figures need more:
        // the lowest weight hangs a third of its height below the axis, beside the first date.
        val ringRoom = max(dotR * 0.8f, labelPx * 0.22f)
        // Digits have no descenders, so a third of a line under the last row is margin
        // enough, and the widget's own padding follows it.
        fun gutter(rows: Int) = if (axes != null) ringRoom + labelPx * (0.1f + rows * 1.2f) else padY

        // The goal marker sits on the plan's last day, so the plot stops a dot short of
        // the right edge rather than drawing half of one.
        fun plotWith(dateRows: Int) = Plot(
            left = gutterL + padX,
            top = padY,
            width = widthPx - gutterL - 2 * padX - dotR,
            height = heightPx - gutter(dateRows) - padY,
            win = win, lo = lo, hi = hi,
        )
        val datePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            textSize = labelPx
            typeface = axes?.typeface
        }
        val dateGap = 3f * density
        // A second row of dates costs the plot a whole label's height. That is affordable
        // on a cell with room to spare and ruinous on one where the plot is already only
        // three labels tall, so a small cell keeps one row and shows what fits in it.
        val dateRows = if (axes != null && plotWith(2).height >= labelPx * 3f &&
            needsTwoDateRows(frame, plotWith(1), widthPx.toFloat(), dateGap, datePaint::measureText)
        ) 2 else 1

        // Out of view, the goal is named with the way to it. In view its ring says where it is
        // and its figure is beside the plot.
        val pointer = axes?.takeIf { !weights.goal }?.let {
            val share = if (it.nameGoal) GOAL_SHARE else SCALE_SHARE
            Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color = palette.onSurface
                textSize = it.figureDp(heightPx / density, share) * density
                typeface = it.goalTypeface
            }
        }
        val pointerText = axes?.let { Format.goalPointer(stats, it.unit) }.orEmpty()
        val way = pointer?.let {
            placePointer(frame, plotWith(dateRows), Size(it.measureText(pointerText), it.textSize * 1.2f), density)
        }
        val plot = way?.plot ?: plotWith(dateRows)
        val (plotL, plotR) = plot.left to plot.right
        val (plotT, plotB) = plot.top to plot.bottom
        fun x(day: Float) = plot.x(day)
        fun y(kg: Float) = plot.y(kg)

        if (axes != null) {
            // A hairline, as on the home screen, and in the same fainter grey. A
            // device-pixel-wide rule in the outline colour was drawing a cage.
            val gridPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                style = Paint.Style.STROKE
                strokeWidth = 1f
                color = palette.grid
            }
            val labelPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color = palette.muted
                textSize = labelPx
                typeface = axes.typeface
                textAlign = Paint.Align.RIGHT
            }
            // Round weights in the display unit, and the goal's own figure, as on the full chart.
            val goal = stats.targetKg.takeIf { weights.goal }
            val rounds = ChartScale.labels(
                Units.toDisplay(lo, axes.unit), Units.toDisplay(hi, axes.unit),
                room = plot.height / labelPx,
                goal = goal?.let { Units.toDisplay(it, axes.unit) },
            )
            fun figure(kg: Float, text: String) {
                canvas.drawLine(plotL, y(kg), plotR, y(kg), gridPaint)
                canvas.drawText(text, plotL - figureGap, y(kg) + labelPx * 0.36f, labelPaint)
            }
            rounds.forEach { figure(Units.fromDisplay(it, axes.unit), ChartScale.label(it)) }
            if (goal != null) {
                labelPaint.color = palette.onSurface
                labelPaint.typeface = axes.goalTypeface
                figure(goal, Units.format(goal, axes.unit))
                labelPaint.typeface = axes.typeface
            }
            // The axes themselves, over the gridlines rather than under them: the
            // lowest gridline now lies exactly along the X axis, and a pale rule
            // painted afterwards would rub it out.
            val axisPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                style = Paint.Style.STROKE
                strokeWidth = 1.2f * density
                color = palette.muted
                alpha = 120
            }
            canvas.drawLine(plotL, plotT, plotL, plotB, axisPaint)
            canvas.drawLine(plotL, plotB, plotR, plotB, axisPaint)
            labelPaint.textAlign = Paint.Align.LEFT
            val dates = dateLabels(frame, plot, dateRows, widthPx.toFloat(), dateGap, datePaint::measureText)
            dates.forEach { date ->
                val calendar = date.kind == DateKind.CALENDAR
                labelPaint.color = when (date.kind) {
                    DateKind.TODAY -> palette.accent
                    DateKind.LANDING -> palette.trend
                    DateKind.TARGET, DateKind.CALENDAR -> palette.muted
                }
                val at = x(date.day.toFloat())
                canvas.drawLine(
                    at, plotB, at, plotB + (if (calendar) 2.5f else 4.5f) * density,
                    if (calendar) gridPaint else Paint(gridPaint).apply { color = labelPaint.color },
                )
                canvas.drawText(date.text, date.left, plotB + ringRoom + labelPx * (1f + date.row * 1.2f), labelPaint)
            }
            // Where the dotted line ends, on the goal's own level: the axis on a loss plan, the
            // top of the plot on a gain plan. Without its date it would be a dot without a name.
            frame.landingDay?.takeIf { day -> dates.any { it.day == day } }?.let { day ->
                canvas.drawCircle(
                    x(day.toFloat()), y(plan.targetKg), dotR * 0.62f,
                    Paint(Paint.ANTI_ALIAS_FLAG).apply { color = palette.trend },
                )
            }
        }

        // Nothing below the floor: the band, and the goal marker sitting on it, would
        // otherwise paint down into the strip the dates live in. Nor left of the plot:
        // a window that opens part-way through a plan has lines coming in from before it.
        canvas.save()
        canvas.clipRect(plotL, 0f, widthPx.toFloat(), plotB)

        fun path(points: List<Point>) = Path().apply {
            points.forEachIndexed { i, (day, kg) ->
                if (i == 0) moveTo(x(day), y(kg)) else lineTo(x(day), y(kg))
            }
        }
        val planLine = frame.planLine(win)
        if (ChartLayer.BAND in layers) {
            fun edge(kg: Float) = planLine.map { it.copy(kg = it.kg + kg) }
            canvas.drawPath(
                path(edge(PlanMath.TOLERANCE_KG) + edge(-PlanMath.TOLERANCE_KG).asReversed()).apply { close() },
                Paint(Paint.ANTI_ALIAS_FLAG).apply {
                    style = Paint.Style.FILL
                    color = palette.accent
                    alpha = 23 // 9%, as on the home screen
                },
            )
        }

        // The line on today, as on the home screen and in the same status colour: it
        // is what makes the drawn half of the plan read as the past and the rest as
        // the plan, and on a widget that never moves it is the only mark that does.
        // Dashed and under the readings, so it is a marker rather than a series.
        if (ChartLayer.TODAY in layers) {
            canvas.drawLine(
                x(frame.today.toFloat()), plotT,
                x(frame.today.toFloat()), plotB,
                Paint(Paint.ANTI_ALIAS_FLAG).apply {
                    style = Paint.Style.STROKE
                    strokeWidth = 1.4f * density
                    color = palette.accent
                    alpha = 204 // 80%, as on the home screen
                    pathEffect = DashPathEffect(floatArrayOf(3.5f * density, 3.5f * density), 0f)
                },
            )
        }

        if (ChartLayer.PLAN in layers || ChartLayer.GOAL in layers) {
            canvas.drawPath(
                path(planLine),
                Paint(Paint.ANTI_ALIAS_FLAG).apply {
                    style = Paint.Style.STROKE
                    strokeWidth = 1.4f * density
                    color = palette.muted
                    alpha = 217 // 85%
                    pathEffect = DashPathEffect(floatArrayOf(2.4f * density, 2.4f * density), 0f)
                },
            )
        }

        // §13's projection, in blue: never the status colour, and never mistakable for
        // the grey plan line it exists to be compared with. Clamped to the right edge,
        // as on the home screen: a landing too far out to be framed is one the dotted
        // line runs off the edge towards, at the slope it really has.
        if (ChartLayer.TREND in layers) {
            canvas.drawPath(
                path(frame.trendLine(win)),
                Paint(Paint.ANTI_ALIAS_FLAG).apply {
                    style = Paint.Style.STROKE
                    strokeWidth = 1.6f * density
                    color = palette.trend
                    pathEffect = DashPathEffect(floatArrayOf(1.5f * density, 3f * density), 0f)
                },
            )
        }

        val line = frame.readingsAround(win)
        if (line.size >= 2) {
            canvas.drawPath(
                path(line.map { (day, entry) -> Point(day.toFloat(), entry.kg) }),
                Paint(Paint.ANTI_ALIAS_FLAG).apply {
                    style = Paint.Style.STROKE
                    strokeWidth = 2.2f * density
                    strokeCap = Paint.Cap.ROUND
                    strokeJoin = Paint.Join.ROUND
                    color = palette.accent
                },
            )
        }

        // The points get a clip of their own, reaching a little past the axis. The
        // floor is the lowest weight the chart draws — the goal, on a loss plan — so
        // the goal ring and the lowest reading sit exactly ON the axis, and a clip
        // that stops there draws them as half moons. The home screen's chart draws
        // the same marks whole, and drift between the two is a bug.
        canvas.restore()
        canvas.save()
        canvas.clipRect(0f, 0f, widthPx.toFloat(), plotB + 5f * density)

        // A weigh-in is a reading, not a bend in a curve, so each one gets its point —
        // as long as the days stand far enough apart to be read as separate readings.
        val dotPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = palette.accent }
        if (plotted.size >= 2 && (plotR - plotL) / win.width >= 6f * density) {
            plotted.forEach { (day, entry) ->
                canvas.drawCircle(x(day.toFloat()), y(entry.kg), 2.2f * density, dotPaint)
            }
        }

        // The goal, hollow, where the plan reaches it.
        frame.targetDay?.takeIf { it in win }?.let { day ->
            canvas.drawCircle(
                x(day.toFloat()), y(plan.targetKg), 3.5f * density,
                Paint(Paint.ANTI_ALIAS_FLAG).apply {
                    style = Paint.Style.STROKE
                    strokeWidth = 1.4f * density
                    color = palette.onSurface
                },
            )
        }

        plotted.lastOrNull()?.let { (day, entry) ->
            canvas.drawCircle(x(day.toFloat()), y(entry.kg), 4f * density, dotPaint)
        }

        if (pointer != null && way != null) {
            val pad = 3f * density
            val (left, top) = way.at
            canvas.drawRoundRect(
                RectF(left - pad, top, left + pointer.measureText(pointerText) + pad, top + pointer.textSize * 1.2f),
                pad, pad,
                Paint(Paint.ANTI_ALIAS_FLAG).apply { color = palette.background },
            )
            canvas.drawText(pointerText, left, top + pointer.textSize * 0.95f, pointer)
        }
        canvas.restore()
        return bitmap
    }
}
