package com.example

import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import androidx.work.Configuration
import androidx.work.WorkInfo
import androidx.work.WorkManager
import com.example.data.local.TateDatabase
import com.example.data.repository.TateRepository
import com.example.domain.model.AppLanguage
import com.example.domain.model.AppSettings
import com.example.domain.model.CalendarSystem
import com.example.domain.model.PaymentMethod
import com.example.domain.model.ReportCategory
import com.example.domain.reports.ReportCalculator
import com.example.domain.security.KeystoreManager
import com.example.domain.security.KeystoreWrappedPayload
import com.example.domain.security.ProtectedInstallationIdentityStore
import com.example.platform.BootCompletedReceiver
import com.example.platform.DailyRetentionWorker
import com.example.platform.PaymentAlertPlayer
import com.example.platform.TelebirrSmsReceiver
import java.io.File
import java.time.ZoneId
import java.time.ZonedDateTime
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

private class Phase5TestKeystore : KeystoreManager {
    private val map = mutableMapOf<String, ByteArray>()
    override fun wrapWithKeystore(alias: String, data: ByteArray): KeystoreWrappedPayload {
        map[alias] = data.copyOf()
        return KeystoreWrappedPayload(data.copyOf(), ByteArray(12) { 5 })
    }
    override fun unwrapWithKeystore(alias: String, payload: KeystoreWrappedPayload) = map[alias]?.copyOf()
    override fun deleteKey(alias: String) {
        map.remove(alias)
    }
}

private class SpyPaymentAlertPlayer : PaymentAlertPlayer {
    val triggeredSettings = mutableListOf<AppSettings>()
    override fun triggerQualifyingPaymentAlert(settings: AppSettings) {
        if (!settings.muteAllAlerts) {
            triggeredSettings.add(settings)
        }
    }
}

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class Phase5BackgroundAndReliabilityTest {

    @Test
    fun `manifest declares strictly necessary offline permissions and excludes internet or storage`() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        @Suppress("DEPRECATION")
        val packageInfo = context.packageManager.getPackageInfo(
            context.packageName,
            PackageManager.GET_PERMISSIONS,
        )
        val perms = packageInfo.requestedPermissions?.toSet().orEmpty()

        assertTrue(perms.contains("android.permission.RECEIVE_SMS"))
        assertTrue(perms.contains("android.permission.USE_BIOMETRIC"))
        assertTrue(perms.contains("android.permission.VIBRATE"))
        assertTrue(perms.contains("android.permission.RECEIVE_BOOT_COMPLETED"))

        assertFalse("App must stay offline without INTERNET permission", perms.contains("android.permission.INTERNET"))
        assertFalse("Least privilege: READ_SMS not required", perms.contains("android.permission.READ_SMS"))
        assertFalse("Play policy: broad storage permission prohibited", perms.contains("android.permission.READ_EXTERNAL_STORAGE"))
        assertFalse("Play policy: broad media permission prohibited", perms.contains("android.permission.READ_MEDIA_IMAGES"))
    }

    @Test
    fun `SMS detection works open, background, across app restart, and blocks duplicate delivery`() = runTest {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val dbFile = File(context.cacheDir, "tate_p5_bg_${System.nanoTime()}.db")
        val prefsName = "tate_p5_prefs_${System.nanoTime()}"
        dbFile.delete()

        val keystore = Phase5TestKeystore()
        val spyAlerts = SpyPaymentAlertPlayer()
        val addisZone = ZoneId.of("Africa/Addis_Ababa")
        val day1Time = ZonedDateTime.of(2026, 12, 15, 14, 0, 0, 0, addisZone).toInstant().toEpochMilli()

        // 1. App open / active session -> SMS 127 ingested + sound/vibration alert triggered
        val db1 = Room.databaseBuilder(context, TateDatabase::class.java, dbFile.absolutePath)
            .addMigrations(*TateDatabase.ALL_MIGRATIONS)
            .allowMainThreadQueries()
            .build()
        val repo1 = TateRepository(
            db = db1,
            keystoreManager = keystore,
            identityStore = ProtectedInstallationIdentityStore(context, keystore, prefsName),
        )
        repo1.ensureInitialized()
        repo1.saveDriverProfile("Abebe", "3-A10001", "Minibus")
        repo1.startNewTrip("Piassa - Bole", day1Time)

        val smsEnglish = """
            Dear Zacharias
            You have received ETB 25.00 from Wossila Mukedis(2519****4249) on 15/12/2026 14:05:00. Your transaction number is DLB500001. Your current E-Money Account balance is ETB 599.74.
            Thank you for using telebirr
            Ethio telecom
        """.trimIndent()

        val countOpen = TelebirrSmsReceiver.handleSmsMessages(
            messages = listOf(TelebirrSmsReceiver.IncomingSmsMessage("127", smsEnglish, day1Time + 300_000L)),
            repository = repo1,
            alertPlayer = spyAlerts,
        )
        assertEquals(1, countOpen)
        assertEquals(1, spyAlerts.triggeredSettings.size)

        // Duplicate SMS delivery + Notification listener replay with same Txn ID -> ignored!
        val countDupSms = TelebirrSmsReceiver.handleSmsMessages(
            messages = listOf(TelebirrSmsReceiver.IncomingSmsMessage("127", smsEnglish, day1Time + 301_000L)),
            repository = repo1,
            alertPlayer = spyAlerts,
        )
        assertEquals(0, countDupSms)
        assertNull(repo1.ingestTelebirrNotification("et.com.ethiopian.telebirr", "telebirr", smsEnglish, day1Time + 302_000L))
        assertEquals(1, spyAlerts.triggeredSettings.size)

        // Mute alerts disables sound & vibration triggers on subsequent valid payments
        repo1.updateAlertPreferences(muteAllAlerts = true)
        val smsAmharic = """
            ውድ Zacharias
            ከ Yared Amare(2519****0389) 15.00 ብር በ 15/12/2026 14:10:00 ተቀብለዋል፡፡ የሂሳብ እንቅስቃሴ ቁጥርዎ DLF500002 ነዉ፡፡ አሁን ያለዎት ቀሪ ሂሳብ 614.74 ብር ነዉ፡፡
            በቴሌብር ስለተገለገሉ እናመሰግናለን
            ኢትዮ ቴሌኮም
        """.trimIndent()
        val countMuted = TelebirrSmsReceiver.handleSmsMessages(
            messages = listOf(TelebirrSmsReceiver.IncomingSmsMessage("127", smsAmharic, day1Time + 600_000L)),
            repository = repo1,
            alertPlayer = spyAlerts,
        )
        assertEquals(1, countMuted)
        assertEquals(1, spyAlerts.triggeredSettings.size)
        db1.close()

        // 2. App restart: fresh Room DB & Repository on same persisted storage -> background SMS + threshold + trip assignment intact
        val db2 = Room.databaseBuilder(context, TateDatabase::class.java, dbFile.absolutePath)
            .addMigrations(*TateDatabase.ALL_MIGRATIONS)
            .allowMainThreadQueries()
            .build()
        val repo2 = TateRepository(
            db = db2,
            keystoreManager = keystore,
            identityStore = ProtectedInstallationIdentityStore(context, keystore, prefsName),
        )
        repo2.ensureInitialized()
        repo2.updateAlertPreferences(alertSoundEnabled = true, alertVibrationEnabled = false, muteAllAlerts = false)

        // Incomplete / malformed / outgoing / non-127 SMS must be safely ignored
        val ignoredCount = TelebirrSmsReceiver.handleSmsMessages(
            messages = listOf(
                TelebirrSmsReceiver.IncomingSmsMessage("999", smsEnglish, day1Time + 700_000L),
                TelebirrSmsReceiver.IncomingSmsMessage("127", "You have transferred ETB 30.00 to Dawit. Txn: DLT111.", day1Time + 710_000L),
                TelebirrSmsReceiver.IncomingSmsMessage("127", "Telebirr balance is ETB 614.74 only.", day1Time + 720_000L),
                TelebirrSmsReceiver.IncomingSmsMessage("127", "", day1Time + 730_000L),
            ),
            repository = repo2,
            alertPlayer = spyAlerts,
        )
        assertEquals(0, ignoredCount)

        // Re-delivering Txn DLF500002 after restart must still be deduplicated
        val dupAfterRestart = TelebirrSmsReceiver.handleSmsMessages(
            messages = listOf(TelebirrSmsReceiver.IncomingSmsMessage("127", smsAmharic, day1Time + 740_000L)),
            repository = repo2,
            alertPlayer = spyAlerts,
        )
        assertEquals(0, dupAfterRestart)

        val txs = repo2.observeRecentTransactions().first()
        assertEquals(2, txs.size)
        assertEquals(40.0, txs.sumOf { it.amountEtb }, 0.001)
        assertTrue(txs.all { it.tripNumber == 1 })

        db2.close()
        dbFile.delete()
        context.getSharedPreferences(prefsName, Context.MODE_PRIVATE).edit().clear().commit()
    }

    @Test
    fun `device reboot closes expired Addis Ababa trip, preserves data, and schedules WorkManager daily tasks`() = runTest {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val db = TateDatabase.createInMemory(context)
        val repository = TateRepository(db, Phase5TestKeystore())
        val addisZone = ZoneId.of("Africa/Addis_Ababa")

        val day1Evening = ZonedDateTime.of(2026, 12, 15, 23, 45, 0, 0, addisZone).toInstant().toEpochMilli()
        val day2MorningAfterReboot = ZonedDateTime.of(2026, 12, 16, 6, 15, 0, 0, addisZone).toInstant().toEpochMilli()

        repository.ensureInitialized()
        repository.startNewTrip("Bole - Megenagna", day1Evening)
        repository.addManualCashTransaction(40.0, passengerName = "Rider1", timestamp = day1Evening + 60_000L)
        repository.addManualTelebirrTransaction(35.0, passengerName = "Rider2", transactionId = "TBREBOOT1", timestamp = day1Evening + 120_000L)

        // Verify WorkManager schedules cleanly
        runCatching {
            WorkManager.initialize(context, Configuration.Builder().build())
        }
        var scheduledInvoked = false
        BootCompletedReceiver.handleBootOrUpdate(
            context = context,
            repository = repository,
            scheduleWork = {
                DailyRetentionWorker.schedule(context, day2MorningAfterReboot)
                scheduledInvoked = true
            },
            nowMillis = day2MorningAfterReboot,
        )
        assertTrue(scheduledInvoked)

        // Verify yesterday's active trip was closed on reboot catch-up & daily report generated without data loss
        val trips = repository.observeTrips().first()
        assertEquals(1, trips.size)
        assertFalse(trips.first().isActive)
        assertNotNull(trips.first().endedAt)
        assertEquals(75.0, trips.first().totalIncomeEtb, 0.001)

        val dailyReports = repository.observeDailyReports().first()
        assertEquals(1, dailyReports.size)
        assertEquals(75.0, dailyReports.first().totalAmountEtb, 0.001)
        assertEquals(2, dailyReports.first().transactionCount)

        // Threshold change applies ONLY to new transactions while preserving existing historical records
        repository.updateTelebirrThreshold(30.0)
        repository.startNewTrip("Morning Trip", day2MorningAfterReboot)
        val overThreshold = repository.ingestTelebirrSms(
            sender = "127",
            body = "You have received ETB 30.00 from Hana(2519****1111) on 16/12/2026 06:20:00. Your transaction number is TBBOUNDARY30. balance ETB 100.00",
            receivedAtMillis = day2MorningAfterReboot + 300_000L,
        )
        assertNull("Telebirr == threshold (30.0) must be rejected", overThreshold)

        val underThreshold = repository.ingestTelebirrSms(
            sender = "127",
            body = "You have received ETB 29.50 from Hana(2519****1111) on 16/12/2026 06:21:00. Your transaction number is TBUNDER30. balance ETB 129.50",
            receivedAtMillis = day2MorningAfterReboot + 360_000L,
        )
        assertNotNull(underThreshold)
        assertEquals(1, underThreshold?.tripNumber)

        val analytics = ReportCalculator.calculate(
            category = ReportCategory.DAILY,
            dailyReports = repository.observeDailyReports().first(),
            trips = repository.observeTrips().first(),
            calendarSystem = CalendarSystem.ETHIOPIAN,
            language = AppLanguage.ENGLISH,
        )
        assertEquals(104.5, analytics.totalIncomeEtb, 0.001)

        val workInfos = WorkManager.getInstance(context)
            .getWorkInfosForUniqueWork("tate_daily_retention_sweep")
            .get()
        assertTrue(workInfos.any { it.state == WorkInfo.State.ENQUEUED || it.state == WorkInfo.State.RUNNING })

        db.close()
    }
}
