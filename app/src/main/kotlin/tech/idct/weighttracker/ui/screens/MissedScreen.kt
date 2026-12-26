package tech.idct.weighttracker.ui.screens

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import tech.idct.weighttracker.domain.PlanMath
import tech.idct.weighttracker.domain.PlanStats
import tech.idct.weighttracker.domain.SuggestedPlan
import tech.idct.weighttracker.domain.Units
import tech.idct.weighttracker.domain.WeightUnit
import tech.idct.weighttracker.ui.AppUiState
import tech.idct.weighttracker.ui.Format
import tech.idct.weighttracker.ui.components.PrimaryButton
import tech.idct.weighttracker.ui.components.SecondaryButton
import tech.idct.weighttracker.ui.components.WtCard
import tech.idct.weighttracker.ui.components.WtIcons
import tech.idct.weighttracker.ui.theme.WtDimens
import tech.idct.weighttracker.ui.theme.WtTheme

/**
 * The other ending: the target date came and went with the goal not reached. Shown
 * once per plan, on the same terms as [SuccessScreen], and drawn as its counterpart
 * so the two endings are plainly the same kind of moment.
 *
 * §12 says the app never congratulates or scolds, and this is the harder half of
 * that rule to keep. So the screen states what happened, prints the ground that was
 * actually covered — which on a missed plan is usually most of it — and offers the
 * one thing worth offering: the same goal, on a schedule that starts today. Nothing
 * here calls it a failure, because the weight that was lost was not lost by mistake.
 */
@Composable
fun MissedScreen(
    state: AppUiState,
    onDismiss: () -> Unit,
    onNewPlan: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val colors = WtTheme.colors
    val stats = state.stats ?: return
    val unit = state.settings.unit

    BackHandler { onDismiss() }

    EndingScreen(
        // Amber, the one colour §6 spends on being behind — and a calendar
        // with the day struck out, because what ran out was the time.
        icon = WtIcons.DatePassed,
        iconDescription = "Target date passed",
        iconSize = 60.dp,
        color = colors.behind,
        title = "Time is up",
        text = "Your plan ran to ${stats.targetDate?.format(Format.isoDate) ?: "its date"} " +
            "and ended ${Units.formatWithUnit(stats.endedShortKg, unit)} short of " +
            "${Units.format(stats.targetKg, unit)} ${unit.label}.",
        figures = listOf(
            PlanFigure("STARTED AT", Units.format(stats.startKg, unit), unit.label),
            PlanFigure(
                if (stats.direction < 0f) "GAINED" else "LOST",
                Units.format(stats.lostKg, unit),
                unit.label,
                color = if (stats.lostKg > 0f) colors.onTrack else colors.behind,
            ),
            PlanFigure("STILL TO GO", Units.format(stats.leftKg, unit), unit.label),
        ),
        note = "A new plan keeps the same goal and starts from what you weigh today, " +
            "so the ground you covered is not given back.",
        modifier = modifier,
    ) {
        PrimaryButton(
            "New plan for ${Units.formatWithUnit(stats.targetKg, unit)}",
            onClick = onNewPlan,
            icon = WtIcons.Restart,
            modifier = Modifier.testTag("missed-new-plan"),
        )
        SecondaryButton("Keep tracking", onClick = onDismiss)
    }
}

/**
 * The plan's other ending, in the same card shape.
 *
 * A reached plan is not over — it becomes a plan to hold, and holding it is what
 * the app then reports. But after a fortnight of that there is a question worth
 * asking, and nobody was asking it: Home kept "Goal reached" on screen for as long
 * as the plan existed, with no way on except the Plan screen's header.
 *
 * The offer is an offer. Nothing about it is amber, nothing about it says the hold
 * is finished, and ignoring it changes nothing — §12's rule that the app never
 * scolds covers being pestered as much as being told off. It lives beside
 * [MissedPlanCard] because the two are the same shape: an ending, in a sentence,
 * with the one thing to do about it under it.
 */
@Composable
fun HeldGoalCard(stats: PlanStats, unit: WeightUnit, onNewGoal: () -> Unit) {
    val colors = WtTheme.colors
    WtCard(contentPadding = 15.dp) {
        Row(verticalAlignment = Alignment.Top, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            Icon(
                WtIcons.Trophy,
                contentDescription = null,
                modifier = Modifier.size(21.dp),
                tint = colors.onTrack,
            )
            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text(
                    Format.heldHeadline(stats),
                    style = TextStyle(fontSize = 14.sp, fontWeight = FontWeight.Medium),
                    color = colors.onSurface,
                )
                Text(
                    Format.heldNote(stats, unit),
                    style = TextStyle(fontSize = 12.5.sp, lineHeight = 19.sp),
                    color = colors.muted,
                )
            }
        }
        Spacer(Modifier.height(13.dp))
        PrimaryButton(
            "Set a new goal",
            onClick = onNewGoal,
            icon = WtIcons.Flag,
            height = 46.dp,
        )
    }
}

/**
 * A plan that has stopped, and the one to start instead. It stands where the chart
 * stood: a line that has been out of reach for a week has nothing left to say about
 * today, and drawing it only squeezes the readings into a corner of the plot.
 *
 * The next plan is offered as numbers rather than as an errand — goal, date, pace
 * and what it asks for in energy — so taking it is one tap, and [onChange] opens the
 * editor on the same figures for somebody who wants others.
 *
 * Without a weight from today or yesterday the first thing to do is to step on the scale:
 * it may well pick the old plan up again, and any other plan has to start from it.
 */
@Composable
fun StoppedPlanCard(
    stats: PlanStats,
    suggested: SuggestedPlan,
    unit: WeightUnit,
    onLog: () -> Unit,
    onStart: (SuggestedPlan) -> Unit,
    onChange: () -> Unit,
) {
    val colors = WtTheme.colors
    WtCard(radius = WtDimens.cardRadiusLarge, contentPadding = 18.dp, modifier = Modifier.testTag("stopped-plan")) {
        Row(verticalAlignment = Alignment.Top, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            Icon(
                WtIcons.DatePassed,
                contentDescription = null,
                modifier = Modifier.size(21.dp),
                tint = colors.behind,
            )
            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text(
                    Format.STOPPED,
                    style = TextStyle(fontSize = 15.sp, fontWeight = FontWeight.Medium),
                    color = colors.onSurface,
                )
                Text(
                    Format.stoppedNote(stats, unit),
                    style = TextStyle(fontSize = 12.5.sp, lineHeight = 19.sp),
                    color = colors.muted,
                )
            }
        }
        if (!stats.weighedLately) {
            Spacer(Modifier.height(16.dp))
            PrimaryButton("Log today's weight", onClick = onLog, icon = WtIcons.Add, height = 46.dp)
        }
        Spacer(Modifier.height(16.dp))
        Box(Modifier.fillMaxWidth().height(1.dp).background(colors.outline))
        Spacer(Modifier.height(16.dp))
        Text("Suggested plan", style = TextStyle(fontSize = 11.5.sp), color = colors.muted)
        Spacer(Modifier.height(5.dp))
        Text(
            Format.suggestedGoal(suggested, unit),
            style = TextStyle(fontSize = 20.sp, lineHeight = 26.sp, letterSpacing = (-0.3).sp),
            color = colors.onSurface,
        )
        Spacer(Modifier.height(5.dp))
        Text(
            Format.suggestedPace(suggested, unit),
            style = TextStyle(fontSize = 12.5.sp, lineHeight = 19.sp),
            color = colors.muted,
        )
        val asked = PlanMath.stats(suggested.plan, emptyList(), suggested.plan.startDate)
        Format.draftEnergy(asked)?.let { line ->
            val spoken = Format.spokenDraftEnergy(asked) ?: line
            Text(
                line,
                style = TextStyle(fontSize = 12.5.sp, lineHeight = 19.sp),
                color = colors.muted,
                modifier = Modifier.semantics { contentDescription = spoken },
            )
        }
        Spacer(Modifier.height(16.dp))
        val start = { onStart(suggested) }
        if (stats.weighedLately) {
            PrimaryButton("Start this plan", onClick = start, icon = WtIcons.Restart, height = 46.dp)
        } else {
            SecondaryButton("Start this plan", onClick = start, icon = WtIcons.Restart, height = 46.dp)
        }
        Spacer(Modifier.height(10.dp))
        SecondaryButton("Change it", onClick = onChange, height = 46.dp)
    }
}

/**
 * The same fact as [MissedScreen], in a card, for after the screen has been
 * dismissed: the plan is over and the way on is a new one. It sits on Home and on
 * the Plan screen because those are where somebody comes back to a lapsed plan,
 * and without it "Target date has passed" is a statement with nothing to do about it.
 */
@Composable
fun MissedPlanCard(stats: PlanStats, unit: WeightUnit, onNewPlan: () -> Unit) {
    val colors = WtTheme.colors
    WtCard(contentPadding = 15.dp) {
        Row(verticalAlignment = Alignment.Top, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            Icon(
                WtIcons.DatePassed,
                contentDescription = null,
                modifier = Modifier.size(21.dp),
                tint = colors.behind,
            )
            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text(
                    Format.DATE_PASSED,
                    style = TextStyle(fontSize = 14.sp, fontWeight = FontWeight.Medium),
                    color = colors.onSurface,
                )
                Text(
                    "The plan ran to ${stats.targetDate?.format(Format.isoDate) ?: "its date"} " +
                        "and ended ${Units.formatWithUnit(stats.endedShortKg, unit)} short. A new plan " +
                        "keeps the goal and starts from today.",
                    style = TextStyle(fontSize = 12.5.sp, lineHeight = 19.sp),
                    color = colors.muted,
                )
            }
        }
        Spacer(Modifier.height(13.dp))
        PrimaryButton(
            "New plan for ${Units.formatWithUnit(stats.targetKg, unit)}",
            onClick = onNewPlan,
            icon = WtIcons.Restart,
            height = 46.dp,
        )
    }
}
