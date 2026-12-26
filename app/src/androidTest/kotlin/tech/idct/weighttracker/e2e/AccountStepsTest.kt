package tech.idct.weighttracker.e2e

import android.content.Context
import android.view.inputmethod.EditorInfo
import androidx.compose.ui.test.assertTextContains
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import tech.idct.weighttracker.data.account.SupabaseClient
import tech.idct.weighttracker.ui.Format
import java.time.LocalDate
import java.util.concurrent.CountDownLatch

/**
 * An account flow is several calls, and any of them can fail with the ones before it done.
 * What the reader is told then, and what they are left with. Always against the stand-in
 * server, because the real one cannot be asked to fail.
 */
class AccountStepsTest : E2eTestBase() {

    @Before
    fun onThePhone() = standInAccount()

    private fun openedSignedOut() {
        resetApp(seed = true)
        launchApp()
        openAccount()
    }

    private fun openedSignedIn() {
        createConfirmedUser(EMAIL, PASSWORD)
        resetApp(seed = true, signedIn = EMAIL to PASSWORD)
        launchApp()
        openAccount()
        waitFor("Verified")
    }

    private fun entries(): Int = runBlocking { repo.entries().size }

    /** This phone's own session, as the stand-in numbers them. */
    private fun ownSession(): String = app.getSharedPreferences("wt_account", Context.MODE_PRIVATE)
        .getString("access", null).orEmpty().removePrefix("access-")

    /** The server keeps the password of the first try and says nothing about it. */
    @Test
    fun theLastPasswordTypedIsTheOneThatCounts() {
        openedSignedOut()
        signUp(EMAIL, "sumer2026")
        device.pressBack()
        waitFor("Create an account")
        typeInto("PASSWORD · AT LEAST 6 CHARACTERS", "summer2026")
        tap("Create account")
        waitFor("Check your email")
        typeInto("CODE", waitForCode(EMAIL, "signup"))
        tap("Verify")
        answerBackupQuestion(yes = false)
        waitFor("Verified")

        tap("Sign out")
        signIn(EMAIL, "summer2026")
        waitFor("Verified")
        screenshot("signed-in-with-the-corrected-password")
        assertNotInTheLog(EMAIL, "summer2026", "sumer2026", "access-", "refresh-")
    }

    /** The other answer to a taken address, see [StandInServer.hidesAccounts]: a success, and no mail. */
    @Test
    fun aTakenAddressIsNotPromisedACode() {
        server.hidesAccounts = true
        createConfirmedUser(EMAIL, PASSWORD)
        openedSignedOut()
        tap("Create an account")
        typeInto("EMAIL", EMAIL)
        typeInto("PASSWORD · AT LEAST 6 CHARACTERS", "some-other-password-2")
        tap("Create account")

        waitFor("already an account", substring = true)
        assertNotVisible("Check your email")
        signIn(EMAIL, PASSWORD)
        waitFor("Verified")
    }

    /** The code signs in, and only then can the password be set: two calls, and the second can fail. */
    @Test
    fun aPasswordThatWasNotSavedIsAskedForAgain() {
        createConfirmedUser(EMAIL, PASSWORD)
        openedSignedOut()
        tap("Forgot password?")
        typeInto("EMAIL", EMAIL)
        tap("Send reset code")
        waitFor("Choose a new password")
        typeInto("CODE", waitForCode(EMAIL, "recovery"))
        typeInto("NEW PASSWORD · AT LEAST 6 CHARACTERS", "new-password-2")
        server.refuses["PUT /auth/v1/user"] = 0 to ""
        tap("Set new password")

        waitFor("Set the password again")
        waitFor("Couldn't reach the server — check your connection")
        screenshot("password-not-saved")
        compose.onNodeWithTag("NEW PASSWORD · AT LEAST 6 CHARACTERS").assertTextContains("••••••••••••••")
        rebuildScreen()
        waitFor("Set the password again")

        server.refuses.clear()
        typeInto("NEW PASSWORD · AT LEAST 6 CHARACTERS", "new-password-2")
        tap("Save password")
        waitFor("Verified")
        tap("Sign out")
        signIn(EMAIL, "new-password-2")
        waitFor("Verified")
        // That is for a new account, and this one is not.
        assertNotVisible("Back up your weights to this account?")
    }

    /** The code for a new password was read too late, and the next one does it. */
    @Test
    fun theCodeForANewPasswordCanBeSentAgain() {
        createConfirmedUser(EMAIL, PASSWORD)
        openedSignedOut()
        tap("Forgot password?")
        typeInto("EMAIL", EMAIL)
        tap("Send reset code")
        waitFor("Choose a new password")
        typeInto("CODE", waitForCode(EMAIL, "recovery"))
        typeInto("NEW PASSWORD · AT LEAST 6 CHARACTERS", "new-password-2")
        server.expireCodes()
        tap("Set new password")
        waitFor("That code is wrong or has expired — send a new one")

        tap("Send a new code")
        waitFor("Code sent")
        typeInto("CODE", waitForCode(EMAIL, "recovery"))
        tap("Set new password")
        waitFor("Password changed · you're signed in")
        waitFor("Verified")
    }

    /** The hour of a session is over in the middle of a change, and it cannot be renewed. */
    @Test
    fun aSessionThatEndsWhileThePasswordIsChanged() {
        openedSignedIn()
        tap("Change password")
        typeInto("NEW PASSWORD · AT LEAST 6 CHARACTERS", "another-password-2")
        app.getSharedPreferences("wt_account", Context.MODE_PRIVATE).edit().putLong("expiresAt", 1L).commit()
        server.refuses["grant_type=refresh_token"] = 0 to ""
        tap("Change password")
        waitFor("Couldn't reach the server — check your connection")

        // Ended on another phone: nothing was changed, and the way back in is here.
        server.refuses.clear()
        server.refresh = 400 to """{"code":400,"error_code":"refresh_token_not_found","msg":"Gone"}"""
        tap("Change password")
        waitFor("You've been signed out — sign in again")
        waitFor("Create an account")
        screenshot("signed-out-in-the-middle")
        server.refresh = null
        signIn(EMAIL, PASSWORD)
        waitFor("Verified")
    }

    /** Built from a checkout without the two values in config.xml. Everything else works. */
    @Test
    fun aBuildWithoutAServerSaysSo() {
        SupabaseClient.urlForTests = ""
        openedSignedOut()
        waitFor("Accounts aren't configured in this build")
        assertNotVisible("Sign in")
        assertNotVisible("Create an account")
        screenshot("no-server-in-this-build")
        device.pressBack()
        tapTab("Home")
        tapByDescription("Log weight")
        logWeightViaKeypad("78.8")
        pollUntil { runBlocking { repo.entry(LocalDate.now())?.kg } == 78.8f }
    }

    @Test
    fun noCodeIsPromisedThatWasNotSent() {
        openedSignedOut()
        signUp(EMAIL, PASSWORD)
        waitFor("We sent a 6-digit code to $EMAIL.")
        device.pressBack()
        tap("I already have an account")

        server.refuses["/auth/v1/resend"] =
            429 to """{"code":429,"error_code":"over_email_send_rate_limit","msg":"Slow down"}"""
        signIn(EMAIL, PASSWORD)
        waitFor("Enter the last 6-digit code you got at $EMAIL, or send a new one.")
        waitFor("Too many emails just now — wait a minute and try again")
        assertNotVisible("We sent a 6-digit code")
        screenshot("no-code-was-sent")

        server.refuses.clear()
        tap("Send a new code")
        waitFor("We sent a 6-digit code to $EMAIL.")
        typeInto("CODE", waitForCode(EMAIL, "signup"))
        tap("Verify")
        answerBackupQuestion(yes = false)
        waitFor("Verified")
    }

    /** The code is in another app. Whoever comes back from there finds everything as it was. */
    @Test
    fun theFormIsStillThereAfterTheMailWasRead() {
        openedSignedOut()
        tap("Create an account")
        typeInto("EMAIL", EMAIL)
        rebuildScreen()
        compose.onNodeWithTag("EMAIL").assertTextContains(EMAIL)
        typeInto("PASSWORD · AT LEAST 6 CHARACTERS", PASSWORD)
        tap("Create account")
        waitFor("Check your email")
        val old = waitForCode(EMAIL, "signup")
        typeInto("CODE", old.take(3))
        rebuildScreen()
        waitFor("We sent a 6-digit code to $EMAIL.")
        compose.onNodeWithTag("CODE").assertTextContains(old.take(3))
        screenshot("code-kept-after-a-rebuild")

        // Read too late: the hour of the code is over.
        server.expireCodes()
        typeInto("CODE", old)
        tap("Verify")
        waitFor("That code is wrong or has expired — send a new one")
        tap("Send a new code")
        waitFor("Code sent")
        typeInto("CODE", waitForCode(EMAIL, "signup"))
        tap("Verify")
        answerBackupQuestion(yes = false)
        waitFor("Verified")
    }

    /** A password can be looked at, and a code comes out of the mail with whatever was copied around it. */
    @Test
    fun aPasswordCanBeSeenAndACodePasted() {
        openedSignedOut()
        tap("Create an account")
        typeInto("EMAIL", EMAIL)
        val field = compose.onNodeWithTag("PASSWORD · AT LEAST 6 CHARACTERS")
        typeInto("PASSWORD · AT LEAST 6 CHARACTERS", PASSWORD)
        field.assertTextContains("•".repeat(PASSWORD.length))
        // The keyboard is told as well: it shows what is typed among its suggestions, and learns it.
        assertEquals(EditorInfo.TYPE_TEXT_VARIATION_PASSWORD, askedOfTheKeyboard())
        tapByDescription("Show password")
        field.assertTextContains(PASSWORD)
        assertEquals("also while it can be read", EditorInfo.TYPE_TEXT_VARIATION_PASSWORD, askedOfTheKeyboard())
        tapByDescription("Hide password")
        field.assertTextContains("•".repeat(PASSWORD.length))
        tap("Create account")
        waitFor("Check your email")
        typeInto("CODE", " 123 456 7\n")
        compose.onNodeWithTag("CODE").assertTextContains("123456")
    }

    /** What kind of text the field with the cursor says it is for. */
    private fun askedOfTheKeyboard(): Int = onActivity { activity ->
        val asked = EditorInfo()
        activity.window.decorView.findFocus().onCreateInputConnection(asked)
        asked.inputType and EditorInfo.TYPE_MASK_VARIATION
    }

    /** The same with the app really left, which takes a start that can be left. */
    @Test
    fun theCodePanelWaitsWhileTheMailIsRead() {
        resetApp(seed = true)
        startAppByIntent()
        openAccount()
        signUp(EMAIL, PASSWORD)
        backgroundApp()
        foregroundApp()
        waitFor("We sent a 6-digit code to $EMAIL.")
        typeInto("CODE", waitForCode(EMAIL, "signup"))
        tap("Verify")
        answerBackupQuestion(yes = false)
        waitFor("Verified")
    }

    @Test
    fun signingInWithoutAConnectionKeepsWhatWasTyped() {
        createConfirmedUser(EMAIL, PASSWORD)
        openedSignedOut()
        server.refuses["/auth/v1/token"] = 0 to ""
        signIn(EMAIL, PASSWORD)
        waitFor("Couldn't reach the server — check your connection")
        screenshot("signed-out-and-offline")
        server.refuses.clear()
        tap("Sign in")
        waitFor("Verified")
    }

    @Test
    fun anAddressChangesOnlyWithItsCode() {
        val taken = "taken@example.com"
        val wanted = "wanted@example.com"
        createConfirmedUser(taken, PASSWORD)
        openedSignedIn()
        tap("Change email address")
        typeInto("NEW EMAIL", taken)
        tap("Send code to the new address")
        waitFor("There's already an account with this address")
        screenshot("address-taken")

        typeInto("NEW EMAIL", wanted)
        tap("Send code to the new address")
        waitFor("Verify the new address")
        repeat(2) { device.pressBack(); compose.waitForIdle() }
        waitFor("Verified")
        waitFor(EMAIL)
        assertFalse(admin("user_exists", "email" to wanted).getBoolean("exists"))
        assertTrue(admin("user_exists", "email" to EMAIL).getBoolean("exists"))
    }

    /** "Data stays on this phone", and so do the sessions on every other one. */
    @Test
    fun signingOutIsForThisPhoneOnly() {
        openedSignedIn()
        val weights = entries()
        val tablet = server.signInElsewhere(EMAIL)
        val here = ownSession()
        tap("Sign out")
        waitFor("Signed out · data stays on this phone")
        waitFor("Create an account")
        assertFalse("this phone is signed out", server.isSignedIn(here))
        assertTrue("the tablet is not", server.isSignedIn(tablet))
        assertEquals(weights, entries())

        // A new password is how a phone that was lost is locked out.
        signIn(EMAIL, PASSWORD)
        waitFor("Verified")
        tap("Change password")
        typeInto("NEW PASSWORD · AT LEAST 6 CHARACTERS", "another-password-2")
        tap("Change password")
        waitFor("Password changed")
        assertFalse("the tablet is signed out now", server.isSignedIn(tablet))
        assertTrue("this phone is not", server.isSignedIn(ownSession()))
        waitFor("Verified")

        // Nobody has to wait for a server to leave.
        server.refuses["/auth/v1/logout"] = 0 to ""
        tap("Sign out")
        waitFor("Create an account")
        assertEquals("", ownSession())
        assertEquals(weights, entries())
    }

    /** With a question about the backup open as well: it has its own line, and so has this. */
    @Test
    fun aRefusedDeletionIsSaid() {
        openedSignedIn()
        server.holdsAnotherDevicesCopy(EMAIL)
        compose.onNodeWithTag("backupSwitch").performClick()
        waitFor("The backup and this phone differ")
        tap("Decide later")
        val answer = CountDownLatch(1)
        server.holds = "/rpc/delete_user" to answer
        server.refuses["/rpc/delete_user"] = 503 to "{}"
        tapInScroll("Delete account")
        tap("Delete my account")
        waitFor("Deleting…")
        screenshot("deleting")
        answer.countDown()
        waitFor("The server is having trouble — try again in a moment")
        waitFor("The backup and this phone differ. Choose which copy to keep.")
        waitUntilGone("Deleting…")
        screenshot("deletion-refused")
        assertTrue(admin("user_exists", "email" to EMAIL).getBoolean("exists"))
        waitFor("Verified")

        // Refused again, for somebody who does not wait for it.
        val lost = CountDownLatch(1)
        server.holds = "/rpc/delete_user" to lost
        tapInScroll("Delete account")
        tap("Delete my account")
        pollUntil { server.holding }
        device.pressBack()
        waitFor("UNITS")
        lost.countDown()
        waitFor("Account not deleted · The server is having trouble — try again in a moment")
        screenshot("deletion-refused-after-leaving")
        tapInScroll("Account & backup")
        tap("Decide later")

        // And this time it works.
        server.refuses.clear()
        val late = CountDownLatch(1)
        server.holds = "/rpc/delete_user" to late
        tapInScroll("Delete account")
        tap("Delete my account")
        pollUntil { server.holding }
        device.pressBack()
        waitFor("UNITS")
        late.countDown()
        waitFor("Account deleted · data stays on this phone")
        waitFor("Offline — nothing uploaded")
        assertTrue(entries() > 0)
    }

    /** A new phone: sign in from the welcome, take the copy, go on to Home. */
    @Test
    fun theWelcomeBringsEverythingBack() {
        createConfirmedUser(EMAIL, PASSWORD)
        server.holds(EMAIL, CloudCopies.inKilograms())
        resetApp(seed = false)
        runBlocking { repo.updateSettings { it.copy(onboardingComplete = false) } }
        launchApp()
        tapInScroll("Sign in or create account")
        signIn(EMAIL, PASSWORD)
        waitFor("Last backup date:")
        tap("Restore from the backup")
        tap("Restore everything")
        waitFor("Everything restored from the backup")
        screenshot("restored-in-the-welcome")
        tapInScroll("Continue")
        // With Health Connect on the phone the welcome has one more step.
        compose.waitUntil(25_000) { shows(Format.VS_LAST_WEEK) || shows("Not now, I'll log by hand") }
        if (shows("Not now, I'll log by hand")) tapInScroll("Not now, I'll log by hand")
        waitForHome()
        waitFor("80.5", substring = true)
        screenshot("home-after-the-welcome")
        assertTrue(runBlocking { repo.settings().onboardingComplete })
    }

    private companion object {
        const val EMAIL = "stand-in@example.com"
        const val PASSWORD = "stand-in-pass-1"
    }
}
