package tech.idct.weighttracker.e2e

import android.net.Uri
import android.os.SystemClock
import androidx.compose.ui.graphics.toArgb
import androidx.test.uiautomator.By
import androidx.test.uiautomator.Until
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import tech.idct.weighttracker.data.export.CsvExport
import tech.idct.weighttracker.data.repo.ThemePrefs
import tech.idct.weighttracker.domain.ThemeChoice
import tech.idct.weighttracker.domain.WeightUnit
import tech.idct.weighttracker.ui.theme.DarkWtColors
import tech.idct.weighttracker.ui.theme.LightWtColors
import java.io.File
import java.time.LocalDate
import java.util.Locale

/** What Settings changes, and that it stays changed. */
class SettingsTest : E2eTestBase() {

    /** The colour behind everything, read off the screen's own left edge. */
    private fun background(): Int {
        SystemClock.sleep(700)
        val shot = instrumentation.uiAutomation.takeScreenshot()
            .copy(android.graphics.Bitmap.Config.ARGB_8888, false)
        return shot.getPixel(2, shot.height / 2)
    }

    @Test
    fun theUnitAndTheThemeAreKept() {
        resetApp(seed = true, unlock = true)
        emptyLauncher()
        launchApp()
        waitFor("79.2", substring = true)
        openWidgetGallery()
        placeWidget("RING")

        tapTab("Settings")
        tap("Pounds")
        tap("Dark")
        pollUntil { background() == DarkWtColors.background.toArgb() }
        screenshot("dark")
        assertEquals("the launch window follows", ThemeChoice.DARK, ThemePrefs.read(app))
        device.pressHome()
        pollUntil { statusPixels().onTrack > 200 }
        assertTrue("the widget is in pounds too", onLauncher("9.3 lb left"))
        screenshot("widget-in-the-dark")

        // A new start of the app, not a return to it.
        launchApp()
        waitFor("174.6", substring = true)
        assertNotVisible("79.2")
        assertEquals(DarkWtColors.background.toArgb(), background())

        tapTab("Settings")
        tap("Light")
        pollUntil { background() == LightWtColors.background.toArgb() }
        assertEquals(ThemeChoice.LIGHT, ThemePrefs.read(app))
        tap("Kilograms")
        device.pressHome()
        pollUntil { statusPixels().onTrack > 200 }
        launchApp()
        waitFor("79.2", substring = true)
        runBlocking {
            assertEquals(WeightUnit.KG, repo.settings().unit)
            assertEquals(ThemeChoice.LIGHT, repo.settings().theme)
        }
        // Where there is a widget, what is said about a saved weight mentions it.
        tapByDescription("Log weight")
        logWeightViaKeypad("79.1")
        waitFor("Logged 79.1 kg · widgets updated")
        emptyLauncher()
    }

    /** From the row in Settings through Android's own file picker to the file. */
    @Test
    fun theHistoryIsSavedAsCsv() {
        val name = CsvExport.filename(LocalDate.now())
        val file = "/sdcard/Download/$name"
        device.executeShellCommand("rm -f $file")
        val phone = Locale.getDefault()
        resetApp(seed = true)
        try {
            // A decimal comma would part the columns.
            Locale.setDefault(Locale.forLanguageTag("pl-PL"))
            launchApp()
            tapTab("Settings")
            tapInScroll("Export CSV")
            saveInDownloads()
            waitFor("CSV saved")
            screenshot("csv-saved")
            val rows = device.executeShellCommand("cat $file").trim().lines()
            assertEquals("date,kg,source", rows.first())
            assertEquals(runBlocking { repo.entries().size } + 1, rows.size)
            assertEquals("${LocalDate.now()},79.2,MANUAL", rows.last())
        } finally {
            Locale.setDefault(phone)
            device.executeShellCommand("rm -f $file")
        }
    }

    private fun saveInDownloads() {
        val save = checkNotNull(device.wait(Until.findObject(By.res("android:id/button1")), 20_000)) {
            "no file picker"
        }
        screenshot("csv-file-picker")
        save.click()
        device.wait(Until.gone(By.res("android:id/button1")), 10_000)
    }

    /** A shorter history over a longer one: none of the old rows may stay at the end. */
    @Test
    fun aFileIsReplacedAndNotWrittenInto() {
        resetApp(seed = true)
        val file = File(app.getExternalFilesDir(null), "history.csv")
        val longer = runBlocking { CsvExport.text(repo.entries(), WeightUnit.LB) }
        val shorter = runBlocking { CsvExport.text(repo.entries().takeLast(3), WeightUnit.KG) }
        for (text in listOf(longer, shorter)) {
            assertTrue(runBlocking { CsvExport.write(app, Uri.fromFile(file), text) })
            assertEquals(text, file.readText())
        }
        file.delete()
        val nowhere = Uri.parse("content://nobody.has.this/history.csv")
        assertFalse("not said to be saved", runBlocking { CsvExport.write(app, nowhere, longer) })
    }
}
