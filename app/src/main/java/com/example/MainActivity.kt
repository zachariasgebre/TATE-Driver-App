package com.example

import android.os.Bundle
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Help
import androidx.compose.material.icons.automirrored.outlined.HelpOutline
import androidx.compose.material.icons.filled.AddCard
import androidx.compose.material.icons.filled.Assessment
import androidx.compose.material.icons.filled.Home
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.Route
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.outlined.AddCard
import androidx.compose.material.icons.outlined.Assessment
import androidx.compose.material.icons.outlined.Home
import androidx.compose.material.icons.outlined.Info
import androidx.compose.material.icons.outlined.Route
import androidx.compose.material.icons.outlined.Settings
import androidx.compose.material.icons.rounded.Menu
import androidx.compose.material3.CenterAlignedTopAppBar
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DrawerValue
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalDrawerSheet
import androidx.compose.material3.ModalNavigationDrawer
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationDrawerItem
import androidx.compose.material3.NavigationDrawerItemDefaults
import androidx.compose.material3.NavigationRail
import androidx.compose.material3.NavigationRailItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.rememberDrawerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import androidx.fragment.app.FragmentActivity
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.example.domain.model.DriverProfile
import com.example.ui.LocalAppContext
import com.example.ui.MainViewModel
import com.example.ui.StartupState
import com.example.ui.TateUiState
import com.example.ui.appString
import com.example.ui.components.TateBrandHeader
import com.example.ui.createLocalizedContext
import com.example.ui.screens.AboutScreen
import com.example.ui.screens.ActivationScreen
import com.example.ui.screens.AddPaymentScreen
import com.example.ui.screens.HelpScreen
import com.example.ui.screens.HomeScreen
import com.example.ui.screens.OnboardingScreen
import com.example.ui.screens.ReportsScreen
import com.example.ui.screens.SettingsScreen
import com.example.ui.screens.TripsScreen
import com.example.ui.theme.TateTheme
import kotlinx.coroutines.launch

enum class TateDestination(
    val route: String,
    val labelRes: Int,
    val selectedIcon: ImageVector,
    val unselectedIcon: ImageVector,
    val testTag: String,
    val showInBottomBar: Boolean,
) {
    HOME(
        route = "home",
        labelRes = R.string.nav_home,
        selectedIcon = Icons.Filled.Home,
        unselectedIcon = Icons.Outlined.Home,
        testTag = "nav_home",
        showInBottomBar = true,
    ),
    ADD_PAYMENT(
        route = "add_payment",
        labelRes = R.string.nav_add_payment,
        selectedIcon = Icons.Filled.AddCard,
        unselectedIcon = Icons.Outlined.AddCard,
        testTag = "nav_add_payment",
        showInBottomBar = true,
    ),
    TRIPS(
        route = "trips",
        labelRes = R.string.nav_trips,
        selectedIcon = Icons.Filled.Route,
        unselectedIcon = Icons.Outlined.Route,
        testTag = "nav_trips",
        showInBottomBar = true,
    ),
    REPORTS(
        route = "reports",
        labelRes = R.string.nav_reports,
        selectedIcon = Icons.Filled.Assessment,
        unselectedIcon = Icons.Outlined.Assessment,
        testTag = "nav_reports",
        showInBottomBar = true,
    ),
    SETTINGS(
        route = "settings",
        labelRes = R.string.nav_settings,
        selectedIcon = Icons.Filled.Settings,
        unselectedIcon = Icons.Outlined.Settings,
        testTag = "nav_settings",
        showInBottomBar = false,
    ),
    HELP(
        route = "help",
        labelRes = R.string.nav_help,
        selectedIcon = Icons.AutoMirrored.Filled.Help,
        unselectedIcon = Icons.AutoMirrored.Outlined.HelpOutline,
        testTag = "nav_help",
        showInBottomBar = false,
    ),
    ABOUT(
        route = "about",
        labelRes = R.string.nav_about,
        selectedIcon = Icons.Filled.Info,
        unselectedIcon = Icons.Outlined.Info,
        testTag = "nav_about",
        showInBottomBar = false,
    ),
}

class MainActivity : FragmentActivity() {

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        val repository = (application as TateApplication).repository
        setContent {
            val viewModel: MainViewModel = viewModel(factory = MainViewModel.Factory(repository))
            val uiState by viewModel.uiState.collectAsStateWithLifecycle()
            TateRoot(uiState = uiState, viewModel = viewModel)
        }
    }
}

@Composable
fun TateRoot(
    uiState: TateUiState,
    viewModel: MainViewModel,
) {
    val baseContext = LocalContext.current
    val localizedContext = remember(baseContext, uiState.settings.language) {
        baseContext.createLocalizedContext(uiState.settings.language)
    }

    CompositionLocalProvider(LocalAppContext provides localizedContext) {
        TateTheme(themeMode = uiState.settings.themeMode) {
            when (val startup = uiState.startupState) {
                StartupState.Loading -> {
                    Box(
                        modifier = Modifier.fillMaxSize(),
                        contentAlignment = Alignment.Center,
                    ) {
                        CircularProgressIndicator()
                    }
                }

                StartupState.NeedsActivation -> {
                    ActivationScreen(
                        installationId = uiState.settings.installationId,
                        selectedLanguage = uiState.settings.language,
                        failureReason = uiState.activationFailureReason,
                        onLanguageChanged = viewModel::updateLanguage,
                        onActivateToken = viewModel::verifyActivationToken,
                        onClearError = viewModel::clearActivationError,
                    )
                }

                StartupState.NeedsOnboarding -> {
                    OnboardingScreen(
                        selectedLanguage = uiState.settings.language,
                        selectedCalendar = uiState.settings.calendarSystem,
                        selectedTheme = uiState.settings.themeMode,
                        onLanguageChanged = viewModel::updateLanguage,
                        onCalendarChanged = viewModel::updateCalendarSystem,
                        onThemeChanged = viewModel::updateThemeMode,
                        onComplete = { name, plate, model ->
                            viewModel.completeOnboarding(
                                driverName = name,
                                vehiclePlate = plate,
                                vehicleModel = model,
                                language = uiState.settings.language,
                                calendarSystem = uiState.settings.calendarSystem,
                                themeMode = uiState.settings.themeMode,
                            )
                        },
                    )
                }

                is StartupState.Ready -> {
                    TateMainShell(
                        uiState = uiState,
                        driverProfile = startup.profile,
                        viewModel = viewModel,
                    )
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun TateMainShell(
    uiState: TateUiState,
    driverProfile: DriverProfile,
    viewModel: MainViewModel,
) {
    var currentDestination by rememberSaveable { mutableStateOf(TateDestination.HOME) }
    val drawerState = rememberDrawerState(DrawerValue.Closed)
    val scope = rememberCoroutineScope()
    val snackbarHostState = remember { SnackbarHostState() }
    val paymentSavedMsg = appString(R.string.payment_saved_message)

    val lifecycleOwner = LocalLifecycleOwner.current
    androidx.compose.runtime.DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) {
                viewModel.runMidnightCatchUp()
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    androidx.compose.runtime.LaunchedEffect(currentDestination) {
        snackbarHostState.currentSnackbarData?.dismiss()
    }

    if (drawerState.isOpen) {
        BackHandler {
            scope.launch { drawerState.close() }
        }
    } else if (currentDestination != TateDestination.HOME) {
        BackHandler {
            currentDestination = TateDestination.HOME
        }
    }

    val barDestinations = remember { TateDestination.entries.filter { it.showInBottomBar } }

    ModalNavigationDrawer(
        drawerState = drawerState,
        drawerContent = {
            ModalDrawerSheet(
                modifier = Modifier.width(300.dp),
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxSize()
                        .verticalScroll(rememberScrollState()),
                ) {
                    Column(modifier = Modifier.padding(horizontal = 16.dp, vertical = 20.dp)) {
                        TateBrandHeader(logoSize = 52.dp, centered = false)
                        Spacer(Modifier.height(10.dp))
                        Text(
                            text = driverProfile.driverName,
                            style = MaterialTheme.typography.titleSmall,
                            color = MaterialTheme.colorScheme.primary,
                        )
                        if (driverProfile.vehiclePlate.isNotBlank() || driverProfile.vehicleModel.isNotBlank()) {
                            Text(
                                text = listOf(driverProfile.vehicleModel, driverProfile.vehiclePlate)
                                    .filter { it.isNotBlank() }
                                    .joinToString(" • "),
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }
                    HorizontalDivider(modifier = Modifier.padding(bottom = 8.dp))

                    TateDestination.entries.forEach { dest ->
                        val selected = currentDestination == dest
                        NavigationDrawerItem(
                            label = { Text(appString(dest.labelRes)) },
                            selected = selected,
                            onClick = {
                                currentDestination = dest
                                scope.launch { drawerState.close() }
                            },
                            icon = {
                                Icon(
                                    imageVector = if (selected) dest.selectedIcon else dest.unselectedIcon,
                                    contentDescription = null,
                                )
                            },
                            modifier = Modifier
                                .padding(NavigationDrawerItemDefaults.ItemPadding)
                                .testTag("drawer_${dest.testTag}"),
                        )
                    }
                    Spacer(Modifier.height(12.dp))
                }
            }
        },
    ) {
        BoxWithConstraints(modifier = Modifier.fillMaxSize()) {
            val useRail = maxWidth >= 600.dp

            Scaffold(
                contentWindowInsets = WindowInsets.safeDrawing,
                snackbarHost = { SnackbarHost(snackbarHostState) },
                topBar = {
                    CenterAlignedTopAppBar(
                        title = {
                            Text(
                                text = if (currentDestination == TateDestination.HOME) {
                                    appString(R.string.app_name)
                                } else {
                                    appString(currentDestination.labelRes)
                                },
                                style = MaterialTheme.typography.titleLarge,
                            )
                        },
                        navigationIcon = {
                            IconButton(
                                onClick = { scope.launch { drawerState.open() } },
                                modifier = Modifier.testTag("open_drawer_button"),
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.Menu,
                                    contentDescription = appString(R.string.menu_open_drawer),
                                )
                            }
                        },
                    )
                },
                bottomBar = {
                    if (!useRail) {
                        NavigationBar {
                            barDestinations.forEach { dest ->
                                val selected = currentDestination == dest
                                NavigationBarItem(
                                    selected = selected,
                                    onClick = { currentDestination = dest },
                                    icon = {
                                        Icon(
                                            imageVector = if (selected) dest.selectedIcon else dest.unselectedIcon,
                                            contentDescription = appString(dest.labelRes),
                                        )
                                    },
                                    label = { Text(appString(dest.labelRes)) },
                                    modifier = Modifier.testTag(dest.testTag),
                                )
                            }
                        }
                    }
                },
            ) { innerPadding ->
                Row(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(innerPadding),
                ) {
                    if (useRail) {
                        NavigationRail(
                            modifier = Modifier.verticalScroll(rememberScrollState()),
                        ) {
                            TateDestination.entries.forEach { dest ->
                                val selected = currentDestination == dest
                                NavigationRailItem(
                                    selected = selected,
                                    onClick = { currentDestination = dest },
                                    icon = {
                                        Icon(
                                            imageVector = if (selected) dest.selectedIcon else dest.unselectedIcon,
                                            contentDescription = appString(dest.labelRes),
                                        )
                                    },
                                    label = { Text(appString(dest.labelRes)) },
                                    modifier = Modifier.testTag("rail_${dest.testTag}"),
                                )
                            }
                        }
                    }

                    Box(modifier = Modifier.weight(1f).fillMaxSize()) {
                        when (currentDestination) {
                            TateDestination.HOME -> HomeScreen(
                                activeTrip = uiState.activeTrip,
                                allTransactionsCountZero = uiState.transactions.isEmpty(),
                                filteredTransactions = uiState.filteredTransactions,
                                filter = uiState.transactionFilter,
                                thresholdEtb = uiState.settings.telebirrThresholdEtb,
                                language = uiState.settings.language,
                                calendarSystem = uiState.settings.calendarSystem,
                                onSearchQueryChanged = viewModel::updateSearchQuery,
                                onPaymentFilterChanged = viewModel::updatePaymentFilterMode,
                                onDateRangeChanged = viewModel::updateDateRangeFilter,
                                onClearFilters = viewModel::clearTransactionFilters,
                                onStartNewTrip = viewModel::startNewTrip,
                                onUpdateTripLabel = viewModel::updateTripLabel,
                                onAddQuickCash = { amount, name, phone, note, timestamp ->
                                    viewModel.addCashPayment(
                                        amountEtb = amount,
                                        note = note,
                                        passengerName = name,
                                        passengerPhone = phone,
                                        timestamp = timestamp,
                                    )
                                    scope.launch {
                                        snackbarHostState.showSnackbar(paymentSavedMsg)
                                    }
                                },
                                onUpdateManualPayment = { id, amount, note, name, phone, timestamp, txId ->
                                    viewModel.updateCashPayment(
                                        transactionId = id,
                                        amountEtb = amount,
                                        note = note,
                                        passengerName = name,
                                        passengerPhone = phone,
                                        timestamp = timestamp,
                                        telebirrTxId = txId,
                                    )
                                },
                                onDeleteManualPayment = viewModel::deleteCashPayment,
                            )

                            TateDestination.ADD_PAYMENT -> AddPaymentScreen(
                                activeTrip = uiState.activeTrip,
                                thresholdEtb = uiState.settings.telebirrThresholdEtb,
                                language = uiState.settings.language,
                                calendarSystem = uiState.settings.calendarSystem,
                                manualPaymentError = uiState.manualPaymentError,
                                onClearError = viewModel::clearManualPaymentError,
                                onSaveCashPayment = { amount, name, phone, note, timestamp ->
                                    viewModel.addCashPayment(
                                        amountEtb = amount,
                                        note = note,
                                        passengerName = name,
                                        passengerPhone = phone,
                                        timestamp = timestamp,
                                    )
                                    currentDestination = TateDestination.HOME
                                    scope.launch {
                                        snackbarHostState.showSnackbar(paymentSavedMsg)
                                    }
                                },
                                onSaveManualTelebirrPayment = { amount, name, phone, txId, note, timestamp ->
                                    viewModel.addManualTelebirrPayment(
                                        amountEtb = amount,
                                        passengerName = name,
                                        passengerPhone = phone,
                                        transactionId = txId,
                                        note = note,
                                        timestamp = timestamp,
                                        onSuccess = {
                                            currentDestination = TateDestination.HOME
                                            scope.launch {
                                                snackbarHostState.showSnackbar(paymentSavedMsg)
                                            }
                                        },
                                    )
                                },
                            )

                            TateDestination.TRIPS -> TripsScreen(
                                trips = uiState.trips,
                                language = uiState.settings.language,
                                calendarSystem = uiState.settings.calendarSystem,
                                onStartNewTrip = viewModel::startNewTrip,
                                onUpdateTripLabel = viewModel::updateTripLabel,
                            )

                            TateDestination.REPORTS -> ReportsScreen(
                                securityState = uiState.securityState,
                                dailyReports = uiState.dailyReports,
                                analytics = uiState.reportAnalytics,
                                selectedCategory = uiState.selectedReportCategory,
                                startDayKey = uiState.reportStartDayKey,
                                endDayKey = uiState.reportEndDayKey,
                                driverProfile = driverProfile,
                                language = uiState.settings.language,
                                calendarSystem = uiState.settings.calendarSystem,
                                securityError = uiState.securityError,
                                onSelectCategory = viewModel::selectReportCategory,
                                onDateRangeChanged = viewModel::updateReportDateRange,
                                onClearDateRange = viewModel::clearReportDateRange,
                                onUnlockWithPin = viewModel::unlockWithPin,
                                onUnlockWithRecoveryCode = viewModel::unlockWithRecoveryCode,
                                onRecoverWithCodeAndNewPin = { code, newPin ->
                                    viewModel.recoverWithRecoveryCodeAndSetNewPin(code, newPin)
                                },
                                onUnlockBiometricSuccess = viewModel::unlockAfterBiometricSuccess,
                                onClearError = viewModel::clearSecurityError,
                                onLockReports = viewModel::lockReports,
                                onResetLostSecurity = viewModel::resetLostSecurity,
                            )

                            TateDestination.SETTINGS -> SettingsScreen(
                                driverProfile = driverProfile,
                                settings = uiState.settings,
                                securityState = uiState.securityState,
                                securityError = uiState.securityError,
                                generatedRecoveryCode = uiState.generatedRecoveryCode,
                                activationError = uiState.activationError,
                                onSaveDriverProfile = viewModel::saveDriverProfile,
                                onLanguageChanged = viewModel::updateLanguage,
                                onCalendarChanged = viewModel::updateCalendarSystem,
                                onThemeChanged = viewModel::updateThemeMode,
                                onUpdateThreshold = viewModel::updateTelebirrThreshold,
                                onUpdateAlertPreferences = viewModel::updateAlertPreferences,
                                onEnableReportProtection = viewModel::enableReportProtection,
                                onChangeReportPin = viewModel::changeReportPin,
                                onRegenerateRecoveryCode = viewModel::regenerateRecoveryCode,
                                onClearSecurityError = viewModel::clearSecurityError,
                                onDismissRecoveryCode = viewModel::dismissRecoveryCodeBanner,
                                onSetBiometricEnabled = viewModel::setBiometricEnabled,
                                onDisableReportProtection = viewModel::disableReportProtection,
                                onVerifyActivation = viewModel::verifyActivationToken,
                                onClearActivationError = viewModel::clearActivationError,
                            )

                            TateDestination.HELP -> HelpScreen()

                            TateDestination.ABOUT -> AboutScreen(settings = uiState.settings)
                        }
                    }
                }
            }
        }
    }
}
