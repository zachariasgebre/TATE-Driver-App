package com.example

import android.content.Context
import android.os.Looper
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertTextEquals
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.performTextReplacement
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.test.core.app.ApplicationProvider
import com.example.data.local.TateDatabase
import com.example.data.repository.TateRepository
import com.example.domain.security.ActivationVerifier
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
import org.robolectric.Shadows
import org.robolectric.annotation.Config

private class Phase4UiTestKeystore : KeystoreManager {
    private val map = mutableMapOf<String, ByteArray>()
    override fun wrapWithKeystore(alias: String, data: ByteArray): KeystoreWrappedPayload {
        map[alias] = data.copyOf()
        return KeystoreWrappedPayload(data.copyOf(), ByteArray(12) { 3 })
    }
    override fun unwrapWithKeystore(alias: String, payload: KeystoreWrappedPayload) = map[alias]?.copyOf()
    override fun deleteKey(alias: String) {
        map.remove(alias)
    }
}

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class Phase4UiRobolectricTest {

    @get:Rule
    val composeRule = createComposeRule()

    @Test
    fun `activation gate, Change PIN, recovery code new PIN creation, no auto-lock, and security reset work in UI`() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        SmsPermissionHelper.markFirstLaunchPromptShown(context)
        val db = TateDatabase.createInMemory(context)
        val signerPair = TestActivationSigner.generateKeyPair()
        val repository = TateRepository(
            db = db,
            keystoreManager = Phase4UiTestKeystore(),
            activationPublicKey = signerPair.public,
        )
        runBlocking { repository.ensureInitialized() }
        val viewModel = MainViewModel(repository)

        composeRule.setContent {
            val state = viewModel.uiState.collectAsStateWithLifecycle().value
            TateRoot(uiState = state, viewModel = viewModel)
        }

        // 1. Fresh install opens Activation Screen first with UUID v4 + Copy + Share
        composeRule.waitUntil(timeoutMillis = 5_000) {
            Shadows.shadowOf(Looper.getMainLooper()).idle()
            composeRule.onAllNodesWithTag("activation_installation_id_text").fetchSemanticsNodes().isNotEmpty()
        }
        val installId = viewModel.uiState.value.settings.installationId
        assertTrue(ActivationVerifier.isValidUuidV4(installId))

        composeRule.onNodeWithTag("activation_lang_en").performScrollTo().performClick()
        composeRule.waitUntil(timeoutMillis = 5_000) {
            composeRule.onAllNodesWithText("Activate TATE").fetchSemanticsNodes().isNotEmpty()
        }
        composeRule.onNodeWithTag("copy_installation_id_button").performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithTag("share_installation_id_button").performScrollTo().assertIsDisplayed()

        // 2. Reject invalid / tampered token on Activation Screen
        composeRule.onNodeWithTag("activation_token_input").performScrollTo().performTextInput("TATE1.bad.token")
        composeRule.onNodeWithTag("activate_app_button").performScrollTo().performClick()
        composeRule.waitUntil(timeoutMillis = 5_000) {
            Shadows.shadowOf(Looper.getMainLooper()).idle()
            composeRule.onAllNodesWithTag("activation_error_text").fetchSemanticsNodes().isNotEmpty()
        }
        composeRule.onNodeWithTag("activation_error_text").assertIsDisplayed()

        // 3. Valid Ed25519 token unlocks TATE -> proceeds to Onboarding -> Home (without PIN)
        val validToken = TestActivationSigner.signToken(signerPair, installId)
        composeRule.onNodeWithTag("activation_token_input").performScrollTo().performTextReplacement(validToken)
        composeRule.onNodeWithTag("activate_app_button").performScrollTo().performClick()

        composeRule.waitUntil(timeoutMillis = 5_000) {
            Shadows.shadowOf(Looper.getMainLooper()).idle()
            composeRule.onAllNodesWithTag("skip_tutorial_button").fetchSemanticsNodes().isNotEmpty()
        }
        composeRule.onNodeWithTag("skip_tutorial_button").performScrollTo().performClick()
        composeRule.waitUntil(timeoutMillis = 5_000) {
            composeRule.onAllNodesWithTag("onboarding_driver_name_input").fetchSemanticsNodes().isNotEmpty()
        }
        composeRule.onNodeWithTag("onboarding_driver_name_input").performScrollTo().performTextInput("Abebe")
        composeRule.onNodeWithTag("start_driving_button").performScrollTo().performClick()

        composeRule.waitUntil(timeoutMillis = 5_000) {
            Shadows.shadowOf(Looper.getMainLooper()).idle()
            composeRule.onAllNodesWithTag("new_trip_button").fetchSemanticsNodes().isNotEmpty()
        }

        // Record a cash fare so Reports has real protected revenue
        runBlocking { repository.addManualCashTransaction(90.0, passengerName = "Rider1") }

        // 4. Open Settings -> Enable Report Protection -> Save generated Recovery Code
        composeRule.onNodeWithTag("open_drawer_button").performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("drawer_nav_settings").performScrollTo().performClick()
        composeRule.waitUntil(timeoutMillis = 5_000) {
            Shadows.shadowOf(Looper.getMainLooper()).idle()
            composeRule.onAllNodesWithTag("enable_security_button").fetchSemanticsNodes().isNotEmpty()
        }
        composeRule.onNodeWithTag("enable_security_button").performScrollTo().performClick()
        composeRule.waitUntil(timeoutMillis = 5_000) {
            composeRule.onAllNodesWithTag("setup_pin_input").fetchSemanticsNodes().isNotEmpty()
        }
        composeRule.onNodeWithTag("setup_pin_input").performTextInput("1234")
        composeRule.onNodeWithTag("setup_pin_confirm_input").performTextInput("1234")
        composeRule.onNodeWithTag("confirm_setup_security_button").performClick()

        composeRule.waitUntil(timeoutMillis = 5_000) {
            Shadows.shadowOf(Looper.getMainLooper()).idle()
            composeRule.onAllNodesWithTag("generated_recovery_code_text").fetchSemanticsNodes().isNotEmpty()
        }
        val initialRecoveryCode = viewModel.uiState.value.generatedRecoveryCode!!
        assertTrue(initialRecoveryCode.startsWith("TATE-"))
        composeRule.onNodeWithTag("confirm_saved_recovery_code_button").performClick()

        // 5. Change PIN from 1234 -> 4321 in Settings
        composeRule.waitUntil(timeoutMillis = 5_000) {
            composeRule.onAllNodesWithTag("change_pin_button").fetchSemanticsNodes().isNotEmpty()
        }
        composeRule.onNodeWithTag("change_pin_button").performScrollTo().performClick()
        composeRule.waitUntil(timeoutMillis = 5_000) {
            composeRule.onAllNodesWithTag("change_pin_current_input").fetchSemanticsNodes().isNotEmpty()
        }
        composeRule.onNodeWithTag("change_pin_current_input").performTextInput("1234")
        composeRule.onNodeWithTag("change_pin_new_input").performTextInput("4321")
        composeRule.onNodeWithTag("change_pin_confirm_input").performTextInput("4321")
        composeRule.onNodeWithTag("confirm_change_pin_button").performClick()

        composeRule.waitUntil(timeoutMillis = 5_000) {
            Shadows.shadowOf(Looper.getMainLooper()).idle()
            composeRule.onAllNodesWithTag("confirm_change_pin_button").fetchSemanticsNodes().isEmpty()
        }

        // 6. Lock Reports -> Navigate to Reports -> Recover using Recovery Code & create NEW PIN 5678
        viewModel.lockReports()
        composeRule.onNodeWithTag("open_drawer_button").performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("drawer_nav_reports").performScrollTo().performClick()
        composeRule.waitUntil(timeoutMillis = 5_000) {
            Shadows.shadowOf(Looper.getMainLooper()).idle()
            composeRule.onAllNodesWithTag("toggle_recovery_mode_button").fetchSemanticsNodes().isNotEmpty()
        }
        composeRule.onNodeWithTag("toggle_recovery_mode_button").performScrollTo().performClick()
        composeRule.waitUntil(timeoutMillis = 5_000) {
            composeRule.onAllNodesWithTag("reports_recovery_code_input").fetchSemanticsNodes().isNotEmpty()
        }
        composeRule.onNodeWithTag("reports_recovery_code_input").performScrollTo().performTextInput(initialRecoveryCode)
        composeRule.onNodeWithTag("reports_recovery_new_pin_input").performScrollTo().performTextInput("5678")
        composeRule.onNodeWithTag("reports_recovery_confirm_pin_input").performScrollTo().performTextInput("5678")
        composeRule.onNodeWithTag("reports_unlock_button").performScrollTo().performClick()

        composeRule.waitUntil(timeoutMillis = 5_000) {
            Shadows.shadowOf(Looper.getMainLooper()).idle()
            composeRule.onAllNodesWithTag("reports_list").fetchSemanticsNodes().isNotEmpty()
        }
        composeRule.onNodeWithTag("report_total_revenue_value")
            .assertIsDisplayed()
            .assertTextEquals("90 ETB")

        // Reports stay unlocked while viewing (no auto-lock); manual lock returns to lock gate
        assertTrue(viewModel.uiState.value.securityState.isUnlocked)
        composeRule.onNodeWithTag("lock_reports_button").performClick()
        composeRule.waitUntil(timeoutMillis = 5_000) {
            Shadows.shadowOf(Looper.getMainLooper()).idle()
            composeRule.onAllNodesWithTag("forgot_both_button").fetchSemanticsNodes().isNotEmpty()
        }

        // 7. Lost both PIN & Recovery Code -> Confirm permanent erasure
        composeRule.onNodeWithTag("forgot_both_button").performScrollTo().performClick()
        composeRule.waitUntil(timeoutMillis = 5_000) {
            composeRule.onAllNodesWithTag("confirm_reset_security_button").fetchSemanticsNodes().isNotEmpty()
        }
        composeRule.onNodeWithTag("confirm_reset_security_button").performClick()

        composeRule.waitUntil(timeoutMillis = 5_000) {
            Shadows.shadowOf(Looper.getMainLooper()).idle()
            !viewModel.uiState.value.securityState.isProtectionEnabled
        }
        assertFalse(viewModel.uiState.value.securityState.isProtectionEnabled)
        assertTrue(runBlocking { repository.observeDailyReports().first().isEmpty() })

        db.close()
    }
}
