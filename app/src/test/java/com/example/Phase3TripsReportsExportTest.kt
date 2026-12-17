package com.example

import android.content.Context
import android.content.Intent
import androidx.core.content.IntentCompat
import androidx.room.Room
import androidx.sqlite.db.SupportSQLiteDatabase
import androidx.sqlite.db.SupportSQLiteOpenHelper
import androidx.sqlite.db.framework.FrameworkSQLiteOpenHelperFactory
import androidx.test.core.app.ApplicationProvider
import com.example.data.local.TateDatabase
import com.example.data.repository.TateRepository
import com.example.domain.calendar.EthiopicCalendarConverter
import com.example.domain.model.AppLanguage
import com.example.domain.model.CalendarSystem
import com.example.domain.model.DriverProfile
import com.example.domain.model.ExportFormat
import com.example.domain.model.ReportCategory
import com.example.domain.reports.ReportCalculator
import com.example.domain.security.KeystoreManager
import com.example.domain.security.KeystoreWrappedPayload
import com.example.platform.export.ReportExportManager
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.File
import java.util.Calendar
import java.util.zip.ZipInputStream
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

private class Phase3TestKeystore : KeystoreManager {
    private val map = mutableMapOf<String, ByteArray>()
    override fun wrapWithKeystore(alias: String, data: ByteArray): KeystoreWrappedPayload {
        map[alias] = data.copyOf()
        return KeystoreWrappedPayload(data.copyOf(), ByteArray(12))
    }
    override fun unwrapWithKeystore(alias: String, payload: KeystoreWrappedPayload) = map[alias]?.copyOf()
    override fun deleteKey(alias: String) {
        map.remove(alias)
    }
}

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class Phase3TripsReportsExportTest {

    private lateinit var context: Context
    private lateinit var db: TateDatabase
    private lateinit var repository: TateRepository

    @Before
    fun setup() {
        context = ApplicationProvider.getApplicationContext()
        db = TateDatabase.createInMemory(context)
        repository = TateRepository(db, Phase3TestKeystore())
    }

    @After
    fun teardown() {
        db.close()
    }

    private fun ethiopiaMillis(year: Int, month: Int, day: Int, hour: Int, minute: Int): Long {
        return Calendar.getInstance(EthiopicCalendarConverter.ETHIOPIA_TIME_ZONE).apply {
            set(Calendar.YEAR, year)
            set(Calendar.MONTH, month - 1)
            set(Calendar.DAY_OF_MONTH, day)
            set(Calendar.HOUR_OF_DAY, hour)
            set(Calendar.MINUTE, minute)
            set(Calendar.SECOND, 0)
            set(Calendar.MILLISECOND, 0)
        }.timeInMillis
    }

    @Test
    fun `manual calculation verification across Daily, Weekly, Monthly, Yearly, Trip reports and Ethiopian vs Gregorian calendars`() = runTest {
        // Day A: 2026-09-10 = Pagume 5, 2018 EC (Thu) -> Cash 40 ETB (1 pax)
        val tsSep10 = ethiopiaMillis(2026, 9, 10, 10, 0)
        // Day B: 2026-09-11 = Meskerem 1, 2019 EC (Fri, same week & same Gregorian month/year, DIFFERENT Ethiopian month/year!) -> Telebirr 60 ETB (1 pax)
        val tsSep11 = ethiopiaMillis(2026, 9, 11, 11, 0)
        // Day C: 2026-12-14 (Mon) -> Cash 50 + Telebirr 30 = 80 ETB (2 pax)
        val tsDec14 = ethiopiaMillis(2026, 12, 14, 9, 30)
        // Day D: 2026-12-15 (Tue, same week as Dec 14) -> Trip 1: Cash 20; Trip 2: Telebirr 70 + Cash 30 = 100 -> Day D total = 120 ETB (3 pax)
        val tsDec15a = ethiopiaMillis(2026, 12, 15, 8, 15)
        val tsDec15b = ethiopiaMillis(2026, 12, 15, 14, 0)

        repository.startNewTrip("Pagume Route", tsSep10)
        repository.addManualCashTransaction(40.0, timestamp = tsSep10, passengerName = "Pax1")

        repository.startNewTrip("Enkutatash Route", tsSep11)
        repository.addManualTelebirrTransaction(60.0, transactionId = "TBSEP11", timestamp = tsSep11, passengerName = "Pax2")

        repository.startNewTrip("Bole - Piassa", tsDec14)
        repository.addManualCashTransaction(50.0, timestamp = tsDec14, passengerName = "Pax3")
        repository.addManualTelebirrTransaction(30.0, transactionId = "TBDEC14", timestamp = tsDec14, passengerName = "Pax4")

        repository.startNewTrip("Megenagna", tsDec15a)
        repository.addManualCashTransaction(20.0, timestamp = tsDec15a, passengerName = "Pax5")

        repository.startNewTrip("Saris", tsDec15b)
        repository.addManualTelebirrTransaction(70.0, transactionId = "TBDEC15", timestamp = tsDec15b, passengerName = "Pax6")
        repository.addManualCashTransaction(30.0, timestamp = tsDec15b, passengerName = "Pax7")

        val dailyReports = repository.observeDailyReports().first()
        val trips = repository.observeTrips().first()

        // 1. Daily totals check:
        // Telebirr = 60 + 30 + 70 = 160 ETB (3 tx)
        // Cash = 40 + 50 + 20 + 30 = 140 ETB (4 tx)
        // Combined = 300 ETB, 7 passengers, 7 transactions, avg = 300/7
        val dailyAnalytics = ReportCalculator.calculate(
            category = ReportCategory.DAILY,
            dailyReports = dailyReports,
            trips = trips,
            calendarSystem = CalendarSystem.ETHIOPIAN,
            language = AppLanguage.ENGLISH,
        )
        assertEquals(160.0, dailyAnalytics.telebirrAmountEtb, 0.001)
        assertEquals(3, dailyAnalytics.telebirrCount)
        assertEquals(140.0, dailyAnalytics.cashAmountEtb, 0.001)
        assertEquals(4, dailyAnalytics.cashCount)
        assertEquals(300.0, dailyAnalytics.totalIncomeEtb, 0.001)
        assertEquals(7, dailyAnalytics.passengerCount)
        assertEquals(300.0 / 7.0, dailyAnalytics.averagePerPassengerEtb, 0.001)
        assertEquals(5, dailyAnalytics.tripCount)
        assertEquals("2026-12-15", dailyAnalytics.highestIncomeDay?.dayKey)
        assertEquals("2026-09-10", dailyAnalytics.lowestIncomeDay?.dayKey)

        // 2. Weekly comparison: Sep 10 & 11 share week 1 (100 ETB, 2 pax); Dec 14 & 15 share week 2 (200 ETB, 5 pax)
        val weeklyAnalytics = ReportCalculator.calculate(
            category = ReportCategory.WEEKLY,
            dailyReports = dailyReports,
            trips = trips,
            calendarSystem = CalendarSystem.GREGORIAN,
            language = AppLanguage.ENGLISH,
        )
        assertEquals(2, weeklyAnalytics.buckets.size)
        assertEquals(200.0, weeklyAnalytics.buckets[0].totalAmountEtb, 0.001) // newest week (Dec)
        assertEquals(5, weeklyAnalytics.buckets[0].passengerCount)
        assertEquals(100.0, weeklyAnalytics.buckets[1].totalAmountEtb, 0.001) // Sep week
        assertEquals(2, weeklyAnalytics.buckets[1].passengerCount)

        // 3. Monthly comparison: Ethiopian splits Sep 10 (Pagume 2018) & Sep 11 (Meskerem 2019), whereas Gregorian merges Sep 2026!
        val monthlyEth = ReportCalculator.calculate(
            category = ReportCategory.MONTHLY,
            dailyReports = dailyReports,
            trips = trips,
            calendarSystem = CalendarSystem.ETHIOPIAN,
            language = AppLanguage.ENGLISH,
        )
        assertEquals(3, monthlyEth.buckets.size) // Tahsas 2019, Meskerem 2019, Pagume 2018
        assertTrue(monthlyEth.buckets.any { it.title.contains("Pagume 2018") && it.totalAmountEtb == 40.0 })
        assertTrue(monthlyEth.buckets.any { it.title.contains("Meskerem 2019") && it.totalAmountEtb == 60.0 })

        val monthlyGreg = ReportCalculator.calculate(
            category = ReportCategory.MONTHLY,
            dailyReports = dailyReports,
            trips = trips,
            calendarSystem = CalendarSystem.GREGORIAN,
            language = AppLanguage.ENGLISH,
        )
        assertEquals(2, monthlyGreg.buckets.size) // Dec 2026 (200), Sep 2026 (100)
        assertEquals(200.0, monthlyGreg.buckets[0].totalAmountEtb, 0.001)
        assertEquals(100.0, monthlyGreg.buckets[1].totalAmountEtb, 0.001)

        // 4. Yearly comparison: Ethiopian = 2019 EC (260 ETB) + 2018 EC (40 ETB); Gregorian = 2026 (300 ETB)
        val yearlyEth = ReportCalculator.calculate(
            category = ReportCategory.YEARLY,
            dailyReports = dailyReports,
            trips = trips,
            calendarSystem = CalendarSystem.ETHIOPIAN,
            language = AppLanguage.ENGLISH,
        )
        assertEquals(2, yearlyEth.buckets.size)
        assertEquals(260.0, yearlyEth.buckets[0].totalAmountEtb, 0.001)
        assertEquals(40.0, yearlyEth.buckets[1].totalAmountEtb, 0.001)

        val yearlyGreg = ReportCalculator.calculate(
            category = ReportCategory.YEARLY,
            dailyReports = dailyReports,
            trips = trips,
            calendarSystem = CalendarSystem.GREGORIAN,
            language = AppLanguage.ENGLISH,
        )
        assertEquals(1, yearlyGreg.buckets.size)
        assertEquals(300.0, yearlyGreg.buckets[0].totalAmountEtb, 0.001)

        // 5. Trip report & date-range filter check + original timestamp preservation
        val tripFiltered = ReportCalculator.calculate(
            category = ReportCategory.TRIP,
            dailyReports = dailyReports,
            trips = trips,
            calendarSystem = CalendarSystem.ETHIOPIAN,
            language = AppLanguage.ENGLISH,
            startDayKey = "2026-12-14",
            endDayKey = "2026-12-15",
        )
        assertEquals(3, tripFiltered.buckets.size)
        assertEquals(200.0, tripFiltered.totalIncomeEtb, 0.001)
        assertEquals(5, tripFiltered.passengerCount)
        assertEquals(100.0, tripFiltered.buckets[0].totalAmountEtb, 0.001) // Saris trip

        // Original timestamp untouched when switching calendar in settings
        repository.updatePreferences(calendarSystem = CalendarSystem.GREGORIAN)
        val storedTxs = repository.observeRecentTransactions().first()
        assertTrue(storedTxs.any { it.timestamp == tsSep10 && it.dayKey == "2026-09-10" })
        assertTrue(storedTxs.any { it.timestamp == tsSep11 && it.dayKey == "2026-09-11" })
    }

    @Test
    fun `New Trip immediately closes active trip without losing transactions and supports quick reset`() = runTest {
        val ts = ethiopiaMillis(2026, 12, 15, 9, 0)
        val trip1 = repository.startNewTrip("Piassa - Bole", ts)
        repository.addManualCashTransaction(25.0, timestamp = ts + 1_000L)
        repository.addManualTelebirrTransaction(35.0, transactionId = "TBTRIP1", timestamp = ts + 2_000L)

        // Quick reset with empty label
        val trip2 = repository.startNewTrip("", ts + 10_000L)
        assertTrue(trip2.isActive)
        assertEquals("", trip2.label)
        assertEquals(2, trip2.tripNumber)

        repository.addManualCashTransaction(50.0, timestamp = ts + 11_000L)

        val allTrips = repository.observeTrips().first()
        val closedTrip1 = allTrips.first { it.id == trip1.id }
        assertFalse(closedTrip1.isActive)
        assertEquals(ts + 10_000L, closedTrip1.endedAt)
        assertEquals(60.0, closedTrip1.totalIncomeEtb, 0.001)
        assertEquals(2, closedTrip1.passengerCount)

        // Zero transactions lost
        val txs = repository.observeRecentTransactions().first()
        assertEquals(3, txs.size)
    }

    @Test
    fun `Africa Addis Ababa midnight auto-closes trips silently with catch-up on reopen and retains aggregates after 50-per-day prune`() = runTest {
        val lateNightDec14 = ethiopiaMillis(2026, 12, 14, 23, 45)
        val dec14Trip = repository.startNewTrip("Night Line", lateNightDec14)
        repository.addManualCashTransaction(30.0, timestamp = lateNightDec14 + 60_000L)

        // Simulated device turned off before midnight and opened next morning on Dec 15 EAT
        val morningDec15 = ethiopiaMillis(2026, 12, 15, 7, 15)
        val caughtUp = repository.runMidnightCatchUpIfNeeded(now = morningDec15)
        assertTrue(caughtUp)

        val closedTrip = repository.observeTrips().first().first { it.id == dec14Trip.id }
        assertFalse(closedTrip.isActive)
        assertEquals(EthiopicCalendarConverter.endOfDayInclusiveMillis("2026-12-14"), closedTrip.endedAt)

        // Second catch-up on same day does nothing
        assertFalse(repository.runMidnightCatchUpIfNeeded(now = morningDec15 + 60_000L))

        // Insert 60 transactions on Dec 15 -> latest 50 kept in details, trip & daily totals preserve all 60!
        val dec15Trip = repository.startNewTrip("Morning Line", morningDec15)
        for (i in 1..60) {
            repository.addManualCashTransaction(15.0, passengerName = "R$i", timestamp = morningDec15 + i * 1_000L)
        }
        val details = repository.observeRecentTransactions().first()
        assertEquals(50, details.count { it.dayKey == "2026-12-15" })

        val dec15Report = repository.observeDailyReports().first().first { it.dayKey == "2026-12-15" }
        assertEquals(900.0, dec15Report.cashAmountEtb, 0.001)
        assertEquals(60, dec15Report.totalPassengers)

        val updatedDec15Trip = repository.observeTrips().first().first { it.id == dec15Trip.id }
        assertEquals(900.0, updatedDec15Trip.totalIncomeEtb, 0.001)
        assertEquals(60, updatedDec15Trip.passengerCount)
    }

    @Test
    fun `exports valid PDF and Excel XLSX files and builds FileProvider share intent`() = runTest {
        val ts = ethiopiaMillis(2026, 12, 15, 10, 0)
        repository.startNewTrip("Bole Express", ts)
        repository.addManualTelebirrTransaction(45.0, passengerName = "Sara", transactionId = "TBEXP01", timestamp = ts + 1000L)
        repository.addManualCashTransaction(55.0, passengerName = "Dawit", timestamp = ts + 2000L)

        val analytics = ReportCalculator.calculate(
            category = ReportCategory.TRIP,
            dailyReports = repository.observeDailyReports().first(),
            trips = repository.observeTrips().first(),
            calendarSystem = CalendarSystem.ETHIOPIAN,
            language = AppLanguage.ENGLISH,
            startDayKey = "2026-12-15",
            endDayKey = "2026-12-15",
        )
        val driver = DriverProfile("Abebe Kebede", "3-A12345", "Minibus")

        // 1. Verify Excel (.xlsx) ZIP structure & computed content
        val xlsxBytes = ByteArrayOutputStream()
        ReportExportManager.exportToStream(
            format = ExportFormat.EXCEL,
            analytics = analytics,
            driverProfile = driver,
            calendarSystem = CalendarSystem.ETHIOPIAN,
            language = AppLanguage.ENGLISH,
            outputStream = xlsxBytes,
            nowMillis = ts,
        )
        val entries = mutableMapOf<String, String>()
        ZipInputStream(ByteArrayInputStream(xlsxBytes.toByteArray())).use { zip ->
            var entry = zip.nextEntry
            while (entry != null) {
                entries[entry.name] = zip.readBytes().toString(Charsets.UTF_8)
                zip.closeEntry()
                entry = zip.nextEntry
            }
        }
        assertTrue(entries.containsKey("[Content_Types].xml"))
        assertTrue(entries.containsKey("xl/workbook.xml"))
        assertTrue(entries.containsKey("xl/worksheets/sheet1.xml"))
        assertTrue(entries.containsKey("xl/worksheets/sheet2.xml"))
        val sheet1 = entries["xl/worksheets/sheet1.xml"]!!
        val sheet2 = entries["xl/worksheets/sheet2.xml"]!!
        assertTrue(sheet1.contains("Abebe Kebede"))
        assertTrue(sheet1.contains("100.00"))
        assertTrue(sheet1.contains("45.00"))
        assertTrue(sheet1.contains("55.00"))
        assertTrue(sheet2.contains("Bole Express"))

        // 2. Verify PDF output starts with %PDF-
        val pdfFile = ReportExportManager.exportToCacheFile(
            context = context,
            format = ExportFormat.PDF,
            analytics = analytics,
            driverProfile = driver,
            calendarSystem = CalendarSystem.ETHIOPIAN,
            language = AppLanguage.ENGLISH,
            nowMillis = ts,
        )
        assertTrue(pdfFile.exists())
        val pdfBytes = pdfFile.readBytes()
        assertTrue(pdfBytes.size > 500)
        assertEquals("%PDF-", String(pdfBytes, 0, 5, Charsets.US_ASCII))

        // 3. Verify FileProvider share intent
        val shareChooser = ReportExportManager.buildShareIntent(context, pdfFile, ExportFormat.PDF, "Share")
        assertEquals(Intent.ACTION_CHOOSER, shareChooser.action)
        val innerIntent = IntentCompat.getParcelableExtra(shareChooser, Intent.EXTRA_INTENT, Intent::class.java)
        assertNotNull(innerIntent)
        assertEquals(Intent.ACTION_SEND, innerIntent!!.action)
        assertEquals("application/pdf", innerIntent.type)
        assertTrue((innerIntent.flags and Intent.FLAG_GRANT_READ_URI_PERMISSION) != 0)
        pdfFile.delete()
    }

    @Test
    fun `migration 3 to 4 backfills trip income and passenger counts from existing transactions`() = runTest {
        val dbName = "tate_mig34_${System.nanoTime()}.db"
        val dbFile = context.getDatabasePath(dbName)
        dbFile.parentFile?.mkdirs()
        dbFile.delete()

        val config = SupportSQLiteOpenHelper.Configuration.builder(context)
            .name(dbName)
            .callback(object : SupportSQLiteOpenHelper.Callback(3) {
                override fun onCreate(db: SupportSQLiteDatabase) {
                    db.execSQL("CREATE TABLE IF NOT EXISTS `driver_profile` (`id` INTEGER NOT NULL, `driverName` TEXT NOT NULL, `vehiclePlate` TEXT NOT NULL, `vehicleModel` TEXT NOT NULL, `createdAt` INTEGER NOT NULL, PRIMARY KEY(`id`))")
                    db.execSQL("CREATE TABLE IF NOT EXISTS `app_settings` (`id` INTEGER NOT NULL, `languageCode` TEXT NOT NULL, `calendarSystem` TEXT NOT NULL, `themeMode` TEXT NOT NULL, `telebirrThresholdEtb` REAL NOT NULL, `installationId` TEXT NOT NULL, `isActivated` INTEGER NOT NULL, `activationToken` TEXT, `hasCompletedOnboarding` INTEGER NOT NULL, `alertSoundEnabled` INTEGER NOT NULL, `alertVibrationEnabled` INTEGER NOT NULL, `muteAllAlerts` INTEGER NOT NULL, PRIMARY KEY(`id`))")
                    db.execSQL("CREATE TABLE IF NOT EXISTS `trips` (`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, `tripNumber` INTEGER NOT NULL, `label` TEXT NOT NULL, `startedAt` INTEGER NOT NULL, `endedAt` INTEGER, `dayKey` TEXT NOT NULL, `isActive` INTEGER NOT NULL)")
                    db.execSQL("CREATE INDEX IF NOT EXISTS `index_trips_dayKey_startedAt` ON `trips` (`dayKey`, `startedAt`)")
                    db.execSQL("CREATE TABLE IF NOT EXISTS `transactions` (`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, `tripId` INTEGER NOT NULL, `tripNumber` INTEGER NOT NULL, `amountEtb` REAL NOT NULL, `paymentMethod` TEXT NOT NULL, `source` TEXT NOT NULL, `telebirrTxId` TEXT, `passengerName` TEXT NOT NULL, `passengerPhone` TEXT NOT NULL, `note` TEXT NOT NULL, `timestamp` INTEGER NOT NULL, `dayKey` TEXT NOT NULL, `isImmutable` INTEGER NOT NULL)")
                    db.execSQL("CREATE UNIQUE INDEX IF NOT EXISTS `index_transactions_telebirrTxId` ON `transactions` (`telebirrTxId`)")
                    db.execSQL("CREATE INDEX IF NOT EXISTS `index_transactions_dayKey_timestamp` ON `transactions` (`dayKey`, `timestamp`)")
                    db.execSQL("CREATE INDEX IF NOT EXISTS `index_transactions_tripId` ON `transactions` (`tripId`)")
                    db.execSQL("CREATE TABLE IF NOT EXISTS `seen_telebirr_ids` (`txId` TEXT NOT NULL, `firstSeenAt` INTEGER NOT NULL, `amountEtb` REAL NOT NULL, PRIMARY KEY(`txId`))")
                    db.execSQL("CREATE TABLE IF NOT EXISTS `daily_aggregates` (`dayKey` TEXT NOT NULL, `telebirrAmountEtb` REAL NOT NULL, `telebirrCount` INTEGER NOT NULL, `cashAmountEtb` REAL NOT NULL, `cashCount` INTEGER NOT NULL, `tripCount` INTEGER NOT NULL, `prunedCount` INTEGER NOT NULL, `isProtected` INTEGER NOT NULL, `securityEpochId` TEXT, `sealedPayloadBase64` TEXT, `updatedAt` INTEGER NOT NULL, PRIMARY KEY(`dayKey`))")
                    db.execSQL("CREATE TABLE IF NOT EXISTS `sealed_report_deltas` (`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, `dayKey` TEXT NOT NULL, `securityEpochId` TEXT NOT NULL, `sealedPayloadBase64` TEXT NOT NULL, `createdAt` INTEGER NOT NULL)")
                    db.execSQL("CREATE INDEX IF NOT EXISTS `index_sealed_report_deltas_securityEpochId_dayKey` ON `sealed_report_deltas` (`securityEpochId`, `dayKey`)")
                    db.execSQL("CREATE TABLE IF NOT EXISTS `security_config` (`id` INTEGER NOT NULL, `isEnabled` INTEGER NOT NULL, `biometricEnabled` INTEGER NOT NULL, `securityEpochId` TEXT, `pinSaltBase64` TEXT, `wrappedKeyByPinBase64` TEXT, `recoverySaltBase64` TEXT, `wrappedKeyByRecoveryBase64` TEXT, `rsaPublicKeyBase64` TEXT, `wrappedRsaPrivateKeyBase64` TEXT, `keystoreWrappedKeyBase64` TEXT, `keystoreIvBase64` TEXT, PRIMARY KEY(`id`))")

                    db.execSQL("INSERT INTO driver_profile VALUES (1, 'Abebe', '3-A10001', 'Minibus', 1000)")
                    db.execSQL("INSERT INTO app_settings VALUES (1, 'en', 'ETHIOPIAN', 'SYSTEM', 100.0, 'TATE-V3', 0, NULL, 1, 1, 1, 0)")
                    db.execSQL("INSERT INTO trips VALUES (1, 1, 'Legacy Route', 1000, NULL, '2026-12-15', 1)")
                    db.execSQL("INSERT INTO transactions VALUES (1, 1, 1, 30.0, 'TELEBIRR', 'AUTO_TELEBIRR', 'TBV3', 'Wossila', '2519****', '', 1100, '2026-12-15', 1)")
                    db.execSQL("INSERT INTO transactions VALUES (2, 1, 1, 45.0, 'CASH', 'MANUAL_CASH', NULL, 'Dawit', '0911', '', 1200, '2026-12-15', 0)")
                }

                override fun onUpgrade(db: SupportSQLiteDatabase, oldVersion: Int, newVersion: Int) {}
            })
            .build()
        val helper = FrameworkSQLiteOpenHelperFactory().create(config)
        helper.writableDatabase.close()
        helper.close()

        val migratedDb = Room.databaseBuilder(context, TateDatabase::class.java, dbName)
            .addMigrations(*TateDatabase.ALL_MIGRATIONS)
            .allowMainThreadQueries()
            .build()
        val repo = TateRepository(migratedDb, Phase3TestKeystore())
        val trips = repo.observeTrips().first()
        assertEquals(1, trips.size)
        val trip = trips.first()
        assertEquals("Legacy Route", trip.label)
        assertEquals(30.0, trip.telebirrAmountEtb, 0.001)
        assertEquals(1, trip.telebirrCount)
        assertEquals(45.0, trip.cashAmountEtb, 0.001)
        assertEquals(1, trip.cashCount)
        assertEquals(75.0, trip.totalIncomeEtb, 0.001)
        assertEquals(2, trip.passengerCount)

        migratedDb.close()
        File(dbFile.absolutePath).delete()
    }
}
