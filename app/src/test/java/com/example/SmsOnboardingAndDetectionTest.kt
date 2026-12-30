package com.example

import android.content.Context
import android.content.pm.PackageManager
import android.os.Looper
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.test.core.app.ApplicationProvider
import com.example.data.local.TateDatabase
import com.example.data.repository.SmsIngestOutcome
import com.example.data.repository.TateRepository
import com.example.domain.model.AppLanguage
import com.example.domain.model.AppSettings
import com.example.domain.security.KeystoreManager
import com.example.domain.security.KeystoreWrappedPayload
import com.example.domain.telebirr.SmsParseRejectionReason
import com.example.domain.telebirr.TelebirrNotificationParser
import com.example.domain.telebirr.TelebirrParseResult
import com.example.platform.PaymentAlertPlayer
import com.example.platform.SmsDiagnosticLogger
import com.example.platform.SmsPermissionHelper
import com.example.platform.SmsPermissionStatus
import com.example.platform.TelebirrSmsReceiver
import com.example.ui.MainViewModel
import java.util.TimeZone
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows
import org.robolectric.annotation.Config

private class SmsTestKeystore : KeystoreManager {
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

private class RecordingSmsLogger : SmsDiagnosticLogger {
    val lines = mutableListOf<String>()
    override fun debug(stage: String, details: String) {
        lines.add("D:$stage:$details")
    }

    override fun info(stage: String, details: String) {
        lines.add("I:$stage:$details")
    }

    override fun warn(stage: String, details: String, error: Throwable?) {
        lines.add("W:$stage:$details")
    }
}

private class CountingAlertPlayer : PaymentAlertPlayer {
    var count = 0
    override fun triggerQualifyingPaymentAlert(settings: AppSettings) {
        if (!settings.muteAllAlerts) count++
    }
}

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class SmsOnboardingAndDetectionTest {

    @get:Rule
    val composeRule = createComposeRule()

    @Test
    fun `permission state resolver distinguishes not requested, retryable denial, permanent denial, and granted`() {
        assertEquals(
            SmsPermissionStatus.NOT_REQUESTED,
            SmsPermissionHelper.resolveStatus(
                hasPermission = false,
                hasRequestedBefore = false,
                shouldShowRationale = false,
            ),
        )
        assertEquals(
            SmsPermissionStatus.DENIED_CAN_RETRY,
            SmsPermissionHelper.resolveStatus(
                hasPermission = false,
                hasRequestedBefore = true,
                shouldShowRationale = true,
            ),
        )
        assertEquals(
            SmsPermissionStatus.PERMANENTLY_DENIED,
            SmsPermissionHelper.resolveStatus(
                hasPermission = false,
                hasRequestedBefore = true,
                shouldShowRationale = false,
            ),
        )
        assertEquals(
            SmsPermissionStatus.GRANTED,
            SmsPermissionHelper.resolveStatus(
                hasPermission = true,
                hasRequestedBefore = true,
                shouldShowRationale = false,
            ),
        )
    }

    @Test
    fun `permission persistence prevents repeated first-launch prompts after dismissal or denial`() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        SmsPermissionHelper.clearForTesting(context)

        assertTrue(SmsPermissionHelper.shouldAutoShowFirstLaunchPrompt(context))
        assertEquals(SmsPermissionStatus.NOT_REQUESTED, SmsPermissionHelper.getStatus(context))

        // First denial persists flags and prevents auto re-prompt
        val deniedStatus = SmsPermissionHelper.recordPermissionResult(context, granted = false)
        assertEquals(SmsPermissionStatus.PERMANENTLY_DENIED, deniedStatus)
        assertFalse(SmsPermissionHelper.shouldAutoShowFirstLaunchPrompt(context))
        assertTrue(SmsPermissionHelper.hasRequestedBefore(context))

        // Enabling in Settings clears stale denial flag
        SmsPermissionHelper.recordPermissionResult(context, granted = true)
        assertEquals(SmsPermissionStatus.GRANTED, SmsPermissionHelper.resolveStatus(true, true, false))
    }

    @Test
    fun `first launch Home screen shows SMS explanation dialog once and never re-shows after dismissal`() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        SmsPermissionHelper.clearForTesting(context)

        val db = TateDatabase.createInMemory(context)
        val signerPair = TestActivationSigner.generateKeyPair()
        val repository = TateRepository(
            db = db,
            keystoreManager = SmsTestKeystore(),
            activationPublicKey = signerPair.public,
        )
        runBlocking {
            repository.ensureInitialized()
            val installId = repository.observeSettings().first().installationId
            assertTrue(repository.verifyAndSaveActivation(TestActivationSigner.signToken(signerPair, installId), signerPair.public))
            repository.updatePreferences(language = AppLanguage.ENGLISH)
            repository.saveDriverProfile("Abebe Kebede", "3-A12345", "Minibus")
        }
        val viewModel = MainViewModel(repository)

        composeRule.setContent {
            val state = viewModel.uiState.collectAsStateWithLifecycle().value
            TateRoot(uiState = state, viewModel = viewModel)
        }

        // First launch shows explanation dialog BEFORE system permission dialog
        composeRule.waitUntil(timeoutMillis = 5_000) {
            Shadows.shadowOf(Looper.getMainLooper()).idle()
            composeRule.onAllNodesWithTag("sms_rationale_proceed_button").fetchSemanticsNodes().isNotEmpty()
        }
        composeRule.onNodeWithText("Why Telebirr SMS (127) Permission?").assertIsDisplayed()

        // Tap "Not Now" -> persisted so future launches do NOT re-show dialog automatically
        composeRule.onNodeWithTag("sms_rationale_cancel_button").performClick()
        composeRule.waitForIdle()
        assertFalse(SmsPermissionHelper.shouldAutoShowFirstLaunchPrompt(context))
        composeRule.onNodeWithTag("sms_rationale_proceed_button").assertDoesNotExist()

        // Simulating a prior permanent denial -> Home chip shows App Settings and opens denied dialog
        SmsPermissionHelper.recordPermissionResult(context, granted = false)
        composeRule.runOnIdle {
            composeRule.onNodeWithTag("home_sms_permission_action").assertIsDisplayed()
        }
        composeRule.onNodeWithTag("home_sms_permission_action").performClick()
        composeRule.waitUntil(timeoutMillis = 5_000) {
            composeRule.onAllNodesWithTag("sms_rationale_proceed_button").fetchSemanticsNodes().isNotEmpty()
        }
        composeRule.onNodeWithTag("sms_rationale_cancel_button").performClick()

        db.close()
    }

    @Test
    fun `sender 127 matching handles whitespace and plus prefix while rejecting non-127 senders`() {
        assertTrue(TelebirrNotificationParser.isTelebirrSender127("127"))
        assertTrue(TelebirrNotificationParser.isTelebirrSender127(" 127 "))
        assertTrue(TelebirrNotificationParser.isTelebirrSender127("+127"))
        assertTrue(TelebirrNotificationParser.isTelebirrSender127("\u00A0127\u200B"))

        assertFalse(TelebirrNotificationParser.isTelebirrSender127(null))
        assertFalse(TelebirrNotificationParser.isTelebirrSender127(""))
        assertFalse(TelebirrNotificationParser.isTelebirrSender127("+251911223344"))
        assertFalse(TelebirrNotificationParser.isTelebirrSender127("999"))
        assertFalse(TelebirrNotificationParser.isTelebirrSender127("+251127"))
        assertFalse(TelebirrNotificationParser.isTelebirrSender127("1270"))
    }

    @Test
    fun `multipart English and Amharic SMS assemble cleanly across sender formatting variations and earliest timestamp`() = runTest {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val db = TateDatabase.createInMemory(context)
        val repository = TateRepository(db, SmsTestKeystore())
        val alertPlayer = CountingAlertPlayer()
        val logger = RecordingSmsLogger()

        val englishParts = listOf(
            TelebirrSmsReceiver.SmsPduPart(
                sender = " 127 ",
                body = "Dear Zacharias\nYou have received ETB. 35.00 from Wossila Mukedis(2519****4249) ",
                timestampMillis = 1797080005000L,
            ),
            TelebirrSmsReceiver.SmsPduPart(
                sender = "+127",
                body = "on 11/12/2026 16:03:31. Your transaction number is DLMP112233. ",
                timestampMillis = 1797080002000L,
            ),
            TelebirrSmsReceiver.SmsPduPart(
                sender = "127",
                body = "Your current E-Money Account balance is ETB 599.74.\nThank you for using telebirr",
                timestampMillis = 1797080008000L,
            ),
        )

        val amharicParts = listOf(
            TelebirrSmsReceiver.SmsPduPart(
                sender = "127",
                body = "ውድ Zacharias\nከYared Amare(2519****0389) 25.50 ብር በ 15/12/2026 22:17:45 ተቀብለዋል፡፡ ",
                timestampMillis = 1797080100000L,
            ),
            TelebirrSmsReceiver.SmsPduPart(
                sender = " 127",
                body = "የግብይት ቁጥርዎ፡ DLMPA44556 ነዉ፡፡ አሁን ያለዎት ቀሪ ሂሳብዎ፡ 2,536.74 ብር ነዉ፡፡ በቴሌብር ስለተገለገሉ እናመሰግናለን",
                timestampMillis = 1797080103000L,
            ),
        )

        val assembledEn = TelebirrSmsReceiver.assembleMultipartParts(englishParts)
        assertEquals(1, assembledEn.size)
        assertEquals("127", assembledEn.first().sender)
        assertEquals(3, assembledEn.first().partCount)
        assertEquals(1797080002000L, assembledEn.first().receivedAtMillis)

        val assembledAm = TelebirrSmsReceiver.assembleMultipartParts(amharicParts)
        assertEquals(1, assembledAm.size)
        assertEquals(2, assembledAm.first().partCount)

        val ingested = TelebirrSmsReceiver.handleSmsMessages(
            messages = assembledEn + assembledAm,
            repository = repository,
            alertPlayer = alertPlayer,
            logger = logger,
        )
        assertEquals(2, ingested)
        assertEquals(2, alertPlayer.count)

        val txs = repository.observeRecentTransactions().first()
        assertEquals(2, txs.size)
        assertTrue(txs.any { it.telebirrTxId == "DLMP112233" && it.amountEtb == 35.0 && it.passengerName == "Wossila Mukedis" })
        assertTrue(txs.any { it.telebirrTxId == "DLMPA44556" && it.amountEtb == 25.5 && it.passengerName == "Yared Amare" })

        // Duplicate delivery of multipart English SMS must be ignored with zero extra alerts
        val dupCount = TelebirrSmsReceiver.handleSmsMessages(
            messages = assembledEn,
            repository = repository,
            alertPlayer = alertPlayer,
            logger = logger,
        )
        assertEquals(0, dupCount)
        assertEquals(2, alertPlayer.count)
        assertEquals(2, repository.observeRecentTransactions().first().size)

        // Verify safe diagnostic logs contain NO sensitive PII, body, amount, balance, or raw TxID
        val combinedLogs = logger.lines.joinToString("\n")
        assertTrue(combinedLogs.contains("outcome=SAVED"))
        assertTrue(combinedLogs.contains("outcome=DUPLICATE"))
        assertFalse(combinedLogs.contains("Wossila"))
        assertFalse(combinedLogs.contains("Yared"))
        assertFalse(combinedLogs.contains("4249"))
        assertFalse(combinedLogs.contains("0389"))
        assertFalse(combinedLogs.contains("DLMP112233"))
        assertFalse(combinedLogs.contains("DLMPA44556"))
        assertFalse(combinedLogs.contains("599.74"))
        assertFalse(combinedLogs.contains("2,536.74"))
        assertFalse(combinedLogs.contains("35.00"))
        assertFalse(combinedLogs.contains("25.50"))

        db.close()
    }

    @Test
    fun `parser reports exact rejection reasons and handles Br dot, Ethiopic colon, and otp word boundaries`() {
        val tz = TimeZone.getTimeZone("Africa/Addis_Ababa")

        // Valid Br. format + payer name containing substring "otp" ("Hotpot") must NOT be rejected
        val validBr = TelebirrNotificationParser.parseSmsWithResult(
            sender = "127",
            body = "You have received Br. 40.00 from Hotpot Cafe(2519****1234) on 15/12/2026 10:00:00. Transaction number is DLB778899. Your current balance is Br. 888.00. telebirr",
            thresholdEtb = 100.0,
            timeZone = tz,
        )
        assertTrue(validBr is TelebirrParseResult.Accepted)
        val parsed = (validBr as TelebirrParseResult.Accepted).payment
        assertEquals(40.0, parsed.amountEtb, 0.001)
        assertEquals("DLB778899", parsed.transactionId)

        // Exact rejection reasons
        assertEquals(
            SmsParseRejectionReason.NOT_SENDER_127,
            (TelebirrNotificationParser.parseSmsWithResult("999", "body", 100.0) as TelebirrParseResult.Rejected).reason,
        )
        assertEquals(
            SmsParseRejectionReason.EMPTY_BODY,
            (TelebirrNotificationParser.parseSmsWithResult("127", "   ", 100.0) as TelebirrParseResult.Rejected).reason,
        )
        assertEquals(
            SmsParseRejectionReason.MISSING_TELEBIRR_CONTEXT,
            (TelebirrNotificationParser.parseSmsWithResult("127", "Hello friend see you soon", 100.0) as TelebirrParseResult.Rejected).reason,
        )
        assertEquals(
            SmsParseRejectionReason.OUTGOING_OR_FAILURE,
            (TelebirrNotificationParser.parseSmsWithResult("127", "Your telebirr OTP is 482910. Do not share.", 100.0) as TelebirrParseResult.Rejected).reason,
        )
        assertEquals(
            SmsParseRejectionReason.MISSING_INCOMING_KEYWORD,
            (TelebirrNotificationParser.parseSmsWithResult("127", "telebirr balance is ETB 500.00", 100.0) as TelebirrParseResult.Rejected).reason,
        )
        assertEquals(
            SmsParseRejectionReason.NO_AMOUNT_FOUND,
            (TelebirrNotificationParser.parseSmsWithResult("127", "You have received an update from telebirr. Balance is ETB 50.00. Txn ID: DLB123456", 100.0) as TelebirrParseResult.Rejected).reason,
        )
        assertEquals(
            SmsParseRejectionReason.AMOUNT_NOT_BELOW_THRESHOLD,
            (TelebirrNotificationParser.parseSmsWithResult("127", "You have received ETB 120.00 from Rider. Transaction number is DLB999000. telebirr", 100.0) as TelebirrParseResult.Rejected).reason,
        )
        assertEquals(
            SmsParseRejectionReason.MISSING_TX_ID,
            (TelebirrNotificationParser.parseSmsWithResult("127", "You have received ETB 20.00 from Rider. Thank you for using telebirr", 100.0) as TelebirrParseResult.Rejected).reason,
        )
    }

    @Test
    fun `repository ingestTelebirrSmsWithResult returns Saved then Duplicate and updates transaction Flow`() = runTest {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val db = TateDatabase.createInMemory(context)
        val repository = TateRepository(db, SmsTestKeystore())
        val sms = "Dear Zacharias You have received ETB 18.00 from Dawit(2519****2222) on 15/12/2026 09:00:00. Your transaction number is DLFLOW1234. Your current E-Money Account balance is ETB 100.00. telebirr"

        assertTrue(repository.observeRecentTransactions().first().isEmpty())

        val firstOutcome = repository.ingestTelebirrSmsWithResult("127", sms)
        assertTrue(firstOutcome is SmsIngestOutcome.Saved)
        assertEquals(1, repository.observeRecentTransactions().first().size)

        val secondOutcome = repository.ingestTelebirrSmsWithResult("127", sms)
        assertTrue(secondOutcome is SmsIngestOutcome.Duplicate)
        assertEquals(1, repository.observeRecentTransactions().first().size)

        // Verify AndroidManifest least privilege: RECEIVE_SMS present, READ_SMS & INTERNET absent
        @Suppress("DEPRECATION")
        val pkg = context.packageManager.getPackageInfo(context.packageName, PackageManager.GET_PERMISSIONS)
        val perms = pkg.requestedPermissions?.toSet().orEmpty()
        assertTrue(perms.contains("android.permission.RECEIVE_SMS"))
        assertFalse(perms.contains("android.permission.READ_SMS"))
        assertFalse(perms.contains("android.permission.INTERNET"))

        assertNotNull(SmsDiagnosticLogger.current)
        db.close()
    }
}
