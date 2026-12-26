package tech.idct.weighttracker.ui.components

import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.FlowRowScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.wrapContentWidth
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.TextAutoSize
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.layout.layout
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextMeasurer
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.LineBreak
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import tech.idct.weighttracker.ui.Format
import tech.idct.weighttracker.ui.theme.WtDimens
import tech.idct.weighttracker.ui.theme.WtTheme

/** Section 12 Shape: hairline 1 px borders instead of shadows. */
@Composable
fun WtCard(
    modifier: Modifier = Modifier,
    radius: Dp = WtDimens.cardRadius,
    background: Color = WtTheme.colors.surface,
    contentPadding: Dp = 14.dp,
    onClick: (() -> Unit)? = null,
    content: @Composable ColumnScope.() -> Unit,
) {
    val shape = RoundedCornerShape(radius)
    Column(
        modifier = modifier
            .fillMaxWidth()
            .clip(shape)
            .background(background)
            .border(WtDimens.hairline, WtTheme.colors.outline, shape)
            .then(if (onClick != null) Modifier.clickable(onClick = onClick) else Modifier)
            .padding(contentPadding),
        content = content,
    )
}

/**
 * The grouped-row look used throughout: rows sit on the surface with a 1 px gap
 * that shows the outline colour through, all clipped to one rounded rectangle.
 */
@Composable
fun WtRowGroup(
    modifier: Modifier = Modifier,
    radius: Dp = WtDimens.cardRadius,
    content: @Composable ColumnScope.() -> Unit,
) {
    val shape = RoundedCornerShape(radius)
    Column(
        modifier = modifier
            .clip(shape)
            .background(WtTheme.colors.outline)
            .border(WtDimens.hairline, WtTheme.colors.outline, shape),
        verticalArrangement = Arrangement.spacedBy(WtDimens.hairline),
        content = content,
    )
}

/**
 * What stands at the end of the row goes under the words where it would leave them less than
 * their longest one: at a large text size a value took the whole row and its label none of it.
 */
@Composable
fun WtRow(
    modifier: Modifier = Modifier,
    background: Color = WtTheme.colors.surface,
    horizontalPadding: Dp = 16.dp,
    verticalPadding: Dp = 14.dp,
    onClick: (() -> Unit)? = null,
    content: @Composable RowScope.() -> Unit,
) {
    FlowRow(
        modifier = modifier
            .fillMaxWidth()
            .background(background)
            .then(if (onClick != null) Modifier.clickable(onClick = onClick) else Modifier)
            .padding(horizontal = horizontalPadding, vertical = verticalPadding),
        itemVerticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(14.dp, Alignment.End),
        verticalArrangement = Arrangement.spacedBy(6.dp),
    ) { content() }
}

/**
 * A row of Settings or of the account: what it is and what stands behind it, and at the other
 * side how it stands. The icon and the words are one item of the row. A long word such as an
 * address takes a line for itself, and would leave the icon alone above it.
 */
@Composable
fun LabelledRow(
    icon: ImageVector,
    label: String,
    modifier: Modifier = Modifier,
    note: String? = null,
    /** For what cannot be undone. */
    danger: Boolean = false,
    background: Color = WtTheme.colors.surface,
    verticalPadding: Dp = 14.dp,
    onClick: (() -> Unit)? = null,
    end: @Composable RowScope.() -> Unit = {},
) {
    val colors = WtTheme.colors
    WtRow(modifier, background, verticalPadding = verticalPadding, onClick = onClick) {
        Row(
            modifier = Modifier.weight(1f),
            horizontalArrangement = Arrangement.spacedBy(14.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Icon(icon, null, Modifier.size(21.dp), tint = if (danger) colors.behind else colors.muted)
            Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(
                    label,
                    style = TextStyle(fontSize = 14.5.sp),
                    color = if (danger) colors.behind else colors.onSurface,
                )
                if (note != null) {
                    Text(
                        note,
                        style = TextStyle(fontSize = 11.5.sp, lineHeight = 16.sp),
                        color = colors.muted,
                        modifier = Modifier.readAloud(note),
                    )
                }
            }
        }
        end()
    }
}

/** Two texts at the two ends of a line, and under each other where one line is too short for both. */
@Composable
fun BothEnds(modifier: Modifier = Modifier, content: @Composable FlowRowScope.() -> Unit) {
    FlowRow(
        modifier = modifier.fillMaxWidth(),
        horizontalArrangement = Ends,
        verticalArrangement = Arrangement.spacedBy(2.dp),
        itemVerticalAlignment = Alignment.CenterVertically,
        content = content,
    )
}

/** SpaceBetween that never lets the two touch. */
private object Ends : Arrangement.Horizontal {
    override val spacing = 12.dp

    override fun Density.arrange(
        totalSize: Int,
        sizes: IntArray,
        layoutDirection: LayoutDirection,
        outPositions: IntArray,
    ) = with(Arrangement.SpaceBetween) { arrange(totalSize, sizes, layoutDirection, outPositions) }
}

/**
 * Equal parts of one line. Where the widest of them does not fit its part there are half as many
 * in a line, and in the end one.
 */
@Composable
fun EqualParts(
    gap: Dp,
    modifier: Modifier = Modifier,
    lineGap: Dp = gap,
    content: @Composable () -> Unit,
) {
    Layout(content, modifier) { parts, constraints ->
        val space = gap.roundToPx()
        val lineSpace = lineGap.roundToPx()
        val widest = parts.maxOf { it.minIntrinsicWidth(Constraints.Infinity) }
        val perLine = listOf(parts.size, parts.size / 2, 1).first {
            it == 1 || parts.size % it == 0 && it * (widest + space) - space <= constraints.maxWidth
        }
        val width = (constraints.maxWidth - (perLine - 1) * space) / perLine
        val lines = parts.chunked(perLine).map { line ->
            val height = line.maxOf { it.minIntrinsicHeight(width) }
            line.map { it.measure(Constraints.fixed(width, height)) }
        }
        val height = lines.sumOf { it.first().height } + (lines.size - 1) * lineSpace
        layout(constraints.maxWidth, height) {
            var y = 0
            lines.forEach { line ->
                line.forEachIndexed { i, part -> part.placeRelative(i * (width + space), y) }
                y += line.first().height + lineSpace
            }
        }
    }
}

/** How wide [text] is on one line, in pixels. */
fun TextMeasurer.lineWidth(text: String, style: TextStyle): Int =
    measure(text, style, softWrap = false, maxLines = 1).size.width

/** In the middle of the window, and no wider than anybody wants to read across. */
fun Modifier.centred(width: Dp = WtDimens.contentWidth): Modifier = this
    .fillMaxWidth()
    .wrapContentWidth(Alignment.CenterHorizontally)
    .widthIn(max = width)

/**
 * The body of a screen. It scrolls over the whole window and is written down the middle of it: a
 * tablet is held at its edges, and a thumb there scrolls too.
 */
fun Modifier.page(scroll: ScrollState, width: Dp = WtDimens.contentWidth): Modifier =
    fillMaxSize().verticalScroll(scroll).centred(width)

/**
 * A tap on one of several, of which one is chosen, for whoever cannot see the colour that says
 * so. With [selected] null it is a button and not a choice.
 */
fun Modifier.choice(selected: Boolean?, onClick: () -> Unit): Modifier =
    if (selected == null) clickable(role = Role.Button, onClick = onClick)
    else selectable(selected = selected, role = Role.RadioButton, onClick = onClick)

/** For a text that is written tighter than it is said. */
fun Modifier.readAloud(text: String): Modifier =
    if (Format.aloud(text) == text) this else semantics { contentDescription = Format.aloud(text) }

/**
 * For a small label with §12's 44 dp around it, on a line of text: it takes a line's height and
 * [reach]es over it on both sides, where there has to be room for it.
 */
fun Modifier.onItsLine(reach: Dp = 10.dp): Modifier = layout { measurable, constraints ->
    val reach = reach.roundToPx()
    val control = measurable.measure(constraints)
    layout(control.width, control.height - 2 * reach) { control.place(0, -reach) }
}

/** A settings-style section label: 11.5 px, muted, letter-spaced. */
@Composable
fun SectionLabel(text: String, modifier: Modifier = Modifier) {
    Text(
        text = text,
        modifier = modifier.padding(start = 4.dp),
        style = MaterialTheme.typography.labelSmall.copy(
            fontWeight = FontWeight.Normal,
            letterSpacing = 0.3.sp,
        ),
        color = WtTheme.colors.muted,
    )
}

/**
 * Section 12 Layout: 44 px minimum touch target on every control. Chips grow
 * their hit area without growing visually, so the visible pill stays 34 dp
 * inside a 44 dp box.
 */
@Composable
fun WtChip(
    label: String,
    /** Null on a chip that does something rather than being one of several: see [choice]. */
    selected: Boolean?,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    fillWidth: Boolean = false,
) {
    // Section 12: onTrack also carries primary actions, so a selected chip stays
    // green even when the plan status is amber (section 6 lists what turns amber).
    val accent = WtTheme.colors.onTrack
    val chosen = selected == true
    Box(
        modifier = modifier
            .then(if (fillWidth) Modifier.fillMaxWidth() else Modifier)
            .height(WtDimens.touchTarget)
            // As wide as it is tall, at least. §12 asks for 44 dp targets and the
            // height was honoured while the width was left to the label: the chart's
            // "7d" chip was 33 dp across. The pill inside keeps its own width, so
            // this grows the area a thumb has to find and not the design.
            .widthIn(min = WtDimens.touchTarget)
            .clip(RoundedCornerShape(WtDimens.touchTarget / 2))
            .choice(selected, onClick),
        contentAlignment = Alignment.Center,
    ) {
        Box(
            modifier = Modifier
                .then(if (fillWidth) Modifier.fillMaxWidth() else Modifier)
                .height(34.dp)
                .clip(RoundedCornerShape(17.dp))
                .background(if (chosen) accent else Color.Transparent)
                .border(
                    WtDimens.hairline,
                    if (chosen) accent else WtTheme.colors.outline,
                    RoundedCornerShape(17.dp),
                )
                .padding(horizontal = 10.dp),
            contentAlignment = Alignment.Center,
        ) {
            Text(
                text = label,
                style = TextStyle(fontSize = 11.sp, fontWeight = FontWeight.Medium),
                color = if (chosen) WtTheme.colors.onAccent else WtTheme.colors.muted,
                maxLines = 1,
                softWrap = false,
            )
        }
    }
}

/** The three-way plan-mode control and the two-way unit and theme controls. */
@Composable
fun SegmentedControl(
    options: List<String>,
    selectedIndex: Int,
    onSelect: (Int) -> Unit,
    modifier: Modifier = Modifier,
) {
    val shape = RoundedCornerShape(WtDimens.rowRadius)
    EqualParts(
        gap = WtDimens.hairline,
        modifier = modifier
            .clip(shape)
            .background(WtTheme.colors.outline)
            .border(WtDimens.hairline, WtTheme.colors.outline, shape)
            .selectableGroup(),
    ) {
        options.forEachIndexed { index, label ->
            val on = index == selectedIndex
            Box(
                modifier = Modifier
                    // The padding alone left a segment 41 dp tall.
                    .heightIn(min = WtDimens.touchTarget)
                    .background(if (on) WtTheme.colors.onSurface else WtTheme.colors.surface)
                    .choice(on) { onSelect(index) }
                    .padding(vertical = 13.dp, horizontal = 6.dp),
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    text = label,
                    style = TextStyle(
                        fontSize = 13.sp, fontWeight = FontWeight.Medium, textAlign = TextAlign.Center,
                    ),
                    color = if (on) WtTheme.colors.background else WtTheme.colors.muted,
                )
            }
        }
    }
}

/**
 * A 64x44 hit area holding the 50x30 pill the design draws.
 *
 * [label] is what the switch is for. The design puts it in the row beside the
 * pill rather than on it, so the switch itself announced "switch, on" and nothing
 * else — a control whose state a reader can hear and whose subject they cannot.
 */
@Composable
fun WtSwitch(
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
    label: String,
    modifier: Modifier = Modifier,
) {
    val interaction = remember { MutableInteractionSource() }
    Box(
        modifier = modifier
            .size(64.dp, WtDimens.touchTarget)
            .clip(RoundedCornerShape(22.dp))
            // A switch, to TalkBack and to tests: role, on/off state and the toggle
            // action. As a plain clickable it announced nothing and could not be
            // found by anything but its position.
            .toggleable(
                value = checked,
                interactionSource = interaction,
                indication = null,
                role = Role.Switch,
                onValueChange = onCheckedChange,
            )
            .semantics { contentDescription = label },
        contentAlignment = Alignment.Center,
    ) {
        Box(
            modifier = Modifier
                .size(50.dp, 30.dp)
                .clip(RoundedCornerShape(15.dp))
                .background(if (checked) WtTheme.colors.onTrack else WtTheme.colors.outline)
                .padding(3.dp),
            contentAlignment = if (checked) Alignment.CenterEnd else Alignment.CenterStart,
        ) {
            Box(
                modifier = Modifier
                    .size(24.dp)
                    .clip(RoundedCornerShape(12.dp))
                    .background(WtTheme.colors.background)
            )
        }
    }
}

@Composable
fun WtProgressBar(
    progress: Float,
    modifier: Modifier = Modifier,
    height: Dp = 6.dp,
) {
    val shape = RoundedCornerShape(height / 2)
    Box(
        modifier = modifier
            .fillMaxWidth()
            .height(height)
            .clip(shape)
            .background(WtTheme.colors.surfaceAlt),
    ) {
        Box(
            modifier = Modifier
                .fillMaxWidth(progress.coerceIn(0f, 1f))
                .height(height)
                .clip(shape)
                .background(WtTheme.accent)
        )
    }
}

/** [height] is for a label on one line; at a large text size it may take two. */
@Composable
fun PrimaryButton(
    label: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    icon: ImageVector? = null,
    enabled: Boolean = true,
    height: Dp = 52.dp,
    background: Color = WtTheme.colors.onTrack,
    contentColor: Color = WtTheme.colors.onAccent,
) {
    WideButton(
        label = label,
        icon = icon,
        enabled = enabled,
        onClick = onClick,
        color = if (enabled) contentColor else WtTheme.colors.muted,
        modifier = modifier
            .fillMaxWidth()
            .heightIn(min = height)
            .clip(RoundedCornerShape(height / 2))
            .background(if (enabled) background else WtTheme.colors.surfaceAlt),
    )
}

@Composable
fun SecondaryButton(
    label: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    icon: ImageVector? = null,
    height: Dp = 52.dp,
) {
    val shape = RoundedCornerShape(height / 2)
    WideButton(
        label = label,
        icon = icon,
        onClick = onClick,
        color = WtTheme.colors.onSurface,
        modifier = modifier
            .fillMaxWidth()
            .heightIn(min = height)
            .clip(shape)
            .border(WtDimens.hairline, WtTheme.colors.outline, shape),
    )
}

/** The way out of a question, and a lesser way on: a word without a shape around it. */
@Composable
fun QuietButton(
    label: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    icon: ImageVector? = null,
    enabled: Boolean = true,
    color: Color = WtTheme.colors.muted,
    fontSize: TextUnit = 14.sp,
) {
    WideButton(
        label = label,
        icon = icon,
        enabled = enabled,
        onClick = onClick,
        color = color,
        fontSize = fontSize,
        modifier = modifier
            .fillMaxWidth()
            .heightIn(min = 46.dp)
            .clip(RoundedCornerShape(WtDimens.rowRadius)),
    )
}

@Composable
private fun WideButton(
    label: String,
    icon: ImageVector?,
    onClick: () -> Unit,
    color: Color,
    modifier: Modifier,
    enabled: Boolean = true,
    fontSize: TextUnit = 15.sp,
) {
    Row(
        modifier = modifier
            .clickable(enabled = enabled, role = Role.Button, onClick = onClick)
            .padding(horizontal = 14.dp, vertical = 8.dp),
        horizontalArrangement = Arrangement.Center,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (icon != null) {
            Icon(icon, contentDescription = null, modifier = Modifier.size(20.dp), tint = color)
            Spacer(Modifier.width(9.dp))
        }
        Text(
            label,
            style = TextStyle(
                fontSize = fontSize,
                fontWeight = FontWeight.Medium,
                textAlign = TextAlign.Center,
                // Two lines of like length, so that a unit is not left alone on the second.
                lineBreak = LineBreak.Heading,
            ),
            color = color,
        )
    }
}

/** A small status pill, for example Connected, Locked, On. */
@Composable
fun WtBadge(
    label: String,
    modifier: Modifier = Modifier,
    contentColor: Color = WtTheme.colors.muted,
    background: Color = WtTheme.colors.surfaceAlt,
    borderColor: Color = WtTheme.colors.outline,
) {
    Box(
        modifier = modifier
            .clip(RoundedCornerShape(11.dp))
            .background(background)
            .border(WtDimens.hairline, borderColor, RoundedCornerShape(11.dp))
            .padding(horizontal = 10.dp, vertical = 4.dp),
    ) {
        Text(
            label,
            style = TextStyle(fontSize = 11.5.sp, fontWeight = FontWeight.Medium),
            color = contentColor,
            maxLines = 1,
            softWrap = false,
        )
    }
}

/** A 44 dp square icon button, used for back arrows and the settings cog. */
@Composable
fun IconTapTarget(
    icon: ImageVector,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    tint: Color = WtTheme.colors.onSurface,
    iconSize: Dp = 24.dp,
    contentDescription: String? = null,
    shape: Shape = RoundedCornerShape(22.dp),
    background: Color = Color.Transparent,
    border: Boolean = false,
) {
    Box(
        modifier = modifier
            .size(WtDimens.touchTarget)
            .clip(shape)
            .background(background)
            .then(if (border) Modifier.border(WtDimens.hairline, WtTheme.colors.outline, shape) else Modifier)
            .clickable(role = Role.Button, onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        Icon(icon, contentDescription = contentDescription, modifier = Modifier.size(iconSize), tint = tint)
    }
}

/** The plus and minus steppers on the plan and edit sheets. */
@Composable
fun StepperButton(
    label: String,
    onClick: () -> Unit,
    /** What it does, since the face of it is a single glyph. */
    description: String,
    modifier: Modifier = Modifier,
    size: Dp = WtDimens.touchTarget,
) {
    // Never under §12's 44 dp, whatever a caller asks for: the four call sites had
    // all settled on 40, and a minus sign is a small thing to aim at already.
    val box = maxOf(size, WtDimens.touchTarget)
    val shape = RoundedCornerShape(box / 2)
    Box(
        modifier = modifier
            .size(box)
            .clip(shape)
            .background(WtTheme.colors.surfaceAlt)
            .border(WtDimens.hairline, WtTheme.colors.outline, shape)
            .clickable(role = Role.Button, onClick = onClick)
            .semantics { contentDescription = description },
        contentAlignment = Alignment.Center,
    ) {
        Glyph(label, 21.sp)
    }
}

/** One sign on a button of a fixed size, as large as the reader's text size and the button allow. */
@Composable
fun Glyph(sign: String, size: TextUnit) {
    Text(
        sign,
        autoSize = TextAutoSize.StepBased(minFontSize = 8.sp, maxFontSize = size),
        maxLines = 1,
        color = WtTheme.colors.onSurface,
    )
}

/**
 * A weight in large type with its unit, read as one. It shrinks to its place: three digits in
 * pounds are wider than the two the design draws, and at a large text size they broke in two.
 * A button beside it changes it, or a key under it, so a screen reader says the new one.
 */
@Composable
fun BigFigure(
    figure: String,
    unit: String,
    style: TextStyle,
    unitSize: TextUnit,
    modifier: Modifier = Modifier,
    color: Color = WtTheme.colors.onSurface,
    gap: Dp = 6.dp,
    /** Where the two do not read as they are written. */
    spoken: String? = null,
) {
    Row(
        modifier = modifier.semantics(mergeDescendants = true) {
            liveRegion = LiveRegionMode.Polite
            if (spoken != null) contentDescription = spoken
        },
        horizontalArrangement = Arrangement.spacedBy(gap, Alignment.CenterHorizontally),
    ) {
        Text(
            figure,
            style = style,
            autoSize = TextAutoSize.StepBased(minFontSize = 12.sp, maxFontSize = style.fontSize),
            maxLines = 1,
            color = color,
            modifier = Modifier.weight(1f, fill = false).alignByBaseline(),
        )
        Text(
            unit,
            style = TextStyle(fontSize = unitSize),
            color = WtTheme.colors.muted,
            maxLines = 1,
            modifier = Modifier.alignByBaseline(),
        )
    }
}
