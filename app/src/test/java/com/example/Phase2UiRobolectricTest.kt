package com.example

import android.content.Context
import android.os.Looper
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.test.performTextClearance
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.performTextReplacement
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.test.core.app.ApplicationProvider
import org.robolectric.Shadows
import com.example.data.local.TateDatabase
import com.example.data.repository.TateRepository
import com.example.domain.model.AppLanguage
import com.example.domain.security.KeystoreManager
import com.example.domain.security.KeystoreWrappedPayload
import com.example.platform.SmsPermissionHelper
import com.example.ui.MainViewModel
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

private class Phase2UiTestKeystore : KeystoreManager {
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
class Phase2UiRobolectricTest {

    @get:Rule
    val composeRule = createComposeRule()

    @Test
    fun `manual Telebirr threshold, Quick Cash dialog, search, filters, edit, delete confirmation, and immutable auto Telebirr work in UI`() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        SmsPermissionHelper.markFirstLaunchPromptShown(context)
        val db = TateDatabase.createInMemory(context)
        val signerPair = TestActivationSigner.generateKeyPair()
        val repository = TateRepository(
            db = db,
            keystoreManager = Phase2UiTestKeystore(),
            activationPublicKey = signerPair.public,
        )
        val autoTx = runBlocking {
            repository.ensureInitialized()
            val installId = repository.observeSettings().first().installationId
            assertTrue(repository.verifyAndSaveActivation(TestActivationSigner.signToken(signerPair, installId), signerPair.public))
            repository.updatePreferences(language = AppLanguage.ENGLISH)
            repository.saveDriverProfile("Zacharias", "3-A12345", "Minibus")
            repository.ingestTelebirrSms(
                sender = "127",
                body = "Dear Zacharias\nYou have received ETB 20.00 from Wossila Mukedis(2519****4249) on 11/12/2026 16:03:31. Your transaction number is DLB8FDJ4C0. Your current E-Money Account balance is ETB 599.74.\nThank you for using telebirr",
            )!!
        }
        val viewModel = MainViewModel(repository)

        composeRule.setContent {
            val state = viewModel.uiState.collectAsStateWithLifecycle().value
            TateRoot(uiState = state, viewModel = viewModel)
        }

        composeRule.waitUntil(timeoutMillis = 5_000) {
            composeRule.onAllNodesWithTag("immutable_lock_${autoTx.id}").fetchSemanticsNodes().isNotEmpty()
        }

        // Auto-detected Telebirr is immutable: no edit or delete button
        composeRule.onNodeWithTag("transactions_list")
            .performScrollToNode(hasTestTag("transaction_card_${autoTx.id}"))
        composeRule.onNodeWithTag("immutable_lock_${autoTx.id}").assertIsDisplayed()
        composeRule.onNodeWithTag("edit_tx_${autoTx.id}").assertDoesNotExist()
        composeRule.onNodeWithTag("delete_tx_${autoTx.id}").assertDoesNotExist()

        // Quick Cash Dialog via FAB on Home
        composeRule.onNodeWithTag("add_cash_fab").performClick()
        composeRule.waitUntil(timeoutMillis = 5_000) {
            composeRule.onAllNodesWithTag("quick_cash_amount_input").fetchSemanticsNodes().isNotEmpty()
        }
        composeRule.onNodeWithTag("quick_cash_amount_input").performScrollTo().performTextInput("150")
        composeRule.onNodeWithTag("quick_cash_name_input").performScrollTo().performTextInput("Cash Rider")
        composeRule.onNodeWithTag("quick_cash_save_button").performClick()

        composeRule.waitUntil(timeoutMillis = 5_000) {
            Shadows.shadowOf(Looper.getMainLooper()).idle()
            viewModel.uiState.value.transactions.any { it.passengerName == "Cash Rider" }
        }
        composeRule.onNodeWithTag("transactions_list")
            .performScrollToNode(hasText("Cash Rider"))
        composeRule.onNodeWithText("Cash Rider").assertIsDisplayed()

        // Edit Cash Rider amount via UI dialog
        val cashTx = runBlocking {
            repository.observeRecentTransactions().first().first { it.passengerName == "Cash Rider" }
        }
        composeRule.onNodeWithTag("edit_tx_${cashTx.id}").performClick()
        composeRule.waitUntil(timeoutMillis = 5_000) {
            composeRule.onAllNodesWithTag("cash_amount_input").fetchSemanticsNodes().isNotEmpty()
        }
        composeRule.onNodeWithTag("cash_amount_input").performScrollTo().performTextClearance()
        composeRule.onNodeWithTag("cash_amount_input").performScrollTo().performTextInput("175")
        composeRule.onNodeWithTag("save_cash_button").performClick()
        composeRule.waitUntil(timeoutMillis = 5_000) {
            composeRule.onAllNodesWithText("175 ETB").fetchSemanticsNodes().isNotEmpty()
        }

        // Manual Telebirr via Add Payment screen + threshold enforcement
        composeRule.onNodeWithTag("nav_add_payment").performClick()
        composeRule.waitUntil(timeoutMillis = 5_000) {
            composeRule.onAllNodesWithTag("add_payment_mode_telebirr").fetchSemanticsNodes().isNotEmpty()
        }
        composeRule.onNodeWithTag("add_payment_mode_telebirr").performClick()
        composeRule.onNodeWithTag("add_payment_amount_input").performScrollTo().performTextInput("100")
        composeRule.onNodeWithTag("add_payment_save_button").performScrollTo().performClick()
        composeRule.waitUntil(timeoutMillis = 5_000) {
            composeRule.onAllNodesWithText("Telebirr payment must be less than 100 ETB").fetchSemanticsNodes().isNotEmpty()
        }

        // Fix amount to 40 ETB and save Manual Telebirr
        composeRule.onNodeWithTag("add_payment_amount_input").performScrollTo().performTextReplacement("40")
        composeRule.onNodeWithTag("add_payment_passenger_name_input").performScrollTo().performTextInput("Manual Rider")
        composeRule.onNodeWithTag("add_payment_tx_id_input").performScrollTo().performTextInput("MAN98765")
        composeRule.onNodeWithTag("add_payment_save_button").performScrollTo().performClick()

        composeRule.waitUntil(timeoutMillis = 5_000) {
            Shadows.shadowOf(Looper.getMainLooper()).idle()
            viewModel.uiState.value.transactions.any { it.passengerName == "Manual Rider" }
        }
        composeRule.onNodeWithTag("transactions_list").performScrollToNode(hasText("Manual Rider"))
        composeRule.onNodeWithText("Manual Rider").assertIsDisplayed()

        // Filter by Cash -> only Cash Rider visible
        composeRule.onNodeWithTag("transactions_list").performScrollToNode(hasTestTag("filter_cash_chip"))
        composeRule.onNodeWithTag("filter_cash_chip").performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("transactions_list").performScrollToNode(hasText("Cash Rider"))
        composeRule.onNodeWithText("Cash Rider").assertIsDisplayed()
        composeRule.onNodeWithText("Wossila Mukedis").assertDoesNotExist()

        // Filter by Telebirr -> Wossila & Manual Rider visible
        composeRule.onNodeWithTag("transactions_list").performScrollToNode(hasTestTag("filter_telebirr_chip"))
        composeRule.onNodeWithTag("filter_telebirr_chip").performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("transactions_list").performScrollToNode(hasText("Wossila Mukedis"))
        composeRule.onNodeWithText("Wossila Mukedis").assertIsDisplayed()
        composeRule.onNodeWithText("Cash Rider").assertDoesNotExist()

        // Search by TxID
        composeRule.onNodeWithTag("transactions_list").performScrollToNode(hasTestTag("filter_all_chip"))
        composeRule.onNodeWithTag("filter_all_chip").performClick()
        composeRule.onNodeWithTag("transactions_list").performScrollToNode(hasTestTag("home_search_input"))
        composeRule.onNodeWithTag("home_search_input").performTextInput("MAN98765")
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("transactions_list").performScrollToNode(hasText("Manual Rider"))
        composeRule.onNodeWithText("Manual Rider").assertIsDisplayed()
        composeRule.onNodeWithText("Wossila Mukedis").assertDoesNotExist()

        // Delete Manual Telebirr with confirmation dialog
        val manualTx = runBlocking {
            repository.observeRecentTransactions().first().first { it.telebirrTxId == "MAN98765" }
        }
        composeRule.onNodeWithTag("delete_tx_${manualTx.id}").performClick()
        composeRule.waitUntil(timeoutMillis = 5_000) {
            composeRule.onAllNodesWithTag("confirm_delete_cash_button").fetchSemanticsNodes().isNotEmpty()
        }
        composeRule.onNodeWithTag("confirm_delete_cash_button").performClick()
        composeRule.onNodeWithTag("home_search_clear_button").performClick()
        composeRule.waitUntil(timeoutMillis = 5_000) {
            composeRule.onAllNodesWithText("Manual Rider").fetchSemanticsNodes().isEmpty()
        }

        // Toggle Payment Alerts in Settings
        composeRule.onNodeWithTag("open_drawer_button").performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("drawer_nav_settings").performScrollTo().performClick()
        composeRule.waitUntil(timeoutMillis = 5_000) {
            composeRule.onAllNodesWithTag("settings_mute_all_switch").fetchSemanticsNodes().isNotEmpty() &&
                (composeRule.onAllNodesWithTag("drawer_nav_settings").fetchSemanticsNodes().firstOrNull()?.boundsInRoot?.right ?: 0f) <= 1f
        }
        composeRule.onNodeWithTag("settings_mute_all_switch").performScrollTo().performClick()
        composeRule.waitUntil(timeoutMillis = 5_000) {
            Shadows.shadowOf(Looper.getMainLooper()).idle()
            viewModel.uiState.value.settings.muteAllAlerts
        }
        assertTrue(runBlocking { repository.observeSettings().first().muteAllAlerts })
        composeRule.onNodeWithTag("settings_mute_all_switch").performScrollTo().performClick()
        composeRule.waitUntil(timeoutMillis = 5_000) {
            Shadows.shadowOf(Looper.getMainLooper()).idle()
            !viewModel.uiState.value.settings.muteAllAlerts
        }
        composeRule.onNodeWithTag("settings_alert_sound_switch").performScrollTo().performClick()
        composeRule.waitUntil(timeoutMillis = 5_000) {
            Shadows.shadowOf(Looper.getMainLooper()).idle()
            !viewModel.uiState.value.settings.alertSoundEnabled
        }
        assertFalse(runBlocking { repository.observeSettings().first().alertSoundEnabled })

        db.close()
    }
}
