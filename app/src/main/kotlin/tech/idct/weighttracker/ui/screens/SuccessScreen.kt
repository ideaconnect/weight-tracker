package tech.idct.weighttracker.ui.screens

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import tech.idct.weighttracker.domain.Units
import tech.idct.weighttracker.ui.AppUiState
import tech.idct.weighttracker.ui.components.PrimaryButton
import tech.idct.weighttracker.ui.components.SecondaryButton
import tech.idct.weighttracker.ui.components.WtCard
import tech.idct.weighttracker.ui.components.WtIcons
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

    Box(
        modifier = modifier
            .fillMaxSize()
            .background(colors.background)
            // An ending is a takeover, not a layer: the home screen is still
            // composed underneath it, and without this a tap that misses a button
            // here lands on whatever happens to be behind — including, since a
            // lapsed plan puts the same offer on a card down there, a second copy
            // of this screen's own button.
            .clickable(
                interactionSource = remember { MutableInteractionSource() },
                indication = null,
                onClick = {},
            ),
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 26.dp)
                .padding(top = 64.dp, bottom = 30.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Box(
                modifier = Modifier
                    .size(128.dp)
                    .background(colors.surfaceAlt, CircleShape)
                    .border(WtDimens.hairline, colors.outline, CircleShape),
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    WtIcons.Trophy,
                    contentDescription = "Trophy",
                    modifier = Modifier.size(64.dp),
                    tint = colors.onTrack,
                )
            }
            Spacer(Modifier.height(28.dp))
            Text(
                "You did it",
                style = TextStyle(
                    fontSize = 34.sp,
                    lineHeight = 40.sp,
                    fontWeight = FontWeight.Light,
                    letterSpacing = (-1).sp,
                ),
                color = colors.onSurface,
            )
            Spacer(Modifier.height(10.dp))
            Box(Modifier.width(52.dp).height(2.dp).background(colors.onTrack))
            Spacer(Modifier.height(14.dp))
            Text(
                "Congratulations — you reached " +
                    "${Units.format(stats.plan.targetKg, unit)} ${unit.label}.",
                style = TextStyle(fontSize = 15.sp, lineHeight = 23.sp),
                color = colors.muted,
                textAlign = TextAlign.Center,
            )
            Spacer(Modifier.height(28.dp))
            WtCard(contentPadding = 18.dp) {
                Row(modifier = Modifier.fillMaxWidth()) {
                    PlanFigure(
                        label = "STARTED AT",
                        value = Units.format(stats.plan.startKg, unit),
                        suffix = unit.label,
                        modifier = Modifier.weight(1f),
                    )
                    PlanFigure(
                        label = "NOW",
                        value = Units.format(stats.currentKg, unit),
                        suffix = unit.label,
                        modifier = Modifier.weight(1f),
                    )
                    PlanFigure(
                        label = "DAYS",
                        // Not the days until this screen was opened: a goal reached by a
                        // background sync is often seen later.
                        value = (stats.daysToReach ?: 1).toString(),
                        suffix = "",
                        modifier = Modifier.weight(1f),
                    )
                }
            }
            Spacer(Modifier.weight(1f))
            Spacer(Modifier.height(32.dp))
            PrimaryButton(
                "Set a new goal",
                onClick = onNewGoal,
                icon = WtIcons.Flag,
                modifier = Modifier.testTag("success-new-goal"),
            )
            Spacer(Modifier.height(10.dp))
            SecondaryButton("Keep tracking", onClick = onDismiss)
        }
    }
}

/** One of the three figures across an ending screen; shared with [MissedScreen]. */
@Composable
internal fun PlanFigure(
    label: String,
    value: String,
    suffix: String,
    modifier: Modifier = Modifier,
    valueColor: androidx.compose.ui.graphics.Color = WtTheme.colors.onSurface,
) {
    val colors = WtTheme.colors
    Column(modifier = modifier, horizontalAlignment = Alignment.CenterHorizontally) {
        Text(
            label,
            style = TextStyle(fontSize = 10.5.sp, letterSpacing = 0.4.sp),
            color = colors.muted,
        )
        Spacer(Modifier.height(6.dp))
        Row(verticalAlignment = Alignment.Bottom) {
            Text(
                value,
                style = TextStyle(fontFamily = RobotoMono, fontSize = 20.sp),
                color = valueColor,
            )
            if (suffix.isNotEmpty()) {
                Spacer(Modifier.width(3.dp))
                Text(
                    suffix,
                    style = TextStyle(fontSize = 11.sp),
                    color = colors.muted,
                    modifier = Modifier.padding(bottom = 2.dp),
                )
            }
        }
    }
}
