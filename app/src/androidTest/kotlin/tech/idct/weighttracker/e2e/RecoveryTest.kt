package tech.idct.weighttracker.e2e

import android.content.Context
import android.os.SystemClock
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate
import java.util.concurrent.CountDownLatch

/**
 * What the app does when Play or the account's server fails for a moment. The real
 * ones cannot be asked to fail, so the account talks to a stand-in on the phone.
 */
class RecoveryTest : E2eTestBase() {

    /** Signed in with backup on, holding a token that has to be renewed first. */
    private fun signedInWithAnExpiredToken() {
        resetApp(seed = true)
        standInAccount()
        server.knows(EMAIL, "refresh-1")
        expireToken()
        runBlocking { repo.updateSettings { it.copy(signedInEmail = EMAIL, backupEnabled = true) } }
    }

    private fun expireToken() {
        app.getSharedPreferences("wt_account", Context.MODE_PRIVATE).edit()
            .putString("access", "old").putString("refresh", "refresh-1")
            .putLong("expiresAt", 1L)
            .putString("email", EMAIL).putString("userId", "1")
            .commit()
    }

    /** The copy in the account was made then, and nobody could reach it since. */
    private fun lastBackup(daysAgo: Long) {
        val then = System.currentTimeMillis() - daysAgo * 24 * 60 * 60 * 1000
        app.getSharedPreferences("wt_backup", Context.MODE_PRIVATE).edit()
            .putLong("lastBackupAt", then).putLong("lastGoodAt", then).commit()
    }

    /**
     * "Too many requests" is not "signed out". It used to be: any 4xx on a refresh ended
     * the session and switched the backup off. A session the server says is gone still ends.
     */
    @Test
    fun aBusyServerDoesNotSignAnybodyOut() {
        server.refresh = 429 to """{"code":429,"error_code":"over_request_rate_limit","msg":"Slow down"}"""
        signedInWithAnExpiredToken()
        lastBackup(daysAgo = 30)
        launchApp()
        pollUntil { server.refreshes > 0 }
        tapTab("Settings")
        // One failure is nobody's business. After a month of them "backup on" would be a lie.
        waitFor("$EMAIL · last backup ${LocalDate.now().minusDays(30)}")
        screenshot("busy-server-still-signed-in")
        assertEquals("nothing went up", 0, server.uploads)

        // The server has a moment again, and so does the backup.
        server.refresh = null
        tapTab("Home")
        tapByDescription("Log weight")
        logWeightViaKeypad("78.8")
        pollUntil(timeoutMs = 20_000) { server.uploads > 0 }
        tapTab("Settings")
        waitFor("$EMAIL · backup on")
        tapTab("Home")

        server.refresh = 400 to """{"code":400,"error_code":"refresh_token_not_found","msg":"Gone"}"""
        expireToken()
        tapByDescription("Log weight")
        logWeightViaKeypad("78.6")
        waitFor("Signed out — backups have stopped", timeoutMs = 20_000)
        tapTab("Settings")
        waitFor("Offline — nothing uploaded")
    }

    /**
     * An automatic upload that finds another device's copy stops, and says so where
     * somebody will see it: once in passing, then on the Settings row until it is settled.
     */
    @Test
    fun aPausedBackupIsSaidOutLoud() {
        server.knows(EMAIL, "refresh-1")
        server.holdsAnotherDevicesCopy(EMAIL)
        signedInWithAnExpiredToken()
        launchApp()
        waitFor("Backup paused · the copy in your account differs", timeoutMs = 20_000)
        screenshot("backup-paused-on-home")
        tapTab("Settings")
        waitFor("Backup paused · choose which copy to keep")
        screenshot("backup-paused-in-settings")

        tap("Account & backup")
        waitFor(QUESTION)
        // Neither copy is called the newer one: what each of them holds is for the reader to judge.
        waitFor("holds 1 weight from 2026-08-19.", substring = true)
        waitFor("This phone holds ${runBlocking { repo.entries().size }} weights, the last from ${LocalDate.now()}.", substring = true)
        screenshot("which-copy-to-keep")
        tap("Decide later")
        waitUntilGone(QUESTION)
        device.pressBack()
        waitFor("Backup paused · choose which copy to keep")
        assertEquals("the other copy is untouched", 0, server.uploads)

        tap("Account & backup")
        waitFor(QUESTION)
        tap("Keep this phone's data")
        pollUntil(timeoutMs = 20_000) { server.uploads > 0 }
        waitUntilGone(QUESTION)
        device.pressBack()
        waitFor("$EMAIL · backup on")
    }

    /**
     * The row is written and the answer lost on the way back. The timestamp on it is one this
     * phone never heard of, and it used to report its own backup as another device's.
     */
    @Test
    fun aLostAnswerIsNotAnotherDevice() {
        server.losesAnswers = true
        signedInWithAnExpiredToken()
        launchApp()
        pollUntil(timeoutMs = 20_000) { server.lost > 0 }
        waitForHome()

        server.losesAnswers = false
        tapByDescription("Log weight")
        logWeightViaKeypad("78.8")
        pollUntil(timeoutMs = 20_000) { server.uploads > 0 }
        tapTab("Settings")
        waitFor("$EMAIL · backup on")
    }

    /**
     * Everything deleted while the server is still answering. The late answer used to sign the
     * account back in, or to claim the cloud copy for this phone: the next backup, of an empty
     * phone, then replaced it without a question.
     */
    @Test
    fun deletingEverythingIsNotUndoneByALateAnswer() {
        // The look at the cloud copy twice: before there is one, and at the one that went up.
        val look = "GET /rest/v1/backups"
        val steps = listOf("grant_type=refresh_token" to 0, look to 0, "POST /rest/v1/backups" to 1, look to 1)
        for ((late, uploads) in steps) {
            signedInWithAnExpiredToken()
            val answer = CountDownLatch(1)
            server.holds = late to answer
            launchApp()
            deleteBefore(answer)
            waitFor("Offline — nothing uploaded")
            fun stored(name: String) = app.getSharedPreferences(name, Context.MODE_PRIVATE)
            assertEquals("$late: signed out", null, stored("wt_account").getString("access", null))
            assertEquals("$late: the copy is nobody's here", 0L, stored("wt_backup").getLong("ownedAt", 0L))
            assertEquals("$late: nor its id", null, stored("wt_backup").getString("lastUploadId", null))
            // Only the upload that had already left when everything was deleted.
            assertEquals("$late: uploads", uploads, server.uploads)
            assertNotVisible("Backup paused")
            server.holds = null
        }
    }

    /** The same while another phone's copy is fetched to be asked about: nobody is asked. */
    @Test
    fun deletingEverythingTakesTheQuestionAboutTheCopyWithIt() {
        signedInWithAnExpiredToken()
        server.holdsAnotherDevicesCopy(EMAIL)
        val answer = CountDownLatch(1)
        server.holds = "select=payload" to answer
        launchApp()
        deleteBefore(answer)
        waitFor("Offline — nothing uploaded")
        assertNotVisible("Backup paused")
        tap("Account & backup")
        waitFor("Create an account")
        assertNotVisible("The backup and this phone differ")
        assertEquals("nothing was sent over it", 0, server.uploads)
    }

    /** The same while the cloud copy is on its way down: everything came back. */
    @Test
    fun deletingEverythingIsNotUndoneByARestore() {
        signedInWithAnExpiredToken()
        launchApp()
        pollUntil(timeoutMs = 20_000) { server.uploads > 0 }
        tapTab("Settings")
        tap("Account & backup")
        waitFor("Last backup date:")
        tap("Restore from the backup")
        waitFor("Restore from the backup?")
        val copy = CountDownLatch(1)
        server.holds = "GET /rest/v1/backups" to copy
        tap("Restore everything")
        pollUntil { server.holding }
        device.pressBack()
        deleteBefore(copy)
        assertEquals("nothing came back", 0, runBlocking { repo.entries().size })
    }

    /** Deletes everything once the server is holding an answer back, then lets it go. */
    private fun deleteBefore(answer: CountDownLatch) {
        pollUntil(timeoutMs = 20_000) { server.holding }
        tapTab("Settings")
        tap("Delete all data")
        waitFor("You are signed out here. A backup in your account stays", substring = true)
        tap("Delete everything")
        waitFor("All data deleted")
        answer.countDown()
        pollUntil { !server.holding }
        SystemClock.sleep(1_000)
    }

    /**
     * No emulator can buy anything, which makes it the phone Play does not answer: the
     * paywall says so and its button asks again. Once paid for, the paywall goes.
     */
    @Test
    fun thePaywallAsksAgainAndClosesOncePaid() {
        resetApp(seed = true)
        launchApp()
        tapTab("Settings")
        tap("Widgets & no ads")
        waitFor("Preview · unlock to place them")
        tap("Unlock")
        waitFor("Try again", timeoutMs = 20_000)
        waitFor("Google Play", substring = true)
        screenshot("paywall-play-does-not-answer")
        tap("Try again")
        waitFor("Google Play", substring = true)

        runBlocking { repo.setUnlocked(true) }
        waitUntilGone("Keep using the free version")
        waitFor("Widgets unlocked · the ad banner is gone")
        screenshot("paywall-paid")
    }

    /**
     * Nor can an emulator be given its money back. What Play would have said is said for it:
     * the purchase is not in its list, and a week later it still is not.
     */
    @Test
    fun aRefundTakesTheUnlockBack() {
        resetApp(seed = true, unlock = true)
        launchApp()
        waitForHome()
        val now = System.currentTimeMillis()
        assertFalse("one answer changes nothing", runBlocking { repo.noteFromPlay(owned = false, now = now) })
        tapTab("Settings")
        waitFor("Widgets unlocked")

        val week = 7 * 24 * 60 * 60 * 1000L
        assertTrue("a second one does", runBlocking { repo.noteFromPlay(owned = false, now = now + week) })
        waitFor("Google Play lists no purchase · widgets locked")
        waitUntilGone("Google Play lists no purchase · widgets locked")
        tap("Widgets & no ads")
        waitFor("Preview · unlock to place them")
        tap("Unlock")
        waitFor("If you paid with another Google account", substring = true)
        screenshot("paywall-taken-back")

        // Found again, with the account back on the phone.
        assertTrue("and so does the purchase", runBlocking { repo.noteFromPlay(owned = true, now = now) })
        waitUntilGone("Keep using the free version")
        waitFor("Widgets unlocked · the ad banner is gone")
        screenshot("unlock-found-again")
    }

    private companion object {
        const val EMAIL = "stand-in@example.com"
        const val QUESTION = "The backup and this phone differ"
    }
}
