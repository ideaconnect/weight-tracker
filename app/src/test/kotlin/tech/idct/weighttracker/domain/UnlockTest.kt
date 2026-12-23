package tech.idct.weighttracker.domain

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.concurrent.TimeUnit

/**
 * §10 and the terms: a purchase that Google Play has not listed for a week loses the unlock,
 * and nothing shorter does. That is what a refund looks like from here. No emulator can buy
 * or refund anything, so this walk is what holds the rule.
 */
class UnlockTest {

    private val start = 1_800_000_000_000L
    private fun day(n: Int) = start + TimeUnit.DAYS.toMillis(n.toLong())

    /** The answers Play gives on these days: whether the purchase was in the list. */
    private fun Unlock.after(vararg answers: Pair<Int, Boolean>): Unlock =
        answers.fold(this) { unlock, (day, owned) -> unlock.afterPlay(owned, day(day)) }

    private val paid = Unlock().after(0 to true)

    @Test
    fun `a purchase in the list unlocks at once`() {
        assertTrue(paid.unlocked)
        assertEquals(day(0), paid.verifiedAt)
    }

    @Test
    fun `one answer without the purchase takes nothing away`() {
        val doubted = paid.after(1 to false)
        assertTrue(doubted.unlocked)
        assertEquals(day(1), doubted.missingSince)
        assertFalse(doubted.takenBack)
    }

    @Test
    fun `a second answer a week later does`() {
        assertTrue(paid.after(1 to false, 2 to false, 7 to false).unlocked)
        val refunded = paid.after(1 to false, 2 to false, 8 to false)
        assertFalse(refunded.unlocked)
        assertTrue(refunded.takenBack)
    }

    @Test
    fun `the week begins with the first answer and not with the last good one`() {
        // Two months without opening the app, and then Play's list is briefly wrong.
        assertTrue(paid.after(60 to false).unlocked)
        assertTrue(paid.after(60 to false, 61 to false).unlocked)
    }

    @Test
    fun `one answer with the purchase clears the doubt`() {
        val back = paid.after(1 to false, 5 to true)
        assertEquals(null, back.missingSince)
        assertTrue("the week starts over", back.after(8 to false, 14 to false).unlocked)
        assertFalse(back.after(8 to false, 15 to false).unlocked)
    }

    @Test
    fun `what was taken back returns with the purchase`() {
        val again = paid.after(1 to false, 8 to false, 9 to true)
        assertTrue(again.unlocked)
        assertFalse(again.takenBack)
        assertTrue(again.after(10 to false).unlocked)
    }

    @Test
    fun `somebody who never paid has nothing to lose`() {
        val free = Unlock().after(0 to false, 30 to false)
        assertEquals(Unlock(), free)
        assertFalse(free.takenBack)
    }

    @Test
    fun `a clock put back starts the week again rather than ending it late`() {
        val doubted = paid.after(40 to false, 2 to false)
        assertEquals(day(2), doubted.missingSince)
        assertFalse(doubted.after(9 to false).unlocked)
    }
}
