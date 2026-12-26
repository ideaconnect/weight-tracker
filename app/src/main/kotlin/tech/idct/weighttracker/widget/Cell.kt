package tech.idct.weighttracker.widget

import android.content.Context
import kotlin.math.roundToInt
import kotlin.math.sqrt

/**
 * The inset [BaseWeightWidget] gives every widget's content: the prototype's figure,
 * kept until the cell is genuinely too small to spare it. A lock-screen strip declares
 * itself 40 dp tall, and a constant inset was spending nearly a third of that before
 * anything was drawn.
 */
internal fun padH(widthDp: Float) = (widthDp * 0.06f).coerceIn(6f, 14f)

internal fun padV(heightDp: Float) = (heightDp * 0.09f).coerceIn(4f, 12f)

/** §12's widget surface, held at the prototype's 24 dp until the cell is too small for it. */
internal fun corner(widthDp: Float, heightDp: Float) =
    (minOf(widthDp, heightDp) * 0.30f).coerceIn(10f, 24f)

/**
 * How much room type takes, in dp, at the reader's own text size.
 *
 * Every budget in a widget is dp and type is asked for in sp, so this is where the two
 * meet. A widget cannot ask how wide a label came out, so it asks before the layout runs.
 */
internal interface Type {
    /** The reader's text setting. */
    val scale: Float
    /** How large type of [sp] comes out, in dp. */
    fun size(sp: Float): Float
    fun width(text: String, sp: Float, medium: Boolean = false): Float
    /** One line, from the top of its box to the bottom, so that nothing hangs out of it. */
    fun height(sp: Float): Float
}

/** The type a launcher really lays out. */
internal class PhoneType(private val context: Context) : Type {
    override val scale get() = context.resources.configuration.fontScale
    override fun size(sp: Float) = WidgetPainter.typeSizeDp(context, sp)
    override fun width(text: String, sp: Float, medium: Boolean) =
        WidgetPainter.textWidthDp(context, text, sp, medium)
    override fun height(sp: Float) = WidgetPainter.lineHeightDp(context, sp)
}

/**
 * The space a widget was given — as far as anyone can tell.
 *
 * The figure a launcher reports is a floor, not a measurement. HyperOS never revises
 * the size it first wrote into a widget's options, so a 4x2 that really occupies
 * 274x137 dp goes on describing itself as the 250x110 dp its provider declares as a
 * minimum, and a 2x2 says 110x110 whatever cell it is dropped into. The first design
 * read that figure both ways — it would scale the layout down as readily as up — so on
 * that launcher a 4x2 rendered at a fraction of its cell: small faint type, a chart
 * using half its tile, a margin at each end. Every one of those is the same bug.
 *
 * Two rules follow, and between them they hold the design steady at any grid.
 *
 * The first: [scale] never goes below 1. Every widget's design fits inside the cell it
 * declares as its minimum, and the reported figure can only understate the cell, so a
 * report can never be a reason to draw the design smaller than it is. It is still a
 * reason to draw it bigger, which is what a launcher that reports honestly gets.
 *
 * The second: filling the cell is the layout's job, not arithmetic's. The parts with
 * give — the chart, the ring, the progress bar, the slack around it — are Glance
 * weights and stretched pictures, which the launcher resolves against the space it
 * really laid out rather than the space it admitted to.
 */
internal class Cell(
    widthDp: Float,
    heightDp: Float,
    designWidthDp: Float,
    designHeightDp: Float,
    val type: Type,
    /** A lock-screen strip has no business growing into headlines. */
    maxScale: Float = 2.2f,
) {
    val width = (widthDp - padH(widthDp) * 2f).coerceAtLeast(1f)
    val height = (heightDp - padV(heightDp) * 2f).coerceAtLeast(1f)

    /** What a line of text has of [width]. See [GLANCE_TEXT_SLACK]. */
    val lineWidth = (width - GLANCE_TEXT_SLACK).coerceAtLeast(1f)

    /**
     * How much bigger than the design this cell is. Because type grows by
     * 1 + (scale - 1) * 0.6, the width limit inverts exactly that law rather than
     * guessing at headroom — [designWidthDp] is the width the layout needs at 1.
     */
    val scale = run {
        val r = width / designWidthDp
        val widthLimit = 1f + (r - 1f) / 0.6f
        minOf(height / designHeightDp, widthLimit).coerceIn(1f, maxScale)
    }

    /** Type grows more slowly than the box, so a large cell is not all numerals. */
    fun text(base: Float) = base * (1f + (scale - 1f) * 0.6f)

    /** Gaps track the box. */
    fun space(base: Float) = base * scale

    /** Bars and strokes sit between the two. */
    fun stroke(base: Float) = base * (1f + (scale - 1f) * 0.5f)

    /** The dp a line of [sp] type occupies, at the reader's text size. */
    fun lineH(sp: Float) = type.height(sp)

    /** How far a stack has to shrink to stand in [room]. See [shrinkInto]. */
    fun squeeze(room: Float = height, needed: (k: Float) -> Float) = shrinkInto(room, needed)
}

/**
 * The factor at which what is [needed] fits into [room]: one where it does anyway. It is asked
 * for again at each size, because type is not half as wide at half its sp: from Android 14 on,
 * large type is enlarged less than small type is.
 */
internal fun shrinkInto(room: Float, needed: (k: Float) -> Float): Float {
    var k = 1f
    repeat(12) {
        val over = needed(k) / room
        if (over <= 1f) return k
        k = k / over * 0.998f
    }
    return k
}

/**
 * What a row of Glance text loses to Glance itself.
 *
 * Every [androidx.glance.text.Text] becomes a TextView inside wrappers of Glance's
 * own, and a column measured as "the cell, less the picture, less the spacer" comes
 * out a few dp narrower than that on the device. Measured off the rendered pixels of
 * a 186x106 dp strip, where the arithmetic said 84.6 dp and the TextView was given
 * 80.9. Reserving it is cheaper than an ellipsis.
 */
internal const val GLANCE_TEXT_SLACK = 6f

/**
 * A bitmap's pixel size: the box it will be drawn into, at the screen's own density,
 * so an ImageView has nothing left to scale. The callers make that exact rather than
 * approximate by fixing the height of every row around the picture, so the weight the
 * picture takes is the height it was drawn for.
 */
internal class Render(widthDp: Float, heightDp: Float, density: Float) {
    val scale: Float
    val width: Int
    val height: Int

    init {
        val w = widthDp * density
        val h = heightDp * density
        // A widget's RemoteViews travel over an IPC transaction. Above this a picture
        // is drawn smaller and scaled up, which is softer than it should be but still
        // a great deal better than not arriving.
        val k = if (w * h > BUDGET_PX) sqrt(BUDGET_PX / (w * h)) else 1f
        scale = density * k
        width = (widthDp * scale).roundToInt().coerceAtLeast(1)
        height = (heightDp * scale).roundToInt().coerceAtLeast(1)
    }

    companion object {
        private const val BUDGET_PX = 600_000f
    }
}
