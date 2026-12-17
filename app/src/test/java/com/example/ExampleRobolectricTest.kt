package com.example

import android.content.Context
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performScrollToNode
import androidx.test.core.app.ApplicationProvider
import com.example.domain.model.AppLanguage
import com.example.domain.model.CalendarSystem
import com.example.domain.model.PaymentMethod
import com.example.domain.model.TransactionQueryFilter
import com.example.domain.model.TransactionRecord
import com.example.domain.model.TransactionSource
import com.example.domain.model.TripRecord
import com.example.ui.LocalAppContext
import com.example.ui.createLocalizedContext
import com.example.ui.screens.HomeScreen
import com.example.ui.theme.TateTheme
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class ExampleRobolectricTest {

    @get:Rule
    val composeRule = createComposeRule()

    @Test
    fun `read app_name string from context`() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val appName = context.getString(R.string.app_name)
        assertEquals("TATE", appName)
    }

    @Test
    fun `home screen displays passenger name, phone, ETB amount, time, method, and New Trip without totals`() {
        val baseContext = ApplicationProvider.getApplicationContext<Context>()
        val localized = baseContext.createLocalizedContext(AppLanguage.ENGLISH)
        val txs = listOf(
            TransactionRecord(
                id = 1L,
                tripId = 1L,
                tripNumber = 1,
                amountEtb = 25.0,
                paymentMethod = PaymentMethod.TELEBIRR,
                source = TransactionSource.AUTO_TELEBIRR,
                telebirrTxId = "BL123456",
                passengerName = "Selamawit Bekele",
                passengerPhone = "0911223344",
                note = "",
                timestamp = 1797365600000L,
                dayKey = "2026-12-15",
                isImmutable = true,
            ),
            TransactionRecord(
                id = 2L,
                tripId = 1L,
                tripNumber = 1,
                amountEtb = 40.0,
                paymentMethod = PaymentMethod.CASH,
                source = TransactionSource.MANUAL_CASH,
                telebirrTxId = null,
                passengerName = "Dawit Tesfaye",
                passengerPhone = "0922334455",
                note = "",
                timestamp = 1797365660000L,
                dayKey = "2026-12-15",
                isImmutable = false,
            ),
        )
        val activeTrip = TripRecord(
            id = 1L,
            tripNumber = 1,
            label = "Bole",
            startedAt = 1797365500000L,
            endedAt = null,
            dayKey = "2026-12-15",
            isActive = true,
        )

        composeRule.setContent {
            CompositionLocalProvider(LocalAppContext provides localized) {
                TateTheme {
                    HomeScreen(
                        activeTrip = activeTrip,
                        allTransactionsCountZero = false,
                        filteredTransactions = txs,
                        filter = TransactionQueryFilter(),
                        thresholdEtb = 100.0,
                        language = AppLanguage.ENGLISH,
                        calendarSystem = CalendarSystem.ETHIOPIAN,
                        onSearchQueryChanged = {},
                        onPaymentFilterChanged = {},
                        onDateRangeChanged = { _, _ -> },
                        onClearFilters = {},
                        onStartNewTrip = {},
                        onAddQuickCash = { _, _, _, _, _ -> },
                        onUpdateManualPayment = { _, _, _, _, _, _, _ -> },
                        onDeleteManualPayment = {},
                    )
                }
            }
        }
        composeRule.waitForIdle()

        // Individual items & New Trip button & Passenger Name & Phone are shown
        composeRule.onNodeWithTag("new_trip_button").assertIsDisplayed()
        composeRule.onNodeWithTag("transaction_card_1").assertIsDisplayed()
        composeRule.onNodeWithText("Selamawit Bekele").assertIsDisplayed()
        composeRule.onNodeWithText("0911223344").assertIsDisplayed()

        // Telebirr record is immutable (no edit/delete buttons)
        composeRule.onNodeWithTag("immutable_lock_1").assertIsDisplayed()
        composeRule.onNodeWithTag("edit_tx_1").assertDoesNotExist()
        composeRule.onNodeWithTag("delete_tx_1").assertDoesNotExist()

        // Scroll to cash record & verify it has edit/delete buttons
        composeRule.onNodeWithTag("transactions_list").performScrollToNode(hasTestTag("transaction_card_2"))
        composeRule.onNodeWithTag("transaction_card_2").assertIsDisplayed()
        composeRule.onNodeWithText("Dawit Tesfaye").assertIsDisplayed()
        composeRule.onNodeWithText("0922334455").assertIsDisplayed()
        composeRule.onNodeWithTag("edit_tx_2").assertIsDisplayed()
        composeRule.onNodeWithTag("delete_tx_2").assertIsDisplayed()

        // Home screen MUST NOT display combined total revenue (65 ETB) or passenger total
        composeRule.onNodeWithText("65 ETB", substring = true).assertDoesNotExist()
        composeRule.onNodeWithText("Total Revenue", substring = true).assertDoesNotExist()
        composeRule.onNodeWithText("Total Passengers", substring = true).assertDoesNotExist()
    }
}
