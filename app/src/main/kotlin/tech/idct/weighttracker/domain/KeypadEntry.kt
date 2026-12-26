package tech.idct.weighttracker.domain

/** A weight while it is typed on the app's own keypad. [text] is what stands in the display. */
data class KeypadEntry(val text: String, val unit: WeightUnit) {

    /** In kilograms, as it would be stored. Null while [text] is not a weight a person can have. */
    val kg: Float?
        get() = text.toFloatOrNull()?.takeIf { Units.isPlausible(it, unit) }?.let { Units.fromDisplay(it, unit) }

    /**
     * Whether no further key can make a weight of it. "7" is no weight and becomes 79.2, so
     * nobody is warned about it; "792" becomes nothing.
     */
    val isDeadEnd: Boolean
        get() {
            if (text.isEmpty() || kg != null) return false
            val typed = text.toFloatOrNull() ?: return true
            if ('.' in text) return !reachesWeight(typed, typed + if (text.endsWith('.')) 1f else 0f)
            var from = typed
            var size = 1f
            repeat(MAX_DIGITS - text.length + 1) {
                if (reachesWeight(from, from + size)) return false
                from *= 10f
                size *= 10f
            }
            return true
        }

    private fun reachesWeight(from: Float, below: Float): Boolean =
        below > Units.toDisplay(Units.MIN_KG, unit) && from < Units.toDisplay(Units.MAX_KG, unit)

    /** What stands in the display once [key] was pressed. One decimal is kept, so a second is not taken. */
    fun press(key: String): KeypadEntry = copy(
        text = when {
            key == BACKSPACE -> text.dropLast(1)
            key == "." && '.' in text -> text
            key == "." && text.isEmpty() -> "0."
            text.substringAfter('.', "").isNotEmpty() -> text
            text.count(Char::isDigit) >= MAX_DIGITS -> text
            else -> text + key
        }
    )

    companion object {
        const val BACKSPACE = "⌫"

        /** 999.9 is the longest figure there is. */
        private const val MAX_DIGITS = 4
    }
}
