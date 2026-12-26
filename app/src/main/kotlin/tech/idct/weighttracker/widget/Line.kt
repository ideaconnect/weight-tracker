package tech.idct.weighttracker.widget

/** What becomes of a part when its line does not fit at the size the reader asked for. */
internal enum class Keep(
    /** How far the line may shrink, on all its parts at once, to keep this one. */
    val floor: Float,
) {
    /** An extra: given up before the others have to become noticeably smaller for it. */
    IF_ROOM(0.9f),

    /** Given up rather than printed at under three fifths of its size. */
    IF_LEGIBLE(0.6f),

    /** Never given up. It shrinks as far as it must. */
    ALWAYS(0.6f),
}

/**
 * One figure of a line. [texts] are the same fact at falling lengths, and the first that fits
 * is the one printed.
 */
internal class Part(
    val texts: List<String>,
    val sp: Float,
    val keep: Keep,
    val medium: Boolean = false,
    /** The space in front of it, in dp, when it is not the first. */
    val gap: Float = 0f,
    val floor: Float = keep.floor,
) {
    constructor(
        text: String, sp: Float, keep: Keep, medium: Boolean = false, gap: Float = 0f, floor: Float = keep.floor,
    ) : this(listOf(text), sp, keep, medium, gap, floor)
}

/** What was made of a line: the parts left, their texts, and the one factor on all their sizes. */
internal class Line(val k: Float, private val shown: Map<Part, String>, private val type: Type) {

    fun text(part: Part): String? = shown[part]

    operator fun contains(part: Part) = part in shown

    fun sp(part: Part) = part.sp * k

    /** The dp it takes across, with its gaps. */
    val width: Float get() = gaps(shown) + type.ink(shown, k)

    /** Whether every part left is as large as it has to be. */
    val legible: Boolean get() = shown.keys.all { k >= type.floor(it) }
}

/** No text is ever this small on purpose: the figures on the charts' axes are 9.5. */
private const val SMALLEST_DP = 8.5f

private fun Type.floor(part: Part) = maxOf(part.floor, SMALLEST_DP / size(part.sp)).coerceAtMost(1f)

private fun Type.ink(shown: Map<Part, String>, k: Float) =
    shown.entries.sumOf { (part, text) -> width(text, part.sp * k, part.medium).toDouble() }.toFloat()

private fun gaps(shown: Map<Part, String>) = shown.keys.drop(1).sumOf { it.gap.toDouble() }.toFloat()

/**
 * The one rule for a line of figures that may be too long for its [room], in dp: it shrinks a
 * little, then it says its parts shorter, then it gives them up, the least important first.
 * A part comes out whole or not at all. Nothing ends in dots.
 */
internal fun Type.fit(parts: List<Part>, room: Float): Line {
    var shown = parts.associateWith { it.texts.first() }
    while (true) {
        val k = shrinkInto((room - gaps(shown)).coerceAtLeast(1f)) { ink(shown, it) }
        val line = Line(k, shown, this)
        if (line.legible) return line
        shown = lessOf(shown) ?: return line
    }
}

/** The line with one part shorter or gone, or null when there is nothing left to give. */
private fun lessOf(shown: Map<Part, String>): Map<Part, String>? {
    val byWorth = shown.keys.sortedBy { it.keep }
    byWorth.firstOrNull { it.texts.last() != shown[it] }?.let { part ->
        return shown + (part to part.texts[part.texts.indexOf(shown[part]) + 1])
    }
    val least = byWorth.first()
    return if (least.keep == Keep.ALWAYS) null else shown - least
}
