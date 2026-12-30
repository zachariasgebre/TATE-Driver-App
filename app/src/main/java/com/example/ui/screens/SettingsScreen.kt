package com.example.ui.screens

import android.Manifest
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.PowerManager
import android.provider.Settings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.VolumeUp
import androidx.compose.material.icons.rounded.BatteryChargingFull
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.Info
import androidx.compose.material.icons.rounded.NotificationsActive
import androidx.compose.material.icons.rounded.NotificationsOff
import androidx.compose.material.icons.rounded.Security
import androidx.compose.material.icons.rounded.Sms
import androidx.compose.material.icons.rounded.VerifiedUser
import androidx.compose.material.icons.rounded.Vibration
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.example.R
import com.example.domain.calendar.EthiopicCalendarConverter
import com.example.domain.model.AppLanguage
import com.example.domain.model.AppSettings
import com.example.domain.model.AppThemeMode
import com.example.domain.model.CalendarSystem
import com.example.domain.model.DriverProfile
import com.example.domain.model.ReportSecurityState
import com.example.platform.BiometricAuthHelper
import com.example.platform.SmsPermissionHelper
import com.example.platform.SmsPermissionStatus
import com.example.platform.TelebirrNotificationListenerService
import android.widget.Toast
import androidx.compose.foundation.layout.width
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.Share
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontFamily
import com.example.ui.appString

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun SettingsScreen(
    driverProfile: DriverProfile,
    settings: AppSettings,
    securityState: ReportSecurityState,
    securityError: String?,
    generatedRecoveryCode: String?,
    activationError: Boolean,
    onSaveDriverProfile: (String, String, String) -> Unit,
    onLanguageChanged: (AppLanguage) -> Unit,
    onCalendarChanged: (CalendarSystem) -> Unit,
    onThemeChanged: (AppThemeMode) -> Unit,
    onUpdateThreshold: (Double) -> Unit,
    onUpdateAlertPreferences: (soundEnabled: Boolean?, vibrationEnabled: Boolean?, muteAll: Boolean?) -> Unit,
    onEnableReportProtection: (String, Boolean) -> Unit,
    onChangeReportPin: (currentPin: String, newPin: String, onSuccess: () -> Unit) -> Unit,
    onRegenerateRecoveryCode: (currentPin: String, onSuccess: () -> Unit) -> Unit,
    onClearSecurityError: () -> Unit,
    onDismissRecoveryCode: () -> Unit,
    onSetBiometricEnabled: (Boolean) -> Unit,
    onDisableReportProtection: () -> Unit,
    onVerifyActivation: (String) -> Unit,
    onClearActivationError: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    var notificationEnabled by remember {
        mutableStateOf(TelebirrNotificationListenerService.isNotificationAccessEnabled(context))
    }
    var smsPermissionStatus by remember {
        mutableStateOf(SmsPermissionHelper.getStatus(context))
    }
    var showSmsRationaleDialog by remember { mutableStateOf(false) }
    var showSmsDeniedDialog by remember { mutableStateOf(false) }
    var ignoringBatteryOptimizations by remember {
        mutableStateOf(isIgnoringBatteryOptimizations(context))
    }

    val smsPermissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission(),
    ) { granted ->
        val updatedStatus = SmsPermissionHelper.recordPermissionResult(context, granted)
        smsPermissionStatus = updatedStatus
        if (!granted) {
            showSmsDeniedDialog = true
        }
    }

    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) {
                notificationEnabled =
                    TelebirrNotificationListenerService.isNotificationAccessEnabled(context)
                smsPermissionStatus =
                    SmsPermissionHelper.getStatus(context)
                ignoringBatteryOptimizations =
                    isIgnoringBatteryOptimizations(context)
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    var driverName by remember(driverProfile.driverName) { mutableStateOf(driverProfile.driverName) }
    var vehiclePlate by remember(driverProfile.vehiclePlate) { mutableStateOf(driverProfile.vehiclePlate) }
    var vehicleModel by remember(driverProfile.vehicleModel) { mutableStateOf(driverProfile.vehicleModel) }
    var nameError by remember { mutableStateOf(false) }

    var thresholdText by remember(settings.telebirrThresholdEtb) {
        mutableStateOf(
            EthiopicCalendarConverter.formatEtb(settings.telebirrThresholdEtb).replace(",", "")
        )
    }
    var thresholdError by remember { mutableStateOf(false) }

    var showPinSetupDialog by remember { mutableStateOf(false) }
    var showChangePinDialog by remember { mutableStateOf(false) }
    var showCreateRecoveryDialog by remember { mutableStateOf(false) }
    var activationTokenInput by remember { mutableStateOf("") }

    val clipboardManager = LocalClipboardManager.current
    val copiedMsg = appString(R.string.copied_to_clipboard)
    val shareSubject = appString(R.string.share_installation_id_subject)
    val pinChangedMsg = appString(R.string.pin_changed_success)

    val canBiometrics = remember(context) { BiometricAuthHelper.canUseBiometrics(context) }

    Box(
        modifier = modifier.fillMaxSize(),
        contentAlignment = Alignment.TopCenter,
    ) {
        Column(
            modifier = Modifier
                .widthIn(max = 680.dp)
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 16.dp, vertical = 14.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            Text(
                text = appString(R.string.settings_title),
                style = MaterialTheme.typography.headlineMedium,
                modifier = Modifier.padding(horizontal = 4.dp),
            )

            // Driver Profile Section
            SectionCard(title = appString(R.string.settings_driver_section)) {
                OutlinedTextField(
                    value = driverName,
                    onValueChange = {
                        driverName = it
                        if (nameError && it.isNotBlank()) nameError = false
                    },
                    label = { Text(appString(R.string.driver_name_label)) },
                    isError = nameError,
                    supportingText = if (nameError) {
                        { Text(appString(R.string.driver_name_required_error)) }
                    } else {
                        null
                    },
                    singleLine = true,
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("settings_driver_name_input"),
                )
                OutlinedTextField(
                    value = vehiclePlate,
                    onValueChange = { vehiclePlate = it },
                    label = { Text(appString(R.string.vehicle_plate_label)) },
                    singleLine = true,
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("settings_vehicle_plate_input"),
                )
                OutlinedTextField(
                    value = vehicleModel,
                    onValueChange = { vehicleModel = it },
                    label = { Text(appString(R.string.vehicle_type_label)) },
                    singleLine = true,
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("settings_vehicle_type_input"),
                )
                Button(
                    onClick = {
                        if (driverName.isBlank()) {
                            nameError = true
                        } else {
                            onSaveDriverProfile(driverName, vehiclePlate, vehicleModel)
                        }
                    },
                    modifier = Modifier
                        .align(Alignment.End)
                        .testTag("settings_save_profile_button"),
                ) {
                    Text(appString(R.string.action_save))
                }
            }

            // Preferences Section
            SectionCard(title = appString(R.string.settings_preferences_section)) {
                Text(appString(R.string.language_label), style = MaterialTheme.typography.labelLarge)
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    FilterChip(
                        selected = settings.language == AppLanguage.AMHARIC,
                        onClick = { onLanguageChanged(AppLanguage.AMHARIC) },
                        label = { Text(appString(R.string.language_amharic)) },
                        modifier = Modifier.testTag("settings_lang_am"),
                    )
                    FilterChip(
                        selected = settings.language == AppLanguage.ENGLISH,
                        onClick = { onLanguageChanged(AppLanguage.ENGLISH) },
                        label = { Text(appString(R.string.language_english)) },
                        modifier = Modifier.testTag("settings_lang_en"),
                    )
                }

                Text(appString(R.string.calendar_label), style = MaterialTheme.typography.labelLarge)
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    FilterChip(
                        selected = settings.calendarSystem == CalendarSystem.ETHIOPIAN,
                        onClick = { onCalendarChanged(CalendarSystem.ETHIOPIAN) },
                        label = { Text(appString(R.string.calendar_ethiopian)) },
                        modifier = Modifier.testTag("settings_cal_ethiopian"),
                    )
                    FilterChip(
                        selected = settings.calendarSystem == CalendarSystem.GREGORIAN,
                        onClick = { onCalendarChanged(CalendarSystem.GREGORIAN) },
                        label = { Text(appString(R.string.calendar_gregorian)) },
                        modifier = Modifier.testTag("settings_cal_gregorian"),
                    )
                }

                Text(appString(R.string.theme_label), style = MaterialTheme.typography.labelLarge)
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    FilterChip(
                        selected = settings.themeMode == AppThemeMode.SYSTEM,
                        onClick = { onThemeChanged(AppThemeMode.SYSTEM) },
                        label = { Text(appString(R.string.theme_system)) },
                    )
                    FilterChip(
                        selected = settings.themeMode == AppThemeMode.LIGHT,
                        onClick = { onThemeChanged(AppThemeMode.LIGHT) },
                        label = { Text(appString(R.string.theme_light)) },
                        modifier = Modifier.testTag("settings_theme_light"),
                    )
                    FilterChip(
                        selected = settings.themeMode == AppThemeMode.DARK,
                        onClick = { onThemeChanged(AppThemeMode.DARK) },
                        label = { Text(appString(R.string.theme_dark)) },
                        modifier = Modifier.testTag("settings_theme_dark"),
                    )
                }
            }

            // Telebirr Detection Section
            SectionCard(title = appString(R.string.settings_telebirr_section)) {
                OutlinedTextField(
                    value = thresholdText,
                    onValueChange = {
                        thresholdText = it
                        if (thresholdError) thresholdError = false
                    },
                    label = { Text(appString(R.string.settings_threshold_label)) },
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                    isError = thresholdError,
                    supportingText = {
                        Text(
                            if (thresholdError) {
                                appString(R.string.settings_threshold_error)
                            } else {
                                appString(
                                    R.string.settings_threshold_helper,
                                    EthiopicCalendarConverter.formatEtb(settings.telebirrThresholdEtb),
                                )
                            }
                        )
                    },
                    singleLine = true,
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("settings_threshold_input"),
                )
                Button(
                    onClick = {
                        val parsed = thresholdText.trim().replace(",", "").toDoubleOrNull()
                        if (parsed == null || parsed <= 0.0) {
                            thresholdError = true
                        } else {
                            onUpdateThreshold(parsed)
                        }
                    },
                    modifier = Modifier
                        .align(Alignment.End)
                        .testTag("settings_save_threshold_button"),
                ) {
                    Text(appString(R.string.action_save))
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    val smsGranted = smsPermissionStatus == SmsPermissionStatus.GRANTED
                    val smsPermDenied = smsPermissionStatus == SmsPermissionStatus.PERMANENTLY_DENIED
                    Icon(
                        imageVector = Icons.Rounded.Sms,
                        contentDescription = null,
                        tint = if (smsGranted) {
                            MaterialTheme.colorScheme.primary
                        } else {
                            MaterialTheme.colorScheme.secondary
                        },
                    )
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = appString(R.string.settings_sms_permission_title),
                            style = MaterialTheme.typography.titleSmall,
                        )
                        Text(
                            text = when (smsPermissionStatus) {
                                SmsPermissionStatus.GRANTED -> appString(R.string.settings_sms_granted)
                                SmsPermissionStatus.PERMANENTLY_DENIED -> appString(R.string.sms_permanently_denied_status)
                                SmsPermissionStatus.DENIED_CAN_RETRY,
                                SmsPermissionStatus.NOT_REQUESTED,
                                -> appString(R.string.settings_sms_denied)
                            },
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    if (!smsGranted) {
                        OutlinedButton(
                            onClick = {
                                if (smsPermDenied) {
                                    showSmsDeniedDialog = true
                                } else {
                                    showSmsRationaleDialog = true
                                }
                            },
                            modifier = Modifier
                                .heightIn(min = 48.dp)
                                .testTag("settings_sms_permission_button"),
                        ) {
                            Text(
                                when (smsPermissionStatus) {
                                    SmsPermissionStatus.PERMANENTLY_DENIED -> appString(R.string.settings_sms_open_app_settings)
                                    SmsPermissionStatus.DENIED_CAN_RETRY -> appString(R.string.sms_retry_cta)
                                    SmsPermissionStatus.NOT_REQUESTED,
                                    SmsPermissionStatus.GRANTED,
                                    -> appString(R.string.settings_sms_grant_cta)
                                }
                            )
                        }
                    }
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    Icon(
                        imageVector = Icons.Rounded.NotificationsActive,
                        contentDescription = null,
                        tint = if (notificationEnabled) {
                            MaterialTheme.colorScheme.primary
                        } else {
                            MaterialTheme.colorScheme.secondary
                        },
                    )
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = appString(R.string.settings_notification_access),
                            style = MaterialTheme.typography.titleSmall,
                        )
                        Text(
                            text = if (notificationEnabled) {
                                appString(R.string.settings_notification_enabled)
                            } else {
                                appString(R.string.settings_notification_disabled)
                            },
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    OutlinedButton(
                        onClick = {
                            runCatching {
                                context.startActivity(
                                    Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS).apply {
                                        addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                                    }
                                )
                            }
                        },
                        modifier = Modifier
                            .height(48.dp)
                            .testTag("open_notification_settings_button"),
                    ) {
                        Text(appString(R.string.settings_open_notification_access))
                    }
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    Icon(
                        imageVector = Icons.Rounded.BatteryChargingFull,
                        contentDescription = null,
                        tint = if (ignoringBatteryOptimizations) {
                            MaterialTheme.colorScheme.primary
                        } else {
                            MaterialTheme.colorScheme.secondary
                        },
                    )
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = appString(R.string.settings_battery_title),
                            style = MaterialTheme.typography.titleSmall,
                        )
                        Text(
                            text = if (ignoringBatteryOptimizations) {
                                appString(R.string.settings_battery_unrestricted)
                            } else {
                                appString(R.string.settings_battery_optimized)
                            },
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.testTag("settings_battery_status_text"),
                        )
                    }
                    OutlinedButton(
                        onClick = {
                            val opened = runCatching {
                                context.startActivity(
                                    Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS).apply {
                                        addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                                    }
                                )
                            }.isSuccess
                            if (!opened) {
                                runCatching {
                                    context.startActivity(
                                        Intent(
                                            Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                                            Uri.fromParts("package", context.packageName, null),
                                        ).apply { addFlags(Intent.FLAG_ACTIVITY_NEW_TASK) }
                                    )
                                }
                            }
                        },
                        modifier = Modifier
                            .height(48.dp)
                            .testTag("settings_battery_button"),
                    ) {
                        Text(appString(R.string.settings_battery_open_settings))
                    }
                }

                Surface(
                    color = MaterialTheme.colorScheme.surfaceVariant,
                    shape = MaterialTheme.shapes.small,
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("settings_permissions_why_card"),
                ) {
                    Column(
                        modifier = Modifier.padding(12.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.Info,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.primary,
                            )
                            Text(
                                text = appString(R.string.settings_permissions_why_title),
                                style = MaterialTheme.typography.titleSmall,
                            )
                        }
                        Text(
                            text = appString(R.string.settings_permissions_why_body),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }

                Text(
                    text = appString(R.string.settings_retention_note),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }

            // Payment Alerts Section
            SectionCard(title = appString(R.string.settings_alerts_section)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    Icon(
                        imageVector = Icons.Rounded.NotificationsOff,
                        contentDescription = null,
                        tint = if (settings.muteAllAlerts) {
                            MaterialTheme.colorScheme.error
                        } else {
                            MaterialTheme.colorScheme.onSurfaceVariant
                        },
                    )
                    Text(
                        text = appString(R.string.settings_mute_all_alerts),
                        style = MaterialTheme.typography.bodyLarge,
                        modifier = Modifier.weight(1f),
                    )
                    Switch(
                        checked = settings.muteAllAlerts,
                        onCheckedChange = { mute ->
                            onUpdateAlertPreferences(null, null, mute)
                        },
                        modifier = Modifier.testTag("settings_mute_all_switch"),
                    )
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    Icon(
                        imageVector = Icons.AutoMirrored.Rounded.VolumeUp,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.primary,
                    )
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = appString(R.string.settings_alert_sound),
                            style = MaterialTheme.typography.bodyLarge,
                        )
                        Text(
                            text = appString(R.string.settings_alert_sound_desc),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    Switch(
                        checked = settings.alertSoundEnabled && !settings.muteAllAlerts,
                        enabled = !settings.muteAllAlerts,
                        onCheckedChange = { enabled ->
                            onUpdateAlertPreferences(enabled, null, null)
                        },
                        modifier = Modifier.testTag("settings_alert_sound_switch"),
                    )
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Vibration,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.primary,
                    )
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = appString(R.string.settings_alert_vibration),
                            style = MaterialTheme.typography.bodyLarge,
                        )
                        Text(
                            text = appString(R.string.settings_alert_vibration_desc),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    Switch(
                        checked = settings.alertVibrationEnabled && !settings.muteAllAlerts,
                        enabled = !settings.muteAllAlerts,
                        onCheckedChange = { enabled ->
                            onUpdateAlertPreferences(null, enabled, null)
                        },
                        modifier = Modifier.testTag("settings_alert_vibration_switch"),
                    )
                }
            }

            // Report Security Section
            SectionCard(title = appString(R.string.settings_security_section)) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Security,
                        contentDescription = null,
                        tint = if (securityState.isProtectionEnabled) {
                            MaterialTheme.colorScheme.primary
                        } else {
                            MaterialTheme.colorScheme.onSurfaceVariant
                        },
                    )
                    Text(
                        text = if (securityState.isProtectionEnabled) {
                            appString(R.string.settings_security_enabled)
                        } else {
                            appString(R.string.settings_security_disabled)
                        },
                        style = MaterialTheme.typography.bodyLarge,
                    )
                }

                if (!securityState.isProtectionEnabled) {
                    Button(
                        onClick = { showPinSetupDialog = true },
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("enable_security_button"),
                    ) {
                        Text(appString(R.string.settings_enable_security))
                    }
                } else {
                    if (canBiometrics) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween,
                        ) {
                            Text(
                                text = appString(R.string.settings_biometric_toggle),
                                style = MaterialTheme.typography.bodyLarge,
                            )
                            Switch(
                                checked = securityState.biometricEnabled,
                                onCheckedChange = onSetBiometricEnabled,
                                modifier = Modifier.testTag("settings_biometric_switch"),
                            )
                        }
                    }

                    if (securityState.isUnlocked) {
                        OutlinedButton(
                            onClick = {
                                onClearSecurityError()
                                showChangePinDialog = true
                            },
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(48.dp)
                                .testTag("change_pin_button"),
                        ) {
                            Text(appString(R.string.settings_change_pin))
                        }

                        OutlinedButton(
                            onClick = {
                                onClearSecurityError()
                                showCreateRecoveryDialog = true
                            },
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(48.dp)
                                .testTag("create_recovery_code_button"),
                        ) {
                            Text(appString(R.string.settings_create_recovery_code))
                        }

                        OutlinedButton(
                            onClick = onDisableReportProtection,
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(48.dp)
                                .testTag("disable_security_button"),
                        ) {
                            Text(appString(R.string.settings_disable_security))
                        }
                    }
                }
            }

            // App Activation Section (Offline Ed25519 signature verification with embedded PUBLIC key only)
            SectionCard(title = appString(R.string.settings_activation_section)) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Icon(
                        imageVector = if (settings.isActivated) {
                            Icons.Rounded.CheckCircle
                        } else {
                            Icons.Rounded.VerifiedUser
                        },
                        contentDescription = null,
                        tint = if (settings.isActivated) {
                            MaterialTheme.colorScheme.primary
                        } else {
                            MaterialTheme.colorScheme.onSurfaceVariant
                        },
                    )
                    Text(
                        text = if (settings.isActivated) {
                            appString(R.string.activation_status_active)
                        } else {
                            appString(R.string.activation_status_unactivated)
                        },
                        style = MaterialTheme.typography.titleSmall,
                    )
                }

                Surface(
                    color = MaterialTheme.colorScheme.surfaceVariant,
                    shape = MaterialTheme.shapes.small,
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Column(
                        modifier = Modifier.padding(12.dp),
                        verticalArrangement = Arrangement.spacedBy(4.dp),
                    ) {
                        Text(
                            text = appString(R.string.activation_id_label),
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        Text(
                            text = settings.installationId.ifBlank { "..." },
                            style = MaterialTheme.typography.bodyMedium.copy(
                                fontFamily = FontFamily.Monospace,
                                fontWeight = FontWeight.Bold,
                            ),
                            modifier = Modifier.testTag("settings_installation_id"),
                        )
                    }
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    OutlinedButton(
                        onClick = {
                            clipboardManager.setText(AnnotatedString(settings.installationId))
                            Toast.makeText(context, copiedMsg, Toast.LENGTH_SHORT).show()
                        },
                        enabled = settings.installationId.isNotBlank(),
                        modifier = Modifier
                            .weight(1f)
                            .height(48.dp)
                            .testTag("settings_copy_installation_id_button"),
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.ContentCopy,
                            contentDescription = appString(R.string.action_copy),
                        )
                        Spacer(Modifier.width(6.dp))
                        Text(appString(R.string.action_copy))
                    }

                    OutlinedButton(
                        onClick = {
                            val sendIntent = Intent(Intent.ACTION_SEND).apply {
                                type = "text/plain"
                                putExtra(Intent.EXTRA_SUBJECT, shareSubject)
                                putExtra(Intent.EXTRA_TEXT, settings.installationId)
                            }
                            context.startActivity(
                                Intent.createChooser(sendIntent, shareSubject).apply {
                                    addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                                }
                            )
                        },
                        enabled = settings.installationId.isNotBlank(),
                        modifier = Modifier
                            .weight(1f)
                            .height(48.dp)
                            .testTag("settings_share_installation_id_button"),
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Share,
                            contentDescription = appString(R.string.action_share),
                        )
                        Spacer(Modifier.width(6.dp))
                        Text(appString(R.string.action_share))
                    }
                }

                if (!settings.isActivated) {
                    OutlinedTextField(
                        value = activationTokenInput,
                        onValueChange = {
                            activationTokenInput = it
                            if (activationError) onClearActivationError()
                        },
                        label = { Text(appString(R.string.activation_token_label)) },
                        isError = activationError,
                        supportingText = if (activationError) {
                            { Text(appString(R.string.activation_invalid_error)) }
                        } else {
                            null
                        },
                        singleLine = true,
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("activation_token_input"),
                    )
                    Button(
                        onClick = { onVerifyActivation(activationTokenInput) },
                        enabled = activationTokenInput.isNotBlank(),
                        modifier = Modifier
                            .align(Alignment.End)
                            .testTag("verify_activation_button"),
                    ) {
                        Text(appString(R.string.action_verify_activation))
                    }
                }
            }

            Spacer(Modifier.height(16.dp))
        }
    }

    if (showPinSetupDialog) {
        SetupSecurityDialog(
            canBiometrics = canBiometrics,
            onDismiss = { showPinSetupDialog = false },
            onConfirm = { pin, biometric ->
                showPinSetupDialog = false
                onEnableReportProtection(pin, biometric)
            },
        )
    }

    if (showChangePinDialog) {
        ChangePinDialog(
            isCurrentPinError = securityError == "change_pin",
            onClearError = onClearSecurityError,
            onDismiss = {
                onClearSecurityError()
                showChangePinDialog = false
            },
            onConfirm = { currentPin, newPin ->
                onChangeReportPin(currentPin, newPin) {
                    showChangePinDialog = false
                    Toast.makeText(context, pinChangedMsg, Toast.LENGTH_SHORT).show()
                }
            },
        )
    }

    if (showCreateRecoveryDialog) {
        CreateRecoveryCodeDialog(
            isPinError = securityError == "regen_recovery",
            onClearError = onClearSecurityError,
            onDismiss = {
                onClearSecurityError()
                showCreateRecoveryDialog = false
            },
            onConfirm = { currentPin ->
                onRegenerateRecoveryCode(currentPin) {
                    showCreateRecoveryDialog = false
                }
            },
        )
    }

    if (showSmsRationaleDialog) {
        AlertDialog(
            onDismissRequest = {
                SmsPermissionHelper.markFirstLaunchPromptShown(context)
                showSmsRationaleDialog = false
            },
            title = {
                Text(
                    text = appString(R.string.sms_rationale_dialog_title),
                    style = MaterialTheme.typography.titleMedium,
                )
            },
            text = {
                Column(modifier = Modifier.verticalScroll(rememberScrollState())) {
                    Text(appString(R.string.sms_rationale_dialog_body))
                }
            },
            confirmButton = {
                Button(
                    onClick = {
                        SmsPermissionHelper.markFirstLaunchPromptShown(context)
                        showSmsRationaleDialog = false
                        smsPermissionLauncher.launch(Manifest.permission.RECEIVE_SMS)
                    },
                    modifier = Modifier.testTag("sms_rationale_proceed_button"),
                ) {
                    Text(appString(R.string.settings_sms_grant_cta))
                }
            },
            dismissButton = {
                TextButton(
                    onClick = {
                        SmsPermissionHelper.markFirstLaunchPromptShown(context)
                        showSmsRationaleDialog = false
                    },
                    modifier = Modifier.testTag("sms_rationale_cancel_button"),
                ) {
                    Text(appString(R.string.sms_rationale_not_now))
                }
            },
        )
    }

    if (showSmsDeniedDialog) {
        AlertDialog(
            onDismissRequest = { showSmsDeniedDialog = false },
            title = {
                Text(
                    text = appString(R.string.sms_denied_dialog_title),
                    style = MaterialTheme.typography.titleMedium,
                )
            },
            text = {
                Column(modifier = Modifier.verticalScroll(rememberScrollState())) {
                    Text(appString(R.string.sms_denied_dialog_body))
                }
            },
            confirmButton = {
                Button(
                    onClick = {
                        showSmsDeniedDialog = false
                        SmsPermissionHelper.openAppSettings(context)
                    },
                    modifier = Modifier.testTag("sms_rationale_open_settings_button"),
                ) {
                    Text(appString(R.string.settings_sms_open_app_settings))
                }
            },
            dismissButton = {
                TextButton(
                    onClick = { showSmsDeniedDialog = false },
                    modifier = Modifier.testTag("sms_denied_dismiss_button"),
                ) {
                    Text(appString(R.string.action_cancel))
                }
            },
        )
    }

    generatedRecoveryCode?.let { code ->
        AlertDialog(
            onDismissRequest = {},
            title = { Text(appString(R.string.recovery_code_banner_title)) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    Text(appString(R.string.recovery_code_banner_body))
                    Surface(
                        color = MaterialTheme.colorScheme.primaryContainer,
                        shape = MaterialTheme.shapes.medium,
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Text(
                            text = code,
                            style = MaterialTheme.typography.titleLarge.copy(fontWeight = FontWeight.Bold),
                            color = MaterialTheme.colorScheme.onPrimaryContainer,
                            modifier = Modifier
                                .padding(14.dp)
                                .testTag("generated_recovery_code_text"),
                        )
                    }
                }
            },
            confirmButton = {
                Button(
                    onClick = onDismissRecoveryCode,
                    modifier = Modifier.testTag("confirm_saved_recovery_code_button"),
                ) {
                    Text(appString(R.string.action_saved_recovery_code))
                }
            },
        )
    }
}

private fun isIgnoringBatteryOptimizations(context: Context): Boolean {
    val powerManager = context.getSystemService(Context.POWER_SERVICE) as? PowerManager ?: return false
    return runCatching { powerManager.isIgnoringBatteryOptimizations(context.packageName) }
        .getOrDefault(false)
}

@Composable
private fun SectionCard(
    title: String,
    content: @Composable androidx.compose.foundation.layout.ColumnScope.() -> Unit,
) {
    Card(
        modifier = Modifier.fillMaxWidth(),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        shape = MaterialTheme.shapes.medium,
    ) {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Text(
                text = title,
                style = MaterialTheme.typography.titleMedium,
                color = MaterialTheme.colorScheme.primary,
            )
            content()
        }
    }
}

@Composable
private fun SetupSecurityDialog(
    canBiometrics: Boolean,
    onDismiss: () -> Unit,
    onConfirm: (pin: String, biometricEnabled: Boolean) -> Unit,
) {
    var pin by remember { mutableStateOf("") }
    var confirmPin by remember { mutableStateOf("") }
    var biometric by remember { mutableStateOf(canBiometrics) }
    var showError by remember { mutableStateOf(false) }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(appString(R.string.setup_security_title)) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                OutlinedTextField(
                    value = pin,
                    onValueChange = {
                        pin = it
                        if (showError) showError = false
                    },
                    label = { Text(appString(R.string.setup_pin_label)) },
                    visualTransformation = PasswordVisualTransformation(),
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.NumberPassword),
                    singleLine = true,
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("setup_pin_input"),
                )
                OutlinedTextField(
                    value = confirmPin,
                    onValueChange = {
                        confirmPin = it
                        if (showError) showError = false
                    },
                    label = { Text(appString(R.string.setup_pin_confirm_label)) },
                    visualTransformation = PasswordVisualTransformation(),
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.NumberPassword),
                    isError = showError,
                    supportingText = if (showError) {
                        { Text(appString(R.string.setup_pin_error)) }
                    } else {
                        null
                    },
                    singleLine = true,
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("setup_pin_confirm_input"),
                )
                if (canBiometrics) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween,
                    ) {
                        Text(
                            text = appString(R.string.settings_biometric_toggle),
                            style = MaterialTheme.typography.bodyMedium,
                        )
                        Switch(checked = biometric, onCheckedChange = { biometric = it })
                    }
                }
            }
        },
        confirmButton = {
            Button(
                onClick = {
                    if (pin.length < 4 || pin != confirmPin) {
                        showError = true
                    } else {
                        onConfirm(pin, biometric)
                    }
                },
                modifier = Modifier.testTag("confirm_setup_security_button"),
            ) {
                Text(appString(R.string.action_confirm))
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text(appString(R.string.action_cancel))
            }
        },
    )
}

@Composable
private fun ChangePinDialog(
    isCurrentPinError: Boolean,
    onClearError: () -> Unit,
    onDismiss: () -> Unit,
    onConfirm: (currentPin: String, newPin: String) -> Unit,
) {
    var currentPin by remember { mutableStateOf("") }
    var newPin by remember { mutableStateOf("") }
    var confirmPin by remember { mutableStateOf("") }
    var validationError by remember { mutableStateOf(false) }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(appString(R.string.change_pin_title)) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                OutlinedTextField(
                    value = currentPin,
                    onValueChange = {
                        currentPin = it
                        if (isCurrentPinError) onClearError()
                    },
                    label = { Text(appString(R.string.current_pin_label)) },
                    visualTransformation = PasswordVisualTransformation(),
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.NumberPassword),
                    isError = isCurrentPinError,
                    supportingText = if (isCurrentPinError) {
                        { Text(appString(R.string.incorrect_current_pin_error)) }
                    } else {
                        null
                    },
                    singleLine = true,
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("change_pin_current_input"),
                )
                OutlinedTextField(
                    value = newPin,
                    onValueChange = {
                        newPin = it
                        if (validationError) validationError = false
                    },
                    label = { Text(appString(R.string.new_pin_label)) },
                    visualTransformation = PasswordVisualTransformation(),
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.NumberPassword),
                    singleLine = true,
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("change_pin_new_input"),
                )
                OutlinedTextField(
                    value = confirmPin,
                    onValueChange = {
                        confirmPin = it
                        if (validationError) validationError = false
                    },
                    label = { Text(appString(R.string.confirm_new_pin_label)) },
                    visualTransformation = PasswordVisualTransformation(),
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.NumberPassword),
                    isError = validationError,
                    supportingText = if (validationError) {
                        { Text(appString(R.string.setup_pin_error)) }
                    } else {
                        null
                    },
                    singleLine = true,
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("change_pin_confirm_input"),
                )
            }
        },
        confirmButton = {
            Button(
                onClick = {
                    if (newPin.length < 4 || newPin != confirmPin) {
                        validationError = true
                    } else {
                        onConfirm(currentPin, newPin)
                    }
                },
                enabled = currentPin.isNotBlank(),
                modifier = Modifier.testTag("confirm_change_pin_button"),
            ) {
                Text(appString(R.string.action_save))
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text(appString(R.string.action_cancel))
            }
        },
    )
}

@Composable
private fun CreateRecoveryCodeDialog(
    isPinError: Boolean,
    onClearError: () -> Unit,
    onDismiss: () -> Unit,
    onConfirm: (currentPin: String) -> Unit,
) {
    var currentPin by remember { mutableStateOf("") }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(appString(R.string.create_recovery_title)) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text(
                    text = appString(R.string.create_recovery_desc),
                    style = MaterialTheme.typography.bodyMedium,
                )
                OutlinedTextField(
                    value = currentPin,
                    onValueChange = {
                        currentPin = it
                        if (isPinError) onClearError()
                    },
                    label = { Text(appString(R.string.current_pin_label)) },
                    visualTransformation = PasswordVisualTransformation(),
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.NumberPassword),
                    isError = isPinError,
                    supportingText = if (isPinError) {
                        { Text(appString(R.string.incorrect_current_pin_error)) }
                    } else {
                        null
                    },
                    singleLine = true,
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("regen_recovery_pin_input"),
                )
            }
        },
        confirmButton = {
            Button(
                onClick = { onConfirm(currentPin) },
                enabled = currentPin.isNotBlank(),
                modifier = Modifier.testTag("confirm_create_recovery_button"),
            ) {
                Text(appString(R.string.action_create_code))
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text(appString(R.string.action_cancel))
            }
        },
    )
}
