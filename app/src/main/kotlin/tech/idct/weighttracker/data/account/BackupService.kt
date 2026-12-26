package tech.idct.weighttracker.data.account

import android.content.Context
import android.content.SharedPreferences
import androidx.core.content.edit
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import tech.idct.weighttracker.data.repo.WeightRepository
import java.time.LocalDate
import java.time.OffsetDateTime
import java.util.UUID

/**
 * Backup is one row per account: the whole local state as a JSON snapshot
 * ([BackupPayload]), replaced wholesale on every upload. Uploads happen automatically
 * while backup is on; restore only ever happens when the user asks (the user may prefer
 * to start from scratch, which is what "clear backed-up data" is for).
 *
 * A wholesale replace can only ever be safe if it replaces something this device
 * itself wrote, so every upload first checks that the row is still the one it knows.
 * Anything else is a [Result.Conflict] and the user decides, rather than the last writer
 * silently winning. The check asks for a few bytes, and where nothing has changed since
 * the copy was made nothing is sent at all.
 */
class BackupService(
    context: Context,
    private val client: SupabaseClient,
    private val auth: SupabaseAuth,
    private val repo: WeightRepository,
) {

    private companion object {
        /** One upload, restore or clear at a time, across every instance in the process. */
        val operationLock = Mutex()

        /**
         * How many times this phone's tie to the cloud copy was cut, by any instance. An
         * upload or a restore that finds it moved since it began has outlived the data it
         * was about: signed in to the same account again, nothing else would tell.
         */
        @Volatile var cuts = 0

        /** Guards [cuts] together with what is stored about the copy. */
        val tie = Any()

        /** `>` is not a character a URL may hold as it is. */
        const val LOOK = "/rest/v1/backups?select=updated_at,payload-%3E%3EuploadId"
        const val WHOLE_COPY = "/rest/v1/backups?select=payload,updated_at"
        const val STORE = "/rest/v1/backups?on_conflict=user_id&select=updated_at"
    }

    private val prefs: SharedPreferences =
        context.getSharedPreferences("wt_backup", Context.MODE_PRIVATE)

    /** Epoch millis the stored backup carries, or null if there is none. Server time. */
    private val _lastBackupAt = MutableStateFlow(time("lastBackupAt"))
    val lastBackupAt: StateFlow<Long?> = _lastBackupAt

    /**
     * When the copy was last known to hold everything on this phone, by the phone's clock.
     * Not [lastBackupAt]: a copy made three weeks ago is up to date where nothing was logged
     * since, and only this says for how long nobody could ask.
     */
    private val _lastGoodAt = MutableStateFlow(time("lastGoodAt"))
    val lastGoodAt: StateFlow<Long?> = _lastGoodAt

    /**
     * The timestamp of the row this device is entitled to replace — set when we
     * write it, and when a restore makes its content ours. Deliberately separate
     * from [lastBackupAt], which is only what the screen displays: adopting a
     * foreign timestamp for display must not also grant permission to overwrite it.
     */
    private var ownedAt: Long?
        get() = time("ownedAt")
        set(value) = store("ownedAt", value)

    /**
     * The id sent with the last upload, and the [BackupPayload.fingerprint] of what went
     * with it. The row can be written and the answer lost on the way back, by a dropped
     * signal or a closed app, and its timestamp is then one this phone never heard of. By
     * the id it still knows its own copy, and what is in it.
     */
    private var lastUploadId: String?
        get() = prefs.getString("lastUploadId", null)
        set(value) = prefs.edit { putString("lastUploadId", value) }

    private var lastUploadContent: String?
        get() = prefs.getString("lastUploadContent", null)
        set(value) = prefs.edit { putString("lastUploadContent", value) }

    private fun time(key: String): Long? = prefs.getLong(key, 0L).takeIf { it > 0 }
    private fun store(key: String, at: Long?) = prefs.edit { putLong(key, at ?: 0L) }

    sealed interface Result {
        data class Ok(val at: Long?) : Result
        data class Error(val message: String) : Result

        /**
         * The stored backup is not the one this phone knows, so replacing it could discard
         * somebody's data. [weights] and [lastDay] are what is in it.
         */
        data class Conflict(val at: Long?, val weights: Int, val lastDay: LocalDate?) : Result
    }

    private sealed interface Remote {
        data class Present(val at: Long?, val uploadId: String?) : Remote
        data object Absent : Remote
        data class Unreachable(val message: String) : Remote
    }

    // ---- upload ------------------------------------------------------------

    /**
     * [force] skips the conflict check, for when the user has been shown what is
     * up there and chosen to replace it.
     *
     * One backup operation at a time per process: the view model's watcher and
     * the worker that runs with the app closed each hold their own instance, and
     * two uploads racing on the ownedAt handshake could read the other's
     * updated_at as a foreign device's and raise a conflict over nothing.
     */
    suspend fun backupNow(force: Boolean = false): Result = operationLock.withLock { upload(force) }

    /**
     * The upload nobody asked for. Null where there is none to make: whether backup is on is
     * asked once the lock is held, because what held it may have been [clear].
     */
    suspend fun backupIfOn(): Result? = operationLock.withLock {
        if (repo.settings().backupEnabled && auth.session.value != null) upload(force = false) else null
    }

    private suspend fun upload(force: Boolean): Result {
        // Read the database before suspending on anything else. Fetching a token can
        // take a full network round trip, and Delete-all-data running in that window
        // used to turn this into an upload of the empty database.
        val began = cuts
        val uploadId = UUID.randomUUID().toString()
        val here = contentHere()
        val (payload, content) = withContext(Dispatchers.Default) {
            BackupPayload.of(here, uploadId).let { it to it.fingerprint() }
        }

        val token = auth.accessToken() ?: return noToken("Sign in to back up")
        val userId = auth.session.value?.userId ?: return Result.Error("Sign in to back up")

        val remote = if (force) null else look(token)
        // Before the copy is judged: with the tie cut, this phone's own looks foreign.
        if (cuts != began) return Result.Error("Sign in to back up")
        if (remote is Remote.Unreachable) return Result.Error(remote.message)
        if (remote is Remote.Present) {
            val byId = remote.uploadId != null && remote.uploadId == lastUploadId
            if (!byId && remote.at != ownedAt) {
                ifStillTied(began) { showLastBackup(remote.at) }
                val met = conflict(token, remote.at)
                // Fetching the whole copy is another wait.
                return if (cuts == began) met else Result.Error("Sign in to back up")
            }
            val upToDate = byId && content == lastUploadContent
            ifStillTied(began) {
                ownedAt = remote.at
                if (upToDate) storeLastBackup(remote.at)
            }
            if (upToDate) return Result.Ok(remote.at)
        }
        val claimed = ifStillTied(began) {
            lastUploadId = uploadId
            lastUploadContent = content
        }
        if (!claimed) return Result.Error("Sign in to back up")

        val row = buildJsonObject {
            put("user_id", JsonPrimitive(userId))
            put("payload", payload.toJson())
        }
        val r = client.call(
            STORE,
            JsonArray(listOf(row)),
            token = token,
            prefer = "resolution=merge-duplicates,return=representation",
        )
        if (!r.ok) {
            return Result.Error(
                if (r.status == 0) "Offline — will retry" else "Upload failed (${r.status})"
            )
        }
        val at = r.row()?.updatedAt()
        // Everything may have been deleted while that was going up. Recorded as this phone's
        // own all the same, the copy would be replaced by an empty one without a question.
        ifStillTied(began) { if (auth.isSignedIn(userId)) storeLastBackup(at) }
        return Result.Ok(at)
    }

    /** Signed in and still no token means the server could not renew it just now. */
    private fun noToken(signedOut: String) = Result.Error(
        if (auth.session.value == null) signedOut
        else "Couldn't reach the server — check your connection"
    )

    private suspend fun contentHere(): BackupContent {
        val settings = repo.settings()
        return BackupContent(
            entries = repo.entries(),
            deletedDays = repo.tombstoneDates().map(LocalDate::ofEpochDay),
            plan = repo.plan(),
            celebratedPlanKey = settings.celebratedPlanKey,
            unit = settings.unit,
        )
    }

    /** Which copy is up there, without the copy. */
    private suspend fun look(token: String): Remote {
        val r = client.call(LOOK, token = token)
        if (!r.ok) return Remote.Unreachable(r.checkFailed())
        val row = r.row() ?: return Remote.Absent
        return Remote.Present(at = row.updatedAt(), uploadId = row["uploadId"]?.jsonPrimitive?.contentOrNull)
    }

    /** The last conflict met. It stands until it is settled, and its copy is fetched once. */
    private var foreign: Result.Conflict? = null

    private suspend fun conflict(token: String, at: Long?): Result {
        foreign?.takeIf { it.at == at }?.let { return it }
        val r = client.call(WHOLE_COPY, token = token)
        if (!r.ok) return Result.Error(r.checkFailed())
        val entries = (r.row()?.get("payload") as? JsonObject)?.get("entries") as? JsonArray
        val days = entries.orEmpty().mapNotNull { entry ->
            runCatching { LocalDate.parse(entry.jsonObject.getValue("date").jsonPrimitive.content) }.getOrNull()
        }
        return Result.Conflict(at, entries?.size ?: 0, days.maxOrNull()).also { foreign = it }
    }

    /** Asks the server when the last backup happened, for [lastBackupAt]. */
    suspend fun fetchLastBackupAt() = operationLock.withLock {
        val began = cuts
        val token = auth.accessToken() ?: return@withLock
        val remote = look(token)
        ifStillTied(began) {
            when (remote) {
                is Remote.Unreachable -> Unit
                is Remote.Absent -> storeLastBackup(null)
                // Display only — ownedAt is untouched, so a row another device wrote is
                // still a conflict on the next upload.
                is Remote.Present -> showLastBackup(remote.at)
            }
        }
    }

    // ---- download ----------------------------------------------------------

    /** Replaces everything local with the snapshot. Only ever user-initiated. */
    suspend fun restore(): Result = operationLock.withLock { restoreLocked() }

    private suspend fun restoreLocked(): Result {
        val began = cuts
        val token = auth.accessToken() ?: return noToken("Sign in to restore")
        val r = client.call(WHOLE_COPY, token = token)
        if (!r.ok) {
            return Result.Error(
                if (r.status == 0) "Couldn't reach the server — check your connection"
                else "Restore failed (${r.status})"
            )
        }
        val row = r.row() ?: return Result.Error("There's no backup for this account yet")
        val (payload, content) = try {
            withContext(Dispatchers.Default) { BackupPayload.read(row["payload"]) }
        } catch (e: UnreadableBackup) {
            return Result.Error(e.message.orEmpty())
        }

        // Restored onto a phone that was emptied while the copy was on its way, everything
        // came back.
        if (cuts != began) {
            return Result.Error("Signed out before the backup arrived — nothing was changed")
        }
        repo.replaceAllFromBackup(
            entries = content.entries,
            tombstoneEpochDays = content.deletedDays.map(LocalDate::toEpochDay),
            plan = content.plan,
            celebratedPlanKey = content.celebratedPlanKey,
            unit = content.unit,
        )
        // What is on the server is now exactly what is on this phone, so replacing
        // that row later loses nothing, and until something changes there is no need to.
        ifStillTied(began) {
            storeLastBackup(row.updatedAt())
            lastUploadId = payload.uploadId
            lastUploadContent = payload.fingerprint()
        }
        return Result.Ok(_lastBackupAt.value)
    }

    /**
     * Deletes the row so the user can start from scratch. The switch goes off with it, or the
     * next change would put everything back.
     */
    suspend fun clear(): Result = operationLock.withLock { clearLocked() }

    private suspend fun clearLocked(): Result {
        val token = auth.accessToken() ?: return noToken("Sign in first")
        val userId = auth.session.value?.userId ?: return Result.Error("Sign in first")
        val r = client.call("/rest/v1/backups?user_id=eq.$userId", token = token, method = "DELETE")
        if (!r.ok) {
            return Result.Error(
                if (r.status == 0) "Couldn't reach the server — check your connection"
                else "Delete failed (${r.status})"
            )
        }
        repo.updateSettings { it.copy(backupEnabled = false) }
        storeLastBackup(null)
        return Result.Ok(null)
    }

    // ---- what is remembered about the copy ---------------------------------

    /**
     * Signed out, or the session is over. What identifies the copy is kept: it is still this
     * phone's, and after the next sign-in it has to be recognised as that.
     */
    fun onSignedOut() = synchronized(tie) {
        cuts++
        showLastBackup(null)
        storeLastGood(null)
    }

    /** The weights or the account are gone, and with them any claim to the copy. */
    fun forgetCopy() = synchronized(tie) {
        cuts++
        storeLastBackup(null)
        lastUploadId = null
        lastUploadContent = null
    }

    /** Runs [block] unless the tie was cut since [began]. True where it ran. */
    private fun ifStillTied(began: Int, block: () -> Unit): Boolean = synchronized(tie) {
        (cuts == began).also { if (it) block() }
    }

    /** Records a row this device owns, and that nothing here is missing from it. */
    private fun storeLastBackup(at: Long?) {
        showLastBackup(at)
        ownedAt = at
        storeLastGood(at?.let { System.currentTimeMillis() })
    }

    private fun showLastBackup(at: Long?) {
        store("lastBackupAt", at)
        _lastBackupAt.value = at
    }

    private fun storeLastGood(at: Long?) {
        store("lastGoodAt", at)
        _lastGoodAt.value = at
    }
}

/** PostgREST answers with a list; there is never more than the caller's own row in it. */
private fun SupabaseClient.Response.row(): JsonObject? = (body as? JsonArray)?.firstOrNull()?.jsonObject

private fun SupabaseClient.Response.checkFailed(): String =
    if (status == 0) "Offline — will retry" else "Couldn't check the backup ($status)"

private fun JsonObject.updatedAt(): Long? = get("updated_at")?.jsonPrimitive?.contentOrNull
    ?.let { runCatching { OffsetDateTime.parse(it).toInstant().toEpochMilli() }.getOrNull() }
