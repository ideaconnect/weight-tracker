package tech.idct.weighttracker.data.account

import kotlinx.serialization.Serializable
import kotlinx.serialization.json.JsonElement
import tech.idct.weighttracker.domain.EntrySource
import tech.idct.weighttracker.domain.Plan
import tech.idct.weighttracker.domain.PlanMode
import tech.idct.weighttracker.domain.WeightEntry
import tech.idct.weighttracker.domain.WeightUnit
import java.security.MessageDigest
import java.time.LocalDate

/** What a backup is a copy of, and what a restore gives back. */
internal data class BackupContent(
    val entries: List<WeightEntry>,
    val deletedDays: List<LocalDate>,
    val plan: Plan?,
    /**
     * Which plan's finish has already been celebrated. It travels with the plan, or
     * restoring a finished one replays the trophy on the new phone.
     */
    val celebratedPlanKey: String?,
    /** The unit the weights were entered in. Null in a copy made before it was kept. */
    val unit: WeightUnit?,
)

/** A copy this version of the app cannot give back; the message is for the screen. */
internal class UnreadableBackup(message: String) : Exception(message)

/** The one JSON document a backup is. Written and read here, and nowhere else. */
@Serializable
internal data class BackupPayload(
    val version: Int = VERSION,
    val entries: List<Entry>,
    val tombstones: List<String>,
    val plan: PlanCopy? = null,
    val celebratedPlanKey: String? = null,
    val unit: String? = null,
    /** Which upload wrote this, so that the phone it came from knows its own. */
    val uploadId: String? = null,
) {
    @Serializable
    data class Entry(
        val date: String,
        val kg: Float,
        val source: String,
        val hcRecordId: String? = null,
        val recordedAt: Long? = null,
    )

    @Serializable
    data class PlanCopy(
        val startDate: String,
        val startKg: Float,
        val targetKg: Float,
        val mode: String,
        val targetDate: String? = null,
        val ratePerWeek: Float? = null,
    )

    fun toJson(): JsonElement = SupabaseClient.json.encodeToJsonElement(serializer(), this)

    /** The same for the same content, whichever upload carried it. */
    fun fingerprint(): String = MessageDigest.getInstance("SHA-256")
        .digest(copy(uploadId = null).toJson().toString().toByteArray())
        .joinToString("") { "%02x".format(it) }

    /**
     * All or nothing. Dropping unreadable rows silently restored less than the backup held,
     * called it a success, and then uploaded the smaller set back.
     */
    private fun content(): BackupContent = try {
        BackupContent(
            entries = entries.map {
                WeightEntry(LocalDate.parse(it.date), it.kg, EntrySource.valueOf(it.source), it.hcRecordId, it.recordedAt)
            },
            deletedDays = tombstones.map(LocalDate::parse),
            plan = plan?.let {
                Plan(
                    startDate = LocalDate.parse(it.startDate),
                    startKg = it.startKg,
                    targetKg = it.targetKg,
                    mode = PlanMode.valueOf(it.mode),
                    targetDate = it.targetDate?.let(LocalDate::parse),
                    ratePerWeek = it.ratePerWeek,
                )
            },
            celebratedPlanKey = celebratedPlanKey,
            unit = WeightUnit.entries.firstOrNull { it.name == unit },
        )
    } catch (e: Exception) {
        throw UnreadableBackup("Part of this backup is unreadable — nothing was changed")
    }

    companion object {
        /**
         * Bump when an older version of the app could not do without the new field: it
         * refuses a copy with a higher number. The unit did not need that, since a version
         * that does not know it restores everything else.
         */
        const val VERSION = 2

        fun of(content: BackupContent, uploadId: String? = null) = BackupPayload(
            entries = content.entries.map {
                Entry(it.date.toString(), it.kg, it.source.name, it.hcRecordId, it.recordedAt)
            },
            tombstones = content.deletedDays.map(LocalDate::toString),
            plan = content.plan?.let {
                PlanCopy(
                    startDate = it.startDate.toString(),
                    startKg = it.startKg,
                    targetKg = it.targetKg,
                    mode = it.mode.name,
                    targetDate = it.targetDate?.toString(),
                    ratePerWeek = it.ratePerWeek,
                )
            },
            celebratedPlanKey = content.celebratedPlanKey,
            unit = content.unit?.name,
            uploadId = uploadId,
        )

        /** The copy as it was stored, with what is in it. Throws [UnreadableBackup]. */
        fun read(stored: JsonElement?): Pair<BackupPayload, BackupContent> {
            if (stored == null) throw UnreadableBackup("The backup is empty")
            val payload = try {
                SupabaseClient.json.decodeFromJsonElement(serializer(), stored)
            } catch (e: Exception) {
                throw UnreadableBackup("This backup can't be read by this version of the app")
            }
            // The decoder ignores keys it does not know, so without this a newer backup is read
            // with its extra fields dropped, and the next upload stores that reduced copy.
            if (payload.version > VERSION) {
                throw UnreadableBackup("This backup was made by a newer version of the app")
            }
            return payload to payload.content()
        }
    }
}
