package tech.idct.weighttracker.ui

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import tech.idct.weighttracker.domain.AppSettings
import tech.idct.weighttracker.ui.screens.SyncCopy
import tech.idct.weighttracker.ui.screens.WelcomeCopy
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId

/** Every sentence about Health Connect, in every state it can be read in. */
class FormatHealthTest {

    private val today = LocalDate.parse("2026-12-26")
    private val allowed = HealthState(
        available = true, readGranted = true, writeGranted = true,
        backgroundGranted = true, backgroundSupported = true, answered = true,
    )
    private val onOpen = AppSettings(healthConnectEnabled = true, lastSyncAt = at(today))
    private val bothOn = onOpen.copy(backgroundSyncEnabled = true)

    private fun at(day: LocalDate): Long =
        day.atTime(LocalTime.of(8, 12)).atZone(ZoneId.systemDefault()).toInstant().toEpochMilli()

    private fun line(settings: AppSettings, health: HealthState = allowed) = Format.syncLine(settings, health, today)

    @Test
    fun `Home says how it syncs and when it last did`() {
        assertEquals("Health Connect · synced on open, 08:12", line(onOpen))
        assertEquals("Health Connect · background sync 08:12", line(bothOn))
        assertEquals("Health Connect · not synced yet", line(onOpen.copy(lastSyncAt = null)))
        assertEquals("Manual entries only", line(AppSettings()))
    }

    @Test
    fun `a time alone means today`() {
        val weeksAgo = at(LocalDate.parse("2026-12-01"))
        assertEquals("Health Connect · synced on open, 2026-12-01", line(onOpen.copy(lastSyncAt = weeksAgo)))
        assertEquals("Health Connect · background sync 2026-12-01", line(bothOn.copy(lastSyncAt = weeksAgo)))
    }

    @Test
    fun `Home does not claim a sync that is not allowed`() {
        assertEquals("Health Connect needs permission", line(bothOn, allowed.copy(readGranted = false)))
        assertEquals(
            "it still syncs on open",
            "Health Connect · synced on open, 08:12", line(bothOn, allowed.copy(backgroundGranted = false)),
        )
    }

    private fun rows(settings: AppSettings, health: HealthState = allowed): Pair<String, String> {
        val open = health.syncOnOpen(settings)
        return Format.healthRow(open) to Format.backgroundRow(open, health.syncInBackground(settings))
    }

    @Test
    fun `the rows in Settings say what is really going on`() {
        assertEquals("Autosync on app open" to "Every 30 minutes, app closed", rows(bothOn))
        assertEquals("Autosync on app open" to "Off — syncs on app open", rows(onOpen))
        assertEquals("Autosync on app open" to "Off while Health Connect is off", rows(AppSettings(backgroundSyncEnabled = true)))
        assertEquals(
            "Autosync on app open" to "Needs a permission in Health Connect",
            rows(bothOn, allowed.copy(backgroundGranted = false)),
        )
        assertEquals(
            "Needs a permission in Health Connect" to "Off while Health Connect is off",
            rows(bothOn, allowed.copy(readGranted = false)),
        )
        assertEquals(
            "Autosync on app open" to "Health Connect here can't read in the background",
            rows(onOpen, allowed.copy(backgroundSupported = false)),
        )
    }

    @Test
    fun `a sync names what it added and what it changed`() {
        assertEquals(null, Format.syncChanges(added = 0, updated = 0))
        assertEquals("1 new entry", Format.syncChanges(added = 1, updated = 0))
        assertEquals("3 new entries", Format.syncChanges(added = 3, updated = 0))
        assertEquals("1 entry updated", Format.syncChanges(added = 0, updated = 1))
        assertEquals("2 entries updated", Format.syncChanges(added = 0, updated = 2))
        assertEquals("3 new entries, 1 updated", Format.syncChanges(added = 3, updated = 1))
    }

    /** The free app shows an ad, and the banner sends Google an address and an advertising ID. */
    @Test
    fun `the welcome promises what the privacy policy says too`() {
        assertTrue("one small ad on the home screen" in WelcomeCopy.PRICE)
        assertTrue("removes it and unlocks the widgets" in WelcomeCopy.PRICE)
        assertTrue("They are never sold and never used for ads" in WelcomeCopy.PRIVACY)
        assertTrue("unless you turn on cloud backup" in WelcomeCopy.PRIVACY)
        listOf(WelcomeCopy.PRIVACY, WelcomeCopy.PRICE, WelcomeCopy.WHAT_IT_DOES).forEach {
            assertFalse("Nothing is sold or shared" in it)
        }
    }

    @Test
    fun `the pages say what is written and what a background sync may do`() {
        assertEquals("Copies the weights you type into Health Connect, for your other apps", SyncCopy.WHAT_IS_WRITTEN)
        assertTrue("a sync may be followed by a backup", "leaves this phone only if cloud backup is on" in SyncCopy.BACKGROUND_LIMITS)
        assertFalse("no network" in SyncCopy.BACKGROUND_LIMITS)
    }
}
