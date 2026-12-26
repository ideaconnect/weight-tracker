package tech.idct.weighttracker.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.wrapContentHeight
import androidx.compose.foundation.relocation.BringIntoViewRequester
import androidx.compose.foundation.relocation.bringIntoViewRequester
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.Saver
import androidx.compose.runtime.saveable.listSaver
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import tech.idct.weighttracker.domain.KeypadEntry
import tech.idct.weighttracker.domain.Units
import tech.idct.weighttracker.domain.WeightUnit
import tech.idct.weighttracker.ui.Format
import tech.idct.weighttracker.ui.theme.WtDimens
import tech.idct.weighttracker.ui.theme.WtTheme

/**
 * A weight on a sheet, a dialog or a form. It is stepped by its two buttons, and after a tap on
 * the figure it is typed, because a hundred steps are not a way to correct 97.2 to 79.2.
 */
@Stable
class WeightInput(kg: Float, private val unit: WeightUnit, typed: String? = null) {

    /** The weight without the keypad: what the steps have made of it, or what was typed before. */
    var settledKg by mutableFloatStateOf(kg)
        private set

    /** What is being typed, or null while the weight is only stepped. */
    var entry by mutableStateOf(typed?.let { KeypadEntry(it, unit) })
        private set

    private val typed: KeypadEntry? get() = entry?.takeIf { it.text.isNotEmpty() }

    /** Null while what is typed is no weight yet, and then there is nothing to save. */
    val kg: Float? get() = typed.let { if (it == null) settledKg else it.kg }

    /** The weight it comes to with the keypad put away: what is typed, as far as that is one. */
    val settled: Float get() = kg ?: settledKg

    /** The figure on screen. Before the first key it is the weight there was. */
    val figure: String get() = typed?.text ?: Units.format(settledKg, unit)

    /** The keypad is open and the figure over it is not one that was typed. */
    val waitsForKeys: Boolean get() = entry != null && typed == null

    /** Moves the weight by [steps] of the reader's unit and puts the keypad away. */
    fun step(steps: Float) = change { Units.stepped(it, steps, unit) }

    fun change(to: (Float) -> Float) {
        settledKg = to(settled)
        entry = null
    }

    /** Closing it keeps what was typed, as far as that is a weight. */
    fun toggleKeypad() = if (entry == null) entry = KeypadEntry("", unit) else change { it }

    fun press(key: String) {
        entry = entry?.press(key)
    }

    companion object {
        fun saver(unit: WeightUnit): Saver<WeightInput, Any> = listSaver(
            save = { listOf(it.settledKg, it.entry?.text) },
            restore = { WeightInput(it[0] as Float, unit, it[1] as String?) },
        )
    }
}

@Composable
fun rememberWeightInput(vararg keys: Any?, kg: Float, unit: WeightUnit): WeightInput =
    rememberSaveable(*keys, unit, saver = WeightInput.saver(unit)) { WeightInput(kg, unit) }

/** The weight between its two buttons. A tap on it opens or closes the keypad, see [WeightKeypad]. */
@Composable
fun SteppedWeight(
    input: WeightInput,
    unit: WeightUnit,
    style: TextStyle,
    unitSize: TextUnit,
    tag: String,
    modifier: Modifier = Modifier,
    stepLabel: String = "0.1",
    onStep: (direction: Int) -> Unit = { input.step(it * 0.1f) },
) {
    Row(
        modifier = modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        StepperButton("−", { onStep(-1) }, description = "Lower by $stepLabel")
        BigFigure(
            input.figure,
            unit.label,
            style,
            unitSize = unitSize,
            gap = 7.dp,
            color = if (input.waitsForKeys) WtTheme.colors.muted else WtTheme.colors.onSurface,
            modifier = Modifier
                .weight(1f)
                .testTag(tag)
                .heightIn(min = WtDimens.touchTarget)
                .clip(RoundedCornerShape(12.dp))
                .clickable(
                    role = Role.Button,
                    onClickLabel = if (input.entry == null) "type it" else "close the keypad",
                    onClick = input::toggleKeypad,
                )
                .wrapContentHeight(),
        )
        StepperButton("+", { onStep(1) }, description = "Raise by $stepLabel")
    }
}

/**
 * Under a [SteppedWeight]: how to type it, or the keypad and what is wrong with the figure. On a
 * small phone the keypad opens below what is in sight, so it scrolls itself into it.
 */
@Composable
fun WeightKeypad(input: WeightInput, unit: WeightUnit, modifier: Modifier = Modifier) {
    val entry = input.entry
    val deadEnd = entry?.isDeadEnd == true
    Column(modifier = modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Text(
            when {
                entry == null -> "Tap the weight to type it"
                deadEnd -> Format.weightRange(unit)
                else -> "Type the weight in ${unit.label}"
            },
            style = TextStyle(fontSize = 12.sp, lineHeight = 17.sp),
            color = if (deadEnd) WtTheme.colors.behind else WtTheme.colors.muted,
            textAlign = TextAlign.Center,
            modifier = Modifier
                .fillMaxWidth()
                .semantics { liveRegion = LiveRegionMode.Polite },
        )
        if (entry != null) {
            val keys = remember { BringIntoViewRequester() }
            LaunchedEffect(Unit) {
                // Only from the next frame on is it known where they are.
                withFrameNanos { }
                keys.bringIntoView()
            }
            Box(Modifier.bringIntoViewRequester(keys)) { Keypad(onKey = input::press) }
        }
    }
}

/**
 * Whether a panel with a keypad has to save height: in half of a split screen, and on a small
 * phone whose text is large. The figure and the keys give way, so that both stay in sight.
 */
@Composable
fun shortOfHeight(): Boolean {
    val height = LocalWindowInfo.current.containerSize.height
    return with(LocalDensity.current) { height.toDp() < 560.dp * fontScale }
}

private val keyRows = listOf("123", "456", "789", ".0${KeypadEntry.BACKSPACE}")
    .map { row -> row.map(Char::toString) }

/** What a key is, for a reader who cannot see the glyph on it. */
private fun spokenKey(key: String) = when (key) {
    KeypadEntry.BACKSPACE -> "delete the last digit"
    "." -> "decimal point"
    else -> key
}

/** The digits, a point and a backspace. What a key does to the text is [KeypadEntry.press]. */
@Composable
fun Keypad(onKey: (String) -> Unit) {
    val colors = WtTheme.colors
    val shape = RoundedCornerShape(14.dp)
    val keyHeight = if (shortOfHeight()) WtDimens.touchTarget else 52.dp
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        keyRows.forEach { row ->
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                row.forEach { key ->
                    val erases = key == KeypadEntry.BACKSPACE
                    Box(
                        modifier = Modifier
                            // Named because the digit alone is not enough to find a key: the
                            // same digit may stand in the display.
                            .testTag("key-$key")
                            .semantics { contentDescription = spokenKey(key) }
                            .weight(1f)
                            .height(keyHeight)
                            .clip(shape)
                            .background(if (erases) Color.Transparent else colors.surfaceAlt)
                            .border(WtDimens.hairline, colors.outline, shape)
                            .clickable(role = Role.Button) { onKey(key) },
                        contentAlignment = Alignment.Center,
                    ) { Glyph(key, 21.sp) }
                }
            }
        }
    }
}
