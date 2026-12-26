package tech.idct.weighttracker.e2e

import android.content.res.Resources
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assume.assumeTrue
import org.junit.Test
import tech.idct.weighttracker.data.repo.FirstUnit
import tech.idct.weighttracker.domain.WeightUnit
import java.util.Locale

/** The unit a new installation starts in, which nobody is asked about. */
class FirstUnitTest : E2eTestBase() {

    /** 312.4 typed by somebody in pounds was stored as 312.4 kg, and shown as 688.7 lb later. */
    @Test
    fun anAmericanPhoneStartsInPoundsAndKeepsWhatIsChosen() {
        assumeTrue("not an American phone", Resources.getSystem().configuration.locales[0].country == "US")
        newInstall()
        launchApp()
        tapInScroll("Continue offline")
        compose.waitUntil(25_000) { shows("Log first weight") || shows("Not now, I'll log by hand") }
        if (shows("Not now, I'll log by hand")) tapInScroll("Not now, I'll log by hand")
        tap("Log first weight")
        logWeightViaKeypad("312.4")
        waitFor("No goal yet")
        waitFor("312.4", substring = true)
        screenshot("first-weight-in-pounds")
        assertEquals(WeightUnit.LB, runBlocking { repo.settings().unit })

        // Chosen once, the region has no more to say.
        tapTab("Settings")
        tap("Kilograms")
        pollUntil { runBlocking { repo.settings().unit } == WeightUnit.KG }
        launchApp()
        waitFor("141.7", substring = true)
        screenshot("chosen-in-settings")
    }

    /**
     * Android can be asked since version 9. Before that a list in the app answers, and it has to
     * agree. Myanmar is left open: its answer went from pounds to kilograms between two of them.
     */
    @Test
    fun androidAndTheListForOlderPhonesAgree() {
        val inPounds = Locale.getISOCountries()
            .filter { FirstUnit.of(Locale.Builder().setLanguage("en").setRegion(it).build()) == WeightUnit.LB }
        assertEquals(setOf("LR", "US"), inPounds.toSet() - "MM")
    }
}
