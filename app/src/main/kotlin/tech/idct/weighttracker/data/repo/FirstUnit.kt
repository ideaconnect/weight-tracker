package tech.idct.weighttracker.data.repo

import android.content.res.Resources
import android.icu.util.LocaleData
import android.icu.util.ULocale
import android.os.Build
import tech.idct.weighttracker.domain.WeightUnit
import java.util.Locale

/**
 * The unit a new installation starts in. Nobody is asked, and the first weight is taken in
 * whatever this says, so it follows the phone's region: pounds where people measure in them,
 * kilograms everywhere else. The United Kingdom gets kilograms, because the app has no stone.
 */
object FirstUnit {

    /** By the phone's own first language, whichever one the app is shown in. */
    fun ofPhone(): WeightUnit = of(Resources.getSystem().configuration.locales[0])

    internal fun of(region: Locale): WeightUnit =
        if (measuresInPounds(region)) WeightUnit.LB else WeightUnit.KG

    private fun measuresInPounds(region: Locale): Boolean =
        if (Build.VERSION.SDK_INT >= 28) {
            LocaleData.getMeasurementSystem(ULocale.forLocale(region)) == LocaleData.MeasurementSystem.US
        } else {
            region.country in IN_POUNDS
        }

    /** The same answer for the Android versions that cannot be asked. */
    private val IN_POUNDS = setOf("US", "LR")
}
