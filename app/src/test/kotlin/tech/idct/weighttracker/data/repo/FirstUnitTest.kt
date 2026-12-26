package tech.idct.weighttracker.data.repo

import org.junit.Assert.assertEquals
import org.junit.Test
import tech.idct.weighttracker.domain.WeightUnit
import java.util.Locale

/** Without a phone this is the rule for Android 8. The scenario `first-unit` holds Android's own answer to it. */
class FirstUnitTest {

    @Test
    fun `pounds follow the region and not the language`() {
        assertEquals(WeightUnit.LB, FirstUnit.of(Locale.US))
        assertEquals(WeightUnit.LB, FirstUnit.of(Locale.forLanguageTag("es-US")))
        assertEquals(WeightUnit.KG, FirstUnit.of(Locale.forLanguageTag("en-CA")))
        assertEquals(WeightUnit.KG, FirstUnit.of(Locale.forLanguageTag("pl-PL")))
    }

    @Test
    fun `the United Kingdom gets kilograms, because there is no stone`() {
        assertEquals(WeightUnit.KG, FirstUnit.of(Locale.UK))
    }

    @Test
    fun `a language without a region gets kilograms`() {
        assertEquals(WeightUnit.KG, FirstUnit.of(Locale.ENGLISH))
    }
}
