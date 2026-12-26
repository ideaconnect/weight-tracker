package tech.idct.weighttracker.widget

import android.os.Build
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import tech.idct.weighttracker.domain.ThemeChoice
import tech.idct.weighttracker.domain.WeightUnit
import java.time.LocalDate

/** Which colours a widget is drawn in: the app's own choice, or the phone's. */
class WidgetThemeTest {

    private fun data(dark: Boolean, followsSystem: Boolean) = WidgetData(
        unlocked = true,
        unit = WeightUnit.KG,
        dark = dark,
        followsSystem = followsSystem,
        plan = null,
        stats = null,
        entries = emptyList(),
        today = LocalDate.of(2026, 8, 27),
    )

    private val light = WidgetPalette(dark = false, behind = false).background
    private val dark = WidgetPalette(dark = true, behind = false).background

    @Test
    fun `a chosen theme wins over the phone, and System asks the phone`() {
        for (night in listOf(true, false)) {
            assertEquals(true, WidgetData.isDark(ThemeChoice.DARK, night))
            assertEquals(false, WidgetData.isDark(ThemeChoice.LIGHT, night))
            assertEquals(night, WidgetData.isDark(ThemeChoice.SYSTEM, night))
        }
    }

    @Test
    fun `on System a widget carries both looks from Android 12 on`() {
        for (now in listOf(true, false)) {
            val look = WidgetLook.of(data(dark = now, followsSystem = true), sdk = Build.VERSION_CODES.S)
            assertEquals(light, look.palette.background)
            assertEquals(dark, look.night?.background)
        }
    }

    /** Older launchers cannot choose, so the widget is drawn in what the phone is in now. */
    @Test
    fun `before Android 12, or with a chosen theme, it carries one`() {
        for (now in listOf(true, false)) {
            val older = WidgetLook.of(data(dark = now, followsSystem = true), sdk = Build.VERSION_CODES.R)
            val chosen = WidgetLook.of(data(dark = now, followsSystem = false), sdk = Build.VERSION_CODES.S)
            for (look in listOf(older, chosen)) {
                assertNull(look.night)
                assertEquals(if (now) dark else light, look.palette.background)
            }
        }
    }
}
