package tech.idct.weighttracker.domain

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class KeypadEntryTest {

    private fun typing(keys: String, unit: WeightUnit = WeightUnit.KG): KeypadEntry =
        keys.fold(KeypadEntry("", unit)) { entry, key -> entry.press(key.toString()) }

    @Test
    fun `the keys write a weight with one decimal`() {
        assertEquals("79.2", typing("79.2").text)
        assertEquals("a second decimal is not kept, so it is not taken", "79.2", typing("79.25").text)
        assertEquals("79.2", typing("79..2").text)
        assertEquals("0.", typing(".").text)
        assertEquals("a fifth digit", "7925", typing("79251").text)
    }

    @Test
    fun `backspace takes the last key back`() {
        assertEquals("79.", typing("79.2⌫").text)
        assertEquals("79.4", typing("79.2⌫4").text)
        assertEquals("", typing("⌫").text)
    }

    @Test
    fun `it is a weight only where a person can have it`() {
        assertEquals(79.2f, typing("79.2").kg)
        assertEquals(Units.asShown(141.7f, WeightUnit.LB), typing("312.4", WeightUnit.LB).kg)
        listOf("", "7", "19.9", "20", "400", "792", "0.").forEach { assertNull(it, typing(it).kg) }
        listOf("20.1", "399.9").forEach { assertEquals(it.toFloat(), typing(it).kg) }
    }

    /** One digit is never a weight, and a warning on the first key came up every morning. */
    @Test
    fun `nobody is warned on the way to a weight`() {
        WeightUnit.entries.forEach { unit ->
            var kg = Units.MIN_KG + 0.2f
            while (kg < Units.MAX_KG - 0.2f) {
                val figure = Units.format(kg, unit)
                figure.indices.forEach { assertFalse("$figure after ${it + 1} keys", typing(figure.take(it + 1), unit).isDeadEnd) }
                kg += 0.37f
            }
        }
    }

    @Test
    fun `what cannot become a weight is said at once`() {
        listOf("792", "400", "0.", "9.", "19.9", "401").forEach { assertTrue(it, typing(it).isDeadEnd) }
        assertFalse("44.1 lb is one", typing("44.", WeightUnit.LB).isDeadEnd)
        assertTrue(typing("883", WeightUnit.LB).isDeadEnd)
        assertFalse(typing("").isDeadEnd)
    }
}
