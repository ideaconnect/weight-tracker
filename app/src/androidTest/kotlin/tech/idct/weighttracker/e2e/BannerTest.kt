package tech.idct.weighttracker.e2e

import android.content.Context
import android.view.View
import androidx.compose.material3.Text
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import tech.idct.weighttracker.data.ads.AdBanner
import tech.idct.weighttracker.data.ads.AdConsent
import tech.idct.weighttracker.data.ads.Banner

/** The banner runs while somebody looks at Home, and has the width that Google asks for. */
class BannerTest : E2eTestBase() {

    private val told = mutableListOf<String>()

    private inner class Fake(context: Context) : Banner {
        override val view = View(context)
        override fun pause() { told += "pause" }
        override fun resume() { told += "resume" }
        override fun destroy() { told += "destroy" }
    }

    @Test
    fun theBannerRestsWithTheAppAndEndsWithItsPlace() {
        show { AdBanner(make = { Fake(it) }) }
        told.clear()
        moveTo(Lifecycle.State.STARTED)
        assertEquals("behind a dialog of the system", listOf("pause"), told)
        moveTo(Lifecycle.State.CREATED)
        assertEquals("and in the background", listOf("pause"), told)
        moveTo(Lifecycle.State.RESUMED)
        assertEquals("and back", listOf("pause", "resume"), told)
        show { Text("Another screen") }
        waitFor("Another screen")
        assertEquals("destroy", told.last())
        assertEquals("once", 1, told.count { it == "destroy" })
    }

    @Test
    fun aNarrowPhoneHasTheWholeBanner() {
        google.answer = AdConsent.State(adsAllowed = true)
        resetApp(seed = true)
        showApp(320.dp, 640.dp, 1f)
        waitForHome()
        val banner = compose.onNodeWithTag("ad-banner").performScrollTo().fetchSemanticsNode()
        assertEquals("its width in dp", 320f, banner.size.width / density, 0.5f)
        assertTrue("it is on the screen: ${banner.boundsInRoot}", banner.boundsInRoot.width / density > 319.5f)
        screenshot("banner-320dp")

        showApp(300.dp, 640.dp, 1f)
        waitForHome()
        assertTrue("no place for one", compose.onAllNodes(hasTestTag("ad-banner")).fetchSemanticsNodes().isEmpty())
    }
}
