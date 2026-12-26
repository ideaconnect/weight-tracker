package tech.idct.weighttracker.ui

import org.junit.Assert.assertEquals
import org.junit.Test
import tech.idct.weighttracker.domain.AppSettings
import tech.idct.weighttracker.ui.SyncState.NEEDS_PERMISSION
import tech.idct.weighttracker.ui.SyncState.OFF
import tech.idct.weighttracker.ui.SyncState.ON
import tech.idct.weighttracker.ui.SyncState.UNSUPPORTED

/** What the switches and Health Connect's permissions come to, for every screen that says so. */
class HealthStateTest {

    private val allowed = HealthState(
        available = true, readGranted = true, writeGranted = true,
        backgroundGranted = true, backgroundSupported = true, answered = true,
    )
    private val bothOn = AppSettings(healthConnectEnabled = true, backgroundSyncEnabled = true)

    @Test
    fun `both switches on and everything allowed is a sync that runs`() {
        assertEquals(ON, allowed.syncOnOpen(bothOn))
        assertEquals(ON, allowed.syncInBackground(bothOn))
    }

    @Test
    fun `a permission that was taken away is said to be missing`() {
        val noRead = allowed.copy(readGranted = false)
        assertEquals(NEEDS_PERMISSION, noRead.syncOnOpen(bothOn))
        assertEquals("nothing to run without the first", OFF, noRead.syncInBackground(bothOn))

        val noBackground = allowed.copy(backgroundGranted = false)
        assertEquals(ON, noBackground.syncOnOpen(bothOn))
        assertEquals(NEEDS_PERMISSION, noBackground.syncInBackground(bothOn))
    }

    @Test
    fun `a switch that is off needs nothing`() {
        val nothingAllowed = HealthState(available = true, backgroundSupported = true, answered = true)
        assertEquals(OFF, nothingAllowed.syncOnOpen(AppSettings()))
        assertEquals(OFF, nothingAllowed.syncInBackground(AppSettings()))
        assertEquals(OFF, allowed.syncInBackground(bothOn.copy(backgroundSyncEnabled = false)))
        assertEquals("its switch is kept, and does nothing", OFF, allowed.syncInBackground(bothOn.copy(healthConnectEnabled = false)))
    }

    @Test
    fun `what the phone cannot do is not a switch that is off`() {
        assertEquals(UNSUPPORTED, HealthState(available = false, answered = true).syncOnOpen(bothOn))
        assertEquals(UNSUPPORTED, allowed.copy(backgroundSupported = false).syncInBackground(bothOn))
    }

    /** The first moment after a start. Red for a tenth of a second is a scare over nothing. */
    @Test
    fun `no permission is missed before Health Connect has answered`() {
        val notYet = HealthState(available = true, backgroundSupported = true)
        assertEquals(ON, notYet.syncOnOpen(bothOn))
        assertEquals(ON, notYet.syncInBackground(bothOn))
    }
}
