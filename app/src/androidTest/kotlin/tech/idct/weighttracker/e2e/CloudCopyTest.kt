package tech.idct.weighttracker.e2e

import android.content.Context
import android.os.SystemClock
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import kotlinx.coroutines.runBlocking
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import tech.idct.weighttracker.data.health.HealthConnectManager
import tech.idct.weighttracker.data.health.SyncService
import tech.idct.weighttracker.domain.EntrySource
import tech.idct.weighttracker.domain.PlanMode
import tech.idct.weighttracker.domain.WeightEntry
import tech.idct.weighttracker.domain.WeightUnit
import java.time.LocalDate
import java.time.OffsetDateTime
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.concurrent.CountDownLatch

/**
 * The one copy an account holds: when it is sent, whose it is, and what comes back out of it.
 * Always against the stand-in server, which can say how often it was asked and for how much.
 */
class CloudCopyTest : E2eTestBase() {

    private val today: LocalDate = LocalDate.now()

    @Before
    fun onThePhone() = standInAccount()

    private fun signedIn(seed: Boolean = true, backup: Boolean = true) {
        createConfirmedUser(EMAIL, PASSWORD)
        resetApp(seed = seed, signedIn = EMAIL to PASSWORD)
        runBlocking { repo.updateSettings { it.copy(backupEnabled = backup) } }
    }

    private fun waitForUploads(count: Int) = pollUntil(timeoutMs = 60_000) { server.uploads == count }

    /** Longer than the pause after a change before it is sent. */
    private fun giveItTimeToUpload() = SystemClock.sleep(5_000)

    private fun setTheBackupSwitch() {
        waitFor("Verified")
        compose.onNodeWithTag("backupSwitch").performClick()
    }

    /** Neither a return to the app nor the next weight puts back what was deleted. */
    @Test
    fun aDeletedCopyStaysDeleted() {
        signedIn()
        startAppByIntent()
        waitForUploads(1)
        openAccount()
        tap("Clear backed-up data")
        waitFor("The cloud copy is deleted and backup is switched off.", substring = true)
        tap("Delete the backup")
        waitFor("Backed-up data deleted, backup is off")
        waitFor("No backup yet")
        assertEquals("the row is gone", null, serverBackup(EMAIL))
        assertFalse(runBlocking { repo.settings().backupEnabled })
        screenshot("deleted-and-switched-off")
        device.pressBack()
        waitFor("$EMAIL · backup off")

        backgroundApp(pauseMs = 1_000)
        foregroundApp()
        tapTab("Home")
        tapByDescription("Log weight")
        logWeightViaKeypad("78.8")
        giveItTimeToUpload()
        assertEquals("nor does a new weight bring it back", null, serverBackup(EMAIL))
        assertEquals(1, server.uploads)
    }

    /** Refused or out of reach: it is said in words, and the phone, the copy and the switch stay as they are. */
    @Test
    fun whatTheServerRefusesChangesNothing() {
        signedIn()
        launchApp()
        waitForUploads(1)
        openAccount()
        waitFor("Verified")
        val entries = runBlocking { repo.entries() }
        fun ask(row: String, answer: String) {
            tap(row)
            tap(answer)
        }

        server.refuses["GET /rest/v1/backups"] = 503 to "{}"
        ask("Restore from the backup", "Restore everything")
        waitFor(TROUBLE)
        screenshot("restore-refused")
        server.refuses["GET /rest/v1/backups"] = 0 to ""
        ask("Restore from the backup", "Restore everything")
        waitFor(UNREACHABLE)
        assertEquals(entries, runBlocking { repo.entries() })
        server.refuses.clear()

        server.refuses["DELETE /rest/v1/backups"] = 503 to "{}"
        ask("Clear backed-up data", "Delete the backup")
        waitFor(TROUBLE)
        server.refuses["DELETE /rest/v1/backups"] = 0 to ""
        ask("Clear backed-up data", "Delete the backup")
        waitFor(UNREACHABLE)
        assertTrue("the copy is still there", serverBackup(EMAIL) != null)
        assertTrue("and so is the switch", runBlocking { repo.settings().backupEnabled })
        server.refuses.clear()

        // Switched off and on again, which sends it now, by hand.
        setTheBackupSwitch()
        server.refuses["/rest/v1/backups"] = 401 to """{"code":"PGRST301","message":"JWT cryptographic operation failed"}"""
        setTheBackupSwitch()
        waitFor("That didn't work — try again later")
        assertNotVisible("401")
        server.refuses.clear()
    }

    /** The copy is still the one this phone made, so there is nothing to ask. */
    @Test
    fun thisPhoneKnowsItsOwnCopyAfterSigningInAgain() {
        signedIn()
        launchApp()
        waitForUploads(1)
        openAccount()
        tap("Sign out")
        waitFor("Create an account")
        device.pressBack()
        tapTab("Home")
        tapByDescription("Log weight")
        logWeightViaKeypad("78.8")

        openAccount()
        signIn(EMAIL, PASSWORD)
        setTheBackupSwitch()
        waitForUploads(2)
        waitFor("Backed up")
        assertNotVisible("The backup and this phone differ")

        // The same where the server ended the session and nobody here signed out.
        // Not before the weight logged above has had its turn, or that is what meets the refusal
        // and the words are gone again by the time they are looked for.
        giveItTimeToUpload()
        server.refresh = 400 to """{"code":400,"error_code":"refresh_token_not_found","msg":"Gone"}"""
        expireToken()
        device.pressBack()
        tapTab("Home")
        tapByDescription("Log weight")
        logWeightViaKeypad("78.6")
        waitFor("Signed out — backups have stopped")
        server.refresh = null
        openAccount()
        signIn(EMAIL, PASSWORD)
        setTheBackupSwitch()
        waitForUploads(3)
        waitFor("Backed up")
        assertNotVisible("The backup and this phone differ")
        assertEquals(78.6, lastKg(), 0.001)
        screenshot("own-copy-replaced-without-a-question")
    }

    /** The answer comes seconds later, and by then its message would lie on the keys or the buttons. */
    @Test
    fun aLateAnswerIsNotSaidOverWhatIsOpen() {
        val open = mapOf<String, () -> Unit>(
            "keypad" to {
                device.pressBack()
                tapTab("Home")
                tapByDescription("Log weight")
                waitFor("Save")
            },
            "question" to {
                tapInScroll("Delete account")
                waitFor("Delete this account?")
            },
        )
        open.values.forEachIndexed { before, openIt ->
            signedIn(backup = false)
            val answer = CountDownLatch(1)
            server.holds = "POST /rest/v1/backups" to answer
            launchApp()
            openAccount()
            setTheBackupSwitch()
            pollUntil(timeoutMs = 20_000) { server.holding }
            openIt()
            answer.countDown()
            waitForUploads(before + 1)
            pollUntil { !server.holding }
            assertStaysAway("Backed up")
            screenshot("nothing-over-the-${open.keys.elementAt(before)}")
        }
    }

    /** The conflict comes up over a question that is still open once it is settled. */
    @Test
    fun theAnswerToOneQuestionIsNotSaidOverAnother() {
        signedIn(backup = false)
        server.holdsAnotherDevicesCopy(EMAIL)
        launchApp()
        openAccount()
        waitFor("Last backup date:")
        val answer = CountDownLatch(1)
        server.holds = "GET /rest/v1/backups" to answer
        setTheBackupSwitch()
        pollUntil(timeoutMs = 20_000) { server.holding }
        tapInScroll("Delete account")
        waitFor("Delete this account?")
        server.holds = null
        answer.countDown()

        waitFor("The backup and this phone differ")
        tap("Keep this phone's data")
        waitForUploads(1)
        assertStaysAway("Backed up")
        waitFor("Delete this account?")
        screenshot("one-question-left")
        tap("Cancel")
        waitFor("Verified")
    }

    private fun expireToken() {
        app.getSharedPreferences("wt_account", Context.MODE_PRIVATE).edit()
            .putLong("expiresAt", 1L).commit()
    }

    private fun lastKg(): Double {
        val entries = serverBackup(EMAIL)!!.getJSONObject("payload").getJSONArray("entries")
        return entries.getJSONObject(entries.length() - 1).getDouble("kg")
    }

    /** Two years of weights are 100 KB each way. A return to the app asks for a few bytes. */
    @Test
    fun anUnchangedHistoryIsNotSentAgain() {
        signedIn()
        startAppByIntent()
        waitForUploads(1)
        val first = server.asked.last { "POST /rest/v1/backups" in it.request }
        assertTrue("the whole copy went up: $first", first.up > 2_000)
        giveItTimeToUpload()

        server.asked.clear()
        repeat(2) { returns ->
            backgroundApp(pauseMs = 1_000)
            foregroundApp()
            pollUntil { server.asked.count { "/rest/v1/backups" in it.request } > returns }
        }
        giveItTimeToUpload()
        assertEquals(1, server.uploads)
        val looks = server.asked.filter { "/rest/v1/backups" in it.request }
        assertTrue("$looks", looks.all { it.up == 0 && it.down < 200 })

        // Everything in the copy counts as a change, not only a weight.
        tapTab("Plan")
        tap("Edit")
        waitFor("Target weight")
        tapByDescription("Lower by 0.5")
        tapInScroll("Save plan")
        waitForUploads(2)
        tapTab("Settings")
        tap("Pounds")
        waitForUploads(3)
        assertEquals("LB", serverBackup(EMAIL)!!.getJSONObject("payload").getString("unit"))
        giveItTimeToUpload()
        assertEquals("one change, one upload", 3, server.uploads)
        assertNotInTheLog(EMAIL, "access-", "refresh-", "79.2")
    }

    /**
     * Nobody opens the app for weeks when the scale writes to Health Connect and a widget shows
     * the figure. What the reading itself goes through is [HealthConnectTest]'s.
     */
    @Test
    fun aWeightIsBackedUpWithTheAppClosed() {
        signedIn()
        val sync = SyncService(app, repo, HealthConnectManager(app))
        val read = listOf(WeightEntry(today.minusDays(200), 85.3f, EntrySource.HEALTH_CONNECT))
        runBlocking { sync.store(read) }
        waitForUploads(1)
        assertTrue("85.3" in serverBackup(EMAIL)!!.getJSONObject("payload").getJSONArray("entries").toString())

        // Most syncs read what is here already.
        server.asked.clear()
        runBlocking { sync.store(read) }
        giveItTimeToUpload()
        assertEquals("nothing new, nobody asked", emptyList<Any>(), server.asked)

        // Nor does a weight typed into the notification need the app.
        runBlocking {
            repo.deleteEntry(today)
            repo.updateSettings { it.copy(reminderEnabled = true) }
        }
        replyInline("80,1")
        waitForUploads(2)
        assertEquals(80.1, lastKg(), 0.001)
    }

    @Test
    fun everythingInTheCopyComesBack() {
        createConfirmedUser(EMAIL, PASSWORD)
        server.holds(EMAIL, CloudCopies.inPounds())
        resetApp(signedIn = EMAIL to PASSWORD)
        launchApp()
        openAccount()
        val made = OffsetDateTime.parse("2026-08-20T07:00:00Z").atZoneSameInstant(ZoneId.systemDefault())
            .format(DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm"))
        waitFor(made)
        tap("Restore from the backup")
        waitFor("the backup from $made", substring = true)
        tap("Restore everything")
        waitFor("Everything restored from the backup")
        device.pressBack()
        tapTab("Home")
        // Entered in pounds, and shown in pounds on a phone that never heard of them.
        waitFor("312.4", substring = true)
        waitFor("lb", substring = true)
        assertNotVisible("141.7")
        screenshot("restored-in-pounds")

        runBlocking {
            assertEquals(WeightUnit.LB, repo.settings().unit)
            assertEquals("an-earlier-plan", repo.settings().celebratedPlanKey)
            val plan = checkNotNull(repo.plan())
            assertEquals(today.minusDays(9), plan.startDate)
            assertEquals(143.153f, plan.startKg, 0.0001f)
            assertEquals(129.2738f, plan.targetKg, 0.0001f)
            assertEquals(PlanMode.AT_PACE, plan.mode)
            assertEquals(today.plusDays(145), plan.targetDate)
            assertEquals(0.68f, checkNotNull(plan.ratePerWeek), 0.0001f)
            val scale = checkNotNull(repo.entry(today.minusDays(9)))
            assertEquals(EntrySource.HEALTH_CONNECT, scale.source)
            assertEquals("record-9", scale.hcRecordId)

            // A day that was deleted there stays empty here, whatever Health Connect holds.
            val deleted = today.minusDays(2)
            repo.mergeHealthConnectEntries(listOf(WeightEntry(deleted, 142f, EntrySource.HEALTH_CONNECT)))
            assertEquals(null, repo.entry(deleted))
        }

        // The copy is this phone's now, and complete: nothing to ask and nothing to send.
        openAccount()
        setTheBackupSwitch()
        waitFor("Backed up")
        assertEquals(0, server.uploads)
    }

    @Test
    fun aCopyThatCannotBeReadChangesNothing() {
        createConfirmedUser(EMAIL, PASSWORD)
        val newer = CloudCopies.inPounds().put("version", 3)
        val broken = CloudCopies.inPounds()
            .put("entries", JSONArray().put(JSONObject().put("date", "yesterday").put("kg", 80).put("source", "MANUAL")))
        resetApp(seed = true, signedIn = EMAIL to PASSWORD)
        val before = runBlocking { repo.entries() to repo.plan() }
        launchApp()
        openAccount()
        for ((copy, answer) in listOf(
            newer to "This backup was made by a newer version of the app",
            broken to "Part of this backup is unreadable — nothing was changed",
        )) {
            server.holds(EMAIL, copy)
            tap("Restore from the backup")
            tap("Restore everything")
            waitFor(answer)
            assertEquals(before, runBlocking { repo.entries() to repo.plan() })
        }
        screenshot("copy-unreadable")
        assertEquals(WeightUnit.KG, runBlocking { repo.settings().unit })
    }

    private companion object {
        const val TROUBLE = "The server is having trouble — try again in a moment"
        const val UNREACHABLE = "Couldn't reach the server — check your connection"
        const val EMAIL = "stand-in@example.com"
        const val PASSWORD = "stand-in-pass-1"
    }
}
