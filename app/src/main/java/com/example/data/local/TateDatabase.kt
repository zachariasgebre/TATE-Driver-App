package com.example.data.local

import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase

@Database(
    entities = [
        DriverProfileEntity::class,
        AppSettingsEntity::class,
        TripEntity::class,
        TransactionEntity::class,
        SeenTelebirrTxEntity::class,
        DailyAggregateEntity::class,
        SealedReportDeltaEntity::class,
        SecurityConfigEntity::class,
        UsedActivationTokenEntity::class,
    ],
    version = 5,
    exportSchema = false,
)
abstract class TateDatabase : RoomDatabase() {

    abstract fun driverDao(): DriverDao
    abstract fun settingsDao(): SettingsDao
    abstract fun tripDao(): TripDao
    abstract fun transactionDao(): TransactionDao
    abstract fun seenTelebirrDao(): SeenTelebirrDao
    abstract fun dailyAggregateDao(): DailyAggregateDao
    abstract fun sealedReportDeltaDao(): SealedReportDeltaDao
    abstract fun securityDao(): SecurityDao
    abstract fun usedActivationTokenDao(): UsedActivationTokenDao

    companion object {
        const val DATABASE_NAME = "tate_driver.db"

        val MIGRATION_1_2 = object : Migration(1, 2) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE transactions ADD COLUMN passengerName TEXT NOT NULL DEFAULT ''")
                db.execSQL("ALTER TABLE transactions ADD COLUMN passengerPhone TEXT NOT NULL DEFAULT ''")
                db.execSQL("ALTER TABLE app_settings ADD COLUMN hasCompletedOnboarding INTEGER NOT NULL DEFAULT 0")
                db.execSQL(
                    "UPDATE app_settings SET hasCompletedOnboarding = 1 " +
                        "WHERE EXISTS (SELECT 1 FROM driver_profile WHERE id = 1)"
                )
            }
        }

        val MIGRATION_2_3 = object : Migration(2, 3) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE app_settings ADD COLUMN alertSoundEnabled INTEGER NOT NULL DEFAULT 1")
                db.execSQL("ALTER TABLE app_settings ADD COLUMN alertVibrationEnabled INTEGER NOT NULL DEFAULT 1")
                db.execSQL("ALTER TABLE app_settings ADD COLUMN muteAllAlerts INTEGER NOT NULL DEFAULT 0")
            }
        }

        val MIGRATION_3_4 = object : Migration(3, 4) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE app_settings ADD COLUMN lastReportSweepDayKey TEXT")
                db.execSQL("ALTER TABLE trips ADD COLUMN telebirrAmountEtb REAL NOT NULL DEFAULT 0.0")
                db.execSQL("ALTER TABLE trips ADD COLUMN telebirrCount INTEGER NOT NULL DEFAULT 0")
                db.execSQL("ALTER TABLE trips ADD COLUMN cashAmountEtb REAL NOT NULL DEFAULT 0.0")
                db.execSQL("ALTER TABLE trips ADD COLUMN cashCount INTEGER NOT NULL DEFAULT 0")
                db.execSQL(
                    "UPDATE trips SET " +
                        "telebirrAmountEtb = COALESCE((SELECT SUM(amountEtb) FROM transactions WHERE tripId = trips.id AND paymentMethod = 'TELEBIRR'), 0.0), " +
                        "telebirrCount = COALESCE((SELECT COUNT(*) FROM transactions WHERE tripId = trips.id AND paymentMethod = 'TELEBIRR'), 0), " +
                        "cashAmountEtb = COALESCE((SELECT SUM(amountEtb) FROM transactions WHERE tripId = trips.id AND paymentMethod = 'CASH'), 0.0), " +
                        "cashCount = COALESCE((SELECT COUNT(*) FROM transactions WHERE tripId = trips.id AND paymentMethod = 'CASH'), 0)"
                )
            }
        }

        val MIGRATION_4_5 = object : Migration(4, 5) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE app_settings ADD COLUMN activatedAt INTEGER")
                db.execSQL("ALTER TABLE trips ADD COLUMN isProtected INTEGER NOT NULL DEFAULT 0")
                db.execSQL("ALTER TABLE trips ADD COLUMN securityEpochId TEXT")
                db.execSQL("ALTER TABLE trips ADD COLUMN sealedPayloadBase64 TEXT")
                db.execSQL("ALTER TABLE sealed_report_deltas ADD COLUMN tripId INTEGER")
                db.execSQL(
                    "CREATE TABLE IF NOT EXISTS `used_activation_tokens` (" +
                        "`tokenDigestSha256` TEXT NOT NULL, " +
                        "`tokenId` TEXT NOT NULL, " +
                        "`installationId` TEXT NOT NULL, " +
                        "`usedAt` INTEGER NOT NULL, " +
                        "PRIMARY KEY(`tokenDigestSha256`))"
                )
                db.execSQL(
                    "CREATE UNIQUE INDEX IF NOT EXISTS `index_used_activation_tokens_tokenId` " +
                        "ON `used_activation_tokens` (`tokenId`)"
                )
            }
        }

        val ALL_MIGRATIONS: Array<Migration> = arrayOf(
            MIGRATION_1_2,
            MIGRATION_2_3,
            MIGRATION_3_4,
            MIGRATION_4_5,
        )

        fun create(context: Context): TateDatabase {
            return Room.databaseBuilder(
                context.applicationContext,
                TateDatabase::class.java,
                DATABASE_NAME,
            )
                .addMigrations(*ALL_MIGRATIONS)
                .build()
        }

        fun createInMemory(context: Context): TateDatabase {
            return Room.inMemoryDatabaseBuilder(
                context.applicationContext,
                TateDatabase::class.java,
            )
                .allowMainThreadQueries()
                .build()
        }
    }
}
