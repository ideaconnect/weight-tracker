package tech.idct.weighttracker.ui

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import tech.idct.weighttracker.domain.AppSettings
import tech.idct.weighttracker.domain.EntrySource
import tech.idct.weighttracker.domain.WeightEntry
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.ZoneId

/** What the rows of Settings and the Account screen say about the backup and the reminder. */
class FormatAccountTest {

    private val today = LocalDate.parse("2026-12-26")
    private val signedIn = AppSettings(signedInEmail = "name@example.com", backupEnabled = true)

    private fun at(day: LocalDate): Long =
        LocalDateTime.of(day, java.time.LocalTime.of(7, 31)).atZone(ZoneId.systemDefault()).toInstant().toEpochMilli()

    private fun line(
        settings: AppSettings = signedIn,
        paused: Boolean = false,
        backupAt: LocalDate? = today,
        lastGoodAt: LocalDate? = today,
    ) = Format.accountLine(settings, paused, backupAt?.let(::at), lastGoodAt?.let(::at), today)

    @Test
    fun `the row says what the backup does`() {
        assertEquals("Offline — nothing uploaded", line(AppSettings()))
        assertEquals("name@example.com · backup off", line(signedIn.copy(backupEnabled = false)))
        assertEquals("name@example.com · backup on", line())
        assertEquals("name@example.com · no backup yet", line(backupAt = null, lastGoodAt = null))
        assertEquals("Backup paused · choose which copy to keep", line(paused = true))
    }

    @Test
    fun `a backup that failed for more than a week is not said to be on`() {
        val monthAgo = today.minusDays(30)
        assertEquals("name@example.com · last backup 2026-11-26", line(backupAt = monthAgo, lastGoodAt = monthAgo))
        val week = today.minusDays(7)
        assertEquals("name@example.com · backup on", line(backupAt = week, lastGoodAt = week))
        assertEquals("name@example.com · last backup 2026-12-18", line(backupAt = week.minusDays(1), lastGoodAt = week.minusDays(1)))
    }

    /** Nothing logged for a month, and every day the server said that the copy is complete. */
    @Test
    fun `an old copy that is still complete is no reason for doubt`() {
        assertEquals("name@example.com · backup on", line(backupAt = today.minusDays(30), lastGoodAt = today))
    }

    @Test
    fun `the reminder's row says when Android keeps it off the screen`() {
        val on = AppSettings(reminderEnabled = true)
        assertEquals("08:00", Format.reminderLine(on, blocked = false))
        assertEquals("08:00 · blocked", Format.reminderLine(on, blocked = true))
        assertEquals("a reminder that is off is not blocked", "Off", Format.reminderLine(AppSettings(), blocked = true))
    }

    @Test
    fun `both copies are named by their date and their size`() {
        val here = listOf(
            WeightEntry(LocalDate.parse("2026-12-25"), 79f, EntrySource.MANUAL),
            WeightEntry(today, 79.2f, EntrySource.MANUAL),
        )
        assertEquals(
            "The backup from 2026-12-20 07:31 holds 412 weights, the last from 2026-12-20. " +
                "This phone holds 2 weights, the last from 2026-12-26. The copy you don't keep is gone for good.",
            Format.twoCopies(at(LocalDate.parse("2026-12-20")), 412, LocalDate.parse("2026-12-20"), here),
        )
        assertEquals(
            "The backup holds 1 weight from 2026-12-20. This phone holds no weights. " +
                "The copy you don't keep is gone for good.",
            Format.twoCopies(null, 1, LocalDate.parse("2026-12-20"), emptyList()),
        )
    }

    @Test
    fun `deleting everything says what becomes of the copy in the account`() {
        fun note(signedIn: Boolean) = Format.deleteAllNote(signedIn, healthAvailable = false)
        assertTrue("signed out here" in note(signedIn = true))
        assertTrue("A backup in your account stays" in note(signedIn = true))
        assertFalse("a backup can bring it back", "cannot be recovered" in note(signedIn = true))
        assertTrue("cannot be recovered" in note(signedIn = false))
        assertFalse("account" in note(signedIn = false))
    }
}
