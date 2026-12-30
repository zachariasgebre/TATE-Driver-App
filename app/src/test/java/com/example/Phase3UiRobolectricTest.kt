package com.example

import android.content.Context
import android.os.Looper
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertTextEquals
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.test.performTextInput
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.test.core.app.ApplicationProvider
import com.example.data.local.TateDatabase
import com.example.data.repository.TateRepository
import com.example.domain.model.AppLanguage
import com.example.domain.security.KeystoreManager
import com.example.domain.security.KeystoreWrappedPayload
import com.example.platform.SmsPermissionHelper
import com.example.ui.MainViewModel
import kotlinx.coroutines.flow.first
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows
import org.robolectric.annotation.Config

private class Phase3UiTestKeystore : KeystoreManager {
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
class Phase3UiRobolectricTest {

    @get:Rule
    val composeRule = createComposeRule()

    @Test
    fun `instant New Trip without dialog, Trips route reset, 5 report tabs, charts, and export dialog work in UI`() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        SmsPermissionHelper.markFirstLaunchPromptShown(context)
        val db = TateDatabase.createInMemory(context)
        val signerPair = TestActivationSigner.generateKeyPair()
        val repository = TateRepository(
            db = db,
            keystoreManager = Phase3UiTestKeystore(),
            activationPublicKey = signerPair.public,
        )
        kotlinx.coroutines.runBlocking {
            repository.ensureInitialized()
            val installId = repository.observeSettings().first().installationId
            assertTrue(repository.verifyAndSaveActivation(TestActivationSigner.signToken(signerPair, installId), signerPair.public))
            repository.updatePreferences(language = AppLanguage.ENGLISH)
            repository.saveDriverProfile("Abebe Kebede", "3-A12345", "Minibus")
            repository.startNewTrip("Bole")
            repository.addManualTelebirrTransaction(40.0, passengerName = "Wossila", transactionId = "TBP3UI1")
            repository.addManualCashTransaction(60.0, passengerName = "Dawit")
        }
        val viewModel = MainViewModel(repository)

        composeRule.setContent {
            val state = viewModel.uiState.collectAsStateWithLifecycle().value
            TateRoot(uiState = state, viewModel = viewModel)
        }

        composeRule.waitUntil(timeoutMillis = 5_000) {
            composeRule.onAllNodesWithTag("new_trip_button").fetchSemanticsNodes().isNotEmpty()
        }

        // 1. Tapping New Trip on Home immediately starts Trip #2 WITHOUT any confirmation dialog
        composeRule.onNodeWithTag("new_trip_button").performClick()
        composeRule.waitUntil(timeoutMillis = 5_000) {
            Shadows.shadowOf(Looper.getMainLooper()).idle()
            viewModel.uiState.value.activeTrip?.tripNumber == 2
        }
        composeRule.onNodeWithTag("new_trip_route_input").assertDoesNotExist()
        composeRule.onNodeWithTag("confirm_new_trip_button").assertDoesNotExist()
        composeRule.onNodeWithText("Active Trip #2").assertIsDisplayed()

        // 2. Navigate to Trips -> optional route + immediate New Trip & Quick Reset
        composeRule.onNodeWithTag("nav_trips").performClick()
        composeRule.waitUntil(timeoutMillis = 5_000) {
            composeRule.onAllNodesWithTag("trips_new_trip_button").fetchSemanticsNodes().isNotEmpty()
        }
        composeRule.onNodeWithTag("trips_optional_route_input").performTextInput("Piassa - Saris")
        composeRule.onNodeWithTag("trips_new_trip_button").performClick()
        composeRule.waitUntil(timeoutMillis = 5_000) {
            Shadows.shadowOf(Looper.getMainLooper()).idle()
            viewModel.uiState.value.activeTrip?.tripNumber == 3
        }
        assertTrue(viewModel.uiState.value.activeTrip?.label == "Piassa - Saris")

        composeRule.onNodeWithTag("trips_quick_reset_button").performClick()
        composeRule.waitUntil(timeoutMillis = 5_000) {
            Shadows.shadowOf(Looper.getMainLooper()).idle()
            viewModel.uiState.value.activeTrip?.tripNumber == 4
        }
        assertTrue(viewModel.uiState.value.activeTrip?.label == "")

        // 3. Navigate to Reports -> check 5 category tabs, metrics, charts, and export dialog
        composeRule.onNodeWithTag("nav_reports").performClick()
        composeRule.waitUntil(timeoutMillis = 5_000) {
            composeRule.onAllNodesWithTag("report_summary_card").fetchSemanticsNodes().isNotEmpty()
        }
        composeRule.onNodeWithTag("report_total_revenue_value").assertIsDisplayed().assertTextEquals("100 ETB")
        composeRule.onNodeWithTag("report_telebirr_breakdown").performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithTag("report_cash_breakdown").performScrollTo().assertIsDisplayed()

        // Scroll to charts on Daily tab
        composeRule.onNodeWithTag("reports_list").performScrollToNode(hasTestTag("income_comparison_chart"))
        composeRule.onNodeWithTag("income_comparison_chart").assertIsDisplayed()
        composeRule.onNodeWithTag("reports_list").performScrollToNode(hasTestTag("passenger_count_chart"))
        composeRule.onNodeWithTag("passenger_count_chart").assertIsDisplayed()

        // Switch through Weekly, Monthly, Yearly, and Trip tabs
        composeRule.onNodeWithTag("report_tab_weekly").performScrollTo().performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("report_tab_monthly").performScrollTo().performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("report_tab_yearly").performScrollTo().performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("report_tab_trip").performScrollTo().performClick()
        composeRule.waitUntil(timeoutMillis = 5_000) {
            composeRule.onAllNodesWithText("Piassa - Saris", substring = true).fetchSemanticsNodes().isNotEmpty() ||
                viewModel.uiState.value.reportAnalytics.category.name == "TRIP"
        }

        // Open Export PDF dialog and verify Save & Share buttons appear
        composeRule.onNodeWithTag("export_pdf_button").performScrollTo().performClick()
        composeRule.waitUntil(timeoutMillis = 5_000) {
            composeRule.onAllNodesWithTag("export_save_device_button").fetchSemanticsNodes().isNotEmpty()
        }
        composeRule.onNodeWithTag("export_save_device_button").assertIsDisplayed()
        composeRule.onNodeWithTag("export_share_button").assertIsDisplayed()

        db.close()
    }
}
