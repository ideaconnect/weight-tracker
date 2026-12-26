package tech.idct.weighttracker.e2e

import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasText
import androidx.health.connect.client.records.WeightRecord
import androidx.health.connect.client.records.metadata.Metadata
import androidx.health.connect.client.request.ReadRecordsRequest
import androidx.health.connect.client.time.TimeRangeFilter
import androidx.health.connect.client.units.Mass
import androidx.test.uiautomator.By
import androidx.test.uiautomator.Until
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertTrue
import tech.idct.weighttracker.data.db.AppDatabase
import tech.idct.weighttracker.data.health.HealthConnectManager
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId
import java.time.ZonedDateTime
import java.util.regex.Pattern

/** What the scenarios about Health Connect share: its records, and its own screens. */
abstract class HealthTestBase : ReminderTestBase() {

    protected val today: LocalDate get() = LocalDate.now()
    protected val health by lazy { HealthConnectManager(app) }

    /** Records of earlier runs would take part in the earliest-of-the-day pick. */
    protected fun emptyHealthConnect() = runBlocking {
        val zone = ZoneId.systemDefault()
        health.client!!.deleteRecords(
            WeightRecord::class,
            TimeRangeFilter.between(
                today.minusDays(40).atStartOfDay(zone).toInstant(), today.plusDays(2).atStartOfDay(zone).toInstant(),
            ),
        )
    }

    /** Unnamed, as a scale's app writes it: this app's own records carry the name of their day. */
    protected fun weighed(kg: Double, at: ZonedDateTime) = runBlocking {
        health.client!!.insertRecords(
            listOf(WeightRecord(at.toInstant(), at.offset, Mass.kilograms(kg), Metadata.manualEntry()))
        )
    }

    protected fun weighed(kg: Double, day: LocalDate, time: String) =
        weighed(kg, day.atTime(LocalTime.parse(time)).atZone(ZoneId.systemDefault()))

    protected fun recordsOf(day: LocalDate): List<WeightRecord> = runBlocking {
        val span = TimeRangeFilter.between(day.atStartOfDay(), day.plusDays(1).atStartOfDay())
        health.client!!.readRecords(ReadRecordsRequest(WeightRecord::class, span)).records
    }

    /** As if the day had never been logged here: no entry, and no mark of a deleted one either. */
    protected fun forgetDay(day: LocalDate) = runBlocking {
        AppDatabase.get(app).entries().deleteByDate(day.toEpochDay())
        AppDatabase.get(app).tombstones().clear(day.toEpochDay())
    }

    protected fun kgOf(day: LocalDate): Float? = runBlocking { repo.entry(day)?.kg }

    protected fun allow(permission: String) {
        device.executeShellCommand("pm grant ${app.packageName} android.permission.health.$permission")
    }

    /** A row of Settings together with what stands in it. */
    protected fun waitForRow(row: String, value: String) = compose.waitUntil(15_000) {
        compose.onAllNodes(hasText(row) and hasText(value) and hasClickAction()).fetchSemanticsNodes().isNotEmpty()
    }

    private val itsPackage = Pattern.compile(".*(healthconnect|apps\\.healthdata).*")

    protected fun healthConnectAsks(timeoutMs: Long = 15_000): Boolean =
        device.wait(Until.hasObject(By.pkg(itsPackage)), timeoutMs) == true

    /** Its first page names this app, or keeps it behind "App permissions" in older ones. */
    protected fun assertHealthConnectIsOpen() {
        val listsItsApps = By.pkg(itsPackage).text(Pattern.compile("Weight Tracker|App permissions"))
        assertTrue("Health Connect's own page", device.wait(Until.hasObject(listsItsApps), 10_000) == true)
    }

    /** Health Connect's own question, answered by hand. */
    protected fun answerHealthConnect(allow: Boolean) {
        assertTrue("Health Connect asks", healthConnectAsks())
        if (allow) {
            val switches = By.pkg(itsPackage).checkable(true)
            device.wait(Until.hasObject(switches), 5_000)
            // The first one is "Allow all" where there is more than one permission.
            device.findObjects(switches).firstOrNull()?.takeIf { !it.isChecked }?.click()
        }
        val answer = By.pkg(itsPackage).text(Pattern.compile(if (allow) "Allow" else "Don.t allow"))
        checkNotNull(device.wait(Until.findObject(answer.enabled(true)), 10_000)) { "no answer to tap" }.click()
        device.wait(Until.gone(By.pkg(itsPackage)), 10_000)
        compose.waitForIdle()
    }

    /** The question about the battery is Android's, and outlives the app if it is left open. */
    protected fun refuseTheBatteryExemption() {
        // The app only moves on while its clock is watched, and nothing else here watches it.
        pollUntil(intervalMs = 200) {
            compose.waitForIdle()
            device.hasObject(By.text("Deny"))
        }
        assertTrue(tapSystemButton("Deny"))
    }
}
