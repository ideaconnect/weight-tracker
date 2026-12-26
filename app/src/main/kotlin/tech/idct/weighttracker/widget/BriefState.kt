package tech.idct.weighttracker.widget

import androidx.compose.runtime.Composable
import androidx.compose.ui.unit.dp
import androidx.glance.GlanceModifier
import androidx.glance.layout.Alignment
import androidx.glance.layout.Column
import androidx.glance.layout.Row
import androidx.glance.layout.Spacer
import androidx.glance.layout.fillMaxSize
import androidx.glance.layout.fillMaxWidth
import androidx.glance.layout.height
import androidx.glance.text.TextAlign
import androidx.glance.unit.ColorProvider
import tech.idct.weighttracker.domain.Units
import tech.idct.weighttracker.ui.Format

/*
 * What a widget shows when it has no picture to show: a weight, the goal beside it, and one
 * line that says why and what a tap does.
 */

/**
 * What [BriefState] needs of a widget: what a lock takes away, the box its type scales in and
 * the sizes its own header has, so that a 4x4 without its chart still reads like a 4x4.
 */
class BriefDesign(
    val missing: String,
    val designWidthDp: Float,
    val designHeightDp: Float,
    val weightSp: Float,
    val noteSp: Float,
    val maxScale: Float = 2.2f,
)

/**
 * §8 puts the widgets behind the unlock, and this is what is left when it is not
 * bought — or when it lapses, or when a backup is restored onto a phone without it.
 *
 * It used to be a centred "Widgets locked · Tap to unlock" on every size: a 4x4 of
 * nothing, a blank white card where a chart had been. That is what makes somebody
 * remove the widget rather than unlock it, and it tells them nothing at all.
 *
 * So it keeps the widget's shape and shows the free facts. Today's weight is free on
 * the home screen already, so showing it here leaks nothing §8 sells; the goal goes
 * beside it where there is room; and where the chart or the ring would be there is
 * one line saying which of them the unlock buys. Nothing paid appears — no chart, no
 * ring, no bar, no percentage, no energy figure — and nothing carries the status
 * colour, which is §6's and belongs to a plan being tracked rather than to an advert.
 */
@Composable
internal fun LockedState(data: WidgetData, look: WidgetLook, design: BriefDesign) =
    BriefState(
        data, look, design,
        notes = listOf("Unlock for ${design.missing}", "Tap to unlock", "Unlock"),
    )

/**
 * A plan that is over without its goal, on every size: the weight, the goal, and what to do.
 * A chart, a ring or a bar would go on measuring against a line that has been out of reach
 * for a week, or against a date gone by. Tapping opens Home, where the next plan is offered.
 */
@Composable
internal fun OverState(data: WidgetData, look: WidgetLook, design: BriefDesign) {
    val stopped = data.stats?.stopped == true
    val ending = if (stopped) Format.STOPPED else Format.DATE_PASSED
    BriefState(
        data, look, design,
        // The last is for a strip at large type, where the weight leaves room for little.
        notes = listOf("$ending. $TAP_FOR_NEW", ending, if (stopped) "Stopped" else "Date passed"),
        noteColour = look.colour { behindColor },
        details = { note ->
            listOfNotNull(
                // What to do about it, on the tiles too narrow to say both at once.
                TAP_FOR_NEW.takeIf { it !in note },
                data.stats?.suggestion?.let { "Suggested: " + Format.suggestedGoal(it, data.unit) },
                data.stats?.takeIf { !stopped }?.let { Format.remaining(it, data.unit) },
            )
        },
    )
}

private const val TAP_FOR_NEW = "Tap for a new plan"

/** Unlocked and nothing to draw yet: the weight, where there is one, and what to do. */
@Composable
internal fun NoPlanState(data: WidgetData, look: WidgetLook, design: BriefDesign) =
    BriefState(
        data, look, design,
        notes = listOf("No plan yet. Tap to set a goal", "Tap to set a goal", "Set a goal"),
        noteColour = look.colour { onTrack },
    )

/** How the lines of a [BriefState] came out, at the type sizes they really have. */
internal class BriefLayout(
    private val c: Cell,
    design: BriefDesign,
    weight: String?,
    goal: String?,
    notes: List<String>,
    details: (note: String) -> List<String>,
) {
    val gap = c.space(5f)

    private val weightSp = c.text(design.weightSp)
    private val noteSp = c.text(design.noteSp)
    private val stacked = c.squeeze(room = c.height - gap) { c.lineH(weightSp * it) + c.lineH(noteSp * it) }

    /** One row where two will not fit, which is a lock-screen strip at large type. */
    val oneRow = weight != null && stacked < Keep.ALWAYS.floor

    private val k = when {
        weight == null -> c.squeeze { c.lineH(noteSp * it) }
        oneRow -> c.squeeze { c.lineH(weightSp * it) }
        else -> stacked
    }

    val weight = Part(weight.orEmpty(), weightSp * k, Keep.ALWAYS, medium = true)
    val goal = Part(goal.orEmpty(), noteSp * k, Keep.IF_ROOM, gap = c.space(8f))

    // The note gives up words before it gives up much of its size, but it is never left out.
    val note = Part(notes, noteSp * k, Keep.ALWAYS, gap = c.space(8f), floor = NOTE_FLOOR)

    /** The weight's own row, with the goal beside it or, on a strip, the note. */
    val top = c.type.fit(
        when {
            weight == null -> emptyList()
            oneRow -> listOf(this.weight, note)
            goal == null -> listOf(this.weight)
            else -> listOf(this.weight, this.goal)
        },
        c.lineWidth,
    )
    val under = c.type.fit(listOf(note), c.lineWidth)

    /** How many whole lines the height has room for beside those two. */
    private val spare = if (oneRow) 0 else {
        val used = (if (weight == null) 0f else c.lineH(weightSp * k) + gap) + c.lineH(noteSp * k)
        ((c.height - used) / (c.lineH(noteSp * k) + gap)).toInt().coerceAtLeast(0)
    }

    /** The goal on a line of its own, where the weight leaves it no room. */
    val goalBelow: Pair<Line, Part>? =
        goal?.takeIf { spare > 0 && this.goal !in top }?.let(::ownLine)?.takeIf { (line, part) -> part in line }

    val details: List<Pair<Line, Part>> = details(under.text(note).orEmpty())
        .map(::ownLine)
        .filter { (line, part) -> part in line }
        .take(if (goalBelow == null) spare else spare - 1)

    private fun ownLine(text: String) =
        Part(text, noteSp * k, Keep.IF_ROOM, floor = NOTE_FLOOR).let { c.type.fit(listOf(it), c.lineWidth) to it }

    private companion object {
        const val NOTE_FLOOR = 0.85f
    }
}

@Composable
private fun BriefState(
    data: WidgetData,
    look: WidgetLook,
    design: BriefDesign,
    /** The same line at falling lengths; the longest that fits is the one drawn. */
    notes: List<String>,
    noteColour: ColorProvider = look.colour { muted },
    /** Lines to follow the one drawn, each only where the cell has the room. */
    details: (note: String) -> List<String> = { emptyList() },
) {
    val goalKg = data.plan?.targetKg
    val b = BriefLayout(
        cell(design.designWidthDp, design.designHeightDp, design.maxScale), design,
        weight = data.latestKg?.let { Units.formatWithUnit(it, data.unit) },
        goal = goalKg?.let { Format.goalLabel(it, data.unit) },
        notes, details,
    )
    val muted = look.colour { muted }
    val goalSpoken = goalKg?.let { "goal " + Units.formatWithUnit(it, data.unit) }
    val unsaid = goalSpoken.takeIf { b.goal !in b.top && b.goalBelow == null }

    Column(
        modifier = GlanceModifier.fillMaxSize(),
        horizontalAlignment = Alignment.Start,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Row(
            modifier = GlanceModifier.fillMaxWidth(),
            verticalAlignment = if (b.oneRow) Alignment.CenterVertically else Alignment.Bottom,
        ) {
            Figure(
                b.top, b.weight, look.colour { onSurface },
                spoken = data.latestKg?.let { spokenWeight(it, data.unit, listOfNotNull(unsaid)) },
            )
            // Two texts and no separator: "·" is one of the glyphs that a reader would hear
            // spelled out, and a row needs none.
            Push(b.top, b.goal)
            Figure(b.top, b.goal, muted, align = TextAlign.End, spoken = goalSpoken)
            Push(b.top, b.note)
            Figure(b.top, b.note, noteColour, align = TextAlign.End)
        }
        if (b.oneRow) return@Column
        if (b.weight in b.top) Spacer(GlanceModifier.height(b.gap.dp))
        b.goalBelow?.let { (line, part) ->
            Figure(line, part, muted, spoken = goalSpoken)
            Spacer(GlanceModifier.height(b.gap.dp))
        }
        Figure(b.under, b.note, noteColour)
        b.details.forEach { (line, part) ->
            Spacer(GlanceModifier.height(b.gap.dp))
            Figure(line, part, muted)
        }
    }
}
