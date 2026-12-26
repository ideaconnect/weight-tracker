package tech.idct.weighttracker.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import tech.idct.weighttracker.domain.PlanState
import tech.idct.weighttracker.domain.SuggestedPlan
import tech.idct.weighttracker.domain.Units
import tech.idct.weighttracker.ui.AppUiState
import tech.idct.weighttracker.ui.Format
import tech.idct.weighttracker.ui.components.BothEnds
import tech.idct.weighttracker.ui.components.PrimaryButton
import tech.idct.weighttracker.ui.components.WtCard
import tech.idct.weighttracker.ui.components.WtIcons
import tech.idct.weighttracker.ui.components.WtProgressBar
import tech.idct.weighttracker.ui.components.WtRow
import tech.idct.weighttracker.ui.components.WtRowGroup
import tech.idct.weighttracker.ui.components.lineWidth
import tech.idct.weighttracker.ui.components.onItsLine
import tech.idct.weighttracker.ui.components.page
import tech.idct.weighttracker.ui.theme.RobotoMono
import tech.idct.weighttracker.ui.theme.WtDimens
import tech.idct.weighttracker.ui.theme.WtTheme

/**
 * Section 7 Plan: start / now / target across the top, progress bar, then lost so
 * far, left to go, needed per day, needed per week, on pace, and a closing
 * sentence comparing the user's pace to the plan's. The last of those is
 * [Format.ON_PACE]: the projected finish is named the same on all three surfaces
 * that print it.
 */
@Composable
fun PlanScreen(
    state: AppUiState,
    onEdit: () -> Unit,
    onNewPlan: () -> Unit,
    onStartSuggested: (SuggestedPlan) -> Unit,
    onLog: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val colors = WtTheme.colors
    val unit = state.settings.unit
    val stats = state.stats

    Column(
        modifier = modifier
            .page(rememberScrollState())
            .padding(horizontal = WtDimens.screenPadding)
            .padding(bottom = 20.dp),
        verticalArrangement = Arrangement.spacedBy(WtDimens.cardGap),
    ) {
        Row(
            // The button beside the title reaches into the space above it, so that is the row's own.
            modifier = Modifier.fillMaxWidth().padding(horizontal = 2.dp).padding(top = 12.dp, bottom = 2.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text("Plan", style = MaterialTheme.typography.titleLarge, color = colors.onSurface)
            // A finished plan is not a plan to edit: editing keeps the pinned origin,
            // so both endings, and a plan that has stopped, lead to the restart flow
            // the trophy and the missed screen already use.
            val finished = stats != null && stats.state != PlanState.RUNNING
            Box(
                modifier = Modifier
                    // No higher than the title, or that stands lower here than on the other tabs.
                    .onItsLine(reach = 12.dp)
                    .height(WtDimens.touchTarget)
                    // §12's 44 dp in both directions: the height was set and the width
                    // left to the word, and "Edit" is 29 dp of it.
                    .widthIn(min = WtDimens.touchTarget)
                    .clickable(role = Role.Button, onClick = if (finished) onNewPlan else onEdit)
                    .padding(horizontal = 4.dp),
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    when {
                        stats == null -> "Set"
                        finished -> "New plan"
                        else -> "Edit"
                    },
                    style = TextStyle(fontSize = 12.5.sp, fontWeight = FontWeight.Medium),
                    color = colors.onTrack,
                )
            }
        }

        if (stats == null) {
            WtCard(radius = WtDimens.cardRadiusLarge, contentPadding = 20.dp) {
                Text("No plan yet", style = MaterialTheme.typography.titleMedium, color = colors.onSurface)
                Spacer(Modifier.height(7.dp))
                Text(
                    "Pick a target weight. You can fix a date, fix a weekly pace, or leave it open-ended.",
                    style = TextStyle(fontSize = 13.5.sp, lineHeight = 20.sp),
                    color = colors.muted,
                )
                Spacer(Modifier.height(16.dp))
                PrimaryButton("Set a goal", onClick = onEdit, icon = WtIcons.Flag, height = 46.dp)
            }
            return@Column
        }

        if (stats.missed) MissedPlanCard(stats, unit, onNewPlan)
        stats.suggestion?.let { suggested ->
            StoppedPlanCard(stats, suggested, unit, onLog, onStart = onStartSuggested, onChange = onNewPlan)
        }

        WtCard(radius = WtDimens.cardRadiusLarge, contentPadding = 18.dp) {
            PlanPoints(
                listOf(
                    PlanPoint("Start", Units.formatWithUnit(stats.startKg, unit), stats.startDate.format(Format.isoDate)),
                    PlanPoint(
                        "Now",
                        Units.format(stats.currentKg, unit),
                        (stats.lastEntryDate ?: state.today).format(Format.isoDate),
                        now = true,
                    ),
                    PlanPoint(
                        "Target",
                        Units.formatWithUnit(stats.targetKg, unit),
                        stats.targetDate?.format(Format.isoDate) ?: "no date",
                    ),
                )
            )

            Spacer(Modifier.height(16.dp))
            WtProgressBar(stats.progress, height = 8.dp)
            Spacer(Modifier.height(16.dp))

            WtRowGroup(radius = WtDimens.rowRadius) {
                // lostKg is already in the plan's own direction, so a negative value is
                // ground given back either way. Only the word has to change: "Lost so
                // far 2.0 kg" for someone whose goal is to gain read as the opposite.
                StatLine(
                    if (stats.direction < 0f) "Gained so far" else "Lost so far",
                    Units.formatWithUnit(stats.lostKg, unit),
                    valueColor = if (stats.lostKg < 0f && !Units.isNoChange(stats.lostKg, unit)) colors.behind
                    else colors.onTrack,
                )
                if (stats.reached) StatLine("Against the goal", Format.aheadLine(stats, unit))
                else StatLine("Left to go", Units.formatWithUnit(stats.leftKg, unit))
                StatLine("Needed per day", Format.neededPerDay(stats, unit))
                StatLine("Needed per week", Format.neededPerWeek(stats, unit))
                StatLine(
                    Format.ON_PACE,
                    stats.projectedFinish?.format(Format.isoDate) ?: "—",
                    valueColor = WtTheme.accent,
                )
            }

            Spacer(Modifier.height(16.dp))
            Text(
                Format.planNote(stats, unit),
                style = TextStyle(fontSize = 12.5.sp, lineHeight = 19.sp),
                color = colors.muted,
            )
        }
    }
}

/** Where the plan began, where it stands or where it goes: a weight and its day. */
private data class PlanPoint(val label: String, val weight: String, val date: String, val now: Boolean = false) {
    val weightStyle
        get() = if (now) TextStyle(fontSize = 22.sp, fontWeight = FontWeight.Medium, letterSpacing = (-0.4).sp)
        else TextStyle(fontSize = 17.sp)
}

private val pointLabel = TextStyle(fontSize = 11.5.sp)
private val pointDate = TextStyle(fontFamily = RobotoMono, fontSize = 11.sp)

/**
 * The three of them across the card, with a line from one to the next. Each has the width of its
 * widest figure, because an equal share of the card is less than a date needs on a 360 dp phone.
 * Where the card has not got that much, they stand under each other.
 */
@Composable
private fun PlanPoints(points: List<PlanPoint>) {
    val measurer = rememberTextMeasurer()
    BoxWithConstraints(Modifier.fillMaxWidth()) {
        val figures = points.sumOf { point ->
            maxOf(
                measurer.lineWidth(point.label, pointLabel),
                measurer.lineWidth(point.weight, point.weightStyle),
                measurer.lineWidth(point.date, pointDate),
            )
        }
        val lines = with(LocalDensity.current) { MIN_LINE.roundToPx() } * (points.size - 1)
        if (figures + lines <= constraints.maxWidth) PointsAcross(points) else PointsBelow(points)
    }
}

/** The shortest line between two points, with the space at its ends. */
private val MIN_LINE = 20.dp

@Composable
private fun PointsAcross(points: List<PlanPoint>) {
    Row(verticalAlignment = Alignment.Bottom) {
        points.forEachIndexed { i, point ->
            if (i > 0) {
                Box(
                    modifier = Modifier
                        .weight(1f)
                        .padding(horizontal = 8.dp)
                        .padding(bottom = 8.dp)
                        .height(1.dp)
                        .background(WtTheme.colors.outline)
                )
            }
            Column(
                horizontalAlignment = when (i) {
                    0 -> Alignment.Start
                    points.lastIndex -> Alignment.End
                    else -> Alignment.CenterHorizontally
                },
                verticalArrangement = Arrangement.spacedBy(3.dp),
            ) {
                PointLabel(point)
                PointFigures(point)
            }
        }
    }
}

@Composable
private fun PointsBelow(points: List<PlanPoint>) {
    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        points.forEach { point ->
            BothEnds {
                PointLabel(point)
                Column(horizontalAlignment = Alignment.End) { PointFigures(point) }
            }
        }
    }
}

@Composable
private fun PointLabel(point: PlanPoint) = Text(
    point.label,
    style = pointLabel,
    color = if (point.now) WtTheme.colors.onTrack else WtTheme.colors.muted,
)

@Composable
private fun PointFigures(point: PlanPoint) {
    Text(point.weight, style = point.weightStyle, color = WtTheme.colors.onSurface)
    Text(point.date, style = pointDate, color = WtTheme.colors.muted)
}

@Composable
private fun StatLine(
    label: String,
    value: String,
    valueColor: androidx.compose.ui.graphics.Color = WtTheme.colors.onSurface,
) {
    WtRow(
        background = WtTheme.colors.surfaceAlt,
        horizontalPadding = 15.dp,
        verticalPadding = 13.dp,
    ) {
        Text(
            label,
            style = TextStyle(fontSize = 13.5.sp),
            color = WtTheme.colors.muted,
            modifier = Modifier.weight(1f),
        )
        Text(
            value,
            style = TextStyle(fontSize = 13.5.sp, fontWeight = FontWeight.Medium),
            color = valueColor,
        )
    }
}
