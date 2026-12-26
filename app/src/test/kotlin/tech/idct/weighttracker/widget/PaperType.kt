package tech.idct.weighttracker.widget

/**
 * Type measured on paper, for the layouts' unit tests: every character as wide as a digit of
 * Roboto, and lines as tall as its own. A little wider than the real thing, as most letters
 * are narrower. `WidgetSizingTest` lays the real one out on a device.
 */
internal class PaperType(override val scale: Float) : Type {
    override fun size(sp: Float) = sp * scale
    override fun width(text: String, sp: Float, medium: Boolean) = text.length * 0.5625f * sp * scale
    override fun height(sp: Float) = 1.33f * sp * scale
}
