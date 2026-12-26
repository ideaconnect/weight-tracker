package tech.idct.weighttracker.data

import org.junit.Assert.assertEquals
import org.junit.Test
import tech.idct.weighttracker.data.account.SupabaseAuth
import tech.idct.weighttracker.data.account.SupabaseClient

/**
 * Which answers to a session refresh sign somebody out. Signing out also switches
 * backup off, so it takes the server saying by name that the session is over.
 */
class SessionEndTest {

    private fun ends(status: Int, body: String) = SupabaseAuth.endsSession(
        SupabaseClient.Response(status, SupabaseClient.json.parseToJsonElement(body))
    )

    @Test
    fun `a session the server says is over ends`() {
        listOf(
            400 to """{"code":400,"error_code":"refresh_token_not_found","msg":"Invalid Refresh Token"}""",
            400 to """{"code":"refresh_token_already_used","message":"Invalid Refresh Token: Already Used"}""",
            403 to """{"code":403,"error_code":"session_not_found","msg":"Session not found"}""",
            400 to """{"code":400,"error_code":"user_banned","msg":"User is banned"}""",
            400 to """{"error":"invalid_grant","error_description":"Invalid Refresh Token"}""",
        ).forEach { (status, body) -> assertEquals(body, true, ends(status, body)) }
    }

    @Test
    fun `a busy, broken or missing server does not end a session`() {
        listOf(
            429 to """{"code":429,"error_code":"over_request_rate_limit","msg":"Request rate limit reached"}""",
            409 to """{"code":409,"error_code":"conflict","msg":"Too many concurrent token refresh requests"}""",
            401 to """{"message":"Invalid API key","hint":"Double check your API key."}""",
            403 to """{"message":"Forbidden"}""",
            404 to """{"error":{"message":"not found"}}""",
            500 to """{"code":500,"error_code":"unexpected_failure","msg":"Database error"}""",
            0 to "null",
        ).forEach { (status, body) -> assertEquals(body, false, ends(status, body)) }
    }

    @Test
    fun `a token is renewed once its hour is over, or when the clock went back behind it`() {
        val stored = 1_787_000_000L
        val hour = stored + 3_600
        fun good(now: Long) = SupabaseAuth.stillGood(expiresAt = hour, storedAt = stored, now = now)
        assertEquals("just stored", true, good(stored))
        assertEquals("a minute before its end is too late to use it", false, good(hour - 60))
        assertEquals("a day later", false, good(stored + 86_400))
        // Stored while the phone's clock was a day ahead: by that clock it is good for 25 hours.
        assertEquals("the clock was put right", false, good(stored - 86_400))
        assertEquals("a correction of seconds is not that", true, good(stored - 5))
    }
}
