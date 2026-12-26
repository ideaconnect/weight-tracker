package tech.idct.weighttracker.e2e

import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The paths a real user takes by accident. Every one of these renders a sentence
 * hand-mapped from a server code, which is exactly the kind of string that is
 * wrong until something reads it back.
 */
class AccountErrorsTest : E2eTestBase() {

    @Test
    fun wrongPassword() {
        val email = testEmail("wrongpass")
        createConfirmedUser(email, "the-right-password-1")
        resetApp(seed = true)
        launchApp()
        openAccount()

        signIn(email, "not-the-right-one")

        waitFor("Wrong email or password")
        screenshot("wrong-password")
        // Still signed out, still on the panel that can fix it.
        waitFor("Create an account")
    }

    @Test
    fun wrongCode() {
        val email = testEmail("wrongcode")
        resetApp(seed = true)
        launchApp()
        openAccount()

        signUp(email, "wrong-code-pass-1")

        typeInto("CODE", "000000")
        tap("Verify")
        waitFor("code is wrong", substring = true)
        screenshot("wrong-code")
        // The real code still works afterwards.
        val code = waitForCode(email, "signup")
        typeInto("CODE", code)
        tap("Verify")
        answerBackupQuestion(yes = false)
        waitFor("Verified")
        waitFor("No backup yet")
        assertFalse("no is no", runBlocking { repo.settings().backupEnabled })
        screenshot("recovered-with-the-right-code")
    }

    @Test
    fun resendCode() {
        val email = testEmail("resend")
        resetApp(seed = true)
        launchApp()
        openAccount()

        signUp(email, "resend-pass-1")
        waitForTheNextMail()
        tap("Send a new code")
        // The proof that the resend was accepted rather than rate-limited: the app
        // says so, and the code that is live afterwards still verifies.
        waitFor("Code sent")
        screenshot("code-resent")
        val second = waitForCode(email, "signup")
        assertTrue("a resend must leave a usable code behind", second.length == 6)

        typeInto("CODE", second)
        tap("Verify")
        answerBackupQuestion(yes = false)
        waitFor("Verified")
        screenshot("verified-with-the-second-code")
    }

    /**
     * The server refuses to admit an address is taken — it answers a duplicate
     * sign-up with a success and sends nothing — so the app has to infer it. Before
     * this was handled, the user waited on a code screen forever.
     */
    @Test
    fun signUpWithAnAddressThatAlreadyExists() {
        val email = testEmail("duplicate")
        createConfirmedUser(email, "already-taken-pass-1")
        resetApp(seed = true)
        launchApp()
        openAccount()

        tap("Create an account")
        typeInto("EMAIL", email)
        typeInto("PASSWORD · AT LEAST 6 CHARACTERS", "some-other-password-2")
        tap("Create account")

        waitFor("already an account", substring = true)
        screenshot("already-registered")
        // Sent back to the panel that can actually help, not left on a code screen.
        signIn(email, "already-taken-pass-1")
        waitFor("Verified")
        screenshot("signed-in-instead")
    }
}
