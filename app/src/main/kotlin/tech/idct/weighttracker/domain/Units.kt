package tech.idct.weighttracker.domain

import java.util.Locale
import kotlin.math.abs
import kotlin.math.roundToInt

private const val LB_PER_KG = 2.20462f

/** A number somebody typed, and the unit they wrote after it, if they wrote one. */
data class TypedWeight(val value: Float, val unit: WeightUnit?)

/**
 * §13: unit switching is display-only and must round consistently — one decimal
 * in both kg and lb. Switching writes nothing back to storage.
 */
object Units {

    fun toDisplay(kg: Float, unit: WeightUnit): Float =
        if (unit == WeightUnit.KG) kg else kg * LB_PER_KG

    fun fromDisplay(value: Float, unit: WeightUnit): Float =
        if (unit == WeightUnit.KG) value else value / LB_PER_KG

    /** One decimal, in the display unit, without a unit suffix. Never "-0.0". */
    fun format(kg: Float, unit: WeightUnit, decimals: Int = 1): String {
        val size = String.format(Locale.US, "%.${decimals}f", abs(toDisplay(kg, unit)))
        return if (kg < 0f && !isZero(size)) "\u2212$size" else size
    }

    /** One decimal plus the unit label, e.g. "79.2 kg". */
    fun formatWithUnit(kg: Float, unit: WeightUnit, decimals: Int = 1): String =
        "${format(kg, unit, decimals)} ${unit.label}"

    /** A signed delta using the typographic minus the design uses throughout. */
    fun formatSigned(kg: Float, unit: WeightUnit, decimals: Int = 1): String {
        val size = format(abs(kg), unit, decimals)
        val sign = if (isNoChange(kg, unit, decimals)) "" else if (kg > 0) "+" else "\u2212"
        return sign + size
    }

    /** Judged on the figure printed: a change too small to print is not a direction. */
    fun isNoChange(kg: Float, unit: WeightUnit, decimals: Int = 1): Boolean =
        isZero(format(abs(kg), unit, decimals))

    private fun isZero(figure: String) = figure.none { it in '1'..'9' }

    /**
     * [kg] as it is stored: exactly the figure [unit] prints, one decimal, in kilograms.
     *
     * The decimal is the reader's, not the kilogram's. Rounded to 0.1 kg, which is 0.22 lb,
     * more than half of the weights typed in pounds came back as another weight, and a step
     * of 0.1 lb went back to where it started.
     */
    fun asShown(kg: Float, unit: WeightUnit): Float =
        fromDisplay((toDisplay(kg, unit) * 10f).roundToInt() / 10f, unit)

    /**
     * What lies between two weights as they are printed. Entries from before a change of unit
     * keep their old rounding, so 79.0 and 78.8 kg are 0.4 lb apart and read 174.2 and 173.7.
     */
    fun changeShown(fromKg: Float, toKg: Float, unit: WeightUnit): Float =
        asShown(toKg, unit) - asShown(fromKg, unit)

    /** [kg] with the figure on screen moved by [steps], for every stepper in the app. */
    fun stepped(kg: Float, steps: Float, unit: WeightUnit): Float =
        asShown(fromDisplay(toDisplay(kg, unit) + steps, unit), unit).coerceIn(MIN_KG, MAX_KG)

    /** The goal nearest to [kg] that ends in .0 or .5 for the reader. */
    fun onHalf(kg: Float, unit: WeightUnit): Float = halves((toDisplay(kg, unit) * 2f).roundToInt(), unit)

    /**
     * [kg] moved to the next half up, or down where [direction] is negative. Not by a half: that
     * keeps the .4 of 77.4 on every step, and a round goal is out of reach.
     */
    fun toNextHalf(kg: Float, direction: Int, unit: WeightUnit): Float {
        val tenths = (toDisplay(kg, unit) * 10f).roundToInt()
        return halves(if (direction > 0) tenths / 5 + 1 else (tenths + 4) / 5 - 1, unit)
    }

    private fun halves(count: Int, unit: WeightUnit): Float =
        fromDisplay(count / 2f, unit).coerceIn(MIN_KG, MAX_KG)

    const val MIN_KG = 20f
    const val MAX_KG = 400f

    /** Plausibility check from the log sheet: 20–400 kg equivalent. */
    fun isPlausible(displayValue: Float, unit: WeightUnit): Boolean {
        val kg = fromDisplay(displayValue, unit)
        return kg > MIN_KG && kg < MAX_KG
    }

    /** The same bounds in words, in the display unit: "between 20 and 400 kg". */
    fun plausibleRangeLabel(unit: WeightUnit): String =
        "between ${format(MIN_KG, unit, 0)} and ${format(MAX_KG, unit, 0)} ${unit.label}"

    /**
     * A weight typed by hand — most often into the notification's inline field,
     * where there is no keypad to keep the input honest. Strict on purpose: the
     * old digits-only filter turned "7٫9" into 79 and "8 0.5" into 80.5. Digits of
     * any script are accepted (Character.digit normalises them), exactly one
     * decimal separator — '.', ',' or the Arabic '٫' — and an optional trailing
     * unit word, which comes back with the number: "175 lb" is not 175 kg because the
     * app is set to kilograms. Anything else is null.
     */
    fun parseDisplayWeight(raw: String): TypedWeight? {
        var text = raw.trim()
        val word = unitWords.keys.firstOrNull { text.endsWith(it, ignoreCase = true) }
        if (word != null) text = text.dropLast(word.length).trim()
        if (text.isEmpty()) return null
        val normalised = StringBuilder()
        var separators = 0
        for (c in text) {
            val digit = Character.digit(c, 10)
            when {
                digit >= 0 -> normalised.append('0' + digit)
                c == '.' || c == ',' || c == '٫' -> {
                    separators++
                    normalised.append('.')
                }
                else -> return null
            }
        }
        if (separators > 1 || normalised.none { it.isDigit() }) return null
        return normalised.toString().toFloatOrNull()?.let { TypedWeight(it, unitWords[word]) }
    }

    private val unitWords = mapOf(
        "kgs" to WeightUnit.KG, "kg" to WeightUnit.KG, "lbs" to WeightUnit.LB, "lb" to WeightUnit.LB,
    )
}
