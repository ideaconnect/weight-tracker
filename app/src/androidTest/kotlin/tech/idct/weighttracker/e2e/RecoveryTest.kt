package tech.idct.weighttracker.e2e

import android.content.Context
import kotlinx.coroutines.runBlocking
import org.json.JSONArray
import org.json.JSONObject
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import tech.idct.weighttracker.data.account.SupabaseClient
import java.io.Closeable
import java.net.InetAddress
import java.net.ServerSocket
import java.net.Socket
import kotlin.concurrent.thread

/**
 * What the app does when Play or the account's server fails for a moment. The real
 * ones cannot be asked to fail, so the account talks to a stand-in on the phone.
 */
class RecoveryTest : E2eTestBase() {

    private val server = StandIn()

    @After
    fun stopServer() {
        SupabaseClient.urlForTests = null
        server.close()
    }

    /** Signed in with backup on, holding a token that has to be renewed first. */
    private fun signedInWithAnExpiredToken() {
        resetApp(seed = true)
        SupabaseClient.urlForTests = server.url
        expireToken()
        runBlocking { repo.updateSettings { it.copy(signedInEmail = EMAIL, backupEnabled = true) } }
    }

    private fun expireToken() {
        app.getSharedPreferences("wt_account", Context.MODE_PRIVATE).edit()
            .putString("access", "old").putString("refresh", "refresh-1")
            .putLong("expiresAt", 1L)
            .putString("email", EMAIL).putString("userId", "user-1")
            .commit()
    }

    /**
     * "Too many requests" is not "signed out". It used to be: any 4xx on a refresh ended
     * the session and switched the backup off. A session the server says is gone still ends.
     */
    @Test
    fun aBusyServerDoesNotSignAnybodyOut() {
        server.refresh = 429 to """{"code":429,"error_code":"over_request_rate_limit","msg":"Slow down"}"""
        signedInWithAnExpiredToken()
        launchApp()
        pollUntil { server.refreshes > 0 }
        tapTab("Settings")
        waitFor("$EMAIL · backup on")
        screenshot("busy-server-still-signed-in")
        assertEquals("nothing went up", 0, server.uploads)

        // The server has a moment again, and so does the backup.
        server.refresh = 200 to StandIn.SESSION
        tapTab("Home")
        tapByDescription("Log weight")
        logWeightViaKeypad("78.8")
        pollUntil(timeoutMs = 20_000) { server.uploads > 0 }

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
        server.holdsAnotherDevicesCopy()
        signedInWithAnExpiredToken()
        launchApp()
        waitFor("Backup paused · another device has a newer copy", timeoutMs = 20_000)
        screenshot("backup-paused-on-home")
        tapTab("Settings")
        waitFor("Backup paused · choose which copy to keep")
        screenshot("backup-paused-in-settings")

        tap("Account & backup")
        waitFor("Another device backed up more recently")
        tap("Decide later")
        waitUntilGone("Another device backed up more recently")
        device.pressBack()
        waitFor("Backup paused · choose which copy to keep")
        assertEquals("the other copy is untouched", 0, server.uploads)

        tap("Account & backup")
        waitFor("Another device backed up more recently")
        tap("Replace it with this phone")
        pollUntil(timeoutMs = 20_000) { server.uploads > 0 }
        waitUntilGone("Another device backed up more recently")
        device.pressBack()
        waitFor("$EMAIL · backup on")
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

    private companion object {
        const val EMAIL = "stand-in@example.com"
    }
}

/** Just enough of the account's server: a session refresh and one backup row. */
private class StandIn : Closeable {
    companion object {
        const val SESSION =
            """{"access_token":"new","refresh_token":"refresh-1","expires_in":3600,""" +
                """"user":{"id":"user-1","email":"stand-in@example.com"}}"""
    }

    @Volatile var refresh: Pair<Int, String> = 200 to SESSION
    @Volatile var refreshes = 0
    @Volatile var uploads = 0
    @Volatile private var row: JSONObject? = null

    private val socket = ServerSocket(0, 20, InetAddress.getByName("127.0.0.1"))
    val url = "http://127.0.0.1:${socket.localPort}"

    init {
        thread(isDaemon = true) {
            while (!socket.isClosed) runCatching { socket.accept().use(::answer) }
        }
    }

    fun holdsAnotherDevicesCopy() {
        row = JSONObject()
            .put("payload", JSONObject().put("entries", JSONArray().put(JSONObject())))
            .put("updated_at", "2026-08-20T07:00:00+00:00")
    }

    private fun answer(connection: Socket) {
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
        while (true) {
            val header = line()
            if (header.isEmpty()) break
            if (header.startsWith("content-length:", ignoreCase = true)) {
                length = header.substringAfter(':').trim().toInt()
            }
        }
        val body = ByteArray(length)
        var read = 0
        while (read < length) read += input.read(body, read, length - read).also { check(it > 0) }

        val (status, text) = when {
            "grant_type=refresh_token" in request -> refresh.also { refreshes++ }
            request.startsWith("GET /rest/v1/backups") ->
                200 to JSONArray().apply { row?.let { put(it) } }.toString()
            request.startsWith("POST /rest/v1/backups") -> {
                uploads++
                row = JSONArray(String(body)).getJSONObject(0)
                    .put("updated_at", "2026-08-27T07:00:%02d+00:00".format(uploads))
                200 to JSONArray().put(row).toString()
            }
            else -> 404 to "{}"
        }
        val bytes = text.toByteArray()
        connection.getOutputStream().apply {
            write(
                ("HTTP/1.1 $status Answer\r\nContent-Type: application/json\r\n" +
                    "Content-Length: ${bytes.size}\r\nConnection: close\r\n\r\n").toByteArray()
            )
            write(bytes)
            flush()
        }
    }

    override fun close() = socket.close()
}
