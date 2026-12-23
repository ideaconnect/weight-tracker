package tech.idct.weighttracker.e2e

import androidx.room.testing.MigrationTestHelper
import androidx.sqlite.db.framework.FrameworkSQLiteOpenHelperFactory
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import tech.idct.weighttracker.data.db.AppDatabase

/**
 * The database carries a diet's whole history, so an upgrade that drops it is the
 * worst bug this app can have. Every migration is replayed here against a database
 * really written by the older schema, with rows in it, and the rows are read back.
 *
 * Room validates the resulting schema against the exported JSON on its own; what
 * this adds is the half Room cannot check — that the data survived.
 */
class MigrationTest {

    private val db = "migration-test.db"

    @get:Rule
    val helper = MigrationTestHelper(
        InstrumentationRegistry.getInstrumentation(),
        AppDatabase::class.java,
        emptyList(),
        FrameworkSQLiteOpenHelperFactory(),
    )

    /** v2 added the backup switch and the celebration marker. */
    @Test
    fun migrate1To2KeepsEverything() {
        helper.createDatabase(db, 1).use { old ->
            old.execSQL(
                "INSERT INTO entry (date, kg, source, hcRecordId, recordedAt) " +
                    "VALUES (20000, 82.4, 'MANUAL', NULL, 1234)"
            )
            old.execSQL(
                "INSERT INTO plan (id, startDate, startKg, targetKg, mode, targetDate, ratePerWeek) " +
                    "VALUES (1, 20000, 82.4, 75.0, 'BY_DATE', 20152, NULL)"
            )
        }
        helper.runMigrationsAndValidate(db, 2, true, *AppDatabase.MIGRATIONS).use { migrated ->
            migrated.query("SELECT kg FROM entry").use { cursor ->
                assertTrue(cursor.moveToFirst())
                assertEquals(82.4, cursor.getDouble(0), 0.001)
            }
            migrated.query("SELECT targetKg FROM plan").use { cursor ->
                assertTrue(cursor.moveToFirst())
                assertEquals(75.0, cursor.getDouble(0), 0.001)
            }
        }
    }

    /**
     * v3 added the marker that remembers a plan whose deadline went by unmet, so
     * the ending is shown once rather than on every launch. A phone upgrading into
     * it has months of weights, a plan and its settings, and keeps all of them.
     */
    @Test
    fun migrate2To3KeepsEverythingAndStartsWithNoMissedPlan() {
        helper.createDatabase(db, 2).use { old ->
            old.execSQL(
                "INSERT INTO entry (date, kg, source, hcRecordId, recordedAt) " +
                    "VALUES (20000, 82.4, 'MANUAL', NULL, 1234)"
            )
            old.execSQL(
                "INSERT INTO entry (date, kg, source, hcRecordId, recordedAt) " +
                    "VALUES (20057, 79.2, 'HEALTH_CONNECT', 'abc', 5678)"
            )
            old.execSQL(
                "INSERT INTO plan (id, startDate, startKg, targetKg, mode, targetDate, ratePerWeek) " +
                    "VALUES (1, 20000, 82.4, 75.0, 'BY_DATE', 20152, NULL)"
            )
            old.execSQL(
                "INSERT INTO settings (id, unit, theme, healthConnectEnabled, backgroundSyncEnabled, " +
                    "lastSyncAt, reminderEnabled, reminderMinuteOfDay, quickLogFromNotification, " +
                    "onboardingComplete, signedInEmail, backupEnabled, celebratedPlanKey) " +
                    "VALUES (1, 'LB', 'DARK', 1, 1, 999, 1, 1260, 1, 1, 'a@b.c', 1, 'old-key')"
            )
        }

        helper.runMigrationsAndValidate(db, 3, true, *AppDatabase.MIGRATIONS).use { migrated ->
            migrated.query("SELECT date, kg, source FROM entry ORDER BY date").use { cursor ->
                assertTrue(cursor.moveToFirst())
                assertEquals(20000, cursor.getLong(0))
                assertEquals(82.4, cursor.getDouble(1), 0.001)
                assertEquals("MANUAL", cursor.getString(2))
                assertTrue(cursor.moveToNext())
                assertEquals("HEALTH_CONNECT", cursor.getString(2))
                assertEquals(79.2, cursor.getDouble(1), 0.001)
            }
            migrated.query("SELECT startKg, targetKg, targetDate FROM plan").use { cursor ->
                assertTrue(cursor.moveToFirst())
                assertEquals(82.4, cursor.getDouble(0), 0.001)
                assertEquals(75.0, cursor.getDouble(1), 0.001)
                assertEquals(20152, cursor.getLong(2))
            }
            migrated.query(
                "SELECT unit, reminderMinuteOfDay, celebratedPlanKey, missedPlanKey FROM settings"
            ).use { cursor ->
                assertTrue(cursor.moveToFirst())
                assertEquals("LB", cursor.getString(0))
                assertEquals(1260, cursor.getInt(1))
                assertEquals("old-key", cursor.getString(2))
                // Nothing has been acknowledged yet on a phone that just upgraded.
                assertTrue(cursor.isNull(3))
            }
        }
    }

    /** v4 added since when Google Play has not listed the purchase. A paid unlock stays one. */
    @Test
    fun migrate3To4KeepsThePurchase() {
        helper.createDatabase(db, 3).use { old ->
            old.execSQL(
                "INSERT INTO entry (date, kg, source, hcRecordId, recordedAt) " +
                    "VALUES (20000, 82.4, 'MANUAL', NULL, 1234)"
            )
            old.execSQL("INSERT INTO entitlement (id, widgetsUnlocked, verifiedAt) VALUES (1, 1, 999)")
        }
        helper.runMigrationsAndValidate(db, 4, true, *AppDatabase.MIGRATIONS).use { migrated ->
            migrated.query("SELECT kg FROM entry").use { cursor ->
                assertTrue(cursor.moveToFirst())
                assertEquals(82.4, cursor.getDouble(0), 0.001)
            }
            migrated.query("SELECT widgetsUnlocked, verifiedAt, missingSince FROM entitlement").use { cursor ->
                assertTrue(cursor.moveToFirst())
                assertEquals(1, cursor.getInt(0))
                assertEquals(999, cursor.getLong(1))
                assertTrue(cursor.isNull(2))
            }
        }
    }

    /** And the whole ladder at once, which is what a long-dormant install does. */
    @Test
    fun migrate1To4KeepsTheHistory() {
        helper.createDatabase(db, 1).use { old ->
            old.execSQL(
                "INSERT INTO entry (date, kg, source, hcRecordId, recordedAt) " +
                    "VALUES (20000, 82.4, 'MANUAL', NULL, 1234)"
            )
        }
        helper.runMigrationsAndValidate(db, 4, true, *AppDatabase.MIGRATIONS).use { migrated ->
            migrated.query("SELECT kg FROM entry").use { cursor ->
                assertTrue(cursor.moveToFirst())
                assertEquals(82.4, cursor.getDouble(0), 0.001)
            }
            // The column exists — the query would throw otherwise — and a migration
            // writes no settings row of its own.
            migrated.query("SELECT missedPlanKey FROM settings").use { cursor ->
                assertEquals(0, cursor.count)
            }
        }
    }
}
