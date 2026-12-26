package tech.idct.weighttracker.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.paneTitle
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import tech.idct.weighttracker.domain.Units
import tech.idct.weighttracker.domain.WeightEntry
import tech.idct.weighttracker.domain.WeightUnit
import tech.idct.weighttracker.ui.Format
import tech.idct.weighttracker.ui.HealthState
import tech.idct.weighttracker.ui.components.OverScreen
import tech.idct.weighttracker.ui.components.PrimaryButton
import tech.idct.weighttracker.ui.components.QuietButton
import tech.idct.weighttracker.ui.components.ScrollOverButtons
import tech.idct.weighttracker.ui.components.WtIcons
import tech.idct.weighttracker.ui.components.pane
import tech.idct.weighttracker.ui.components.readAloud
import tech.idct.weighttracker.ui.theme.RobotoMono
import tech.idct.weighttracker.ui.theme.WtDimens
import tech.idct.weighttracker.ui.theme.WtTheme
import tech.idct.weighttracker.widget.WidgetKind
import java.time.LocalDateTime
import java.util.Locale

/** A question in the middle of the window. What it holds is a [DialogPanel]; see [OverScreen]. */
@Composable
fun <T : Any> DialogScaffold(open: T?, onDismiss: () -> Unit, content: @Composable (T) -> Unit) {
    OverScreen(open, onDismiss) { drawn ->
        Box(
            modifier = Modifier
                .align(Alignment.Center)
                .windowInsetsPadding(WindowInsets.safeDrawing)
                .padding(horizontal = 26.dp, vertical = 16.dp)
                .widthIn(max = WtDimens.contentWidth),
        ) { content(drawn) }
    }
}

/** The same for a question that is always the same. */
@Composable
fun DialogScaffold(visible: Boolean, onDismiss: () -> Unit, content: @Composable () -> Unit) =
    DialogScaffold(Unit.takeIf { visible }, onDismiss) { content() }

/**
 * One dialog: an icon, [title], the text under it, whatever else [content] adds, and [buttons],
 * which are handed over by themselves so that they stay in sight. See [ScrollOverButtons].
 */
@Composable
fun DialogPanel(
    icon: ImageVector,
    title: String,
    text: String,
    buttons: @Composable ColumnScope.() -> Unit,
    iconTint: Color = WtTheme.colors.onTrack,
    content: @Composable ColumnScope.() -> Unit = {},
) {
    val colors = WtTheme.colors
    val shape = RoundedCornerShape(28.dp)
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(shape)
            .background(colors.surface)
            .border(WtDimens.hairline, colors.outline, shape)
            .pane(Format.aloud(title))
            .padding(horizontal = 22.dp, vertical = 24.dp),
    ) {
        ScrollOverButtons(gap = 15.dp, buttons = buttons) {
            IconTile(icon, iconTint)
            Text(
                title,
                style = TextStyle(fontSize = 20.sp, lineHeight = 26.sp),
                color = colors.onSurface,
                modifier = Modifier.padding(top = 16.dp, bottom = 8.dp).readAloud(title),
            )
            Text(
                text,
                style = TextStyle(fontSize = 13.5.sp, lineHeight = 21.sp),
                color = colors.muted,
                modifier = Modifier.readAloud(text),
            )
            content()
        }
    }
}

@Composable
internal fun IconTile(icon: ImageVector, tint: Color) {
    val colors = WtTheme.colors
    Box(
        modifier = Modifier
            .size(44.dp)
            .clip(RoundedCornerShape(13.dp))
            .background(colors.surfaceAlt)
            .border(WtDimens.hairline, colors.outline, RoundedCornerShape(13.dp)),
        contentAlignment = Alignment.Center,
    ) {
        Icon(icon, contentDescription = null, modifier = Modifier.size(23.dp), tint = tint)
    }
}

/**
 * Section 8 Locked behaviour: tapping a locked preview opens a dialog that names
 * the widget, says it needs the one-time unlock, notes that the unlock covers all
 * sizes and removes ads, and offers the purchase.
 */
@Composable
fun WidgetInfoDialog(
    kind: WidgetKind,
    unlocked: Boolean,
    onPrimary: () -> Unit,
    onDismiss: () -> Unit,
) {
    val colors = WtTheme.colors
    DialogPanel(
        icon = if (unlocked) WtIcons.AddToHomeScreen else WtIcons.Lock,
        iconTint = if (unlocked) colors.onTrack else colors.muted,
        title = if (unlocked) "Add the ${kind.title}" else "Widgets are part of the unlock",
        text = if (unlocked) {
            "It reads the same plan and updates after every sync, manual or background."
        } else {
            "The ${kind.title} needs the one-time unlock before it can go on your home " +
                "screen. The unlock covers every size and removes the ad banner."
        },
        buttons = {
            PrimaryButton(
                label = if (unlocked) "Add to home screen" else "Unlock widgets",
                icon = if (unlocked) WtIcons.Add else WtIcons.LockOpen,
                onClick = onPrimary,
            )
            QuietButton(if (unlocked) "Close" else "Not now", onClick = onDismiss)
        },
    ) {
        Column(
            modifier = Modifier
                .padding(top = 16.dp)
                .fillMaxWidth()
                .clip(RoundedCornerShape(WtDimens.rowRadius))
                .background(colors.outline)
                .border(WtDimens.hairline, colors.outline, RoundedCornerShape(WtDimens.rowRadius)),
        ) {
            InfoRow(WtIcons.TouchApp, "Long-press the home screen → Widgets → Weight Tracker")
        }
    }
}

@Composable
private fun InfoRow(icon: ImageVector, text: String) {
    val colors = WtTheme.colors
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .background(colors.surfaceAlt)
            .padding(horizontal = 14.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(11.dp),
    ) {
        Icon(icon, contentDescription = null, modifier = Modifier.size(19.dp), tint = colors.muted)
        Text(text, style = TextStyle(fontSize = 12.5.sp, lineHeight = 18.sp), color = colors.onSurface)
    }
}

@Composable
fun ConfirmDeleteEntryDialog(
    entry: WeightEntry,
    unit: WeightUnit,
    health: HealthState,
    onConfirm: () -> Unit,
    onDismiss: () -> Unit,
) {
    val colors = WtTheme.colors
    DialogPanel(
        icon = WtIcons.Delete,
        iconTint = colors.behind,
        title = "Delete ${entry.date.format(Format.isoDate)}?",
        text = Format.deleteDayNote(entry, unit, health),
        buttons = {
            PrimaryButton(
                label = "Delete this entry",
                icon = WtIcons.Delete,
                background = colors.behind,
                contentColor = colors.background,
                onClick = onConfirm,
            )
            QuietButton("Keep it", onClick = onDismiss)
        },
    )
}

@Composable
fun ConfirmDeleteDialog(
    signedIn: Boolean,
    healthAvailable: Boolean,
    onConfirm: () -> Unit,
    onDismiss: () -> Unit,
) {
    val colors = WtTheme.colors
    DialogPanel(
        icon = WtIcons.DeleteForever,
        iconTint = colors.behind,
        title = "Delete every entry and your plan?",
        text = Format.deleteAllNote(signedIn, healthAvailable),
        buttons = {
            PrimaryButton(
                label = "Delete everything",
                icon = WtIcons.DeleteForever,
                background = colors.behind,
                contentColor = colors.background,
                onClick = onConfirm,
            )
            QuietButton("Keep my data", onClick = onDismiss)
        },
    )
}

/** Section 7 Reminder: a preview of the notification itself, as it will stand there [at] its time. */
@Composable
fun NotificationPreview(
    at: LocalDateTime,
    title: String,
    body: String,
    lastKnownKg: Float?,
    unit: WeightUnit,
    quickLog: Boolean,
    onDismiss: () -> Unit,
) {
    val colors = WtTheme.colors
    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(Color(0xE0000000))
            .semantics { paneTitle = "Preview of the notification" }
            .clickable(
                interactionSource = remember { MutableInteractionSource() },
                indication = null,
                onClickLabel = "Close the preview",
                onClick = onDismiss,
            )
            .windowInsetsPadding(WindowInsets.safeDrawing),
        contentAlignment = Alignment.TopCenter,
    ) {
        Column(
            modifier = Modifier
                .widthIn(max = WtDimens.contentWidth)
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 12.dp)
                .padding(top = 16.dp, bottom = 10.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth().padding(horizontal = 8.dp, vertical = 4.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Text(
                    at.format(
                        java.time.format.DateTimeFormatter.ofPattern("EEE, d MMM", java.util.Locale.US)
                    ),
                    style = TextStyle(fontSize = 12.5.sp),
                    color = Color(0xCCEDEDED),
                )
                Text(
                    at.format(tech.idct.weighttracker.ui.Format.clock),
                    style = TextStyle(fontSize = 12.5.sp),
                    color = Color(0xCCEDEDED),
                )
            }
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(22.dp))
                    .background(colors.surface)
                    .border(WtDimens.hairline, colors.outline, RoundedCornerShape(22.dp))
                    .padding(horizontal = 16.dp, vertical = 15.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(9.dp)) {
                    Box(Modifier.size(18.dp).clip(RoundedCornerShape(5.dp)).background(colors.onTrack))
                    Text(
                        "Weight Tracker",
                        style = TextStyle(fontSize = 11.5.sp, fontWeight = FontWeight.Medium),
                        color = colors.muted,
                    )
                    Text(
                        "· now",
                        style = TextStyle(fontSize = 11.5.sp),
                        color = colors.muted,
                        modifier = Modifier.semantics { contentDescription = "now" },
                    )
                }
                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text(
                        title,
                        style = TextStyle(fontSize = 15.sp, fontWeight = FontWeight.Medium),
                        color = colors.onSurface,
                    )
                    Text(
                        body,
                        style = TextStyle(fontSize = 13.5.sp, lineHeight = 20.sp),
                        color = colors.muted,
                    )
                }
                if (quickLog) {
                    Row(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Box(
                            modifier = Modifier
                                .weight(1f)
                                .height(42.dp)
                                .clip(RoundedCornerShape(21.dp))
                                .background(colors.surfaceAlt)
                                .border(WtDimens.hairline, colors.outline, RoundedCornerShape(21.dp))
                                .padding(horizontal = 15.dp),
                            contentAlignment = Alignment.CenterStart,
                        ) {
                            Text(
                                lastKnownKg?.let {
                                    tech.idct.weighttracker.domain.Units.formatWithUnit(it, unit)
                                } ?: unit.label,
                                style = TextStyle(fontFamily = RobotoMono, fontSize = 13.5.sp),
                                color = colors.muted,
                            )
                        }
                        Box(
                            modifier = Modifier
                                .height(42.dp)
                                .clip(RoundedCornerShape(21.dp))
                                .background(colors.onTrack)
                                .padding(horizontal = 17.dp),
                            contentAlignment = Alignment.Center,
                        ) {
                            Text(
                                "Log",
                                style = TextStyle(fontSize = 13.sp, fontWeight = FontWeight.Medium),
                                color = colors.onAccent,
                            )
                        }
                    }
                }
                Row(horizontalArrangement = Arrangement.spacedBy(18.dp), modifier = Modifier.padding(top = 2.dp)) {
                    Text(
                        "Open app",
                        style = TextStyle(fontSize = 12.5.sp, fontWeight = FontWeight.Medium),
                        color = colors.onTrack,
                    )
                    Text(
                        "Snooze 1h",
                        style = TextStyle(fontSize = 12.5.sp, fontWeight = FontWeight.Medium),
                        color = colors.muted,
                    )
                }
            }
            Spacer(Modifier.weight(1f))
            Text(
                "Tap anywhere to close the preview",
                style = TextStyle(fontSize = 11.5.sp),
                color = Color(0x8CEDEDED),
                textAlign = TextAlign.Center,
                modifier = Modifier.fillMaxWidth(),
            )
        }
    }
}
