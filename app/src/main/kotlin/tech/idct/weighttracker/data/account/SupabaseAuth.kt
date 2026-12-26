package tech.idct.weighttracker.data.account

import android.content.Context
import android.content.SharedPreferences
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import android.util.Log
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put

/**
 * Email-and-password accounts on Supabase auth. Verification, password reset and
 * email change all work with a six-digit code the user gets by email — no links
 * to tap, nothing leaves this screen.
 *
 * The session lives in SharedPreferences, outside the Room database, so wiping
 * the app's data from Settings and being signed in are separate ideas.
 */
class SupabaseAuth(context: Context, private val client: SupabaseClient) {

    data class Session(val email: String, val userId: String)

    private val prefs: SharedPreferences =
        context.getSharedPreferences("wt_account", Context.MODE_PRIVATE)

    private val _session = MutableStateFlow(loadSession())
    val session: StateFlow<Session?> = _session

    val isConfigured: Boolean get() = client.isConfigured

    companion object {
        /** One refresh at a time in the process: the backup worker has its own instance. */
        private val refreshMutex = Mutex()

        /** The answers to a refresh that mean this session will never work again. */
        private val SESSION_OVER = setOf(
            "refresh_token_not_found",
            "refresh_token_already_used",
            "session_not_found",
            "session_expired",
            "user_not_found",
            "user_banned",
            "invalid_grant",
        )

        /**
         * Whether a failed refresh ended the session. Only when the server says so by
         * name: a busy server ("over_request_rate_limit") or a proxy in between answers
         * with a 4xx as well, and taking that for the end signed people out and switched
         * their backup off.
         */
        internal fun endsSession(r: SupabaseClient.Response): Boolean =
            r.status in 400..499 && (r.errorCode in SESSION_OVER || r.oauthError in SESSION_OVER)

        /**
         * Whether a token can still be used, in epoch seconds of this phone's clock. Stored
         * while that clock was a day ahead, a token looked good for a day after the clock was
         * put right and the server had long refused it. A clock earlier than the token itself
         * is that case.
         */
        internal fun stillGood(expiresAt: Long, storedAt: Long, now: Long): Boolean =
            expiresAt - 60 > now && now >= storedAt - 60

        /** What signing in to an address says while its code was never entered. */
        const val NOT_VERIFIED = "This address isn't verified yet — check your email for the code"
    }

    /** null means success; anything else is a sentence for the screen. */
    sealed interface Outcome {
        data object Ok : Outcome
        data class Error(val message: String) : Outcome

        /**
         * The address already has a confirmed account. GoTrue will not say so
         * outright — it answers with a success carrying an obfuscated user — so
         * this is inferred rather than reported.
         */
        data object AlreadyRegistered : Outcome
    }

    // ---- flows -------------------------------------------------------------

    /**
     * Confirmation is on, so this never returns a session — a code is emailed.
     *
     * For an address that signed up before and was never verified the server sends a new code
     * and keeps the password of the first time, without a word. So the password has to be set
     * once more after the code: see [updatePassword].
     */
    suspend fun signUp(email: String, password: String): Outcome {
        val r = client.call("/auth/v1/signup", buildJsonObject {
            put("email", email)
            put("password", password)
        })
        if (!r.ok) return r.toError()
        // Signing up an address that already has a confirmed account answers 200
        // with a fake user — empty identities, no session — and sends no email, so
        // that an attacker cannot use sign-up to discover who has an account.
        // Taking that at face value sent the real user to a code screen no code
        // would ever reach.
        val identities = (r.body as? JsonObject)?.get("identities") as? JsonArray
        if (identities != null && identities.isEmpty()) return Outcome.AlreadyRegistered
        return Outcome.Ok
    }

    /** [type] is signup, recovery or email_change; success stores the session. */
    suspend fun verifyCode(type: String, email: String, code: String): Outcome {
        val r = client.call("/auth/v1/verify", buildJsonObject {
            put("type", type)
            put("email", email)
            put("token", code)
        })
        if (!r.ok) return r.toError()
        storeSession(r)
        return Outcome.Ok
    }

    suspend fun signIn(email: String, password: String): Outcome {
        val r = client.call("/auth/v1/token?grant_type=password", buildJsonObject {
            put("email", email)
            put("password", password)
        })
        if (!r.ok) return r.toError()
        storeSession(r)
        return Outcome.Ok
    }

    suspend fun resendSignupCode(email: String): Outcome {
        val r = client.call("/auth/v1/resend", buildJsonObject {
            put("type", "signup")
            put("email", email)
        })
        return if (r.ok) Outcome.Ok else r.toError()
    }

    suspend fun requestPasswordReset(email: String): Outcome {
        val r = client.call("/auth/v1/recover", buildJsonObject { put("email", email) })
        return if (r.ok) Outcome.Ok else r.toError()
    }

    /**
     * For whoever is signed in, which [verifyCode] makes of somebody with the right code.
     * [mayBeTheSame] where it does not matter that the server has this password already.
     */
    suspend fun updatePassword(newPassword: String, mayBeTheSame: Boolean = false): Outcome {
        val token = accessToken() ?: return notSignedIn()
        val r = client.call(
            "/auth/v1/user",
            buildJsonObject { put("password", newPassword) },
            token = token,
            method = "PUT",
        )
        if (!r.ok && !(mayBeTheSame && r.errorCode == "same_password")) return r.toError()
        // Changing the password is how someone locks out a device they no longer
        // trust, so every other session goes with it. Ours keeps its tokens.
        client.call("/auth/v1/logout?scope=others", buildJsonObject {}, token = token)
        return Outcome.Ok
    }

    /** Sends a code to the new address; nothing changes until it is verified. */
    suspend fun requestEmailChange(newEmail: String): Outcome {
        val token = accessToken() ?: return notSignedIn()
        val r = client.call(
            "/auth/v1/user",
            buildJsonObject { put("email", newEmail) },
            token = token,
            method = "PUT",
        )
        return if (r.ok) Outcome.Ok else r.toError()
    }

    /** This phone only. Without the scope the server ends the session on every other one too. */
    suspend fun signOut() {
        accessToken()?.let { token ->
            client.call("/auth/v1/logout?scope=local", buildJsonObject {}, token = token)
        }
        clearSession()
    }

    /** The server side is one security-definer function; cascades take the backup. */
    suspend fun deleteAccount(): Outcome {
        val token = accessToken() ?: return notSignedIn()
        val r = client.call("/rest/v1/rpc/delete_user", buildJsonObject {}, token = token)
        if (!r.ok) return r.toError()
        clearSession()
        return Outcome.Ok
    }

    /** Forgets the session locally without a server call — used by delete-all-data. */
    fun clearSession() {
        prefs.edit().clear().apply()
        _session.value = null
    }

    /**
     * Whether [userId] is still signed in on this phone. Read from storage and not from the
     * copy in memory, because the backup worker holds an instance of its own.
     */
    fun isSignedIn(userId: String): Boolean = loadSession()?.userId == userId

    // ---- session -----------------------------------------------------------

    /** A valid access token, refreshed behind a mutex if it is about to expire. */
    suspend fun accessToken(): String? {
        // Another instance in this process (the backup worker's) may have found the
        // refresh token dead and cleared the stored session since this one loaded
        // it; trusting the copy in memory would keep "backup on" alive on a session
        // that is over.
        if (_session.value != null && loadSession() == null) _session.value = null
        if (_session.value == null) return null
        refreshMutex.withLock {
            val expiresAt = prefs.getLong("expiresAt", 0L)
            val access = prefs.getString("access", null)
            val now = System.currentTimeMillis() / 1000
            if (access != null && stillGood(expiresAt, prefs.getLong("storedAt", 0L), now)) return access
            val refresh = prefs.getString("refresh", null) ?: return null
            val r = client.call("/auth/v1/token?grant_type=refresh_token", buildJsonObject {
                put("refresh_token", refresh)
            })
            if (!r.ok) {
                // Anything short of the session being over keeps it and simply fails
                // this one call.
                if (endsSession(r)) {
                    clearSession()
                } else {
                    Log.w("SupabaseAuth", "refresh failed, session kept: ${r.status}/${r.errorCode}")
                }
                return null
            }
            // Everything may have been deleted while the server was answering, and storing
            // the answer signed the account back in on an emptied phone.
            if (prefs.getString("refresh", null) != refresh) return null
            storeSession(r)
            return prefs.getString("access", null)
        }
    }

    private fun storeSession(r: SupabaseClient.Response) {
        val o = r.body.jsonObject
        val user = o["user"]?.jsonObject ?: return
        val expiresIn = o["expires_in"]?.jsonPrimitive?.content?.toLongOrNull() ?: 3600L
        val now = System.currentTimeMillis() / 1000
        prefs.edit()
            .putString("access", o["access_token"]?.jsonPrimitive?.content)
            .putString("refresh", o["refresh_token"]?.jsonPrimitive?.content)
            .putLong("expiresAt", now + expiresIn)
            .putLong("storedAt", now)
            .putString("email", user["email"]?.jsonPrimitive?.content)
            .putString("userId", user["id"]?.jsonPrimitive?.content)
            .apply()
        _session.value = loadSession()
    }

    private fun loadSession(): Session? {
        val email = prefs.getString("email", null) ?: return null
        val userId = prefs.getString("userId", null) ?: return null
        return Session(email, userId)
    }

    /** No token: either the session is over, or it could not be renewed just now. */
    private fun notSignedIn() = Outcome.Error(
        if (_session.value == null) "You're signed out — sign in again first"
        else "Couldn't reach the server — check your connection"
    )

    // ---- error copy --------------------------------------------------------

    /** §12: warm but factual, and never a raw server code. */
    private fun SupabaseClient.Response.toError(): Outcome.Error = Outcome.Error(
        when (errorCode) {
            "invalid_credentials" -> "Wrong email or password"
            "email_exists", "user_already_exists" -> "There's already an account with this address"
            "otp_expired" -> "That code is wrong or has expired — send a new one"
            "otp_disabled" -> "Codes are switched off on the server"
            "weak_password" -> "The password needs at least 6 characters"
            "same_password" -> "That's already the password"
            "email_address_invalid" -> "That doesn't look like an email address"
            "over_email_send_rate_limit" -> "Too many emails just now — wait a minute and try again"
            "over_request_rate_limit" -> "Too many tries just now — wait a minute"
            "email_not_confirmed" -> NOT_VERIFIED
            "user_not_found" -> "No account with that address"
            "user_already_confirmed" -> "That address is already verified — just sign in"
            "reauthentication_needed" -> "Sign in again before changing this"
            "session_not_found", "refresh_token_not_found" ->
                "You've been signed out — sign in again"
            else -> {
                // The raw server text is for the log, not for the user: it arrives in
                // a voice that is not the app's ("For security purposes, you can only
                // request this after 26 seconds") and sometimes names internals.
                Log.w("SupabaseAuth", "unmapped auth error $status/$errorCode: $errorMessage")
                when {
                    status == 0 -> "Couldn't reach the server — check your connection"
                    status == 429 -> "Too many tries just now — wait a minute and try again"
                    status >= 500 -> "The server is having trouble — try again in a moment"
                    else -> "That didn't work — check the details and try again"
                }
            }
        }
    )
}
