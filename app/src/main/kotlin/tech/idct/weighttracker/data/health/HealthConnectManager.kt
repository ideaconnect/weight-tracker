package tech.idct.weighttracker.data.health

import android.content.Context
import android.content.Intent
import android.os.Build
import androidx.health.connect.client.HealthConnectClient
import androidx.health.connect.client.HealthConnectFeatures
import androidx.health.connect.client.PermissionController
import androidx.health.connect.client.permission.HealthPermission
import androidx.health.connect.client.records.WeightRecord
import androidx.health.connect.client.records.metadata.Metadata
import androidx.health.connect.client.request.ReadRecordsRequest
import androidx.health.connect.client.time.TimeRangeFilter
import androidx.health.connect.client.units.Mass
import tech.idct.weighttracker.domain.EntrySource
import tech.idct.weighttracker.domain.Units
import tech.idct.weighttracker.domain.WeightEntry
import tech.idct.weighttracker.domain.WeightUnit
import java.time.Instant
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.ZoneId

/**
 * Health Connect access, as described in section 2 and section 4. Read is required
 * for any sync; write is optional and only lets manual entries flow back out.
 */
class HealthConnectManager(private val context: Context) {

    /** The background grant is a separate ask, on its own screen (section 7). */
    companion object {
        const val PERMISSION_READ_BACKGROUND = "android.permission.health.READ_HEALTH_DATA_IN_BACKGROUND"

        val READ_PERMISSION: String = HealthPermission.getReadPermission(WeightRecord::class)
        val WRITE_PERMISSION: String = HealthPermission.getWritePermission(WeightRecord::class)

        /** What the Health Connect screen asks for: read required, write optional. */
        val FOREGROUND_PERMISSIONS = setOf(READ_PERMISSION, WRITE_PERMISSION)

        val BACKGROUND_PERMISSIONS = setOf(PERMISSION_READ_BACKGROUND)

        /**
         * A first guess, for the frame before the real answer arrives. Android 15
         * carries a Health Connect new enough to read in the background; what an
         * Android 14 phone carries depends on a module update, which is exactly
         * what [HealthConnectManager.backgroundReadSupported] goes and asks.
         */
        val backgroundReadLikely: Boolean get() = Build.VERSION.SDK_INT >= 35
    }

    /**
     * Section 2: whether this phone can read health data while the app is in the
     * background — the gate on the whole of background sync, so getting it wrong
     * costs the feature entirely.
     *
     * Asked of Health Connect rather than inferred from the SDK level. Background
     * reads arrived in the Health Connect module, not in the platform: the version
     * map in the Jetpack SDK puts the feature at API 34 with U extension 13, which
     * an Android 14 phone gets from a module update and may well already have.
     * `SDK_INT >= 35` therefore told a large class of phones the feature was
     * impossible for them — the screen even said so in as many words — when their
     * own Health Connect was ready to grant it. The SDK check survives only as the
     * fallback for when the client cannot be reached at all.
     */
    val backgroundReadSupported: Boolean
        get() {
            val hc = client ?: return false
            return runCatching {
                hc.features.getFeatureStatus(
                    HealthConnectFeatures.FEATURE_READ_HEALTH_DATA_IN_BACKGROUND,
                ) == HealthConnectFeatures.FEATURE_STATUS_AVAILABLE
            }.getOrDefault(backgroundReadLikely)
        }

    val availability: Int get() = HealthConnectClient.getSdkStatus(context)

    val isAvailable: Boolean get() = availability == HealthConnectClient.SDK_AVAILABLE

    val client: HealthConnectClient? get() = if (isAvailable) HealthConnectClient.getOrCreate(context) else null

    /**
     * Health Connect's first page, one tap from what this app may read and write, which is
     * where a permission is taken back: asking for one already granted shows nothing.
     * Android keeps the page about a single app, MANAGE_HEALTH_PERMISSIONS, to itself.
     */
    fun settingsIntent() = Intent(HealthConnectClient.ACTION_HEALTH_CONNECT_SETTINGS)

    fun permissionContract() = PermissionController.createRequestPermissionResultContract()

    /** Throws where Health Connect does not answer, which below Android 14 happens while Play updates it. */
    suspend fun granted(): Set<String> =
        client?.permissionController?.getGrantedPermissions() ?: emptySet()

    suspend fun hasReadPermission(): Boolean = READ_PERMISSION in granted()

    suspend fun hasWritePermission(): Boolean = WRITE_PERMISSION in granted()

    /** With the app closed it takes both permissions: the background one alone reads nothing. */
    suspend fun canReadInBackground(): Boolean =
        backgroundReadSupported && granted().containsAll(BACKGROUND_PERMISSIONS + READ_PERMISSION)

    /**
     * Section 4 rule 3: several records on the same day means taking the earliest of
     * the day, on the assumption of a morning weigh-in. That is a real assumption,
     * not a neutral choice, and it is noted in the changelog.
     */
    suspend fun readWeights(from: LocalDate, to: LocalDate): List<WeightEntry> {
        val hc = client ?: return emptyList()
        if (!hasReadPermission()) return emptyList()

        val zone = ZoneId.systemDefault()
        val records = allPages { token ->
            val response = hc.readRecords(
                ReadRecordsRequest(
                    recordType = WeightRecord::class,
                    timeRangeFilter = TimeRangeFilter.between(
                        LocalDateTime.of(from, java.time.LocalTime.MIN),
                        LocalDateTime.of(to.plusDays(1), java.time.LocalTime.MIN),
                    ),
                    pageToken = token,
                )
            )
            response.records to response.pageToken
        }

        return records
            // The bounds the keypad keeps to. A family's scale also knows the baby, and one
            // such reading before breakfast would be the day's.
            .filter { Units.isPlausible(it.weight.inKilograms.toFloat(), WeightUnit.KG) }
            .groupBy { record ->
                val offset = record.zoneOffset ?: zone.rules.getOffset(record.time)
                record.time.atOffset(offset).toLocalDate()
            }
            .mapNotNull { (date, dayRecords) ->
                val earliest = dayRecords.minByOrNull { it.time } ?: return@mapNotNull null
                WeightEntry(
                    date = date,
                    kg = earliest.weight.inKilograms.toFloat(),
                    source = EntrySource.HEALTH_CONNECT,
                    hcRecordId = earliest.metadata.id,
                    recordedAt = earliest.time.toEpochMilli(),
                )
            }
            .sortedBy { it.date }
    }

    /**
     * Optional write-back of a manual entry. Fails quietly: the entry is already
     * saved locally, and the local database is the source of truth.
     *
     * One record a day, under a [recordName] of its own, so Health Connect replaces it when
     * the day is corrected or logged again. Unnamed, every save left another copy there.
     */
    suspend fun writeWeight(date: LocalDate, kg: Float): Boolean {
        val hc = client ?: return false
        if (!hasWritePermission()) return false
        return runCatching {
            val zone = ZoneId.systemDefault()
            // Today's entry is stamped now; a backdated one is stamped 08:00, the same
            // morning-weigh-in assumption the read path makes (section 4 rule 3).
            val instant = if (date == LocalDate.now()) Instant.now()
            else date.atTime(8, 0).atZone(zone).toInstant()
            hc.insertRecords(
                listOf(
                    WeightRecord(
                        time = instant,
                        zoneOffset = zone.rules.getOffset(instant),
                        weight = Mass.kilograms(kg.toDouble()),
                        metadata = Metadata.manualEntry(
                            clientRecordId = recordName(date),
                            clientRecordVersion = System.currentTimeMillis(),
                        ),
                    )
                )
            )
            true
        }.getOrDefault(false)
    }

    /**
     * Takes back what [writeWeight] left for a day. It names the record, and Health Connect
     * lets no app delete another one's, so a reading from a scale stays.
     */
    suspend fun deleteWritten(date: LocalDate): Boolean {
        val hc = client ?: return false
        if (!hasWritePermission()) return false
        hc.deleteRecords(
            WeightRecord::class,
            recordIdsList = emptyList(),
            clientRecordIdsList = listOf(recordName(date)),
        )
        return true
    }

    private fun recordName(date: LocalDate) = "weight-$date"
}

/**
 * Everything a paged read has to give. The last page carries no token, which Android 14
 * and later report as null and the Health Connect app on Android 13 and older as "": asked
 * for null alone, a sync there read the first page again for ever.
 */
internal suspend fun <T> allPages(read: suspend (token: String?) -> Pair<List<T>, String?>): List<T> {
    val all = mutableListOf<T>()
    var token: String? = null
    do {
        val (items, next) = read(token)
        all += items
        token = next
    } while (!token.isNullOrEmpty())
    return all
}
