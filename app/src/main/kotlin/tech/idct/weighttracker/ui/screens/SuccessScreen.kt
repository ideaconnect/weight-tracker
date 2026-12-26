package tech.idct.weighttracker.ui.screens

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import tech.idct.weighttracker.domain.Units
import tech.idct.weighttracker.ui.AppUiState
import tech.idct.weighttracker.ui.components.BothEnds
import tech.idct.weighttracker.ui.components.PrimaryButton
import tech.idct.weighttracker.ui.components.SecondaryButton
import tech.idct.weighttracker.ui.components.WtCard
import tech.idct.weighttracker.ui.components.WtIcons
import tech.idct.weighttracker.ui.components.lineWidth
import tech.idct.weighttracker.ui.components.page
import tech.idct.weighttracker.ui.components.pane
import tech.idct.weighttracker.ui.theme.RobotoMono
import tech.idct.weighttracker.ui.theme.WtDimens
import tech.idct.weighttracker.ui.theme.WtTheme

/**
 * The finish line: shown once, the moment a logged weight crosses the plan's
 * target. The numbers do the talking — start, target, days — and the user
 * chooses whether the story continues with a new goal or just keeps logging.
 */
@Composable
fun SuccessScreen(
    state: AppUiState,
    onDismiss: () -> Unit,
    onNewGoal: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val colors = WtTheme.colors
    val stats = state.stats ?: return
    val unit = state.settings.unit

    BackHandler { onDismiss() }

    EndingScreen(
        icon = WtIcons.Trophy,
        iconDescription = "Trophy",
        iconSize = 64.dp,
        color = colors.onTrack,
        title = "You did it",
        text = "Congratulations — you reached " +
            "${Units.format(stats.plan.targetKg, unit)} ${unit.label}.",
        figures = listOf(
            PlanFigure("STARTED AT", Units.format(stats.plan.startKg, unit), unit.label),
            PlanFigure("NOW", Units.format(stats.currentKg, unit), unit.label),
            // Not the days until this screen was opened: a goal reached by a
            // background sync is often seen later.
            PlanFigure("DAYS", (stats.daysToReach ?: 1).toString()),
        ),
        modifier = modifier,
    ) {
        PrimaryButton(
            "Set a new goal",
            onClick = onNewGoal,
            icon = WtIcons.Flag,
            modifier = Modifier.testTag("success-new-goal"),
        )
        SecondaryButton("Keep tracking", onClick = onDismiss)
    }
}

/**
 * Either ending: what happened, in a picture, a sentence and three figures, and the way on.
 *
 * An ending is a takeover, not a layer: the home screen is still composed underneath it, and
 * [pane] is what keeps a tap that misses a button here from landing on whatever is behind —
 * including, since a lapsed plan puts the same offer on a card down there, a second copy of
 * this screen's own button.
 */
@Composable
internal fun EndingScreen(
    icon: ImageVector,
    iconDescription: String,
    iconSize: Dp,
    color: Color,
    title: String,
    text: String,
    figures: List<PlanFigure>,
    modifier: Modifier = Modifier,
    note: String? = null,
    buttons: @Composable ColumnScope.() -> Unit,
) {
    val colors = WtTheme.colors
    Column(
        modifier = modifier
            .background(colors.background)
            .pane(title)
            .windowInsetsPadding(WindowInsets.safeDrawing)
            .page(rememberScrollState(), width = WtDimens.readingWidth)
            .padding(horizontal = 26.dp)
            .padding(top = 36.dp, bottom = 10.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Box(
            modifier = Modifier
                .size(128.dp)
                .background(colors.surfaceAlt, CircleShape)
                .border(WtDimens.hairline, colors.outline, CircleShape),
            contentAlignment = Alignment.Center,
        ) {
            Icon(icon, contentDescription = iconDescription, modifier = Modifier.size(iconSize), tint = color)
        }
        Spacer(Modifier.height(28.dp))
        Text(
            title,
            style = TextStyle(
                fontSize = 34.sp,
                lineHeight = 40.sp,
                fontWeight = FontWeight.Light,
                letterSpacing = (-1).sp,
            ),
            color = colors.onSurface,
        )
        Spacer(Modifier.height(10.dp))
        Box(Modifier.width(52.dp).height(2.dp).background(color))
        Spacer(Modifier.height(14.dp))
        Text(
            text,
            style = TextStyle(fontSize = 15.sp, lineHeight = 23.sp),
            color = colors.muted,
            textAlign = TextAlign.Center,
        )
        Spacer(Modifier.height(28.dp))
        WtCard(contentPadding = 18.dp) { PlanFigures(figures) }
        if (note != null) {
            Spacer(Modifier.height(16.dp))
            Text(
                note,
                style = TextStyle(fontSize = 13.sp, lineHeight = 20.sp),
                color = colors.muted,
                textAlign = TextAlign.Center,
            )
        }
        Spacer(Modifier.weight(1f))
        Spacer(Modifier.height(30.dp))
        Column(verticalArrangement = Arrangement.spacedBy(10.dp), content = buttons)
    }
}

/** One of the three figures across an ending. */
internal data class PlanFigure(
    val label: String,
    val value: String,
    val unit: String = "",
    /** Null is the colour of the text around it. */
    val color: Color? = null,
)

private val figureLabel = TextStyle(fontSize = 10.5.sp, letterSpacing = 0.4.sp)
private val figureValue = TextStyle(fontFamily = RobotoMono, fontSize = 20.sp)
private val figureUnit = TextStyle(fontSize = 11.sp)
private val figureGap = 3.dp
private val betweenFigures = 8.dp

/** Three columns, or three lines where a third of the card is too narrow for a figure and its unit. */
@Composable
private fun PlanFigures(figures: List<PlanFigure>) {
    val measurer = rememberTextMeasurer()
    BoxWithConstraints(Modifier.fillMaxWidth()) {
        val (gap, between) = with(LocalDensity.current) { figureGap.roundToPx() to betweenFigures.roundToPx() }
        val third = constraints.maxWidth / figures.size - between
        val fit = figures.all {
            measurer.lineWidth(it.label, figureLabel) <= third &&
                measurer.lineWidth(it.value, figureValue) + gap + measurer.lineWidth(it.unit, figureUnit) <= third
        }
        if (fit) {
            Row {
                figures.forEach { figure ->
                    Column(Modifier.weight(1f), horizontalAlignment = Alignment.CenterHorizontally) {
                        FigureLabel(figure)
                        Spacer(Modifier.height(6.dp))
                        FigureValue(figure)
                    }
                }
            }
        } else {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                figures.forEach { figure ->
                    BothEnds {
                        FigureLabel(figure)
                        FigureValue(figure)
                    }
                }
            }
        }
    }
}

@Composable
private fun FigureLabel(figure: PlanFigure) =
    Text(figure.label, style = figureLabel, color = WtTheme.colors.muted)

@Composable
private fun FigureValue(figure: PlanFigure) {
    Row(horizontalArrangement = Arrangement.spacedBy(figureGap)) {
        Text(
            figure.value,
            style = figureValue,
            color = figure.color ?: WtTheme.colors.onSurface,
            modifier = Modifier.alignByBaseline(),
        )
        if (figure.unit.isNotEmpty()) {
            Text(
                figure.unit,
                style = figureUnit,
                color = WtTheme.colors.muted,
                modifier = Modifier.alignByBaseline(),
            )
        }
    }
}
