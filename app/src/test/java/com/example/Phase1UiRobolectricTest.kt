package com.example

import android.content.Context
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasText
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
import androidx.room.Room
import androidx.sqlite.db.SupportSQLiteDatabase
import androidx.sqlite.db.SupportSQLiteOpenHelper
import androidx.sqlite.db.framework.FrameworkSQLiteOpenHelperFactory
import androidx.test.core.app.ApplicationProvider
import com.example.data.local.TateDatabase
import com.example.data.repository.TateRepository
import com.example.domain.model.AppLanguage
import com.example.domain.model.AppThemeMode
import com.example.domain.security.KeystoreManager
import com.example.domain.security.KeystoreWrappedPayload
import com.example.platform.SmsPermissionHelper
import com.example.ui.MainViewModel
import java.io.File
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

private class Phase1TestKeystore : KeystoreManager {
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
class Phase1UiRobolectricTest {

    @get:Rule
    val composeRule = createComposeRule()

    @Test
    fun `welcome screen, skippable tutorial, required driver setup, and 7-screen navigation work end to end`() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        SmsPermissionHelper.markFirstLaunchPromptShown(context)
        val db = TateDatabase.createInMemory(context)
        val signerPair = TestActivationSigner.generateKeyPair()
        val repository = TateRepository(
            db = db,
            keystoreManager = Phase1TestKeystore(),
            activationPublicKey = signerPair.public,
        )
        runBlocking {
            repository.ensureInitialized()
            val installId = repository.observeSettings().first().installationId
            val token = TestActivationSigner.signToken(signerPair, installId)
            assertTrue(repository.verifyAndSaveActivation(token, signerPair.public))
        }
        val viewModel = MainViewModel(repository)

        composeRule.setContent {
            val state = viewModel.uiState.collectAsStateWithLifecycle().value
            TateRoot(uiState = state, viewModel = viewModel)
        }
        composeRule.waitUntil(timeoutMillis = 5_000) {
            composeRule.onAllNodesWithTag("welcome_get_started_button").fetchSemanticsNodes().isNotEmpty()
        }

        // 1. Default language is Amharic; Welcome screen shows TATE logo, Amharic CTA, and buttons
        composeRule.onNodeWithTag("tate_brand_logo").assertIsDisplayed()
        composeRule.onNodeWithTag("welcome_get_started_button").performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithText("ጀምር").performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithTag("skip_tutorial_button").performScrollTo().assertIsDisplayed()

        // 2. Switch language to English right on Welcome screen
        composeRule.onNodeWithTag("onboarding_lang_en").performScrollTo().performClick()
        composeRule.waitUntil(timeoutMillis = 5_000) {
            composeRule.onAllNodesWithText("Get Started").fetchSemanticsNodes().isNotEmpty()
        }
        composeRule.onNodeWithText("Get Started").performScrollTo().assertIsDisplayed()

        // 3. Enter interactive tutorial and verify Next / Skip works
        composeRule.onNodeWithTag("welcome_get_started_button").performScrollTo().performClick()
        composeRule.waitUntil(timeoutMillis = 5_000) {
            composeRule.onAllNodesWithTag("interactive_tutorial_container").fetchSemanticsNodes().isNotEmpty()
        }
        composeRule.onNodeWithTag("tutorial_next_button").performScrollTo().performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("tutorial_skip_button").performScrollTo().performClick()
        composeRule.waitUntil(timeoutMillis = 5_000) {
            composeRule.onAllNodesWithTag("driver_setup_container").fetchSemanticsNodes().isNotEmpty()
        }

        // 4. Driver Setup requires Driver Name
        composeRule.onNodeWithTag("driver_setup_container").assertIsDisplayed()
        composeRule.onNodeWithTag("start_driving_button").performScrollTo().performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithText("Please enter the driver name").performScrollTo().assertIsDisplayed()

        // Enter Driver Name + optional vehicle plate/type and complete setup
        composeRule.onNodeWithTag("onboarding_driver_name_input").performScrollTo().performTextInput("Abebe Kebede")
        composeRule.onNodeWithTag("onboarding_vehicle_plate_input").performScrollTo().performTextInput("3-A45210")
        composeRule.onNodeWithTag("onboarding_vehicle_model_input").performScrollTo().performTextInput("Minibus")
        composeRule.onNodeWithTag("start_driving_button").performScrollTo().performClick()

        // 5. Home Dashboard is displayed after onboarding completion
        composeRule.waitUntil(timeoutMillis = 5_000) {
            composeRule.onAllNodesWithTag("new_trip_button").fetchSemanticsNodes().isNotEmpty()
        }
        composeRule.onNodeWithTag("new_trip_button").assertIsDisplayed()
        composeRule.onNodeWithTag("add_cash_fab").assertIsDisplayed()

        // 6. Navigate to Add Payment and record a cash payment with passenger name & phone
        composeRule.onNodeWithTag("nav_add_payment").performClick()
        composeRule.waitUntil(timeoutMillis = 5_000) {
            composeRule.onAllNodesWithTag("add_payment_amount_input").fetchSemanticsNodes().isNotEmpty()
        }
        composeRule.onNodeWithTag("add_payment_amount_input").performScrollTo().performTextInput("35")
        composeRule.onNodeWithTag("add_payment_passenger_name_input").performScrollTo().performTextInput("Mekdes Tadesse")
        composeRule.onNodeWithTag("add_payment_passenger_phone_input").performScrollTo().performTextInput("0911998877")
        composeRule.onNodeWithTag("add_payment_save_button").performScrollTo().performClick()

        // Back on Home showing individual passenger payment
        composeRule.waitUntil(timeoutMillis = 5_000) {
            composeRule.onAllNodesWithText("Mekdes Tadesse").fetchSemanticsNodes().isNotEmpty()
        }
        composeRule.onNodeWithTag("transactions_list").performScrollToNode(hasText("0911998877"))
        composeRule.onNodeWithText("Mekdes Tadesse").assertIsDisplayed()
        composeRule.onNodeWithText("0911998877").assertIsDisplayed()
        composeRule.onNodeWithText("Total Revenue").assertDoesNotExist()
        composeRule.onNodeWithText("Total Passengers").assertDoesNotExist()

        // 7. Navigate to Trips, Reports, Settings, Help & Support, and About TATE
        composeRule.onNodeWithTag("nav_trips").performClick()
        composeRule.waitUntil(timeoutMillis = 5_000) {
            composeRule.onAllNodesWithTag("trips_new_trip_button").fetchSemanticsNodes().isNotEmpty()
        }
        composeRule.onNodeWithTag("trips_new_trip_button").assertIsDisplayed()

        composeRule.onNodeWithTag("nav_reports").performClick()
        composeRule.waitUntil(timeoutMillis = 5_000) {
            composeRule.onAllNodesWithTag("reports_list").fetchSemanticsNodes().isNotEmpty()
        }
        composeRule.onNodeWithTag("reports_list").assertIsDisplayed()

        composeRule.onNodeWithTag("open_drawer_button").performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("drawer_nav_settings").performScrollTo().performClick()
        composeRule.waitUntil(timeoutMillis = 5_000) {
            composeRule.onAllNodesWithTag("settings_driver_name_input").fetchSemanticsNodes().isNotEmpty()
        }

        // Theme switching & Language switching in Settings
        composeRule.onNodeWithTag("settings_theme_dark").performScrollTo().performClick()
        composeRule.onNodeWithTag("settings_lang_am").performScrollTo().performClick()
        composeRule.waitUntil(timeoutMillis = 5_000) {
            composeRule.onAllNodesWithText("የሹፌር መገለጫ").fetchSemanticsNodes().isNotEmpty()
        }
        composeRule.onNodeWithText("የሹፌር መገለጫ").performScrollTo().assertIsDisplayed()

        // Navigate to Help & Support and About TATE via drawer
        composeRule.onNodeWithTag("open_drawer_button").performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("drawer_nav_help").performScrollTo().performClick()
        composeRule.waitUntil(timeoutMillis = 5_000) {
            composeRule.onAllNodesWithTag("help_replay_tutorial_button").fetchSemanticsNodes().isNotEmpty()
        }
        composeRule.onNodeWithTag("help_replay_tutorial_button").performScrollTo().assertIsDisplayed()

        composeRule.onNodeWithTag("open_drawer_button").performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("drawer_nav_about").performScrollTo().performClick()
        composeRule.waitUntil(timeoutMillis = 5_000) {
            composeRule.onAllNodesWithTag("about_installation_id").fetchSemanticsNodes().isNotEmpty()
        }
        composeRule.onNodeWithTag("about_installation_id").performScrollTo().assertIsDisplayed()

        db.close()
    }

    @Test
    fun `persists onboarding completion, language, and theme across simulated application restart`() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        SmsPermissionHelper.markFirstLaunchPromptShown(context)
        val dbFile = File(context.cacheDir, "tate_restart_test_${System.nanoTime()}.db")
        dbFile.delete()

        val signerPair = TestActivationSigner.generateKeyPair()

        // First launch session
        val db1 = Room.databaseBuilder(context, TateDatabase::class.java, dbFile.absolutePath)
            .addMigrations(*TateDatabase.ALL_MIGRATIONS)
            .allowMainThreadQueries()
            .build()
        val repo1 = TateRepository(
            db = db1,
            keystoreManager = Phase1TestKeystore(),
            activationPublicKey = signerPair.public,
        )
        runBlocking {
            repo1.ensureInitialized()
            val installId = repo1.observeSettings().first().installationId
            assertTrue(repo1.verifyAndSaveActivation(TestActivationSigner.signToken(signerPair, installId), signerPair.public))
            repo1.updatePreferences(
                language = AppLanguage.ENGLISH,
                themeMode = AppThemeMode.DARK,
            )
            repo1.saveDriverProfile("Hanna Girma", "3-B11223", "Lada Taxi")
        }
        db1.close()

        // Simulated process restart: fresh TateDatabase + TateRepository + MainViewModel
        val db2 = Room.databaseBuilder(context, TateDatabase::class.java, dbFile.absolutePath)
            .addMigrations(*TateDatabase.ALL_MIGRATIONS)
            .allowMainThreadQueries()
            .build()
        val repo2 = TateRepository(
            db = db2,
            keystoreManager = Phase1TestKeystore(),
            activationPublicKey = signerPair.public,
        )
        val vm2 = MainViewModel(repo2)

        runBlocking {
            val profileAfterRestart = repo2.observeDriverProfile().first()
            val settingsAfterRestart = repo2.observeSettings().first()
            assertEquals("Hanna Girma", profileAfterRestart?.driverName)
            assertEquals("3-B11223", profileAfterRestart?.vehiclePlate)
            assertEquals("Lada Taxi", profileAfterRestart?.vehicleModel)
            assertEquals(AppLanguage.ENGLISH, settingsAfterRestart.language)
            assertEquals(AppThemeMode.DARK, settingsAfterRestart.themeMode)
            assertTrue(settingsAfterRestart.hasCompletedOnboarding)
        }

        composeRule.setContent {
            val state = vm2.uiState.collectAsStateWithLifecycle().value
            TateRoot(uiState = state, viewModel = vm2)
        }
        composeRule.waitUntil(timeoutMillis = 5_000) {
            composeRule.onAllNodesWithTag("new_trip_button").fetchSemanticsNodes().isNotEmpty()
        }

        // Welcome screen MUST NOT appear again after restart
        composeRule.onNodeWithTag("welcome_get_started_button").assertDoesNotExist()
        composeRule.onNodeWithTag("new_trip_button").assertIsDisplayed()

        db2.close()
        dbFile.delete()
    }

    @Test
    fun `migration 1 to 2 preserves existing v1 records and adds passenger and onboarding columns`() = runTest {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val dbName = "tate_migration_test_${System.nanoTime()}.db"
        val dbFile = context.getDatabasePath(dbName)
        dbFile.parentFile?.mkdirs()
        dbFile.delete()

        val config = SupportSQLiteOpenHelper.Configuration.builder(context)
            .name(dbName)
            .callback(object : SupportSQLiteOpenHelper.Callback(1) {
                override fun onCreate(db: SupportSQLiteDatabase) {
                    db.execSQL("CREATE TABLE IF NOT EXISTS `driver_profile` (`id` INTEGER NOT NULL, `driverName` TEXT NOT NULL, `vehiclePlate` TEXT NOT NULL, `vehicleModel` TEXT NOT NULL, `createdAt` INTEGER NOT NULL, PRIMARY KEY(`id`))")
                    db.execSQL("CREATE TABLE IF NOT EXISTS `app_settings` (`id` INTEGER NOT NULL, `languageCode` TEXT NOT NULL, `calendarSystem` TEXT NOT NULL, `themeMode` TEXT NOT NULL, `telebirrThresholdEtb` REAL NOT NULL, `installationId` TEXT NOT NULL, `isActivated` INTEGER NOT NULL, `activationToken` TEXT, PRIMARY KEY(`id`))")
                    db.execSQL("CREATE TABLE IF NOT EXISTS `trips` (`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, `tripNumber` INTEGER NOT NULL, `label` TEXT NOT NULL, `startedAt` INTEGER NOT NULL, `endedAt` INTEGER, `dayKey` TEXT NOT NULL, `isActive` INTEGER NOT NULL)")
                    db.execSQL("CREATE INDEX IF NOT EXISTS `index_trips_dayKey_startedAt` ON `trips` (`dayKey`, `startedAt`)")
                    db.execSQL("CREATE TABLE IF NOT EXISTS `transactions` (`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, `tripId` INTEGER NOT NULL, `tripNumber` INTEGER NOT NULL, `amountEtb` REAL NOT NULL, `paymentMethod` TEXT NOT NULL, `source` TEXT NOT NULL, `telebirrTxId` TEXT, `note` TEXT NOT NULL, `timestamp` INTEGER NOT NULL, `dayKey` TEXT NOT NULL, `isImmutable` INTEGER NOT NULL)")
                    db.execSQL("CREATE UNIQUE INDEX IF NOT EXISTS `index_transactions_telebirrTxId` ON `transactions` (`telebirrTxId`)")
                    db.execSQL("CREATE INDEX IF NOT EXISTS `index_transactions_dayKey_timestamp` ON `transactions` (`dayKey`, `timestamp`)")
                    db.execSQL("CREATE INDEX IF NOT EXISTS `index_transactions_tripId` ON `transactions` (`tripId`)")
                    db.execSQL("CREATE TABLE IF NOT EXISTS `seen_telebirr_ids` (`txId` TEXT NOT NULL, `firstSeenAt` INTEGER NOT NULL, `amountEtb` REAL NOT NULL, PRIMARY KEY(`txId`))")
                    db.execSQL("CREATE TABLE IF NOT EXISTS `daily_aggregates` (`dayKey` TEXT NOT NULL, `telebirrAmountEtb` REAL NOT NULL, `telebirrCount` INTEGER NOT NULL, `cashAmountEtb` REAL NOT NULL, `cashCount` INTEGER NOT NULL, `tripCount` INTEGER NOT NULL, `prunedCount` INTEGER NOT NULL, `isProtected` INTEGER NOT NULL, `securityEpochId` TEXT, `sealedPayloadBase64` TEXT, `updatedAt` INTEGER NOT NULL, PRIMARY KEY(`dayKey`))")
                    db.execSQL("CREATE TABLE IF NOT EXISTS `sealed_report_deltas` (`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, `dayKey` TEXT NOT NULL, `securityEpochId` TEXT NOT NULL, `sealedPayloadBase64` TEXT NOT NULL, `createdAt` INTEGER NOT NULL)")
                    db.execSQL("CREATE INDEX IF NOT EXISTS `index_sealed_report_deltas_securityEpochId_dayKey` ON `sealed_report_deltas` (`securityEpochId`, `dayKey`)")
                    db.execSQL("CREATE TABLE IF NOT EXISTS `security_config` (`id` INTEGER NOT NULL, `isEnabled` INTEGER NOT NULL, `biometricEnabled` INTEGER NOT NULL, `securityEpochId` TEXT, `pinSaltBase64` TEXT, `wrappedKeyByPinBase64` TEXT, `recoverySaltBase64` TEXT, `wrappedKeyByRecoveryBase64` TEXT, `rsaPublicKeyBase64` TEXT, `wrappedRsaPrivateKeyBase64` TEXT, `keystoreWrappedKeyBase64` TEXT, `keystoreIvBase64` TEXT, PRIMARY KEY(`id`))")

                    db.execSQL("INSERT INTO driver_profile VALUES (1, 'Legacy Driver', '3-12345', 'Minibus', 1000)")
                    db.execSQL("INSERT INTO app_settings VALUES (1, 'am', 'ETHIOPIAN', 'LIGHT', 100.0, 'TATE-LEGACY', 0, NULL)")
                    db.execSQL("INSERT INTO trips VALUES (1, 1, 'Piassa', 1000, NULL, '2026-12-15', 1)")
                    db.execSQL("INSERT INTO transactions VALUES (1, 1, 1, 25.0, 'CASH', 'MANUAL_CASH', NULL, 'Old note', 1000, '2026-12-15', 0)")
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
        val repo = TateRepository(migratedDb, Phase1TestKeystore())
        val profile = repo.observeDriverProfile().first()
        val settings = repo.observeSettings().first()
        val txs = repo.observeRecentTransactions().first()

        assertEquals("Legacy Driver", profile?.driverName)
        assertTrue(settings.hasCompletedOnboarding)
        assertEquals(1, txs.size)
        assertEquals(25.0, txs.first().amountEtb, 0.001)
        assertEquals("", txs.first().passengerName)
        assertEquals("", txs.first().passengerPhone)

        migratedDb.close()
        dbFile.delete()
    }
}
