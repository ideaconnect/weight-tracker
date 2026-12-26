package tech.idct.weighttracker.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import tech.idct.weighttracker.BuildConfig
import tech.idct.weighttracker.domain.ThemeChoice
import tech.idct.weighttracker.domain.WeightUnit
import tech.idct.weighttracker.ui.AppUiState
import tech.idct.weighttracker.ui.Format
import tech.idct.weighttracker.ui.HealthState
import tech.idct.weighttracker.ui.SyncState
import tech.idct.weighttracker.ui.components.LabelledRow
import tech.idct.weighttracker.ui.components.SectionLabel
import tech.idct.weighttracker.ui.components.SegmentedControl
import tech.idct.weighttracker.ui.components.WtBadge
import tech.idct.weighttracker.ui.components.WtIcons
import tech.idct.weighttracker.ui.components.WtRowGroup
import tech.idct.weighttracker.ui.components.page
import tech.idct.weighttracker.ui.theme.RobotoMono
import tech.idct.weighttracker.ui.theme.WtDimens
import tech.idct.weighttracker.ui.theme.WtTheme

/** Section 7 Settings. */
@Composable
fun SettingsScreen(
    state: AppUiState,
    health: HealthState,
    /** The reminder is on but Android will not show it (notifications blocked). */
    reminderBlocked: Boolean = false,
    /** The backup and this phone differ, and nobody has said which copy to keep. */
    backupPaused: Boolean = false,
    /** When the backup was made, and when it was last known to be complete. */
    lastBackupAt: Long? = null,
    lastGoodBackupAt: Long? = null,
    onUnit: (WeightUnit) -> Unit,
    onTheme: (ThemeChoice) -> Unit,
    onHealthConnect: () -> Unit,
    onBackgroundSync: () -> Unit,
    onReminder: () -> Unit,
    onAccount: () -> Unit,
    onExportCsv: () -> Unit,
    onWidgets: () -> Unit,
    /** Where the law lets the reader change what they answered about ads; null elsewhere. */
    onAdChoices: (() -> Unit)? = null,
    /** Google's form takes a moment to arrive. */
    adChoicesOpening: Boolean = false,
    onDeleteAll: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val colors = WtTheme.colors
    val settings = state.settings
    val onOpen = health.syncOnOpen(settings)
    val inBackground = health.syncInBackground(settings)

    Column(
        modifier = modifier
            .page(rememberScrollState())
            .padding(horizontal = WtDimens.screenPadding)
            .padding(top = 10.dp, bottom = 24.dp),
        verticalArrangement = Arrangement.spacedBy(WtDimens.cardGap + 2.dp),
    ) {
        Text(
            "Settings",
            style = MaterialTheme.typography.titleLarge,
            color = colors.onSurface,
            modifier = Modifier.padding(start = 2.dp, top = 2.dp),
        )

        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            SectionLabel("UNITS")
            SegmentedControl(
                options = listOf("Kilograms", "Pounds"),
                selectedIndex = if (settings.unit == WeightUnit.KG) 0 else 1,
                onSelect = { onUnit(if (it == 0) WeightUnit.KG else WeightUnit.LB) },
            )
        }

        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            SectionLabel("APPEARANCE")
            SegmentedControl(
                options = listOf("Dark", "Light", "System"),
                selectedIndex = when (settings.theme) {
                    ThemeChoice.DARK -> 0
                    ThemeChoice.LIGHT -> 1
                    ThemeChoice.SYSTEM -> 2
                },
                onSelect = {
                    onTheme(
                        when (it) {
                            0 -> ThemeChoice.DARK
                            1 -> ThemeChoice.LIGHT
                            else -> ThemeChoice.SYSTEM
                        }
                    )
                },
            )
            Text(
                "Dark uses true black so AMOLED panels can switch pixels off.",
                style = TextStyle(fontSize = 11.5.sp, lineHeight = 16.sp),
                color = colors.muted,
                modifier = Modifier.padding(start = 4.dp),
            )
        }

        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            SectionLabel("DATA")
            WtRowGroup {
                if (health.available) {
                    LabelledRow(
                        WtIcons.EcgHeart, "Health Connect",
                        note = Format.healthRow(onOpen),
                        onClick = onHealthConnect,
                    ) {
                        WtBadge(
                            label = if (onOpen == SyncState.ON) "Connected" else "Off",
                            contentColor = if (onOpen == SyncState.ON) colors.onTrack else colors.muted,
                        )
                    }
                    LabelledRow(
                        WtIcons.Sync, "Background sync",
                        note = Format.backgroundRow(onOpen, inBackground),
                        onClick = onBackgroundSync,
                    ) {
                        WtBadge(
                            label = if (inBackground == SyncState.ON) "On" else "Off",
                            contentColor = if (inBackground == SyncState.ON) colors.onTrack else colors.muted,
                        )
                    }
                }
                LabelledRow(WtIcons.Notifications, "Daily reminder", onClick = onReminder) {
                    Text(
                        Format.reminderLine(settings, reminderBlocked),
                        style = TextStyle(fontFamily = RobotoMono, fontSize = 13.sp),
                        color = colors.muted,
                        modifier = if (!reminderBlocked) Modifier else Modifier.semantics {
                            contentDescription =
                                "${settings.reminderTime.format(Format.clock)}, notifications blocked"
                        },
                    )
                }
                LabelledRow(
                    WtIcons.AccountCircle, "Account & backup",
                    note = Format.accountLine(
                        settings, backupPaused, lastBackupAt, lastGoodBackupAt, state.today,
                    ),
                    onClick = onAccount,
                ) {
                    Text(
                        when {
                            settings.signedInEmail == null -> "Sign in"
                            backupPaused -> "Choose"
                            else -> "Manage"
                        },
                        style = TextStyle(fontSize = 12.5.sp, fontWeight = FontWeight.Medium),
                        color = colors.onTrack,
                    )
                }
                LabelledRow(WtIcons.Download, "Export CSV", onClick = onExportCsv) {
                    Text(
                        "${state.entries.size} " + if (state.entries.size == 1) "entry" else "entries",
                        style = TextStyle(fontSize = 12.5.sp),
                        color = colors.muted,
                    )
                }
            }
        }

        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            SectionLabel("WIDGETS & ADS")
            WtRowGroup {
                LabelledRow(
                    WtIcons.Widgets, if (state.unlocked) "Widgets unlocked" else "Widgets & no ads",
                    // Section 10: the same wording in all three places.
                    note = if (state.unlocked) "Ad banner is off. Thanks." else "One payment, no subscription",
                    onClick = onWidgets, verticalPadding = 15.dp,
                ) {
                    if (state.unlocked) {
                        WtBadge("Active", contentColor = colors.onTrack)
                    } else {
                        WtBadge(
                            "Unlock",
                            contentColor = colors.onAccent,
                            background = colors.onTrack,
                            borderColor = colors.onTrack,
                        )
                    }
                }
                if (onAdChoices != null) {
                    LabelledRow(
                        WtIcons.Tune, "Ad privacy choices",
                        note = if (adChoicesOpening) "Opening…" else "What Google may use for the banner",
                        onClick = onAdChoices, verticalPadding = 15.dp,
                    )
                }
            }
        }

        val shape = RoundedCornerShape(WtDimens.cardRadius)
        LabelledRow(
            WtIcons.DeleteForever, "Delete all data",
            danger = true,
            modifier = Modifier.clip(shape).border(WtDimens.hairline, colors.outline, shape),
            background = colors.background,
            verticalPadding = 15.dp,
            onClick = onDeleteAll,
        ) {
            Text("Can't be undone", style = TextStyle(fontSize = 11.5.sp), color = colors.muted)
        }

        Text(
            "Weight Tracker ${BuildConfig.VERSION_NAME} · 2026",
            style = TextStyle(fontSize = 11.sp),
            color = colors.muted,
            modifier = Modifier
                .fillMaxWidth()
                .padding(top = 4.dp)
                .semantics { contentDescription = "Weight Tracker, version ${BuildConfig.VERSION_NAME}, 2026" },
            textAlign = androidx.compose.ui.text.style.TextAlign.Center,
        )
    }
}
