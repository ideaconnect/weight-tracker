package tech.idct.weighttracker.data.db

import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.room.TypeConverters
import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase

@Database(
    entities = [EntryRow::class, PlanRow::class, SettingsRow::class, EntitlementRow::class, TombstoneRow::class],
    version = 4,
    exportSchema = true,
)
@TypeConverters(Converters::class)
abstract class AppDatabase : RoomDatabase() {
    abstract fun entries(): EntryDao
    abstract fun plans(): PlanDao
    abstract fun settings(): SettingsDao
    abstract fun entitlement(): EntitlementDao
    abstract fun tombstones(): TombstoneDao

    companion object {
        @Volatile private var instance: AppDatabase? = null

        /** v2: cloud backup switch and the once-per-plan celebration marker. */
        private val MIGRATION_1_2 = object : Migration(1, 2) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    "ALTER TABLE settings ADD COLUMN backupEnabled INTEGER NOT NULL DEFAULT 0"
                )
                db.execSQL("ALTER TABLE settings ADD COLUMN celebratedPlanKey TEXT")
            }
        }

        /** v3: the once-per-plan marker for a deadline that went by unmet. */
        private val MIGRATION_2_3 = object : Migration(2, 3) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE settings ADD COLUMN missedPlanKey TEXT")
            }
        }

        /** v4: since when Google Play has not listed the purchase. */
        private val MIGRATION_3_4 = object : Migration(3, 4) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE entitlement ADD COLUMN missingSince INTEGER")
            }
        }

        /**
         * Every migration, in order, in one place: [get] applies them and
         * MigrationTest replays them against databases the old schemas really
         * wrote. A migration this list forgets is one nothing tests.
         */
        val MIGRATIONS: Array<Migration> = arrayOf(MIGRATION_1_2, MIGRATION_2_3, MIGRATION_3_4)

        fun get(context: Context): AppDatabase = instance ?: synchronized(this) {
            instance ?: Room.databaseBuilder(
                context.applicationContext,
                AppDatabase::class.java,
                "weight-tracker.db",
            ).addMigrations(*MIGRATIONS).build().also { instance = it }
        }
    }
}
