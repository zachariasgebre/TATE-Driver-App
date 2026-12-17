package com.example

import android.content.Context
import androidx.room.Room
import androidx.sqlite.db.SupportSQLiteDatabase
import androidx.sqlite.db.SupportSQLiteOpenHelper
import androidx.sqlite.db.framework.FrameworkSQLiteOpenHelperFactory
import androidx.test.core.app.ApplicationProvider
import com.example.data.local.TateDatabase
import com.example.data.repository.DuplicateTransactionIdException
import com.example.data.repository.TateRepository
import com.example.data.repository.ThresholdExceededException
import com.example.domain.calendar.EthiopicCalendarConverter
import com.example.domain.model.AppSettings
import com.example.domain.model.PaymentFilterMode
import com.example.domain.model.PaymentMethod
import com.example.domain.model.TransactionFilterEngine
import com.example.domain.model.TransactionQueryFilter
import com.example.domain.model.TransactionSource
import com.example.domain.security.KeystoreManager
import com.example.domain.security.KeystoreWrappedPayload
import com.example.domain.telebirr.TelebirrNotificationParser
import com.example.platform.PaymentAlertPlayer
import com.example.platform.TelebirrSmsReceiver
import java.io.File
import java.util.Calendar
import java.util.TimeZone
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

private class Phase2TestKeystore : KeystoreManager {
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

private class RecordingAlertPlayer : PaymentAlertPlayer {
    val triggeredSettings = mutableListOf<AppSettings>()
    override fun triggerQualifyingPaymentAlert(settings: AppSettings) {
        triggeredSettings.add(settings)
    }
}

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class Phase2PaymentManagementTest {

    private lateinit var context: Context
    private lateinit var db: TateDatabase
    private lateinit var repository: TateRepository

    @Before
    fun setup() {
        context = ApplicationProvider.getApplicationContext()
        db = TateDatabase.createInMemory(context)
        repository = TateRepository(db, Phase2TestKeystore())
    }

    @After
    fun teardown() {
        db.close()
    }

    @Test
    fun `parses supplied English Telebirr 127 SMS extracting payer, masked phone, amount, timestamp, txId, and ignores greeting and balance`() {
        val sms = """
            Dear Zacharias
            You have received ETB 20.00 from Wossila Mukedis(2519****4249) on 11/12/2026 16:03:31. Your transaction number is DLB8FDJ4C0. Your current E-Money Account balance is ETB 599.74.
            Thank you for using telebirr
            Ethio telecom
        """.trimIndent()

        val tz = TimeZone.getTimeZone("Africa/Addis_Ababa")
        val parsed = TelebirrNotificationParser.parseSmsIfQualifies(
            sender = "127",
            body = sms,
            thresholdEtb = 100.0,
            timeZone = tz,
        )

        assertNotNull(parsed)
        assertEquals("Wossila Mukedis", parsed!!.senderName)
        assertEquals("2519****4249", parsed.senderPhone)
        assertEquals(20.0, parsed.amountEtb, 0.001)
        assertEquals("DLB8FDJ4C0", parsed.transactionId)

        val cal = Calendar.getInstance(tz).apply { timeInMillis = parsed.originalTimestampMillis!! }
        assertEquals(2026, cal.get(Calendar.YEAR))
        assertEquals(12, cal.get(Calendar.MONTH) + 1)
        assertEquals(11, cal.get(Calendar.DAY_OF_MONTH))
        assertEquals(16, cal.get(Calendar.HOUR_OF_DAY))
        assertEquals(3, cal.get(Calendar.MINUTE))
        assertEquals(31, cal.get(Calendar.SECOND))
    }

    @Test
    fun `parses supplied Amharic Telebirr 127 SMS extracting payer, masked phone, amount, timestamp, txId, and ignores greeting and balance`() {
        val sms = """
            ውድ Zacharias
            ከ Yared Amare(2519****0389) 10.00 ብር በ 15/12/2026 22:17:45 ተቀብለዋል፡፡ የሂሳብ እንቅስቃሴ ቁጥርዎ DLF0MDX5OS ነዉ፡፡ አሁን ያለዎት ቀሪ ሂሳብ 2,536.74 ብር ነዉ፡፡
            በቴሌብር ስለተገለገሉ እናመሰግናለን
            ኢትዮ ቴሌኮም
        """.trimIndent()

        val tz = TimeZone.getTimeZone("Africa/Addis_Ababa")
        val parsed = TelebirrNotificationParser.parseSmsIfQualifies(
            sender = "127",
            body = sms,
            thresholdEtb = 100.0,
            timeZone = tz,
        )

        assertNotNull(parsed)
        assertEquals("Yared Amare", parsed!!.senderName)
        assertEquals("2519****0389", parsed.senderPhone)
        assertEquals(10.0, parsed.amountEtb, 0.001)
        assertEquals("DLF0MDX5OS", parsed.transactionId)

        val cal = Calendar.getInstance(tz).apply { timeInMillis = parsed.originalTimestampMillis!! }
        assertEquals(2026, cal.get(Calendar.YEAR))
        assertEquals(12, cal.get(Calendar.MONTH) + 1)
        assertEquals(15, cal.get(Calendar.DAY_OF_MONTH))
        assertEquals(22, cal.get(Calendar.HOUR_OF_DAY))
        assertEquals(17, cal.get(Calendar.MINUTE))
        assertEquals(45, cal.get(Calendar.SECOND))
    }

    @Test
    fun `handles spacing and wording variations and rejects non-127, outgoing, failed, balance-only, and unrelated SMS`() {
        // Variation: Amharic name, extra spaces, "ነው", comma amount
        val amharicVar = "ውድ ሹፌር   ከ ሳራ አለሙ (0911****44)  99.50 ብር በ 15/12/2026 08:05:00 ተቀብለዋል። የግብይት ቁጥር TX99887766 ነው። አሁን ያለዎት ቀሪ ሂሳብ 1,200.00 ብር ነው። በቴሌብር ስለተገለገሉ እናመሰግናለን"
        val parsedVar = TelebirrNotificationParser.parseSmsIfQualifies("127", amharicVar, 100.0)
        assertNotNull(parsedVar)
        assertEquals("ሳራ አለሙ", parsedVar!!.senderName)
        assertEquals("0911****44", parsedVar.senderPhone)
        assertEquals(99.50, parsedVar.amountEtb, 0.001)

        // Non-127 sender must be rejected even with valid Telebirr wording
        assertNull(
            TelebirrNotificationParser.parseSmsIfQualifies(
                sender = "+251911223344",
                body = "Dear Zacharias You have received ETB 20.00 from Fraud(2519****1111) on 11/12/2026 16:03:31. Your transaction number is FAKE123456. Thank you for using telebirr",
                thresholdEtb = 100.0,
            )
        )

        // Outgoing transfer from 127 rejected
        assertNull(
            TelebirrNotificationParser.parseSmsIfQualifies(
                sender = "127",
                body = "Dear Zacharias You have transferred ETB 35.00 to Fuel(2519****1111) on 11/12/2026 16:03:31. Your transaction number is OUT123456. Thank you for using telebirr",
                thresholdEtb = 100.0,
            )
        )

        // Failed payment from 127 rejected
        assertNull(
            TelebirrNotificationParser.parseSmsIfQualifies(
                sender = "127",
                body = "Dear Zacharias Your payment of ETB 25.00 from Wossila failed. Transaction number is FAIL12345. Thank you for using telebirr",
                thresholdEtb = 100.0,
            )
        )

        // Balance-only wording with "received" keyword but no payment amount must NOT mistake balance for income
        assertNull(
            TelebirrNotificationParser.parseSmsIfQualifies(
                sender = "127",
                body = "You have received an update from telebirr. Your transaction number is BAL12345. Your current E-Money Account balance is ETB 50.00.",
                thresholdEtb = 100.0,
            )
        )

        // Unrelated promo SMS from 127 rejected
        assertNull(
            TelebirrNotificationParser.parseSmsIfQualifies(
                sender = "127",
                body = "Ethio telecom: Enjoy new telebirr holiday bonus! Dial *127# now.",
                thresholdEtb = 100.0,
            )
        )
    }

    @Test
    fun `SMS receiver deduplicates transaction IDs and triggers alerts only for newly qualifying payments`() = runTest {
        val alertPlayer = RecordingAlertPlayer()
        val qualifyingSms = "Dear Zacharias\nYou have received ETB 20.00 from Wossila Mukedis(2519****4249) on 11/12/2026 16:03:31. Your transaction number is DLB8FDJ4C0. Your current E-Money Account balance is ETB 599.74.\nThank you for using telebirr"
        val exact100Sms = "Dear Zacharias\nYou have received ETB 100.00 from High Fare(2519****0000) on 11/12/2026 16:05:00. Your transaction number is EXACT10000. Your current E-Money Account balance is ETB 699.74.\nThank you for using telebirr"
        val outgoingSms = "Dear Zacharias\nYou have sent ETB 15.00 to Store. Your transaction number is SENT12345. Thank you for using telebirr"

        val messages = listOf(
            TelebirrSmsReceiver.IncomingSmsMessage("127", qualifyingSms, 1797080000000L),
            // Duplicate of DLB8FDJ4C0 -> must be skipped, NO alert
            TelebirrSmsReceiver.IncomingSmsMessage("127", qualifyingSms, 1797080005000L),
            // Exactly 100 ETB -> excluded under default 100 ETB threshold, NO alert
            TelebirrSmsReceiver.IncomingSmsMessage("127", exact100Sms, 1797080010000L),
            // Outgoing -> excluded, NO alert
            TelebirrSmsReceiver.IncomingSmsMessage("127", outgoingSms, 1797080015000L),
        )

        val count = TelebirrSmsReceiver.handleSmsMessages(messages, repository, alertPlayer)
        assertEquals(1, count)
        assertEquals(1, alertPlayer.triggeredSettings.size)

        val stored = repository.observeRecentTransactions().first()
        assertEquals(1, stored.size)
        assertEquals("DLB8FDJ4C0", stored.first().telebirrTxId)
        assertEquals("Wossila Mukedis", stored.first().passengerName)
        assertEquals("2519****4249", stored.first().passengerPhone)
        assertEquals(TransactionSource.AUTO_TELEBIRR, stored.first().source)
        assertTrue(stored.first().isImmutable)
    }

    @Test
    fun `manual Telebirr enforces threshold and optional unique TxID while Quick Cash has no threshold and counts in totals`() = runTest {
        val ts = 1797365600000L

        // Exact 100 ETB manual Telebirr is rejected under default 100 ETB threshold
        var thresholdRejected = false
        try {
            repository.addManualTelebirrTransaction(
                amountEtb = 100.0,
                passengerName = "Dawit",
                passengerPhone = "0911223344",
                transactionId = "MAN10000",
                timestamp = ts,
            )
        } catch (_: ThresholdExceededException) {
            thresholdRejected = true
        }
        assertTrue(thresholdRejected)

        // Valid manual Telebirr without TxID and with TxID both succeed
        val man1 = repository.addManualTelebirrTransaction(
            amountEtb = 45.0,
            passengerName = "Selam",
            passengerPhone = "0911001122",
            transactionId = null,
            timestamp = ts,
        )
        val man2 = repository.addManualTelebirrTransaction(
            amountEtb = 30.0,
            passengerName = "Biniyam",
            passengerPhone = "0911334455",
            transactionId = "MAN12345",
            timestamp = ts + 1000L,
        )
        assertEquals(TransactionSource.MANUAL_TELEBIRR, man1.source)
        assertFalse(man1.isImmutable)

        // Duplicate manual TxID is rejected
        var dupRejected = false
        try {
            repository.addManualTelebirrTransaction(
                amountEtb = 25.0,
                passengerName = "Other",
                transactionId = "man12345",
                timestamp = ts + 2000L,
            )
        } catch (_: DuplicateTransactionIdException) {
            dupRejected = true
        }
        assertTrue(dupRejected)

        // Quick Cash has no upper threshold (500 ETB succeeds)
        val cash = repository.addManualCashTransaction(
            amountEtb = 500.0,
            passengerName = "Contract",
            timestamp = ts + 3000L,
        )
        assertEquals(TransactionSource.MANUAL_CASH, cash.source)

        // Edit manual Telebirr and delete one
        repository.updateManualTransaction(
            transactionId = man1.id,
            newAmountEtb = 55.0,
            newNote = "Adjusted",
            passengerName = "Selamawit",
        )
        repository.deleteManualTransaction(man2.id)

        val report = repository.observeDailyReports().first().first()
        assertEquals(55.0, report.telebirrAmountEtb, 0.001)
        assertEquals(1, report.telebirrCount)
        assertEquals(500.0, report.cashAmountEtb, 0.001)
        assertEquals(1, report.cashCount)
        assertEquals(555.0, report.totalAmountEtb, 0.001)
        assertEquals(2, report.totalPassengers)
    }

    @Test
    fun `search and filters match name, phone, TxID, date, payment method, and date range`() = runTest {
        val day1Ts = 1797005011000L // 2026-12-11
        val day2Ts = 1797365600000L // 2026-12-15
        val smsTx = repository.ingestTelebirrSms(
            sender = "127",
            body = "Dear Zacharias\nYou have received ETB 20.00 from Wossila Mukedis(2519****4249) on 11/12/2026 16:03:31. Your transaction number is DLB8FDJ4C0. Thank you for using telebirr",
            receivedAtMillis = day1Ts,
        )!!
        val day1Key = smsTx.dayKey
        val day2Key = EthiopicCalendarConverter.dayKeyFromTimestamp(day2Ts)
        repository.addManualCashTransaction(
            amountEtb = 25.0,
            passengerName = "Hanna",
            passengerPhone = "0922334455",
            timestamp = day2Ts,
        )

        val all = repository.observeRecentTransactions().first()
        assertEquals(2, all.size)

        // Filter by Telebirr / Cash
        assertEquals(
            1,
            TransactionFilterEngine.filter(
                all,
                TransactionQueryFilter(paymentFilterMode = PaymentFilterMode.TELEBIRR),
            ).size,
        )
        assertEquals(
            1,
            TransactionFilterEngine.filter(
                all,
                TransactionQueryFilter(paymentFilterMode = PaymentFilterMode.CASH),
            ).size,
        )

        // Search by name, phone, TxID, date
        assertEquals(1, TransactionFilterEngine.filter(all, TransactionQueryFilter(query = "wossila")).size)
        assertEquals(1, TransactionFilterEngine.filter(all, TransactionQueryFilter(query = "4249")).size)
        assertEquals(1, TransactionFilterEngine.filter(all, TransactionQueryFilter(query = "dlb8fdj4c0")).size)
        assertEquals(1, TransactionFilterEngine.filter(all, TransactionQueryFilter(query = day2Key)).size)

        // Date range filter
        val onlyDay1 = TransactionFilterEngine.filter(
            all,
            TransactionQueryFilter(startDayKey = day1Key, endDayKey = day1Key),
        )
        assertEquals(1, onlyDay1.size)
        assertEquals("DLB8FDJ4C0", onlyDay1.first().telebirrTxId)
    }

    @Test
    fun `migration 2 to 3 preserves existing data and alert preferences persist across restart`() = runTest {
        val dbName = "tate_mig23_${System.nanoTime()}.db"
        val dbFile = context.getDatabasePath(dbName)
        dbFile.parentFile?.mkdirs()
        dbFile.delete()

        val config = SupportSQLiteOpenHelper.Configuration.builder(context)
            .name(dbName)
            .callback(object : SupportSQLiteOpenHelper.Callback(2) {
                override fun onCreate(db: SupportSQLiteDatabase) {
                    db.execSQL("CREATE TABLE IF NOT EXISTS `driver_profile` (`id` INTEGER NOT NULL, `driverName` TEXT NOT NULL, `vehiclePlate` TEXT NOT NULL, `vehicleModel` TEXT NOT NULL, `createdAt` INTEGER NOT NULL, PRIMARY KEY(`id`))")
                    db.execSQL("CREATE TABLE IF NOT EXISTS `app_settings` (`id` INTEGER NOT NULL, `languageCode` TEXT NOT NULL, `calendarSystem` TEXT NOT NULL, `themeMode` TEXT NOT NULL, `telebirrThresholdEtb` REAL NOT NULL, `installationId` TEXT NOT NULL, `isActivated` INTEGER NOT NULL, `activationToken` TEXT, `hasCompletedOnboarding` INTEGER NOT NULL, PRIMARY KEY(`id`))")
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
                    db.execSQL("INSERT INTO app_settings VALUES (1, 'en', 'GREGORIAN', 'DARK', 75.0, 'TATE-V2', 0, NULL, 1)")
                }

                override fun onUpgrade(db: SupportSQLiteDatabase, oldVersion: Int, newVersion: Int) {}
            })
            .build()
        val helper = FrameworkSQLiteOpenHelperFactory().create(config)
        helper.writableDatabase.close()
        helper.close()

        val db1 = Room.databaseBuilder(context, TateDatabase::class.java, dbName)
            .addMigrations(*TateDatabase.ALL_MIGRATIONS)
            .allowMainThreadQueries()
            .build()
        val repo1 = TateRepository(db1, Phase2TestKeystore())
        val initialSettings = repo1.observeSettings().first()
        assertTrue(initialSettings.alertSoundEnabled)
        assertTrue(initialSettings.alertVibrationEnabled)
        assertFalse(initialSettings.muteAllAlerts)
        assertEquals(75.0, initialSettings.telebirrThresholdEtb, 0.001)

        repo1.updateAlertPreferences(alertSoundEnabled = false, alertVibrationEnabled = true, muteAllAlerts = true)
        db1.close()

        // Reopen database to verify restart persistence
        val db2 = Room.databaseBuilder(context, TateDatabase::class.java, dbName)
            .addMigrations(*TateDatabase.ALL_MIGRATIONS)
            .allowMainThreadQueries()
            .build()
        val repo2 = TateRepository(db2, Phase2TestKeystore())
        val restartedSettings = repo2.observeSettings().first()
        assertFalse(restartedSettings.alertSoundEnabled)
        assertTrue(restartedSettings.alertVibrationEnabled)
        assertTrue(restartedSettings.muteAllAlerts)

        db2.close()
        File(dbFile.absolutePath).delete()
    }
}
