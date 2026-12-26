package tech.idct.weighttracker.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import tech.idct.weighttracker.domain.Plan
import tech.idct.weighttracker.domain.PlanMath
import tech.idct.weighttracker.ui.AppUiState
import tech.idct.weighttracker.ui.Format
import tech.idct.weighttracker.ui.components.PrimaryButton
import tech.idct.weighttracker.ui.components.WtBadge
import tech.idct.weighttracker.ui.components.WtCard
import tech.idct.weighttracker.ui.components.WtIcons
import tech.idct.weighttracker.ui.components.page
import tech.idct.weighttracker.ui.components.readAloud
import tech.idct.weighttracker.ui.theme.DarkWtColors
import tech.idct.weighttracker.ui.theme.WtDimens
import tech.idct.weighttracker.ui.theme.WtTheme
import tech.idct.weighttracker.widget.SamplePlan
import tech.idct.weighttracker.widget.WidgetData
import tech.idct.weighttracker.widget.WidgetKind

/**
 * Section 7 Widgets: live previews of every widget on a wallpaper backdrop,
 * each labelled with its size and marked Locked until purchase. Tapping any
 * preview opens the explainer dialog.
 */
@Composable
fun WidgetsScreen(
    state: AppUiState,
    onTapWidget: (WidgetKind) -> Unit,
    onUnlock: () -> Unit,
    onSetGoal: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val colors = WtTheme.colors
    val dark = colors == DarkWtColors
    val shown = remember(state.plan, state.entries, state.today, state.settings.unit, dark) {
        previewed(state, dark)
    }
    val locked = !state.unlocked

    Column(
        modifier = modifier
            .background(colors.wall)
            .page(rememberScrollState())
            .padding(horizontal = WtDimens.screenPadding)
            .padding(top = 10.dp, bottom = 24.dp),
        verticalArrangement = Arrangement.spacedBy(WtDimens.cardGap + 2.dp),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth().padding(horizontal = 2.dp, vertical = 2.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.Top,
        ) {
            // The text gives way to the button beside it, or a narrow screen has no button.
            Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                Text(
                    "Widgets",
                    style = TextStyle(fontSize = 20.sp, fontWeight = FontWeight.Medium, letterSpacing = (-0.3).sp),
                    color = colors.onSurface,
                )
                // The dot separates two facts to the eye and is punctuation to a
                // reader, exactly as on the widgets themselves.
                val subtitle = if (locked) {
                    "Preview · unlock to place them"
                } else {
                    "Unlocked · ads off"
                }
                Text(
                    subtitle,
                    style = TextStyle(fontSize = 12.sp),
                    color = colors.muted,
                    modifier = Modifier.readAloud(subtitle),
                )
            }
            if (locked) {
                // §12's 44 dp to hit, around the 34 dp the design draws.
                Box(
                    modifier = Modifier
                        .clip(RoundedCornerShape(WtDimens.touchTarget / 2))
                        .clickable(role = Role.Button, onClick = onUnlock)
                        .height(WtDimens.touchTarget),
                    contentAlignment = Alignment.Center,
                ) {
                    Box(
                        modifier = Modifier
                            .height(34.dp)
                            .clip(RoundedCornerShape(17.dp))
                            .background(colors.onTrack)
                            .padding(horizontal = 15.dp),
                        contentAlignment = Alignment.Center,
                    ) {
                        Text(
                            "Unlock",
                            style = TextStyle(fontSize = 12.5.sp, fontWeight = FontWeight.Medium),
                            color = colors.onAccent,
                        )
                    }
                }
            }
        }

        // The standing note explaining the two ways to add one.
        WtCard(radius = WtDimens.rowRadius, contentPadding = 13.dp) {
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.Top) {
                Icon(
                    WtIcons.Info,
                    contentDescription = null,
                    modifier = Modifier.size(20.dp).padding(top = 1.dp),
                    tint = colors.muted,
                )
                Text(
                    listOfNotNull(
                        "Two ways to add one: long-press your home screen and pick Weight Tracker " +
                            "from the widget list, or tap a widget here and place it from the app.",
                        Format.LOCK_SCREEN_NOTE,
                        shown.note,
                    ).joinToString(" "),
                    style = TextStyle(fontSize = 12.5.sp, lineHeight = 19.sp),
                    color = colors.muted,
                )
            }
        }

        if (state.plan == null) {
            WtCard(radius = WtDimens.cardRadiusLarge, contentPadding = 20.dp) {
                Text(
                    "Set a goal first",
                    style = TextStyle(fontSize = 17.sp, fontWeight = FontWeight.Medium),
                    color = colors.onSurface,
                )
                Spacer(Modifier.height(7.dp))
                Text(
                    "Every widget shows progress against a plan, so they need a target weight " +
                        "before they have anything to draw. The ones below show a sample plan.",
                    style = TextStyle(fontSize = 13.5.sp, lineHeight = 20.sp),
                    color = colors.muted,
                )
                Spacer(Modifier.height(14.dp))
                PrimaryButton("Set a goal", onClick = onSetGoal, icon = WtIcons.Flag, height = 46.dp)
            }
        }

        WidgetKind.entries.forEach { kind ->
            WidgetSection(kind, locked, shown, onTapWidget)
        }

        if (locked) {
            Spacer(Modifier.height(4.dp))
            PrimaryButton(
                label = "Unlock widgets — one payment",
                icon = WtIcons.LockOpen,
                height = 64.dp,
                onClick = onUnlock,
            )
        }
    }
}

/** What the previews show, and the sentence that says why when it is not the reader's plan. */
private class Previewed(val data: WidgetData, val sample: Boolean = false, val note: String? = null)

/**
 * The reader's own plan, as a placed widget would draw it. A plan that stopped or ran out of
 * time leaves a widget nothing but two lines of text, so the one suggested in its place is
 * shown, or section 5's example where there is none.
 */
private fun previewed(state: AppUiState, dark: Boolean): Previewed {
    fun of(plan: Plan) = WidgetData(
        // The section says that it is locked. A picture of the lock would say nothing more.
        unlocked = true,
        unit = state.settings.unit,
        dark = dark,
        plan = plan,
        stats = PlanMath.stats(plan, state.entries, state.today),
        entries = state.entries,
        today = state.today,
    )
    val sample = SamplePlan.data(state.today, state.settings.unit, dark)
    val own = state.plan?.let(::of)
    val suggested = own?.stats?.suggestion?.plan
    return when {
        own == null -> Previewed(sample, sample = true)
        suggested != null -> Previewed(
            of(suggested),
            note = "Your plan has stopped, and the widgets say so until you start another. " +
                "These show the suggested one.",
        )
        own.overWithoutGoal -> Previewed(
            sample, sample = true,
            note = "Your plan is over, and the widgets say so until you start another. " +
                "These show a sample plan.",
        )
        else -> Previewed(own)
    }
}

@Composable
private fun WidgetSection(
    kind: WidgetKind,
    locked: Boolean,
    shown: Previewed,
    onTap: (WidgetKind) -> Unit,
) {
    val colors = WtTheme.colors
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        FlowRow(
            modifier = Modifier.padding(start = 4.dp),
            itemVerticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            Text(
                kind.sizeLabel,
                style = TextStyle(fontSize = 11.5.sp),
                color = colors.muted,
                // "4×2 · Chart" is a size and a name, written as two symbols.
                modifier = Modifier.weight(1f, fill = false).readAloud(kind.sizeLabel),
            )
            if (locked) WtBadge("Locked")
            if (shown.sample) WtBadge("Sample")
        }
        BoxWithConstraints(Modifier.fillMaxWidth()) {
            WidgetPreview(
                kind, shown.data, kind.cell(fourColumns = maxWidth),
                modifier = Modifier
                    .clip(RoundedCornerShape(WtDimens.widgetRadius))
                    .clickable { onTap(kind) }
                    .testTag("widget-${kind.name}")
                    // A reader wading through a picture of a widget is being read a thing
                    // they cannot use. The card says what it is and what tapping it does;
                    // the real widget speaks for itself once placed.
                    .clearAndSetSemantics {
                        contentDescription = "${kind.title}, preview. Tap to add it."
                    },
            )
        }
    }
}
