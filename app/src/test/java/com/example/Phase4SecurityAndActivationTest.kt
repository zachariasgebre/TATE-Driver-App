package com.example

import android.content.Context
import androidx.room.Room
import androidx.sqlite.db.SupportSQLiteDatabase
import androidx.sqlite.db.SupportSQLiteOpenHelper
import androidx.sqlite.db.framework.FrameworkSQLiteOpenHelperFactory
import androidx.test.core.app.ApplicationProvider
import com.example.data.local.TateDatabase
import com.example.data.repository.TateRepository
import com.example.domain.model.AppLanguage
import com.example.domain.model.CalendarSystem
import com.example.domain.model.ReportCategory
import com.example.domain.reports.ReportCalculator
import com.example.domain.security.ActivationFailureReason
import com.example.domain.security.ActivationVerificationResult
import com.example.domain.security.ActivationVerifier
import com.example.domain.security.KeystoreManager
import com.example.domain.security.KeystoreWrappedPayload
import com.example.domain.security.ProtectedInstallationIdentityStore
import java.io.File
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

private class Phase4TestKeystore : KeystoreManager {
    private val map = mutableMapOf<String, ByteArray>()
    override fun wrapWithKeystore(alias: String, data: ByteArray): KeystoreWrappedPayload {
        map[alias] = data.copyOf()
        return KeystoreWrappedPayload(data.copyOf(), ByteArray(12) { 7 })
    }
    override fun unwrapWithKeystore(alias: String, payload: KeystoreWrappedPayload) = map[alias]?.copyOf()
    override fun deleteKey(alias: String) {
        map.remove(alias)
    }
}

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class Phase4SecurityAndActivationTest {

    @Test
    fun `UUID v4 installation identity persists across restarts and regenerates on cleared data`() = runTest {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val dbFile = File(context.cacheDir, "tate_p4_id_${System.nanoTime()}.db")
        val prefsName = "tate_p4_prefs_${System.nanoTime()}"
        dbFile.delete()

        val keystore = Phase4TestKeystore()
        val identityStore1 = ProtectedInstallationIdentityStore(context, keystore, prefsName)
        val db1 = Room.databaseBuilder(context, TateDatabase::class.java, dbFile.absolutePath)
            .addMigrations(*TateDatabase.ALL_MIGRATIONS)
            .allowMainThreadQueries()
            .build()
        val signerPair = TestActivationSigner.generateKeyPair()
        val repo1 = TateRepository(db1, keystore, identityStore1, signerPair.public)
        repo1.ensureInitialized()
        val id1 = repo1.observeSettings().first().installationId
        assertTrue("Installation ID must be valid UUID v4: $id1", ActivationVerifier.isValidUuidV4(id1))

        val token = TestActivationSigner.signToken(signerPair, id1)
        assertTrue(repo1.verifyActivation(token) is ActivationVerificationResult.Valid)
        db1.close()

        // Normal restart: same protected storage + same database -> exact same UUID v4 & activated offline!
        val identityStore2 = ProtectedInstallationIdentityStore(context, keystore, prefsName)
        val db2 = Room.databaseBuilder(context, TateDatabase::class.java, dbFile.absolutePath)
            .addMigrations(*TateDatabase.ALL_MIGRATIONS)
            .allowMainThreadQueries()
            .build()
        val repo2 = TateRepository(db2, keystore, identityStore2, signerPair.public)
        repo2.ensureInitialized()
        val settings2 = repo2.observeSettings().first()
        assertEquals(id1, settings2.installationId)
        assertTrue(settings2.isActivated)
        db2.close()

        // Simulate cleared application data / fresh installation:
        context.getSharedPreferences(prefsName, Context.MODE_PRIVATE).edit().clear().commit()
        keystore.deleteKey("tate_installation_identity_key")
        dbFile.delete()

        val identityStore3 = ProtectedInstallationIdentityStore(context, keystore, prefsName)
        val db3 = Room.databaseBuilder(context, TateDatabase::class.java, dbFile.absolutePath)
            .addMigrations(*TateDatabase.ALL_MIGRATIONS)
            .allowMainThreadQueries()
            .build()
        val repo3 = TateRepository(db3, keystore, identityStore3, signerPair.public)
        repo3.ensureInitialized()
        val settings3 = repo3.observeSettings().first()
        assertTrue(ActivationVerifier.isValidUuidV4(settings3.installationId))
        assertNotEquals(id1, settings3.installationId)
        assertFalse(settings3.isActivated)

        // Old token issued for previous installation CANNOT activate fresh installation!
        val oldTokenResult = repo3.verifyActivation(token)
        assertEquals(
            ActivationVerificationResult.Invalid(ActivationFailureReason.INSTALLATION_MISMATCH),
            oldTokenResult,
        )

        db3.close()
        dbFile.delete()
        context.getSharedPreferences(prefsName, Context.MODE_PRIVATE).edit().clear().commit()
    }

    @Test
    fun `activation rejects invalid signatures, altered tokens, wrong installation IDs, expired tokens, and repeated token use`() = runTest {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val dbA = TateDatabase.createInMemory(context)
        val dbB = TateDatabase.createInMemory(context)
        val signerPair = TestActivationSigner.generateKeyPair()
        val attackerPair = TestActivationSigner.generateKeyPair()

        val repoA = TateRepository(dbA, Phase4TestKeystore(), activationPublicKey = signerPair.public)
        val repoB = TateRepository(dbB, Phase4TestKeystore(), activationPublicKey = signerPair.public)
        repoA.ensureInitialized()
        repoB.ensureInitialized()

        val idA = repoA.observeSettings().first().installationId
        val idB = repoB.observeSettings().first().installationId
        assertNotEquals(idA, idB)

        val nowMs = 1_797_365_600_000L
        val nowSec = nowMs / 1000L

        val wrongKeyTokenId = "11111111-1111-4111-8111-111111111111"
        val validTokenIdA = "22222222-2222-4222-8222-222222222222"
        val expiredTokenId = "33333333-3333-4333-8333-333333333333"
        val secondTokenIdA = "44444444-4444-4444-8444-444444444444"

        // 1. Invalid signature (signed by wrong private key)
        val wrongKeyToken = TestActivationSigner.signToken(attackerPair, idA, nowSec - 60, nowSec + 3600, wrongKeyTokenId)
        assertEquals(
            ActivationVerificationResult.Invalid(ActivationFailureReason.INVALID_SIGNATURE),
            repoA.verifyActivation(wrongKeyToken, nowMillis = nowMs),
        )

        // 2. Altered token (tamper signature middle char and tamper payload char)
        val validTokenA = TestActivationSigner.signToken(signerPair, idA, nowSec - 60, nowSec + 3600, validTokenIdA)
        val parts = validTokenA.split(".")
        val sigChars = parts[2].toCharArray()
        val sigMid = sigChars.size / 2
        sigChars[sigMid] = if (sigChars[sigMid] == 'A') 'B' else 'A'
        val tamperedSigToken = "${parts[0]}.${parts[1]}.${String(sigChars)}"
        assertEquals(
            ActivationVerificationResult.Invalid(ActivationFailureReason.INVALID_SIGNATURE),
            repoA.verifyActivation(tamperedSigToken, nowMillis = nowMs),
        )
        val payloadChars = parts[1].toCharArray()
        val payMid = payloadChars.size / 2
        payloadChars[payMid] = if (payloadChars[payMid] == 'A') 'B' else 'A'
        val tamperedPayloadToken = "${parts[0]}.${String(payloadChars)}.${parts[2]}"
        val tamperedPayloadResult = repoA.verifyActivation(tamperedPayloadToken, nowMillis = nowMs)
        assertEquals(
            ActivationVerificationResult.Invalid(ActivationFailureReason.INVALID_SIGNATURE),
            tamperedPayloadResult,
        )

        // 3. Expired token
        val expiredToken = TestActivationSigner.signToken(signerPair, idA, nowSec - 7200, nowSec - 1, expiredTokenId)
        assertEquals(
            ActivationVerificationResult.Invalid(ActivationFailureReason.EXPIRED),
            repoA.verifyActivation(expiredToken, nowMillis = nowMs),
        )

        // 4. Token for installation A cannot activate installation B
        assertEquals(
            ActivationVerificationResult.Invalid(ActivationFailureReason.INSTALLATION_MISMATCH),
            repoB.verifyActivation(validTokenA, nowMillis = nowMs),
        )

        // 5. Valid token activates installation A
        assertTrue(repoA.verifyActivation(validTokenA, nowMillis = nowMs) is ActivationVerificationResult.Valid)
        assertTrue(repoA.observeSettings().first().isActivated)

        // 6. Reusing the same token or activating a second time on installation A is rejected
        val secondTokenA = TestActivationSigner.signToken(signerPair, idA, nowSec - 60, nowSec + 7200, secondTokenIdA)
        assertEquals(
            ActivationVerificationResult.Invalid(ActivationFailureReason.ALREADY_ACTIVATED),
            repoA.verifyActivation(validTokenA, nowMillis = nowMs),
        )
        assertEquals(
            ActivationVerificationResult.Invalid(ActivationFailureReason.ALREADY_ACTIVATED),
            repoA.verifyActivation(secondTokenA, nowMillis = nowMs),
        )

        // 7. Replaying consumed tokenId even if isActivated were false is blocked by used_activation_tokens
        val replayResult = dbA.usedActivationTokenDao().existsByDigestOrTokenId("nonexistent", validTokenIdA)
        assertTrue(replayResult)
        val settingsBeforeReplay = dbA.settingsDao().getSettings()!!
        dbA.settingsDao().upsertSettings(settingsBeforeReplay.copy(isActivated = false))
        assertEquals(
            ActivationVerificationResult.Invalid(ActivationFailureReason.TOKEN_ALREADY_USED),
            repoA.verifyActivation(validTokenA, nowMillis = nowMs),
        )

        dbA.close()
        dbB.close()
    }

    @Test
    fun `change PIN, regenerate recovery code, PIN recovery with new PIN, and irreversible security reset across all report categories`() = runTest {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val db = TateDatabase.createInMemory(context)
        val repository = TateRepository(db, Phase4TestKeystore())
        val ts = 1_797_365_600_000L

        repository.ensureInitialized()
        repository.startNewTrip("Piassa - Bole", ts)
        repository.addManualTelebirrTransaction(45.0, passengerName = "Sara", transactionId = "TBP401", timestamp = ts + 1000L)
        repository.addManualCashTransaction(55.0, passengerName = "Dawit", timestamp = ts + 2000L)

        // Enable protection with PIN 1234
        val recovery1 = repository.enableReportProtection(pin = "1234", biometricEnabled = true)
        assertTrue(recovery1.startsWith("TATE-"))

        // Lock and add a new trip + payment while locked
        repository.lockReports()
        assertFalse(repository.observeSecurityState().first().isUnlocked)
        assertTrue(repository.observeDailyReports().first().isEmpty())
        assertTrue(repository.observeTrips().first().none { it.isFinancialAccessible })

        repository.startNewTrip("Bole - Megenagna", ts + 5000L)
        repository.addManualCashTransaction(40.0, passengerName = "Rider3", timestamp = ts + 6000L)

        // Change PIN requires current PIN; wrong current PIN fails
        assertFalse(repository.changeReportPin("9999", "5678"))
        assertTrue(repository.changeReportPin("1234", "5678"))

        // Old PIN no longer works; new PIN unlocks and folds pending trip & daily deltas (100 + 40 = 140 ETB)
        repository.lockReports()
        assertFalse(repository.unlockWithPin("1234"))
        assertTrue(repository.unlockWithPin("5678"))

        val dailyAfterChange = repository.observeDailyReports().first()
        val tripsAfterChange = repository.observeTrips().first()
        val tripAnalytics = ReportCalculator.calculate(
            category = ReportCategory.TRIP,
            dailyReports = dailyAfterChange,
            trips = tripsAfterChange,
            calendarSystem = CalendarSystem.ETHIOPIAN,
            language = AppLanguage.ENGLISH,
        )
        assertEquals(140.0, tripAnalytics.totalIncomeEtb, 0.001)
        assertEquals(3, tripAnalytics.passengerCount)
        assertEquals(2, tripAnalytics.buckets.size)

        // Regenerate recovery code invalidates old recovery code
        assertNull(repository.regenerateRecoveryCode("0000"))
        val recovery2 = repository.regenerateRecoveryCode("5678")
        assertNotNull(recovery2)
        assertNotEquals(recovery1, recovery2)

        repository.lockReports()
        assertFalse(repository.recoverWithRecoveryCodeAndSetNewPin(recovery1, "7777"))
        assertTrue(repository.recoverWithRecoveryCodeAndSetNewPin(recovery2!!, "7777"))

        // Old PIN 5678 no longer unlocks; newly set PIN 7777 unlocks
        repository.lockReports()
        assertFalse(repository.unlockWithPin("5678"))
        assertTrue(repository.unlockWithPin("7777"))

        // Reset lost security permanently destroys access to previously protected reports (daily & trips!)
        repository.lockReports()
        repository.resetLostSecurity()
        assertFalse(repository.observeSecurityState().first().isProtectionEnabled)
        assertTrue(repository.observeDailyReports().first().isEmpty())

        // Even re-enabling protection later cannot restore previously protected trips or daily reports
        repository.enableReportProtection(pin = "8888", biometricEnabled = false)
        val dailyAfterReEnable = repository.observeDailyReports().first()
        val tripsAfterReEnable = repository.observeTrips().first()
        val tripAnalyticsAfterReset = ReportCalculator.calculate(
            category = ReportCategory.TRIP,
            dailyReports = dailyAfterReEnable,
            trips = tripsAfterReEnable,
            calendarSystem = CalendarSystem.ETHIOPIAN,
            language = AppLanguage.ENGLISH,
        )
        assertTrue(dailyAfterReEnable.isEmpty())
        assertEquals(0.0, tripAnalyticsAfterReset.totalIncomeEtb, 0.001)
        assertTrue(tripAnalyticsAfterReset.buckets.isEmpty())

        db.close()
    }

    @Test
    fun `migration 4 to 5 preserves existing settings and trips and creates used_activation_tokens`() = runTest {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val dbName = "tate_mig45_${System.nanoTime()}.db"
        val dbFile = context.getDatabasePath(dbName)
        dbFile.parentFile?.mkdirs()
        dbFile.delete()

        val config = SupportSQLiteOpenHelper.Configuration.builder(context)
            .name(dbName)
            .callback(object : SupportSQLiteOpenHelper.Callback(4) {
                override fun onCreate(db: SupportSQLiteDatabase) {
                    db.execSQL("CREATE TABLE IF NOT EXISTS `driver_profile` (`id` INTEGER NOT NULL, `driverName` TEXT NOT NULL, `vehiclePlate` TEXT NOT NULL, `vehicleModel` TEXT NOT NULL, `createdAt` INTEGER NOT NULL, PRIMARY KEY(`id`))")
                    db.execSQL("CREATE TABLE IF NOT EXISTS `app_settings` (`id` INTEGER NOT NULL, `languageCode` TEXT NOT NULL, `calendarSystem` TEXT NOT NULL, `themeMode` TEXT NOT NULL, `telebirrThresholdEtb` REAL NOT NULL, `installationId` TEXT NOT NULL, `isActivated` INTEGER NOT NULL, `activationToken` TEXT, `hasCompletedOnboarding` INTEGER NOT NULL, `alertSoundEnabled` INTEGER NOT NULL, `alertVibrationEnabled` INTEGER NOT NULL, `muteAllAlerts` INTEGER NOT NULL, `lastReportSweepDayKey` TEXT, PRIMARY KEY(`id`))")
                    db.execSQL("CREATE TABLE IF NOT EXISTS `trips` (`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, `tripNumber` INTEGER NOT NULL, `label` TEXT NOT NULL, `startedAt` INTEGER NOT NULL, `endedAt` INTEGER, `dayKey` TEXT NOT NULL, `isActive` INTEGER NOT NULL, `telebirrAmountEtb` REAL NOT NULL, `telebirrCount` INTEGER NOT NULL, `cashAmountEtb` REAL NOT NULL, `cashCount` INTEGER NOT NULL)")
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

                    db.execSQL("INSERT INTO driver_profile VALUES (1, 'Dawit', '3-A55555', 'Taxi', 1000)")
                    db.execSQL("INSERT INTO app_settings VALUES (1, 'en', 'ETHIOPIAN', 'SYSTEM', 100.0, '550e8400-e29b-41d4-a716-446655440000', 1, 'TATE1.abc.def', 1, 1, 1, 0, NULL)")
                    db.execSQL("INSERT INTO trips VALUES (1, 1, 'Bole', 1000, NULL, '2026-12-15', 1, 20.0, 1, 30.0, 1)")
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
        val repo = TateRepository(migratedDb, Phase4TestKeystore())
        val settings = repo.observeSettings().first()
        val trips = repo.observeTrips().first()

        assertEquals("550e8400-e29b-41d4-a716-446655440000", settings.installationId)
        assertTrue(settings.isActivated)
        assertEquals(1, trips.size)
        assertEquals(50.0, trips.first().totalIncomeEtb, 0.001)
        assertFalse(migratedDb.usedActivationTokenDao().existsByDigestOrTokenId("x", "y"))

        migratedDb.close()
        dbFile.delete()
    }
}
