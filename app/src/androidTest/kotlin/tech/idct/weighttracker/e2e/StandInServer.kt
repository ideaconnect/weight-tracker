package tech.idct.weighttracker.e2e

import org.json.JSONArray
import org.json.JSONObject
import java.io.Closeable
import java.net.InetAddress
import java.net.ServerSocket
import java.net.Socket
import java.net.URLDecoder
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.CountDownLatch
import kotlin.concurrent.thread

/**
 * The account's server, small enough to run on the phone: the calls the app makes, answered
 * the way Supabase answers them, and the failures the real one cannot be asked for.
 *
 * `e2e/verify_backend.py` is what holds the real project to the same answers. A change to
 * one of them belongs in both.
 */
class StandInServer : Closeable {

    private class User(val id: String, var email: String, var password: String, var confirmed: Boolean) {
        /** The code last sent, by what it is for: signup, recovery or email_change. */
        val codes = mutableMapOf<String, String>()
        var newEmail: String? = null
        var backup: JSONObject? = null
    }

    /** One request, and what it cost in bytes both ways. */
    data class Exchange(val request: String, val up: Int, val down: Int)

    private val users = mutableListOf<User>()
    /** Who is signed in where, by the number in the two tokens a session has. */
    private val sessions = mutableMapOf<String, User>()
    private var issued = 0

    /** Everything asked so far, in order. */
    val asked = CopyOnWriteArrayList<Exchange>()

    // ---- failures on request -------------------------------------------------

    /** Answers every session refresh with this instead of a new session. */
    @Volatile var refresh: Pair<Int, String>? = null
    @Volatile var refreshes = 0
    @Volatile var uploads = 0

    /**
     * Whether a sign-up with a taken address is answered like any other. That is what a
     * project does which confirms phone numbers as well as addresses; with
     * `supabase/config.toml` the server says that the account exists.
     */
    @Volatile var hidesAccounts = false

    /** Writes the backup and closes the connection without a word. */
    @Volatile var losesAnswers = false
    @Volatile var lost = 0

    /** Requests with this in them get this answer. Status 0 is a connection that breaks off. */
    val refuses = ConcurrentHashMap<String, Pair<Int, String>>()

    /** Requests with this in them are answered only once the latch opens. */
    @Volatile var holds: Pair<String, CountDownLatch>? = null
    @Volatile var holding = false

    private val socket = ServerSocket(0, 20, InetAddress.getByName("127.0.0.1"))
    val url = "http://127.0.0.1:${socket.localPort}"

    init {
        thread(isDaemon = true) {
            while (!socket.isClosed) runCatching { socket.accept().use(::serve) }
        }
    }

    override fun close() = socket.close()

    // ---- what a scenario arranges --------------------------------------------

    /** The account [E2eTestBase.signedInWithAnExpiredToken] is signed in to. */
    @Synchronized
    fun knows(email: String, refreshToken: String) {
        val id = refreshToken.removePrefix("refresh-")
        sessions[id] = find(email) ?: User(id, email, "stand-in-pass", true).also { users += it }
    }

    /** A copy this phone did not write. */
    @Synchronized
    fun holds(email: String, payload: JSONObject) {
        checkNotNull(find(email)).backup = JSONObject()
            .put("payload", payload)
            .put("updated_at", "2026-08-20T07:00:00+00:00")
    }

    fun holdsAnotherDevicesCopy(email: String) = holds(
        email, JSONObject().put("entries", JSONArray().put(JSONObject().put("date", "2026-08-19"))),
    )

    /** The same account on another phone, as the number of its session. */
    @Synchronized
    fun signInElsewhere(email: String): String =
        "${++issued}".also { sessions[it] = checkNotNull(find(email)) }

    @Synchronized
    fun isSignedIn(session: String): Boolean = session in sessions

    /** The hour of the codes sent so far is over. */
    @Synchronized
    fun expireCodes() = users.forEach { it.codes.clear() }

    /** The same actions, and the same answers, as the `e2e-admin` function of the real project. */
    @Synchronized
    fun admin(action: String, fields: Map<String, Any>): JSONObject {
        val email = fields.getValue("email") as String
        val user = find(email)
        return when (action) {
            "create_user" -> {
                users += User("user-${++issued}", email, fields.getValue("password") as String, true)
                JSONObject()
            }

            "delete_user" -> JSONObject().put("deleted", if (forget(user)) 1 else 0)
            "user_exists" -> JSONObject().put("exists", user != null)
            "get_backup" -> JSONObject().put("backup", user?.backup ?: JSONObject.NULL)
            "generate_otp" -> {
                val type = (fields.getValue("type") as String).removeSuffix("_new")
                JSONObject().put("email_otp", checkNotNull(user).codes.getValue(type))
            }

            else -> error("unknown action $action")
        }
    }

    // ---- the answers ----------------------------------------------------------

    private fun find(email: String) = users.firstOrNull { it.email.equals(email, ignoreCase = true) }

    private fun newCode() = "%06d".format(100_000 + 7_919 * ++issued % 900_000)

    private fun forget(user: User?): Boolean {
        sessions.values.removeAll { it === user }
        return users.remove(user)
    }

    private fun session(user: User, id: String = "${++issued}".also { sessions[it] = user }) = 200 to JSONObject()
        .put("access_token", "access-$id")
        .put("refresh_token", "refresh-$id")
        .put("expires_in", 3600)
        .put("user", JSONObject().put("id", user.id).put("email", user.email))

    private fun refused(status: Int, code: String) =
        status to JSONObject().put("code", status).put("error_code", code).put("msg", code)

    @Synchronized
    private fun answer(request: String, token: String?, body: String): Pair<Int, Any>? {
        val fields = body.takeIf { it.startsWith("{") }?.let(::JSONObject) ?: JSONObject()
        val named = find(fields.optString("email"))
        val session = token.orEmpty().removePrefix("access-")
        val caller = sessions[session]
        val path = URLDecoder.decode(request, "UTF-8")
        refuses.entries.firstOrNull { it.key in request }?.let { (_, answer) -> return answer.takeIf { it.first > 0 } }
        return when {
            "/auth/v1/signup" in request && named?.confirmed == true && !hidesAccounts ->
                refused(422, "user_already_exists")

            "/auth/v1/signup" in request -> {
                // An address that is taken gets an answer with no identities in it.
                val identities = JSONArray()
                if (named?.confirmed != true) {
                    val user = named ?: User(
                        "user-${++issued}", fields.getString("email"), fields.getString("password"), false,
                    ).also { users += it }
                    user.codes["signup"] = newCode()
                    identities.put(JSONObject().put("provider", "email"))
                }
                200 to JSONObject().put("id", "user").put("identities", identities)
            }

            "/auth/v1/resend" in request || "/auth/v1/recover" in request -> {
                named?.codes?.put(if ("recover" in request) "recovery" else "signup", newCode())
                200 to JSONObject()
            }

            "/auth/v1/verify" in request -> {
                val type = fields.getString("type")
                val user = if (type != "email_change") named
                else users.firstOrNull { it.newEmail.equals(fields.getString("email"), ignoreCase = true) }
                if (user == null || user.codes[type] != fields.getString("token")) {
                    return refused(403, "otp_expired")
                }
                user.codes.remove(type)
                user.confirmed = true
                if (type == "email_change") user.email = checkNotNull(user.newEmail).also { user.newEmail = null }
                session(user)
            }

            "grant_type=password" in request -> when {
                named == null || named.password != fields.getString("password") ->
                    refused(400, "invalid_credentials")
                !named.confirmed -> refused(400, "email_not_confirmed")
                else -> session(named)
            }

            "grant_type=refresh_token" in request -> {
                refreshes++
                val renewed = fields.getString("refresh_token").removePrefix("refresh-")
                refresh ?: sessions[renewed]?.let { session(it, renewed) } ?: refused(400, "refresh_token_not_found")
            }

            // Everything below is for somebody signed in.
            caller == null -> refused(401, "bad_jwt")

            "/auth/v1/user" in request -> {
                val password = fields.optString("password")
                val email = fields.optString("email")
                when {
                    password.isNotEmpty() && password == caller.password -> refused(422, "same_password")
                    email.isNotEmpty() && named != null -> refused(422, "email_exists")
                    else -> {
                        if (password.isNotEmpty()) caller.password = password
                        if (email.isNotEmpty()) {
                            caller.newEmail = email
                            caller.codes["email_change"] = newCode()
                        }
                        200 to JSONObject().put("id", caller.id).put("email", caller.email)
                    }
                }
            }

            "/auth/v1/logout" in request -> {
                // No scope means every session of this user, on every phone.
                when {
                    "scope=local" in request -> sessions.remove(session)
                    "scope=others" in request -> sessions.entries.removeAll { it.value === caller && it.key != session }
                    else -> sessions.values.removeAll { it === caller }
                }
                204 to ""
            }

            "/rpc/delete_user" in request -> {
                forget(caller)
                204 to ""
            }

            request.startsWith("GET /rest/v1/backups") ->
                200 to JSONArray().apply { caller.backup?.let { put(columns(it, path)) } }

            request.startsWith("DELETE /rest/v1/backups") -> {
                caller.backup = null
                204 to ""
            }

            request.startsWith("POST /rest/v1/backups") -> {
                if (losesAnswers) lost++ else uploads++
                val row = JSONArray(body).getJSONObject(0)
                // Row-level security: nobody writes another account's row.
                if (row.getString("user_id") != caller.id) return refused(403, "42501")
                caller.backup = row.put("updated_at", "2026-08-27T07:%02d:%02d+00:00".format((lost + uploads) / 60, (lost + uploads) % 60))
                if (losesAnswers) return null
                200 to JSONArray().put(columns(row, path))
            }

            else -> 404 to JSONObject()
        }
    }

    /** The columns the request selects, `payload->>uploadId` under the name PostgREST gives it. */
    private fun columns(row: JSONObject, path: String): JSONObject {
        val wanted = path.substringAfter("select=", "").takeWhile { it !in "& " }
        if (wanted.isEmpty()) return row
        return wanted.split(",").fold(JSONObject()) { out, column ->
            val inPayload = column.substringAfter("->>", "")
            if (inPayload.isEmpty()) out.put(column, row.get(column))
            else out.put(inPayload, row.getJSONObject("payload").opt(inPayload) ?: JSONObject.NULL)
        }
    }

    private fun serve(connection: Socket) {
        val input = connection.getInputStream().buffered()
        fun line(): String = buildString {
            while (true) {
                val c = input.read()
                if (c < 0 || c == '\n'.code) break
                if (c != '\r'.code) append(c.toChar())
            }
        }
        val request = line()
        var length = 0
        var token: String? = null
        while (true) {
            val header = line()
            if (header.isEmpty()) break
            val value = header.substringAfter(':').trim()
            if (header.startsWith("content-length:", ignoreCase = true)) length = value.toInt()
            if (header.startsWith("authorization:", ignoreCase = true)) token = value.removePrefix("Bearer ")
        }
        val body = ByteArray(length)
        var read = 0
        while (read < length) read += input.read(body, read, length - read).also { check(it > 0) }

        holds?.takeIf { (part) -> part in request }?.let { (_, latch) ->
            holding = true
            latch.await()
        }
        val answered = answer(request, token, String(body))
        val bytes = answered?.second?.toString().orEmpty().toByteArray()
        asked += Exchange(request, up = length, down = bytes.size)
        val status = answered?.first ?: return
        connection.getOutputStream().apply {
            write(
                ("HTTP/1.1 $status Answer\r\nContent-Type: application/json\r\n" +
                    (if (status == 204) "" else "Content-Length: ${bytes.size}\r\n") +
                    "Connection: close\r\n\r\n").toByteArray()
            )
            write(bytes)
            flush()
        }
        holding = false
    }
}
