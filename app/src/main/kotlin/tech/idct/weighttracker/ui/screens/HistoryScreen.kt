package tech.idct.weighttracker.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import tech.idct.weighttracker.domain.EntrySource
import tech.idct.weighttracker.domain.HistoryRow
import tech.idct.weighttracker.domain.Units
import tech.idct.weighttracker.domain.WeightEntry
import tech.idct.weighttracker.domain.WeightUnit
import tech.idct.weighttracker.domain.historyByWeek
import tech.idct.weighttracker.ui.AppUiState
import tech.idct.weighttracker.ui.Format
import tech.idct.weighttracker.ui.Tone
import tech.idct.weighttracker.ui.components.BothEnds
import tech.idct.weighttracker.ui.components.WtRowGroup
import tech.idct.weighttracker.ui.components.centred
import tech.idct.weighttracker.ui.theme.RobotoMono
import tech.idct.weighttracker.ui.theme.WtDimens
import tech.idct.weighttracker.ui.theme.WtTheme
import tech.idct.weighttracker.ui.theme.of

/**
 * Section 7 History: grouped by week, newest first. Each group header shows the
 * date range and the weekly average.
 */
@Composable
fun HistoryScreen(
    state: AppUiState,
    healthAvailable: Boolean,
    onEdit: (WeightEntry) -> Unit,
    modifier: Modifier = Modifier,
) {
    val colors = WtTheme.colors
    val unit = state.settings.unit
    // Null without a goal: then no way is the right one.
    val direction = state.stats?.direction
    val weeks = remember(state.entries, unit) { historyByWeek(state.entries, unit) }

    LazyColumn(
        modifier = modifier.fillMaxSize(),
        contentPadding = androidx.compose.foundation.layout.PaddingValues(
            start = WtDimens.screenPadding,
            end = WtDimens.screenPadding,
            top = 10.dp,
            bottom = 20.dp,
        ),
        verticalArrangement = Arrangement.spacedBy(WtDimens.cardGap),
    ) {
        item {
            BothEnds(Modifier.centred(WtDimens.contentWidth - WtDimens.screenPadding * 2).padding(horizontal = 2.dp, vertical = 2.dp)) {
                Text("History", style = MaterialTheme.typography.titleLarge, color = colors.onSurface)
                Text(
                    "${state.entries.size} " + if (state.entries.size == 1) "entry" else "entries",
                    style = TextStyle(fontSize = 12.sp),
                    color = colors.muted,
                )
            }
        }

        if (weeks.isEmpty()) {
            item {
                Column(
                    modifier = Modifier
                        .centred(WtDimens.contentWidth - WtDimens.screenPadding * 2)
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(WtDimens.cardRadiusLarge))
                        .background(colors.surface)
                        .border(
                            WtDimens.hairline,
                            colors.outline,
                            RoundedCornerShape(WtDimens.cardRadiusLarge),
                        )
                        .padding(24.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    Text("Nothing logged yet", style = MaterialTheme.typography.titleMedium, color = colors.onSurface)
                    Text(
                        if (healthAvailable) {
                            "Weights you log, and any Health Connect fills in, appear here week by week."
                        } else {
                            "Weights you log appear here week by week."
                        },
                        style = TextStyle(fontSize = 13.sp, lineHeight = 19.sp),
                        color = colors.muted,
                        textAlign = androidx.compose.ui.text.style.TextAlign.Center,
                    )
                }
            }
        }

        items(weeks, key = { it.monday.toEpochDay() }) { week ->
            WtRowGroup(Modifier.centred(WtDimens.contentWidth - WtDimens.screenPadding * 2)) {
                BothEnds(
                    Modifier
                        .semantics(mergeDescendants = true) {
                            heading()
                            contentDescription = Format.spokenWeek(week, unit)
                        }
                        .background(colors.surfaceAlt)
                        .padding(horizontal = 14.dp, vertical = 9.dp),
                ) {
                    Text(
                        Format.weekDays(week),
                        style = TextStyle(
                            fontSize = 11.5.sp,
                            fontWeight = FontWeight.Medium,
                            letterSpacing = 0.3.sp,
                        ),
                        color = colors.onSurface,
                    )
                    Text(
                        "avg ${Units.formatWithUnit(week.averageKg, unit)}",
                        style = TextStyle(fontFamily = RobotoMono, fontSize = 11.5.sp),
                        color = colors.muted,
                    )
                }
                week.rows.forEach { row ->
                    EntryRow(row, unit, Format.changeTone(row.changeKg, direction, unit), onClick = { onEdit(row.entry) })
                }
            }
        }
    }
}

@Composable
private fun EntryRow(row: HistoryRow, unit: WeightUnit, tone: Tone, onClick: () -> Unit) {
    val colors = WtTheme.colors
    // What does not fit the line goes on to a second one, the badge first.
    FlowRow(
        modifier = Modifier
            .fillMaxWidth()
            // §12's 44 dp, which the padding alone left two short.
            .heightIn(min = WtDimens.touchTarget)
            .background(colors.surface)
            .clip(RoundedCornerShape(0.dp))
            .clickable(onClickLabel = "edit", onClick = onClick)
            // Four fragments placed in a line — a date with no year, a weight with no
            // unit, a signed delta, a source word — are read out one after another as
            // "09-08, 79.2, minus 0.2, Manual". Merged, the row is a sentence.
            .semantics(mergeDescendants = true) {
                contentDescription = Format.spokenEntry(row, unit)
            }
            .padding(horizontal = 14.dp, vertical = 12.dp),
        itemVerticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp, Alignment.End),
        verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        Text(
            row.entry.date.format(Format.monthDay),
            style = TextStyle(fontFamily = RobotoMono, fontSize = 12.5.sp),
            color = colors.muted,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            // Fixed dp against sp text wraps a date onto two lines at a large font
            // scale; the spacer below absorbs whatever these need.
            modifier = Modifier.widthIn(min = 50.dp),
        )
        Text(
            Units.format(row.entry.kg, unit),
            style = TextStyle(fontSize = 15.sp),
            color = colors.onSurface,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.widthIn(min = 56.dp),
        )
        // Section 7: day-over-day delta, green towards the goal, amber away from it.
        Text(
            row.changeKg?.let { Units.formatSigned(it, unit) } ?: "—",
            style = TextStyle(fontFamily = RobotoMono, fontSize = 12.5.sp),
            color = colors.of(tone),
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.widthIn(min = 52.dp),
        )
        Spacer(Modifier.weight(1f))
        Box(
            modifier = Modifier
                .clip(RoundedCornerShape(9.dp))
                .background(if (row.entry.source == EntrySource.MANUAL) colors.surface else colors.surfaceAlt)
                .border(WtDimens.hairline, colors.outline, RoundedCornerShape(9.dp))
                .padding(horizontal = 8.dp, vertical = 3.dp),
        ) {
            Text(
                if (row.entry.source == EntrySource.MANUAL) "Manual" else "Sync",
                style = TextStyle(fontSize = 10.sp, fontWeight = FontWeight.Medium),
                color = colors.muted,
                maxLines = 1,
                softWrap = false,
            )
        }
    }
}
