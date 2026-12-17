package com.example.ui.screens

import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.TrendingDown
import androidx.compose.material.icons.automirrored.rounded.TrendingUp
import androidx.compose.material.icons.rounded.Assessment
import androidx.compose.material.icons.rounded.CalendarMonth
import androidx.compose.material.icons.rounded.DateRange
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.Fingerprint
import androidx.compose.material.icons.rounded.Key
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material.icons.rounded.Payments
import androidx.compose.material.icons.rounded.PhoneAndroid
import androidx.compose.material.icons.rounded.PictureAsPdf
import androidx.compose.material.icons.rounded.Route
import androidx.compose.material.icons.rounded.Share
import androidx.compose.material.icons.rounded.TableChart
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.AssistChip
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.fragment.app.FragmentActivity
import com.example.R
import com.example.domain.calendar.EthiopicCalendarConverter
import com.example.domain.model.AppLanguage
import com.example.domain.model.CalendarSystem
import com.example.domain.model.DailyReportSummary
import com.example.domain.model.DriverProfile
import com.example.domain.model.ExportFormat
import com.example.domain.model.ReportAnalytics
import com.example.domain.model.ReportBucketSummary
import com.example.domain.model.ReportCategory
import com.example.domain.model.ReportSecurityState
import com.example.platform.BiometricAuthHelper
import com.example.platform.export.ReportExportManager
import com.example.ui.appString
import com.example.ui.components.IncomeComparisonChart
import com.example.ui.components.PassengerCountChart
import com.example.ui.components.TateDateRangePickerDialog
import com.example.ui.theme.TateCrimsonLight
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlin.math.roundToInt

@Composable
fun ReportsScreen(
    securityState: ReportSecurityState,
    dailyReports: List<DailyReportSummary>,
    analytics: ReportAnalytics,
    selectedCategory: ReportCategory,
    startDayKey: String?,
    endDayKey: String?,
    driverProfile: DriverProfile?,
    language: AppLanguage,
    calendarSystem: CalendarSystem,
    securityError: String?,
    onSelectCategory: (ReportCategory) -> Unit,
    onDateRangeChanged: (String?, String?) -> Unit,
    onClearDateRange: () -> Unit,
    onUnlockWithPin: (String) -> Unit,
    onUnlockWithRecoveryCode: (String) -> Unit,
    onRecoverWithCodeAndNewPin: (recoveryCode: String, newPin: String) -> Unit,
    onUnlockBiometricSuccess: () -> Unit,
    onClearError: () -> Unit,
    onLockReports: () -> Unit,
    onResetLostSecurity: () -> Unit,
    modifier: Modifier = Modifier,
) {
    if (securityState.isProtectionEnabled && !securityState.isUnlocked) {
        ReportsLockGate(
            biometricEnabled = securityState.biometricEnabled,
            securityError = securityError,
            onUnlockWithPin = onUnlockWithPin,
            onRecoverWithCodeAndNewPin = onRecoverWithCodeAndNewPin,
            onUnlockBiometricSuccess = onUnlockBiometricSuccess,
            onClearError = onClearError,
            onResetLostSecurity = onResetLostSecurity,
            modifier = modifier,
        )
    } else {
        ReportsContent(
            isProtectionEnabled = securityState.isProtectionEnabled,
            dailyReports = dailyReports,
            analytics = analytics,
            selectedCategory = selectedCategory,
            startDayKey = startDayKey,
            endDayKey = endDayKey,
            driverProfile = driverProfile,
            language = language,
            calendarSystem = calendarSystem,
            onSelectCategory = onSelectCategory,
            onDateRangeChanged = onDateRangeChanged,
            onClearDateRange = onClearDateRange,
            onLockReports = onLockReports,
            modifier = modifier,
        )
    }
}

@Composable
private fun ReportsLockGate(
    biometricEnabled: Boolean,
    securityError: String?,
    onUnlockWithPin: (String) -> Unit,
    onRecoverWithCodeAndNewPin: (recoveryCode: String, newPin: String) -> Unit,
    onUnlockBiometricSuccess: () -> Unit,
    onClearError: () -> Unit,
    onResetLostSecurity: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    val activity = context as? FragmentActivity
    val canBiometric = remember(context) { BiometricAuthHelper.canUseBiometrics(context) }

    var useRecoveryMode by remember { mutableStateOf(false) }
    var pinInput by remember { mutableStateOf("") }
    var recoveryCodeInput by remember { mutableStateOf("") }
    var recoveryNewPin by remember { mutableStateOf("") }
    var recoveryConfirmPin by remember { mutableStateOf("") }
    var recoveryPinValidationError by remember { mutableStateOf(false) }
    var showResetConfirm by remember { mutableStateOf(false) }
    var autoPromptedBiometric by remember { mutableStateOf(false) }

    val biometricTitle = appString(R.string.report_biometric_prompt_title)
    val biometricSubtitle = appString(R.string.report_biometric_prompt_subtitle)
    val cancelLabel = appString(R.string.action_cancel)

    androidx.compose.runtime.LaunchedEffect(biometricEnabled, canBiometric, activity) {
        if (biometricEnabled && canBiometric && activity != null && !autoPromptedBiometric) {
            autoPromptedBiometric = true
            BiometricAuthHelper.authenticate(
                activity = activity,
                title = biometricTitle,
                subtitle = biometricSubtitle,
                negativeButtonText = cancelLabel,
                onSuccess = onUnlockBiometricSuccess,
                onErrorOrCancel = {},
            )
        }
    }

    Box(
        modifier = modifier.fillMaxSize(),
        contentAlignment = Alignment.Center,
    ) {
        Column(
            modifier = Modifier
                .widthIn(max = 480.dp)
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .padding(24.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            Surface(
                modifier = Modifier.size(72.dp),
                shape = MaterialTheme.shapes.large,
                color = MaterialTheme.colorScheme.primaryContainer,
            ) {
                Box(contentAlignment = Alignment.Center) {
                    Icon(
                        imageVector = Icons.Rounded.Lock,
                        contentDescription = null,
                        modifier = Modifier.size(36.dp),
                        tint = MaterialTheme.colorScheme.onPrimaryContainer,
                    )
                }
            }

            Text(
                text = appString(R.string.reports_locked_title),
                style = MaterialTheme.typography.headlineMedium,
                textAlign = TextAlign.Center,
            )
            Text(
                text = if (useRecoveryMode) {
                    appString(R.string.recovery_mode_subtitle)
                } else {
                    appString(R.string.reports_locked_subtitle)
                },
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                textAlign = TextAlign.Center,
            )

            if (!useRecoveryMode) {
                OutlinedTextField(
                    value = pinInput,
                    onValueChange = {
                        pinInput = it
                        if (securityError != null) onClearError()
                    },
                    label = { Text(appString(R.string.pin_input_label)) },
                    visualTransformation = PasswordVisualTransformation(),
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.NumberPassword),
                    isError = securityError == "pin",
                    supportingText = if (securityError == "pin") {
                        { Text(appString(R.string.invalid_pin_error)) }
                    } else {
                        null
                    },
                    singleLine = true,
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("reports_unlock_input"),
                )

                Button(
                    onClick = { onUnlockWithPin(pinInput) },
                    enabled = pinInput.isNotBlank(),
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(50.dp)
                        .testTag("reports_unlock_button"),
                ) {
                    Text(appString(R.string.action_unlock))
                }
            } else {
                OutlinedTextField(
                    value = recoveryCodeInput,
                    onValueChange = {
                        recoveryCodeInput = it
                        if (securityError != null) onClearError()
                    },
                    label = { Text(appString(R.string.recovery_code_input_label)) },
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Ascii),
                    isError = securityError == "recovery",
                    supportingText = if (securityError == "recovery") {
                        { Text(appString(R.string.invalid_recovery_error)) }
                    } else {
                        null
                    },
                    singleLine = true,
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("reports_recovery_code_input"),
                )

                OutlinedTextField(
                    value = recoveryNewPin,
                    onValueChange = {
                        recoveryNewPin = it
                        if (recoveryPinValidationError) recoveryPinValidationError = false
                    },
                    label = { Text(appString(R.string.new_pin_label)) },
                    visualTransformation = PasswordVisualTransformation(),
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.NumberPassword),
                    singleLine = true,
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("reports_recovery_new_pin_input"),
                )

                OutlinedTextField(
                    value = recoveryConfirmPin,
                    onValueChange = {
                        recoveryConfirmPin = it
                        if (recoveryPinValidationError) recoveryPinValidationError = false
                    },
                    label = { Text(appString(R.string.confirm_new_pin_label)) },
                    visualTransformation = PasswordVisualTransformation(),
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.NumberPassword),
                    isError = recoveryPinValidationError,
                    supportingText = if (recoveryPinValidationError) {
                        { Text(appString(R.string.setup_pin_error)) }
                    } else {
                        null
                    },
                    singleLine = true,
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("reports_recovery_confirm_pin_input"),
                )

                Button(
                    onClick = {
                        if (recoveryNewPin.length < 4 || recoveryNewPin != recoveryConfirmPin) {
                            recoveryPinValidationError = true
                        } else {
                            onRecoverWithCodeAndNewPin(recoveryCodeInput, recoveryNewPin)
                        }
                    },
                    enabled = recoveryCodeInput.isNotBlank() && recoveryNewPin.isNotBlank() && recoveryConfirmPin.isNotBlank(),
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(50.dp)
                        .testTag("reports_unlock_button"),
                ) {
                    Text(appString(R.string.action_recover_and_set_pin))
                }
            }

            if (biometricEnabled && canBiometric && activity != null) {
                OutlinedButton(
                    onClick = {
                        BiometricAuthHelper.authenticate(
                            activity = activity,
                            title = biometricTitle,
                            subtitle = biometricSubtitle,
                            negativeButtonText = cancelLabel,
                            onSuccess = onUnlockBiometricSuccess,
                            onErrorOrCancel = {},
                        )
                    },
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(50.dp)
                        .testTag("reports_biometric_button"),
                ) {
                    Icon(Icons.Rounded.Fingerprint, contentDescription = null)
                    Spacer(Modifier.width(8.dp))
                    Text(appString(R.string.action_use_biometric))
                }
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                TextButton(
                    onClick = {
                        useRecoveryMode = !useRecoveryMode
                        pinInput = ""
                        recoveryCodeInput = ""
                        recoveryNewPin = ""
                        recoveryConfirmPin = ""
                        recoveryPinValidationError = false
                        onClearError()
                    },
                    modifier = Modifier.testTag("toggle_recovery_mode_button"),
                ) {
                    Icon(Icons.Rounded.Key, contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(Modifier.width(4.dp))
                    Text(
                        if (useRecoveryMode) {
                            appString(R.string.action_use_pin)
                        } else {
                            appString(R.string.action_use_recovery_code)
                        }
                    )
                }

                TextButton(
                    onClick = { showResetConfirm = true },
                    modifier = Modifier.testTag("forgot_both_button"),
                ) {
                    Text(
                        text = appString(R.string.action_forgot_both),
                        color = MaterialTheme.colorScheme.error,
                    )
                }
            }
        }
    }

    if (showResetConfirm) {
        AlertDialog(
            onDismissRequest = { showResetConfirm = false },
            title = { Text(appString(R.string.reset_security_title)) },
            text = { Text(appString(R.string.reset_security_warning)) },
            confirmButton = {
                Button(
                    onClick = {
                        showResetConfirm = false
                        onResetLostSecurity()
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.error),
                    modifier = Modifier.testTag("confirm_reset_security_button"),
                ) {
                    Text(appString(R.string.action_reset_permanently))
                }
            },
            dismissButton = {
                TextButton(onClick = { showResetConfirm = false }) {
                    Text(appString(R.string.action_cancel))
                }
            },
        )
    }
}

@Composable
private fun ReportsContent(
    isProtectionEnabled: Boolean,
    dailyReports: List<DailyReportSummary>,
    analytics: ReportAnalytics,
    selectedCategory: ReportCategory,
    startDayKey: String?,
    endDayKey: String?,
    driverProfile: DriverProfile?,
    language: AppLanguage,
    calendarSystem: CalendarSystem,
    onSelectCategory: (ReportCategory) -> Unit,
    onDateRangeChanged: (String?, String?) -> Unit,
    onClearDateRange: () -> Unit,
    onLockReports: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val currency = appString(R.string.currency_etb)
    val exportSavedMsg = appString(R.string.export_saved_success)
    val exportFailedMsg = appString(R.string.export_failed_error)
    val exportChooserTitle = appString(R.string.export_dialog_title)

    var showDateRangeDialog by remember { mutableStateOf(false) }
    var pendingExportFormat by remember { mutableStateOf<ExportFormat?>(null) }

    val savePdfLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.CreateDocument("application/pdf"),
    ) { uri ->
        if (uri != null) {
            scope.launch {
                val ok = withContext(Dispatchers.IO) {
                    runCatching {
                        ReportExportManager.writeToUri(
                            context = context,
                            uri = uri,
                            format = ExportFormat.PDF,
                            analytics = analytics,
                            driverProfile = driverProfile,
                            calendarSystem = calendarSystem,
                            language = language,
                        )
                    }.getOrDefault(false)
                }
                Toast.makeText(
                    context,
                    if (ok) exportSavedMsg else exportFailedMsg,
                    Toast.LENGTH_SHORT,
                ).show()
            }
        }
    }

    val saveExcelLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.CreateDocument("application/vnd.openxmlformats-officedocument.spreadsheetml.sheet"),
    ) { uri ->
        if (uri != null) {
            scope.launch {
                val ok = withContext(Dispatchers.IO) {
                    runCatching {
                        ReportExportManager.writeToUri(
                            context = context,
                            uri = uri,
                            format = ExportFormat.EXCEL,
                            analytics = analytics,
                            driverProfile = driverProfile,
                            calendarSystem = calendarSystem,
                            language = language,
                        )
                    }.getOrDefault(false)
                }
                Toast.makeText(
                    context,
                    if (ok) exportSavedMsg else exportFailedMsg,
                    Toast.LENGTH_SHORT,
                ).show()
            }
        }
    }

    val unavailableProtectedDays = remember(dailyReports, selectedCategory) {
        if (selectedCategory == ReportCategory.DAILY) {
            dailyReports.filter { !it.isAccessible }
        } else {
            emptyList()
        }
    }

    val hasAnyContent = analytics.buckets.isNotEmpty() || unavailableProtectedDays.isNotEmpty()

    Box(
        modifier = modifier.fillMaxSize(),
        contentAlignment = Alignment.TopCenter,
    ) {
        Column(
            modifier = Modifier
                .widthIn(max = 720.dp)
                .fillMaxSize(),
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 20.dp, vertical = 12.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Text(
                    text = appString(R.string.reports_title),
                    style = MaterialTheme.typography.headlineMedium,
                )
                if (isProtectionEnabled) {
                    OutlinedButton(
                        onClick = onLockReports,
                        modifier = Modifier.testTag("lock_reports_button"),
                    ) {
                        Icon(Icons.Rounded.Lock, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(6.dp))
                        Text(appString(R.string.action_lock_reports))
                    }
                }
            }

            // 5 Report Category Tabs
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState())
                    .padding(horizontal = 16.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                val categories = listOf(
                    ReportCategory.DAILY to (R.string.report_cat_daily to "report_tab_daily"),
                    ReportCategory.WEEKLY to (R.string.report_cat_weekly to "report_tab_weekly"),
                    ReportCategory.MONTHLY to (R.string.report_cat_monthly to "report_tab_monthly"),
                    ReportCategory.YEARLY to (R.string.report_cat_yearly to "report_tab_yearly"),
                    ReportCategory.TRIP to (R.string.report_cat_trip to "report_tab_trip"),
                )
                categories.forEach { (cat, meta) ->
                    FilterChip(
                        selected = selectedCategory == cat,
                        onClick = { onSelectCategory(cat) },
                        label = { Text(appString(meta.first)) },
                        modifier = Modifier.testTag(meta.second),
                    )
                }
            }

            // Date Range Filter + Calendar Badge + Export Actions
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState())
                    .padding(horizontal = 16.dp, vertical = 6.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                val calLabel = if (calendarSystem == CalendarSystem.ETHIOPIAN) {
                    appString(R.string.calendar_ethiopian)
                } else {
                    appString(R.string.calendar_gregorian)
                }
                Surface(
                    color = MaterialTheme.colorScheme.secondaryContainer,
                    shape = MaterialTheme.shapes.small,
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(5.dp),
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.CalendarMonth,
                            contentDescription = null,
                            modifier = Modifier.size(15.dp),
                            tint = MaterialTheme.colorScheme.onSecondaryContainer,
                        )
                        Text(
                            text = calLabel,
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.onSecondaryContainer,
                        )
                    }
                }

                val dateRangeActive = startDayKey != null || endDayKey != null
                val dateLabel = if (dateRangeActive) {
                    val s = startDayKey?.let { EthiopicCalendarConverter.formatDayKeyShort(it, calendarSystem, language) } ?: ""
                    val e = endDayKey?.let { EthiopicCalendarConverter.formatDayKeyShort(it, calendarSystem, language) } ?: s
                    if (s == e) s else "$s – $e"
                } else {
                    appString(R.string.filter_date_range)
                }
                FilterChip(
                    selected = dateRangeActive,
                    onClick = { showDateRangeDialog = true },
                    leadingIcon = { Icon(Icons.Rounded.DateRange, contentDescription = null, modifier = Modifier.size(16.dp)) },
                    label = { Text(dateLabel, maxLines = 1, overflow = TextOverflow.Ellipsis) },
                    modifier = Modifier.testTag("report_date_range_chip"),
                )
                if (dateRangeActive) {
                    AssistChip(
                        onClick = onClearDateRange,
                        label = { Text(appString(R.string.filter_clear)) },
                        modifier = Modifier.testTag("report_clear_date_range_chip"),
                    )
                }

                AssistChip(
                    onClick = { pendingExportFormat = ExportFormat.PDF },
                    leadingIcon = { Icon(Icons.Rounded.PictureAsPdf, contentDescription = null, modifier = Modifier.size(16.dp)) },
                    label = { Text(appString(R.string.export_pdf_button)) },
                    modifier = Modifier.testTag("export_pdf_button"),
                )
                AssistChip(
                    onClick = { pendingExportFormat = ExportFormat.EXCEL },
                    leadingIcon = { Icon(Icons.Rounded.TableChart, contentDescription = null, modifier = Modifier.size(16.dp)) },
                    label = { Text(appString(R.string.export_excel_button)) },
                    modifier = Modifier.testTag("export_excel_button"),
                )
            }

            if (!hasAnyContent) {
                Box(
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxWidth()
                        .padding(32.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    Column(
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Assessment,
                            contentDescription = null,
                            modifier = Modifier.size(56.dp),
                            tint = MaterialTheme.colorScheme.primary.copy(alpha = 0.65f),
                        )
                        Text(
                            text = appString(R.string.report_empty),
                            style = MaterialTheme.typography.titleMedium,
                            textAlign = TextAlign.Center,
                        )
                    }
                }
            } else {
                LazyColumn(
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxWidth()
                        .testTag("reports_list"),
                    contentPadding = PaddingValues(horizontal = 16.dp, vertical = 8.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    item(key = "summary_card") {
                        ReportSummaryCard(
                            analytics = analytics,
                            language = language,
                            calendarSystem = calendarSystem,
                            currency = currency,
                        )
                    }

                    item(key = "income_chart") {
                        IncomeComparisonChart(buckets = analytics.buckets)
                    }

                    item(key = "passenger_chart") {
                        PassengerCountChart(buckets = analytics.buckets)
                    }

                    item(key = "breakdown_header") {
                        val headerText = when (selectedCategory) {
                            ReportCategory.DAILY -> appString(R.string.report_daily_breakdown)
                            ReportCategory.WEEKLY -> appString(R.string.report_weekly_breakdown)
                            ReportCategory.MONTHLY -> appString(R.string.report_monthly_breakdown)
                            ReportCategory.YEARLY -> appString(R.string.report_yearly_breakdown)
                            ReportCategory.TRIP -> appString(R.string.report_trip_breakdown)
                        }
                        Text(
                            text = headerText,
                            style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.SemiBold),
                            modifier = Modifier.padding(top = 6.dp, start = 4.dp),
                        )
                    }

                    items(analytics.buckets, key = { "${selectedCategory.name}_${it.key}" }) { bucket ->
                        ReportBucketCard(
                            category = selectedCategory,
                            bucket = bucket,
                            currency = currency,
                        )
                    }

                    items(unavailableProtectedDays, key = { "protected_${it.dayKey}" }) { day ->
                        UnavailableDailyReportCard(
                            summary = day,
                            language = language,
                            calendarSystem = calendarSystem,
                        )
                    }
                }
            }
        }
    }

    if (showDateRangeDialog) {
        TateDateRangePickerDialog(
            onDismiss = { showDateRangeDialog = false },
            onRangeSelected = { start, end ->
                onDateRangeChanged(start, end)
                showDateRangeDialog = false
            },
        )
    }

    pendingExportFormat?.let { format ->
        val fileName = remember(analytics, format) {
            ReportExportManager.suggestedFileName(analytics, format)
        }
        AlertDialog(
            onDismissRequest = { pendingExportFormat = null },
            title = { Text(appString(R.string.export_dialog_title)) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text(
                        text = fileName,
                        style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.SemiBold),
                    )
                    Text(
                        text = "${appString(R.string.report_combined_income)}: ${EthiopicCalendarConverter.formatEtb(analytics.totalIncomeEtb)} $currency  •  ${appString(R.string.report_passengers_count, analytics.passengerCount)}",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    Button(
                        onClick = {
                            pendingExportFormat = null
                            when (format) {
                                ExportFormat.PDF -> savePdfLauncher.launch(fileName)
                                ExportFormat.EXCEL -> saveExcelLauncher.launch(fileName)
                            }
                        },
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(48.dp)
                            .testTag("export_save_device_button"),
                    ) {
                        Icon(Icons.Rounded.Download, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(8.dp))
                        Text(appString(R.string.export_save_device))
                    }
                    OutlinedButton(
                        onClick = {
                            pendingExportFormat = null
                            scope.launch {
                                val file = withContext(Dispatchers.IO) {
                                    runCatching {
                                        ReportExportManager.exportToCacheFile(
                                            context = context,
                                            format = format,
                                            analytics = analytics,
                                            driverProfile = driverProfile,
                                            calendarSystem = calendarSystem,
                                            language = language,
                                        )
                                    }.getOrNull()
                                }
                                if (file != null) {
                                    val shareIntent = ReportExportManager.buildShareIntent(
                                        context = context,
                                        file = file,
                                        format = format,
                                        chooserTitle = exportChooserTitle,
                                    )
                                    runCatching { context.startActivity(shareIntent) }
                                } else {
                                    Toast.makeText(context, exportFailedMsg, Toast.LENGTH_SHORT).show()
                                }
                            }
                        },
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(48.dp)
                            .testTag("export_share_button"),
                    ) {
                        Icon(Icons.Rounded.Share, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(8.dp))
                        Text(appString(R.string.export_share))
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = { pendingExportFormat = null }) {
                    Text(appString(R.string.action_cancel))
                }
            },
        )
    }
}

@Composable
private fun ReportSummaryCard(
    analytics: ReportAnalytics,
    language: AppLanguage,
    calendarSystem: CalendarSystem,
    currency: String,
) {
    Card(
        modifier = Modifier
            .fillMaxWidth()
            .testTag("report_summary_card"),
        colors = CardDefaults.cardColors(
            containerColor = MaterialTheme.colorScheme.primaryContainer,
        ),
        shape = MaterialTheme.shapes.large,
    ) {
        Column(
            modifier = Modifier.padding(18.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Text(
                text = appString(R.string.report_combined_income),
                style = MaterialTheme.typography.labelLarge,
                color = MaterialTheme.colorScheme.onPrimaryContainer.copy(alpha = 0.8f),
            )
            Text(
                text = "${EthiopicCalendarConverter.formatEtb(analytics.totalIncomeEtb)} $currency",
                style = MaterialTheme.typography.displaySmall,
                color = MaterialTheme.colorScheme.onPrimaryContainer,
                modifier = Modifier.testTag("report_total_revenue_value"),
            )

            // 2x2 KPI metrics
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                MetricPill(
                    label = appString(R.string.report_total_passengers),
                    value = analytics.passengerCount.toString(),
                    modifier = Modifier.weight(1f),
                    testTag = "report_passenger_count_value",
                )
                MetricPill(
                    label = appString(R.string.report_transaction_count),
                    value = analytics.transactionCount.toString(),
                    modifier = Modifier.weight(1f),
                    testTag = "report_transaction_count_value",
                )
            }
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                MetricPill(
                    label = appString(R.string.report_avg_per_passenger),
                    value = "${EthiopicCalendarConverter.formatEtb(analytics.averagePerPassengerEtb)} $currency",
                    modifier = Modifier.weight(1f),
                    testTag = "report_avg_per_passenger_value",
                )
                MetricPill(
                    label = appString(R.string.report_total_trips),
                    value = analytics.tripCount.toString(),
                    modifier = Modifier.weight(1f),
                    testTag = "report_total_trips_value",
                )
            }

            HorizontalDivider(
                color = MaterialTheme.colorScheme.onPrimaryContainer.copy(alpha = 0.16f),
            )

            // Income Breakdown (Payment Methods Separately)
            Text(
                text = appString(R.string.report_income_breakdown),
                style = MaterialTheme.typography.labelLarge,
                color = MaterialTheme.colorScheme.onPrimaryContainer,
            )

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Surface(
                    modifier = Modifier
                        .weight(1f)
                        .testTag("report_telebirr_breakdown"),
                    color = MaterialTheme.colorScheme.surface.copy(alpha = 0.8f),
                    shape = MaterialTheme.shapes.medium,
                ) {
                    Column(
                        modifier = Modifier.padding(12.dp),
                        verticalArrangement = Arrangement.spacedBy(4.dp),
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                        ) {
                            Icon(
                                Icons.Rounded.PhoneAndroid,
                                contentDescription = null,
                                modifier = Modifier.size(16.dp),
                                tint = MaterialTheme.colorScheme.tertiary,
                            )
                            Text(
                                text = "${appString(R.string.report_telebirr_total)} (${analytics.telebirrSharePercent.roundToInt()}%)",
                                style = MaterialTheme.typography.labelMedium,
                                color = MaterialTheme.colorScheme.tertiary,
                            )
                        }
                        Text(
                            text = "${EthiopicCalendarConverter.formatEtb(analytics.telebirrAmountEtb)} $currency",
                            style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold),
                        )
                        Text(
                            text = appString(R.string.report_tx_count_short, analytics.telebirrCount),
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }

                Surface(
                    modifier = Modifier
                        .weight(1f)
                        .testTag("report_cash_breakdown"),
                    color = MaterialTheme.colorScheme.surface.copy(alpha = 0.8f),
                    shape = MaterialTheme.shapes.medium,
                ) {
                    Column(
                        modifier = Modifier.padding(12.dp),
                        verticalArrangement = Arrangement.spacedBy(4.dp),
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                        ) {
                            Icon(
                                Icons.Rounded.Payments,
                                contentDescription = null,
                                modifier = Modifier.size(16.dp),
                                tint = MaterialTheme.colorScheme.secondary,
                            )
                            Text(
                                text = "${appString(R.string.report_cash_total)} (${analytics.cashSharePercent.roundToInt()}%)",
                                style = MaterialTheme.typography.labelMedium,
                                color = MaterialTheme.colorScheme.secondary,
                            )
                        }
                        Text(
                            text = "${EthiopicCalendarConverter.formatEtb(analytics.cashAmountEtb)} $currency",
                            style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold),
                        )
                        Text(
                            text = appString(R.string.report_tx_count_short, analytics.cashCount),
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
            }

            // Telebirr vs Cash split bar
            if (analytics.totalIncomeEtb > 0.0) {
                val tbWeight = (analytics.telebirrAmountEtb / analytics.totalIncomeEtb).toFloat().coerceIn(0f, 1f)
                val cashWeight = (1f - tbWeight).coerceIn(0f, 1f)
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(10.dp)
                        .clip(MaterialTheme.shapes.small)
                        .background(MaterialTheme.colorScheme.surface.copy(alpha = 0.5f)),
                ) {
                    if (tbWeight > 0f) {
                        Box(
                            modifier = Modifier
                                .weight(tbWeight)
                                .height(10.dp)
                                .background(MaterialTheme.colorScheme.tertiary),
                        )
                    }
                    if (cashWeight > 0f) {
                        Box(
                            modifier = Modifier
                                .weight(cashWeight)
                                .height(10.dp)
                                .background(MaterialTheme.colorScheme.secondary),
                        )
                    }
                }
            }

            // Highest & Lowest Income Days (where applicable)
            val highDay = analytics.highestIncomeDay
            val lowDay = analytics.lowestIncomeDay
            if (highDay != null && lowDay != null) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    DayExtremumPill(
                        icon = Icons.AutoMirrored.Rounded.TrendingUp,
                        iconTint = MaterialTheme.colorScheme.tertiary,
                        title = appString(R.string.report_highest_day),
                        dayLabel = EthiopicCalendarConverter.formatDayKey(highDay.dayKey, calendarSystem, language),
                        amountLabel = "${EthiopicCalendarConverter.formatEtb(highDay.totalAmountEtb)} $currency",
                        modifier = Modifier
                            .weight(1f)
                            .testTag("report_highest_day_card"),
                    )
                    DayExtremumPill(
                        icon = Icons.AutoMirrored.Rounded.TrendingDown,
                        iconTint = MaterialTheme.colorScheme.primary,
                        title = appString(R.string.report_lowest_day),
                        dayLabel = EthiopicCalendarConverter.formatDayKey(lowDay.dayKey, calendarSystem, language),
                        amountLabel = "${EthiopicCalendarConverter.formatEtb(lowDay.totalAmountEtb)} $currency",
                        modifier = Modifier
                            .weight(1f)
                            .testTag("report_lowest_day_card"),
                    )
                }
            }
        }
    }
}

@Composable
private fun MetricPill(
    label: String,
    value: String,
    modifier: Modifier = Modifier,
    testTag: String? = null,
) {
    Surface(
        modifier = modifier,
        color = MaterialTheme.colorScheme.surface.copy(alpha = 0.78f),
        shape = MaterialTheme.shapes.medium,
    ) {
        Column(
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
            verticalArrangement = Arrangement.spacedBy(2.dp),
        ) {
            Text(
                text = label,
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Text(
                text = value,
                style = MaterialTheme.typography.titleLarge.copy(fontWeight = FontWeight.Bold),
                color = MaterialTheme.colorScheme.onSurface,
                modifier = if (testTag != null) Modifier.testTag(testTag) else Modifier,
            )
        }
    }
}

@Composable
private fun DayExtremumPill(
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    iconTint: androidx.compose.ui.graphics.Color,
    title: String,
    dayLabel: String,
    amountLabel: String,
    modifier: Modifier = Modifier,
) {
    Surface(
        modifier = modifier,
        color = MaterialTheme.colorScheme.surface.copy(alpha = 0.78f),
        shape = MaterialTheme.shapes.medium,
    ) {
        Column(
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
            verticalArrangement = Arrangement.spacedBy(3.dp),
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                Icon(icon, contentDescription = null, modifier = Modifier.size(15.dp), tint = iconTint)
                Text(
                    text = title,
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            Text(
                text = amountLabel,
                style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold),
                color = MaterialTheme.colorScheme.onSurface,
            )
            Text(
                text = dayLabel,
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

@Composable
private fun ReportBucketCard(
    category: ReportCategory,
    bucket: ReportBucketSummary,
    currency: String,
) {
    val tag = if (category == ReportCategory.DAILY) {
        "daily_report_card_${bucket.key}"
    } else {
        "report_bucket_card_${category.name}_${bucket.key}"
    }
    Card(
        modifier = Modifier
            .fillMaxWidth()
            .testTag(tag),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        border = BorderStroke(
            width = if (bucket.isActive) 1.5.dp else 1.dp,
            color = if (bucket.isActive) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outline.copy(alpha = 0.45f),
        ),
        shape = MaterialTheme.shapes.medium,
    ) {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        if (bucket.isActive) {
                            Box(
                                modifier = Modifier
                                    .size(8.dp)
                                    .clip(CircleShape)
                                    .background(TateCrimsonLight),
                            )
                        }
                        Text(
                            text = bucket.title,
                            style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.SemiBold),
                        )
                    }
                    if (bucket.subtitle.isNotBlank()) {
                        Text(
                            text = bucket.subtitle,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
                Text(
                    text = "${EthiopicCalendarConverter.formatEtb(bucket.totalAmountEtb)} $currency",
                    style = MaterialTheme.typography.titleLarge.copy(fontWeight = FontWeight.Bold),
                    color = MaterialTheme.colorScheme.primary,
                )
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Text(
                    text = "${appString(R.string.report_passengers_count, bucket.passengerCount)}  •  ${appString(R.string.report_avg_per_passenger)}: ${EthiopicCalendarConverter.formatEtb(bucket.averagePerPassengerEtb)} $currency",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.weight(1f),
                )
                if (category != ReportCategory.TRIP) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(4.dp),
                    ) {
                        Icon(
                            Icons.Rounded.Route,
                            contentDescription = null,
                            modifier = Modifier.size(15.dp),
                            tint = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        Text(
                            text = "${appString(R.string.report_total_trips)}: ${bucket.tripCount}",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Text(
                    text = "${appString(R.string.badge_telebirr)}: ${EthiopicCalendarConverter.formatEtb(bucket.telebirrAmountEtb)} (${bucket.telebirrCount})",
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.tertiary,
                )
                Text(
                    text = "${appString(R.string.badge_cash)}: ${EthiopicCalendarConverter.formatEtb(bucket.cashAmountEtb)} (${bucket.cashCount})",
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.secondary,
                )
            }
        }
    }
}

@Composable
private fun UnavailableDailyReportCard(
    summary: DailyReportSummary,
    language: AppLanguage,
    calendarSystem: CalendarSystem,
) {
    val formattedDate = EthiopicCalendarConverter.formatDayKey(
        dayKey = summary.dayKey,
        calendarSystem = calendarSystem,
        language = language,
    )
    Card(
        modifier = Modifier
            .fillMaxWidth()
            .testTag("daily_report_card_${summary.dayKey}"),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.45f)),
        shape = MaterialTheme.shapes.medium,
    ) {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            Text(text = formattedDate, style = MaterialTheme.typography.titleMedium)
            Text(
                text = appString(R.string.report_protected_unavailable),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.error,
            )
        }
    }
}
