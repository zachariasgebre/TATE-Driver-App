package com.example

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import com.example.data.local.TateDatabase
import com.example.data.repository.TateRepository
import com.example.domain.model.AppLanguage
import com.example.domain.security.KeystoreManager
import com.example.domain.security.KeystoreWrappedPayload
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

private class FakeKeystoreManager : KeystoreManager {
    private val keys = mutableMapOf<String, ByteArray>()

    override fun wrapWithKeystore(alias: String, data: ByteArray): KeystoreWrappedPayload {
        keys[alias] = data.copyOf()
        return KeystoreWrappedPayload(ciphertext = data.copyOf(), iv = ByteArray(12) { 1 })
    }

    override fun unwrapWithKeystore(alias: String, payload: KeystoreWrappedPayload): ByteArray? {
        return keys[alias]?.copyOf()
    }

    override fun deleteKey(alias: String) {
        keys.remove(alias)
    }
}

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class TateRepositoryRobolectricTest {

    private lateinit var db: TateDatabase
    private lateinit var repository: TateRepository

    @Before
    fun setup() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        db = TateDatabase.createInMemory(context)
        repository = TateRepository(db, FakeKeystoreManager())
    }

    @After
    fun teardown() {
        db.close()
    }

    @Test
    fun `defaults to Amharic and 100 ETB threshold`() = runTest {
        repository.ensureInitialized()
        val settings = repository.observeSettings().first()
        assertEquals(AppLanguage.AMHARIC, settings.language)
        assertEquals(100.0, settings.telebirrThresholdEtb, 0.001)
    }

    @Test
    fun `threshold change applies to new transactions only and cash has no threshold`() = runTest {
        val ts = 1797365600000L
        // Default threshold < 100: 80 ETB Telebirr qualifies
        val first = repository.ingestTelebirrNotification(
            "com.ethiopian.telebirr",
            "Telebirr",
            "You have received ETB 80.00 from Rider. Txn ID: TB000001",
            ts,
        )
        assertNotNull(first)

        // Lower threshold to 50 ETB
        repository.updateTelebirrThreshold(50.0)

        // Existing 80 ETB remains intact
        val existingTxs = repository.observeRecentTransactions().first()
        assertEquals(1, existingTxs.size)

        // New 80 ETB Telebirr is rejected under new threshold
        val rejected = repository.ingestTelebirrNotification(
            "com.ethiopian.telebirr",
            "Telebirr",
            "You have received ETB 80.00 from Rider. Txn ID: TB000002",
            ts + 1000L,
        )
        assertNull(rejected)

        // Cash has no threshold (500 ETB allowed)
        val cash = repository.addManualCashTransaction(500.0, "Charter", ts + 2000L)
        assertEquals(500.0, cash.amountEtb, 0.001)
    }

    @Test
    fun `telebirr records cannot be modified or deleted while manual cash can`() = runTest {
        val ts = 1797365600000L
        val telebirr = repository.ingestTelebirrNotification(
            "com.ethiopian.telebirr",
            "Telebirr",
            "You have received ETB 30.00 from User. Txn ID: TBIMMUT01",
            ts,
        )!!
        val cash = repository.addManualCashTransaction(20.0, "Cash", ts + 1000L)

        var editFailed = false
        try {
            repository.updateManualCashTransaction(telebirr.id, 99.0, "Hack")
        } catch (_: IllegalStateException) {
            editFailed = true
        }
        assertTrue(editFailed)

        var deleteFailed = false
        try {
            repository.deleteManualCashTransaction(telebirr.id)
        } catch (_: IllegalStateException) {
            deleteFailed = true
        }
        assertTrue(deleteFailed)

        // Manual cash edit & delete work and update reports
        repository.updateManualCashTransaction(cash.id, 35.0, "Updated")
        var report = repository.observeDailyReports().first().first()
        assertEquals(65.0, report.totalAmountEtb, 0.001)
        assertEquals(2, report.totalPassengers)

        repository.deleteManualCashTransaction(cash.id)
        report = repository.observeDailyReports().first().first()
        assertEquals(30.0, report.totalAmountEtb, 0.001)
        assertEquals(1, report.totalPassengers)
    }

    @Test
    fun `retains latest 50 details per day while preserving aggregates and deduplicating pruned Telebirr IDs`() = runTest {
        val baseTs = 1797365600000L
        // Insert 1 Telebirr + 64 Cash = 65 transactions in one day
        val tb = repository.ingestTelebirrNotification(
            "com.ethiopian.telebirr",
            "Telebirr",
            "You have received ETB 25.00 from First. Txn ID: TBOLDEST1",
            baseTs,
        )
        assertNotNull(tb)

        for (i in 1..64) {
            repository.addManualCashTransaction(10.0, "P$i", baseTs + i * 1000L)
        }

        // Only latest 50 detailed rows kept
        val details = repository.observeRecentTransactions().first()
        assertEquals(50, details.size)

        // Full aggregate (25 + 64*10 = 665 ETB, 65 passengers) preserved!
        val report = repository.observeDailyReports().first().first()
        assertEquals(665.0, report.totalAmountEtb, 0.001)
        assertEquals(65, report.totalPassengers)

        // Even though TBOLDEST1 was pruned from details, reposting it MUST NOT count twice!
        val duplicate = repository.ingestTelebirrNotification(
            "com.ethiopian.telebirr",
            "Telebirr",
            "You have received ETB 25.00 from First. Txn ID: TBOLDEST1",
            baseTs + 90_000L,
        )
        assertNull(duplicate)
        val reportAfterDup = repository.observeDailyReports().first().first()
        assertEquals(665.0, reportAfterDup.totalAmountEtb, 0.001)
        assertEquals(65, reportAfterDup.totalPassengers)
    }

    @Test
    fun `report protection locks reports, supports PIN and recovery code, and security reset destroys old protected reports`() = runTest {
        val ts = 1797365600000L
        repository.addManualCashTransaction(50.0, "Initial", ts)

        val recoveryCode = repository.enableReportProtection(pin = "2468", biometricEnabled = true)
        assertTrue(recoveryCode.startsWith("TATE-"))

        // Add another transaction while locked
        repository.lockReports()
        assertFalse(repository.observeSecurityState().first().isUnlocked)
        assertTrue(repository.observeDailyReports().first().isEmpty())

        repository.addManualCashTransaction(30.0, "WhileLocked", ts + 1000L)

        // Wrong PIN fails
        assertFalse(repository.unlockWithPin("0000"))

        // Correct PIN unlocks and folds pending delta (50 + 30 = 80 ETB)
        assertTrue(repository.unlockWithPin("2468"))
        val unlockedReport = repository.observeDailyReports().first().first()
        assertEquals(80.0, unlockedReport.totalAmountEtb, 0.001)
        assertEquals(2, unlockedReport.totalPassengers)

        // Lock and unlock with recovery code
        repository.lockReports()
        assertTrue(repository.unlockWithRecoveryCode(recoveryCode))
        assertTrue(repository.observeSecurityState().first().isUnlocked)

        // Reset lost security -> previously protected reports permanently inaccessible
        repository.lockReports()
        repository.resetLostSecurity()
        assertFalse(repository.observeSecurityState().first().isProtectionEnabled)
        assertTrue(repository.observeDailyReports().first().isEmpty())
    }
}
