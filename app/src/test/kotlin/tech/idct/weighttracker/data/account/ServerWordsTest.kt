package tech.idct.weighttracker.data.account

import kotlinx.serialization.json.JsonNull
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/** What each answer of the account's server is called on the screen, where nobody sees its code. */
class ServerWordsTest {

    private val named = mapOf(
        "invalid_credentials" to "Wrong email or password",
        "email_exists" to "There's already an account with this address",
        "user_already_exists" to "There's already an account with this address",
        "otp_expired" to "That code is wrong or has expired — send a new one",
        "otp_disabled" to "Codes are switched off on the server",
        "weak_password" to "The password needs at least 6 characters",
        "same_password" to "That's already the password",
        "email_address_invalid" to "That doesn't look like an email address",
        "over_email_send_rate_limit" to "Too many emails just now — wait a minute and try again",
        "over_request_rate_limit" to "Too many tries just now — wait a minute",
        "email_not_confirmed" to "This address isn't verified yet — check your email for the code",
        "user_not_found" to "No account with that address",
        "user_already_confirmed" to "That address is already verified — just sign in",
        "reauthentication_needed" to "Sign in again before changing this",
        "session_not_found" to "You've been signed out — sign in again",
        "refresh_token_not_found" to "You've been signed out — sign in again",
    )

    @Test
    fun `every code the server is known to answer with has its words`() =
        named.forEach { (code, words) -> assertEquals(code, words, SupabaseAuth.words(code)) }

    @Test
    fun `a code nobody has met is left to the status`() {
        assertNull(SupabaseAuth.words("unexpected_failure"))
        assertNull(SupabaseAuth.words(null))
    }

    @Test
    fun `a server that cannot answer is not the reader's mistake`() {
        fun trouble(status: Int) = SupabaseClient.Response(status, JsonNull).trouble
        assertEquals("Couldn't reach the server — check your connection", trouble(0))
        assertEquals("Too many tries just now — wait a minute and try again", trouble(429))
        for (status in listOf(500, 502, 503, 504, 522)) {
            assertEquals("The server is having trouble — try again in a moment", trouble(status))
        }
        for (status in listOf(200, 400, 401, 403, 404, 422)) assertNull("$status is an answer", trouble(status))
    }
}
