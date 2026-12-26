package tech.idct.weighttracker.data.account

import kotlinx.serialization.Serializable
import kotlinx.serialization.json.JsonElement
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Test
import tech.idct.weighttracker.domain.EntrySource
import tech.idct.weighttracker.domain.Plan
import tech.idct.weighttracker.domain.PlanMode
import tech.idct.weighttracker.domain.WeightEntry
import tech.idct.weighttracker.domain.WeightUnit
import java.time.LocalDate

/** The document a backup is: everything in it comes back, or nothing does. */
class BackupPayloadTest {

    private val day = LocalDate.parse("2026-08-27")

    private val content = BackupContent(
        entries = listOf(
            WeightEntry(day.minusDays(1), 141.702f, EntrySource.HEALTH_CONNECT, "record-1", 1_787_000_000_000),
            WeightEntry(day, 141.521f, EntrySource.MANUAL),
        ),
        deletedDays = listOf(day.minusDays(3), day.minusDays(2)),
        plan = Plan(
            startDate = day.minusDays(57),
            startKg = 145.15f,
            targetKg = 120.2f,
            mode = PlanMode.AT_PACE,
            targetDate = day.plusDays(95),
            ratePerWeek = 0.45f,
        ),
        celebratedPlanKey = "2026-01-01|90.0",
        unit = WeightUnit.LB,
    )

    private fun stored(payload: String): JsonElement = SupabaseClient.json.parseToJsonElement(payload)

    private fun refusal(payload: JsonElement?): String =
        assertThrows(UnreadableBackup::class.java) { BackupPayload.read(payload) }.message.orEmpty()

    @Test
    fun `everything that went up comes back down`() {
        val (payload, back) = BackupPayload.read(BackupPayload.of(content, "upload-1").toJson())
        assertEquals(content, back)
        assertEquals("upload-1", payload.uploadId)
        assertEquals(2, payload.version)
    }

    @Test
    fun `a phone without a plan comes back without one`() {
        val empty = BackupContent(emptyList(), emptyList(), plan = null, celebratedPlanKey = null, unit = WeightUnit.KG)
        assertEquals(empty, BackupPayload.read(BackupPayload.of(empty).toJson()).second)
    }

    @Test
    fun `a copy from before the unit was kept says nothing about it`() {
        val (_, back) = BackupPayload.read(
            stored("""{"version":2,"entries":[{"date":"2026-08-27","kg":79.2,"source":"MANUAL"}],"tombstones":[]}""")
        )
        assertNull(back.unit)
        assertEquals(1, back.entries.size)
    }

    /** What the version before this one reads, with the decoder both of them use. */
    @Serializable
    private data class OlderPayload(
        val version: Int = 2,
        val entries: List<BackupPayload.Entry>,
        val tombstones: List<String>,
        val plan: BackupPayload.PlanCopy? = null,
        val celebratedPlanKey: String? = null,
        val uploadId: String? = null,
    )

    @Test
    fun `an app from before the unit was kept still reads the copy`() {
        val older = SupabaseClient.json.decodeFromJsonElement(
            OlderPayload.serializer(), BackupPayload.of(content, "upload-1").toJson(),
        )
        assertEquals("it refuses a higher number", 2, older.version)
        assertEquals(content.entries.map { it.kg }, older.entries.map { it.kg })
        assertEquals(content.plan?.targetKg, older.plan?.targetKg)
    }

    @Test
    fun `a copy that cannot be given back whole is refused in words`() {
        assertEquals("The backup is empty", refusal(null))
        assertEquals(
            "This backup was made by a newer version of the app",
            refusal(stored("""{"version":3,"entries":[],"tombstones":[],"mood":"new"}""")),
        )
        assertEquals("This backup can't be read by this version of the app", refusal(stored("""{"weights":7}""")))
        val partly = "Part of this backup is unreadable — nothing was changed"
        assertEquals(
            partly,
            refusal(stored("""{"entries":[{"date":"27.08.2026","kg":79.2,"source":"MANUAL"}],"tombstones":[]}""")),
        )
        assertEquals(
            partly,
            refusal(stored("""{"entries":[{"date":"2026-08-27","kg":79.2,"source":"GUESSED"}],"tombstones":[]}""")),
        )
        assertEquals(partly, refusal(stored("""{"entries":[],"tombstones":["yesterday"]}""")))
    }

    @Test
    fun `the fingerprint is of the content and not of the upload`() {
        val here = BackupPayload.of(content, "upload-1").fingerprint()
        assertEquals(here, BackupPayload.of(content, "upload-2").fingerprint())
        val changes = listOf(
            content.copy(entries = content.entries.dropLast(1)),
            content.copy(deletedDays = emptyList()),
            content.copy(plan = content.plan?.copy(targetKg = 119f)),
            content.copy(celebratedPlanKey = null),
            content.copy(unit = WeightUnit.KG),
        )
        changes.forEach { assertNotEquals("$it", here, BackupPayload.of(it).fingerprint()) }
    }
}
