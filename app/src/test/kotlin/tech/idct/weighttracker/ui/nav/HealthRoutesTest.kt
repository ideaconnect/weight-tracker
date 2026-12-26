package tech.idct.weighttracker.ui.nav

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import tech.idct.weighttracker.domain.AppSettings
import tech.idct.weighttracker.ui.HealthState

/** Which page follows which. */
class HealthRoutesTest {

    private val connected = HealthState(
        available = true, readGranted = true, backgroundSupported = true, answered = true,
    )
    private val settings = AppSettings(healthConnectEnabled = true)

    @Test
    fun `after the connection comes the question about the background`() {
        listOf(true, false).forEach {
            assertEquals(Routes.BACKGROUND_SYNC, afterHealthConnected(connected, settings, inWelcome = it))
        }
    }

    @Test
    fun `a phone that cannot read in the background is not asked about it`() {
        val older = connected.copy(backgroundSupported = false)
        assertEquals("the welcome ends", Routes.HOME, afterHealthConnected(older, settings, inWelcome = true))
        assertNull("the page stays", afterHealthConnected(older, settings, inWelcome = false))
    }

    @Test
    fun `what is already answered is not asked again`() {
        val answered = settings.copy(backgroundSyncEnabled = true)
        assertNull(afterHealthConnected(connected.copy(backgroundGranted = true), answered, inWelcome = false))
        assertEquals(
            "a permission that is gone is",
            Routes.BACKGROUND_SYNC, afterHealthConnected(connected, answered, inWelcome = false),
        )
    }

    @Test
    fun `the background sync row opens the connection where there is none`() {
        assertEquals(Routes.BACKGROUND_SYNC, backgroundSyncPage(connected, settings))
        assertEquals(Routes.HEALTH_CONNECT, backgroundSyncPage(connected, AppSettings()))
        assertEquals(Routes.HEALTH_CONNECT, backgroundSyncPage(connected.copy(readGranted = false), settings))
    }
}
