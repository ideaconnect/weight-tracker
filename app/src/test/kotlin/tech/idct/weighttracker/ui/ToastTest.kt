package tech.idct.weighttracker.ui

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** How long a message at the bottom of the screen stays. */
class ToastTest {

    /** 110 characters take longer than the 2.4 seconds of a short one, and a date in them may be the way out. */
    @Test
    fun `a long message stays until it is read`() {
        val refusal = "Out of reach: this asks for ≈2100 kcal / day deficit. " +
            "The soonest date that would work is 2027-03-02."
        assertTrue("${Toast(refusal).readingMillis} ms", Toast(refusal).readingMillis >= 6000)
        assertEquals("a short one is not hurried away either", 2400, Toast("CSV saved").readingMillis)
        val lengths = (1..200).map { Toast("x".repeat(it)).readingMillis }
        assertEquals("longer is never shorter", lengths.sorted(), lengths)
    }
}
