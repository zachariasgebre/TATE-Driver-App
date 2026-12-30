package com.example

import android.content.Context
import android.os.Looper
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.unit.Density
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.test.core.app.ApplicationProvider
import com.example.data.local.TateDatabase
import com.example.data.repository.TateRepository
import com.example.domain.model.AppLanguage
import com.example.domain.model.AppThemeMode
import com.example.domain.security.KeystoreManager
import com.example.domain.security.KeystoreWrappedPayload
import com.example.platform.SmsPermissionHelper
import com.example.ui.MainViewModel
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows
import org.robolectric.annotation.Config

private class Phase5UiTestKeystore : KeystoreManager {
    private val map = mutableMapOf<String, ByteArray>()
    override fun wrapWithKeystore(alias: String, data: ByteArray): KeystoreWrappedPayload {
        map[alias] = data.copyOf()
        return KeystoreWrappedPayload(data.copyOf(), ByteArray(12) { 9 })
    }
    override fun unwrapWithKeystore(alias: String, payload: KeystoreWrappedPayload) = map[alias]?.copyOf()
    override fun deleteKey(alias: String) {
        map.remove(alias)
    }
}

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class Phase5UiMatrixRobolectricTest {

    @get:Rule
    val composeRule = createComposeRule()

    @Test
    @Config(qualifiers = "w320dp-h568dp", sdk = [36])
    fun `small screen, large font 1_85x, Amharic and English, Dark mode, SMS rationale, and Battery Optimization work`() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        SmsPermissionHelper.markFirstLaunchPromptShown(context)
        val db = TateDatabase.createInMemory(context)
        val signerPair = TestActivationSigner.generateKeyPair()
        val repository = TateRepository(
            db = db,
            keystoreManager = Phase5UiTestKeystore(),
            activationPublicKey = signerPair.public,
        )
        runBlocking {
            repository.ensureInitialized()
            val id = repository.observeSettings().first().installationId
            assertTrue(repository.verifyAndSaveActivation(TestActivationSigner.signToken(signerPair, id), signerPair.public))
            repository.saveDriverProfile("አበበ ከበደ", "3-A10203", "ሚኒባስ")
        }
        val viewModel = MainViewModel(repository)

        composeRule.setContent {
            val baseDensity = LocalDensity.current
            CompositionLocalProvider(
                LocalDensity provides Density(baseDensity.density, fontScale = 1.85f),
            ) {
                val state = viewModel.uiState.collectAsStateWithLifecycle().value
                TateRoot(uiState = state, viewModel = viewModel)
            }
        }

        // 1. Default Amharic Home empty state on 320dp small screen + 1.85x font scale
        composeRule.waitUntil(timeoutMillis = 5_000) {
            Shadows.shadowOf(Looper.getMainLooper()).idle()
            composeRule.onAllNodesWithTag("new_trip_button").fetchSemanticsNodes().isNotEmpty()
        }
        composeRule.onNodeWithText("አዲስ ጉዞ").assertIsDisplayed()

        // 2. Navigate via Drawer -> Settings -> verify SMS Rationale Dialog, Battery status, Permissions Why card, Dark theme & English
        composeRule.onNodeWithTag("open_drawer_button").performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("drawer_nav_settings").performScrollTo().performClick()
        composeRule.waitUntil(timeoutMillis = 5_000) {
            composeRule.onAllNodesWithTag("settings_sms_permission_button").fetchSemanticsNodes().isNotEmpty()
        }

        composeRule.onNodeWithTag("settings_permissions_why_card").performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithTag("settings_battery_button").performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithTag("settings_battery_status_text").performScrollTo().assertIsDisplayed()

        // Switch to Dark theme + English language via FlowRow wrapped chips
        composeRule.onNodeWithTag("settings_theme_dark").performScrollTo().performClick()
        composeRule.onNodeWithTag("settings_lang_en").performScrollTo().performClick()
        composeRule.waitUntil(timeoutMillis = 5_000) {
            Shadows.shadowOf(Looper.getMainLooper()).idle()
            composeRule.onAllNodesWithText("Why TATE Needs Permissions").fetchSemanticsNodes().isNotEmpty()
        }
        assertTrue(viewModel.uiState.value.settings.language == AppLanguage.ENGLISH)
        assertTrue(viewModel.uiState.value.settings.themeMode == AppThemeMode.DARK)

        // Tap Allow SMS -> shows clear explanation dialog BEFORE system prompt / fallback
        composeRule.onNodeWithTag("settings_sms_permission_button").performScrollTo().performClick()
        composeRule.waitUntil(timeoutMillis = 5_000) {
            Shadows.shadowOf(Looper.getMainLooper()).idle()
            composeRule.onAllNodesWithTag("sms_rationale_cancel_button").fetchSemanticsNodes().isNotEmpty()
        }
        composeRule.waitForIdle()
        composeRule.onNodeWithText("Why Telebirr SMS (127) Permission?").assertIsDisplayed()
        composeRule.onNodeWithTag("sms_rationale_cancel_button").performClick()

        // Navigate to About -> verify stacked Installation ID and release version 1.0
        composeRule.onNodeWithTag("open_drawer_button").performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("drawer_nav_about").performScrollTo().performClick()
        composeRule.waitUntil(timeoutMillis = 5_000) {
            composeRule.onAllNodesWithTag("about_installation_id").fetchSemanticsNodes().isNotEmpty()
        }
        composeRule.onNodeWithTag("about_installation_id").performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithText("1.0").performScrollTo().assertIsDisplayed()

        db.close()
    }

    @Test
    @Config(qualifiers = "w840dp-h1000dp", sdk = [36])
    fun `large tablet screen shows NavigationRail and switches cleanly across all routes`() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        SmsPermissionHelper.markFirstLaunchPromptShown(context)
        val db = TateDatabase.createInMemory(context)
        val signerPair = TestActivationSigner.generateKeyPair()
        val repository = TateRepository(
            db = db,
            keystoreManager = Phase5UiTestKeystore(),
            activationPublicKey = signerPair.public,
        )
        runBlocking {
            repository.ensureInitialized()
            val id = repository.observeSettings().first().installationId
            assertTrue(repository.verifyAndSaveActivation(TestActivationSigner.signToken(signerPair, id), signerPair.public))
            repository.updatePreferences(language = AppLanguage.ENGLISH, themeMode = AppThemeMode.LIGHT)
            repository.saveDriverProfile("Dawit", "3-B22222", "Bus")
        }
        val viewModel = MainViewModel(repository)

        composeRule.setContent {
            val state = viewModel.uiState.collectAsStateWithLifecycle().value
            TateRoot(uiState = state, viewModel = viewModel)
        }

        composeRule.waitUntil(timeoutMillis = 5_000) {
            Shadows.shadowOf(Looper.getMainLooper()).idle()
            composeRule.onAllNodesWithTag("rail_nav_home").fetchSemanticsNodes().isNotEmpty()
        }

        // Tablet uses NavigationRail instead of BottomBar
        composeRule.onNodeWithTag("rail_nav_home").assertIsDisplayed()
        composeRule.onNodeWithTag("rail_nav_add_payment").assertIsDisplayed()
        composeRule.onNodeWithTag("rail_nav_trips").assertIsDisplayed()
        composeRule.onNodeWithTag("rail_nav_reports").assertIsDisplayed()
        composeRule.onNodeWithTag("rail_nav_settings").performClick()
        composeRule.waitUntil(timeoutMillis = 5_000) {
            composeRule.onAllNodesWithTag("settings_battery_button").fetchSemanticsNodes().isNotEmpty()
        }
        composeRule.onNodeWithTag("rail_nav_help").performClick()
        composeRule.waitUntil(timeoutMillis = 5_000) {
            composeRule.onAllNodesWithTag("help_replay_tutorial_button").fetchSemanticsNodes().isNotEmpty()
        }

        db.close()
    }
}
