package tech.idct.weighttracker.data.ads

import com.google.android.ump.ConsentInformation.ConsentStatus
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * When an ad may be asked for. The scenarios run with a stand-in for Google, so what the app
 * makes of Google's own answers is held here.
 */
class AdConsentTest {

    private val statuses =
        listOf(ConsentStatus.UNKNOWN, ConsentStatus.NOT_REQUIRED, ConsentStatus.REQUIRED, ConsentStatus.OBTAINED)

    @Test
    fun `before the server was heard only an answer given earlier counts`() {
        val allowed = statuses.filter { AdConsent.adsAllowed(canRequestAds = true, heard = false, status = it) }
        assertEquals(listOf(ConsentStatus.OBTAINED), allowed)
    }

    @Test
    fun `once it was heard Google decides`() {
        statuses.forEach {
            assertTrue(AdConsent.adsAllowed(canRequestAds = true, heard = true, status = it))
            assertFalse(AdConsent.adsAllowed(canRequestAds = false, heard = true, status = it))
        }
        assertFalse(AdConsent.adsAllowed(canRequestAds = false, heard = false, status = ConsentStatus.OBTAINED))
    }
}
