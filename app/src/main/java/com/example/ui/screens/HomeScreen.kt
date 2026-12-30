package com.example.ui.screens

import android.Manifest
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
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.CalendarMonth
import androidx.compose.material.icons.rounded.Clear
import androidx.compose.material.icons.rounded.DateRange
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material.icons.rounded.DirectionsBus
import androidx.compose.material.icons.rounded.Edit
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material.icons.rounded.Payments
import androidx.compose.material.icons.rounded.Person
import androidx.compose.material.icons.rounded.Phone
import androidx.compose.material.icons.rounded.PhoneAndroid
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Schedule
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.Sms
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.AssistChip
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExtendedFloatingActionButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.example.R
import com.example.domain.calendar.EthiopicCalendarConverter
import com.example.domain.model.AppLanguage
import com.example.domain.model.CalendarSystem
import com.example.domain.model.PaymentFilterMode
import com.example.domain.model.PaymentMethod
import com.example.domain.model.TransactionQueryFilter
import com.example.domain.model.TransactionRecord
import com.example.domain.model.TransactionSource
import com.example.domain.model.TripRecord
import com.example.platform.SmsPermissionHelper
import com.example.platform.SmsPermissionStatus
import com.example.ui.appString
import com.example.ui.components.TateDatePickerDialog
import com.example.ui.components.TateDateRangePickerDialog
import com.example.ui.components.TateTimePickerDialog
import com.example.ui.theme.TateCrimsonLight

/**
 * Home Dashboard strictly adheres to TATE rules:
 * - Displays individual transactions (passenger name, phone number, ETB amount,
 *   payment time, payment method/source indicator) and the New Trip action.
 * - NEVER displays daily, weekly, monthly, or yearly income totals,
 *   passenger totals, trip income totals, or financial charts.
 */
@Composable
fun HomeScreen(
    activeTrip: TripRecord?,
    allTransactionsCountZero: Boolean,
    filteredTransactions: List<TransactionRecord>,
    filter: TransactionQueryFilter,
    thresholdEtb: Double,
    language: AppLanguage,
    calendarSystem: CalendarSystem,
    onSearchQueryChanged: (String) -> Unit,
    onPaymentFilterChanged: (PaymentFilterMode) -> Unit,
    onDateRangeChanged: (String?, String?) -> Unit,
    onClearFilters: () -> Unit,
    onStartNewTrip: (String) -> Unit,
    onUpdateTripLabel: (tripId: Long, label: String) -> Unit = { _, _ -> },
    onAddQuickCash: (amount: Double, passengerName: String, passengerPhone: String, note: String, timestamp: Long) -> Unit,
    onUpdateManualPayment: (
        id: Long,
        amount: Double,
        note: String,
        passengerName: String,
        passengerPhone: String,
        timestamp: Long,
        telebirrTxId: String?,
    ) -> Unit,
    onDeleteManualPayment: (Long) -> Unit,
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    var smsPermissionStatus by remember {
        mutableStateOf(SmsPermissionHelper.getStatus(context))
    }
    var showSmsRationaleDialog by remember { mutableStateOf(false) }
    var showSmsDeniedDialog by remember { mutableStateOf(false) }

    val smsPermissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission(),
    ) { granted ->
        val updatedStatus = SmsPermissionHelper.recordPermissionResult(context, granted)
        smsPermissionStatus = updatedStatus
        if (!granted) {
            showSmsDeniedDialog = true
        }
    }

    LaunchedEffect(Unit) {
        if (SmsPermissionHelper.shouldAutoShowFirstLaunchPrompt(context)) {
            showSmsRationaleDialog = true
        }
    }

    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) {
                smsPermissionStatus = SmsPermissionHelper.getStatus(context)
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    var editingActiveTripRoute by remember { mutableStateOf<TripRecord?>(null) }
    var showQuickCashDialog by remember { mutableStateOf(false) }
    var showDateRangeDialog by remember { mutableStateOf(false) }
    var editingTransaction by remember { mutableStateOf<TransactionRecord?>(null) }
    var deletingTransaction by remember { mutableStateOf<TransactionRecord?>(null) }

    Box(
        modifier = modifier.fillMaxSize(),
        contentAlignment = Alignment.TopCenter,
    ) {
        Column(
            modifier = Modifier
                .widthIn(max = 680.dp)
                .fillMaxSize(),
        ) {
            // Active Trip Card + New Trip Button (strictly ZERO totals!)
            Surface(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 8.dp),
                shape = MaterialTheme.shapes.large,
                color = MaterialTheme.colorScheme.primaryContainer,
                tonalElevation = 2.dp,
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    Box(
                        modifier = Modifier
                            .size(48.dp)
                            .clip(CircleShape)
                            .background(MaterialTheme.colorScheme.primary),
                        contentAlignment = Alignment.Center,
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.DirectionsBus,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.onPrimary,
                        )
                    }

                    Column(modifier = Modifier.weight(1f)) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                        ) {
                            if (activeTrip != null) {
                                Box(
                                    modifier = Modifier
                                        .size(8.dp)
                                        .clip(CircleShape)
                                        .background(TateCrimsonLight),
                                )
                            }
                            Text(
                                text = appString(R.string.app_name),
                                style = MaterialTheme.typography.labelMedium,
                                color = MaterialTheme.colorScheme.onPrimaryContainer.copy(alpha = 0.78f),
                            )
                        }
                        val tripStatusText = when {
                            activeTrip == null -> appString(R.string.home_no_active_trip)
                            activeTrip.label.isNotBlank() -> appString(
                                R.string.home_trip_label_with_name,
                                activeTrip.tripNumber,
                                activeTrip.label,
                            )
                            else -> appString(R.string.home_active_trip, activeTrip.tripNumber)
                        }
                        Text(
                            text = tripStatusText,
                            style = MaterialTheme.typography.titleMedium,
                            color = MaterialTheme.colorScheme.onPrimaryContainer,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.testTag("home_active_trip_status"),
                        )
                    }

                    if (activeTrip != null) {
                        IconButton(
                            onClick = { editingActiveTripRoute = activeTrip },
                            modifier = Modifier
                                .size(48.dp)
                                .testTag("home_edit_trip_route_button"),
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.Edit,
                                contentDescription = appString(R.string.trip_edit_route_title),
                                tint = MaterialTheme.colorScheme.onPrimaryContainer,
                            )
                        }
                    }

                    Button(
                        onClick = { onStartNewTrip("") },
                        modifier = Modifier
                            .height(50.dp)
                            .testTag("new_trip_button"),
                        colors = ButtonDefaults.buttonColors(
                            containerColor = MaterialTheme.colorScheme.primary,
                            contentColor = MaterialTheme.colorScheme.onPrimary,
                        ),
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.PlayArrow,
                            contentDescription = null,
                            modifier = Modifier.size(20.dp),
                        )
                        Spacer(Modifier.width(6.dp))
                        Text(appString(R.string.action_new_trip))
                    }
                }
            }

            LazyColumn(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth()
                    .testTag("transactions_list"),
                contentPadding = PaddingValues(
                    start = 16.dp,
                    end = 16.dp,
                    top = 4.dp,
                    bottom = 96.dp,
                ),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                item(key = "search_and_filters") {
                    Column(
                        modifier = Modifier.fillMaxWidth(),
                        verticalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        OutlinedTextField(
                            value = filter.query,
                            onValueChange = onSearchQueryChanged,
                            placeholder = {
                                Text(
                                    text = appString(R.string.search_transactions_hint),
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            },
                            leadingIcon = { Icon(Icons.Rounded.Search, contentDescription = null) },
                            trailingIcon = if (filter.query.isNotEmpty()) {
                                {
                                    IconButton(
                                        onClick = { onSearchQueryChanged("") },
                                        modifier = Modifier.testTag("home_search_clear_button"),
                                    ) {
                                        Icon(
                                            imageVector = Icons.Rounded.Clear,
                                            contentDescription = appString(R.string.filter_clear),
                                        )
                                    }
                                }
                            } else {
                                null
                            },
                            singleLine = true,
                            shape = MaterialTheme.shapes.medium,
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("home_search_input"),
                        )

                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .horizontalScroll(rememberScrollState()),
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            FilterChip(
                                selected = filter.paymentFilterMode == PaymentFilterMode.ALL,
                                onClick = { onPaymentFilterChanged(PaymentFilterMode.ALL) },
                                label = { Text(appString(R.string.filter_all)) },
                                modifier = Modifier.testTag("filter_all_chip"),
                            )
                            FilterChip(
                                selected = filter.paymentFilterMode == PaymentFilterMode.TELEBIRR,
                                onClick = { onPaymentFilterChanged(PaymentFilterMode.TELEBIRR) },
                                label = { Text(appString(R.string.filter_telebirr)) },
                                modifier = Modifier.testTag("filter_telebirr_chip"),
                            )
                            FilterChip(
                                selected = filter.paymentFilterMode == PaymentFilterMode.CASH,
                                onClick = { onPaymentFilterChanged(PaymentFilterMode.CASH) },
                                label = { Text(appString(R.string.filter_cash)) },
                                modifier = Modifier.testTag("filter_cash_chip"),
                            )
                            val dateRangeActive = filter.startDayKey != null || filter.endDayKey != null
                            val dateLabel = if (dateRangeActive) {
                                val s = filter.startDayKey?.let {
                                    EthiopicCalendarConverter.formatDayKey(it, calendarSystem, language)
                                } ?: ""
                                val e = filter.endDayKey?.let {
                                    EthiopicCalendarConverter.formatDayKey(it, calendarSystem, language)
                                } ?: s
                                if (s == e) s else "$s – $e"
                            } else {
                                appString(R.string.filter_date_range)
                            }
                            FilterChip(
                                selected = dateRangeActive,
                                onClick = { showDateRangeDialog = true },
                                leadingIcon = { Icon(Icons.Rounded.DateRange, contentDescription = null) },
                                label = { Text(dateLabel, maxLines = 1, overflow = TextOverflow.Ellipsis) },
                                modifier = Modifier.testTag("filter_date_range_chip"),
                            )
                            if (filter.hasActiveFilters) {
                                AssistChip(
                                    onClick = onClearFilters,
                                    label = { Text(appString(R.string.filter_clear)) },
                                    modifier = Modifier.testTag("filter_clear_chip"),
                                )
                            }
                            if (smsPermissionStatus != SmsPermissionStatus.GRANTED) {
                                val permanentlyDenied = smsPermissionStatus == SmsPermissionStatus.PERMANENTLY_DENIED
                                AssistChip(
                                    onClick = {
                                        if (permanentlyDenied) {
                                            showSmsDeniedDialog = true
                                        } else {
                                            showSmsRationaleDialog = true
                                        }
                                    },
                                    leadingIcon = {
                                        Icon(
                                            imageVector = Icons.Rounded.Sms,
                                            contentDescription = null,
                                            modifier = Modifier.size(16.dp),
                                        )
                                    },
                                    label = {
                                        Text(
                                            appString(
                                                if (permanentlyDenied) {
                                                    R.string.settings_sms_open_app_settings
                                                } else {
                                                    R.string.settings_sms_grant_cta
                                                }
                                            )
                                        )
                                    },
                                    modifier = Modifier.testTag("home_sms_permission_action"),
                                )
                            }
                        }
                    }
                }

                if (filteredTransactions.isEmpty()) {
                    item(key = "empty_transactions_state") {
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 24.dp, vertical = 32.dp),
                            contentAlignment = Alignment.Center,
                        ) {
                            Column(
                                horizontalAlignment = Alignment.CenterHorizontally,
                                verticalArrangement = Arrangement.spacedBy(10.dp),
                            ) {
                                Icon(
                                    imageVector = if (allTransactionsCountZero) Icons.Rounded.Payments else Icons.Rounded.Search,
                                    contentDescription = null,
                                    modifier = Modifier.size(56.dp),
                                    tint = MaterialTheme.colorScheme.primary.copy(alpha = 0.65f),
                                )
                                Text(
                                    text = if (allTransactionsCountZero) {
                                        appString(R.string.empty_transactions_title)
                                    } else {
                                        appString(R.string.filter_no_matches_title)
                                    },
                                    style = MaterialTheme.typography.titleMedium,
                                    textAlign = TextAlign.Center,
                                )
                                Text(
                                    text = if (allTransactionsCountZero) {
                                        appString(R.string.empty_transactions_subtitle)
                                    } else {
                                        appString(R.string.filter_no_matches_subtitle)
                                    },
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    textAlign = TextAlign.Center,
                                )
                            }
                        }
                    }
                } else {
                    items(filteredTransactions, key = { it.id }) { tx ->
                        TransactionCard(
                            transaction = tx,
                            language = language,
                            calendarSystem = calendarSystem,
                            onEdit = { editingTransaction = tx },
                            onDelete = { deletingTransaction = tx },
                        )
                    }
                }
            }
        }

        ExtendedFloatingActionButton(
            onClick = { showQuickCashDialog = true },
            icon = { Icon(Icons.Rounded.Add, contentDescription = null) },
            text = { Text(appString(R.string.action_add_cash)) },
            containerColor = MaterialTheme.colorScheme.secondary,
            contentColor = MaterialTheme.colorScheme.onSecondary,
            modifier = Modifier
                .align(Alignment.BottomEnd)
                .padding(20.dp)
                .testTag("add_cash_fab"),
        )
    }

    editingActiveTripRoute?.let { trip ->
        EditTripRouteDialog(
            initialLabel = trip.label,
            onDismiss = { editingActiveTripRoute = null },
            onConfirm = { route ->
                onUpdateTripLabel(trip.id, route)
                editingActiveTripRoute = null
            },
        )
    }

    if (showQuickCashDialog) {
        QuickCashDialog(
            language = language,
            calendarSystem = calendarSystem,
            onDismiss = { showQuickCashDialog = false },
            onConfirm = { amount, name, phone, note, timestamp ->
                onAddQuickCash(amount, name, phone, note, timestamp)
                showQuickCashDialog = false
            },
        )
    }

    if (showDateRangeDialog) {
        TateDateRangePickerDialog(
            onDismiss = { showDateRangeDialog = false },
            onRangeSelected = { startKey, endKey ->
                onDateRangeChanged(startKey, endKey)
                showDateRangeDialog = false
            },
        )
    }

    editingTransaction?.let { tx ->
        EditManualPaymentDialog(
            transaction = tx,
            thresholdEtb = thresholdEtb,
            language = language,
            calendarSystem = calendarSystem,
            onDismiss = { editingTransaction = null },
            onSave = { amount, name, phone, note, timestamp, txId ->
                onUpdateManualPayment(tx.id, amount, note, name, phone, timestamp, txId)
                editingTransaction = null
            },
        )
    }

    deletingTransaction?.let { tx ->
        AlertDialog(
            onDismissRequest = { deletingTransaction = null },
            title = { Text(appString(R.string.delete_payment_confirm_title)) },
            text = {
                Text(
                    appString(
                        R.string.delete_payment_confirm_message,
                        EthiopicCalendarConverter.formatEtb(tx.amountEtb),
                    )
                )
            },
            confirmButton = {
                Button(
                    onClick = {
                        onDeleteManualPayment(tx.id)
                        deletingTransaction = null
                    },
                    colors = ButtonDefaults.buttonColors(
                        containerColor = MaterialTheme.colorScheme.error,
                    ),
                    modifier = Modifier.testTag("confirm_delete_cash_button"),
                ) {
                    Text(appString(R.string.action_delete))
                }
            },
            dismissButton = {
                TextButton(onClick = { deletingTransaction = null }) {
                    Text(appString(R.string.action_cancel))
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
}

@Composable
private fun TransactionCard(
    transaction: TransactionRecord,
    language: AppLanguage,
    calendarSystem: CalendarSystem,
    onEdit: () -> Unit,
    onDelete: () -> Unit,
) {
    val isTelebirr = transaction.paymentMethod == PaymentMethod.TELEBIRR
    val isAuto = transaction.source == TransactionSource.AUTO_TELEBIRR || transaction.isImmutable
    val badgeBg = if (isTelebirr) {
        MaterialTheme.colorScheme.tertiaryContainer
    } else {
        MaterialTheme.colorScheme.secondaryContainer
    }
    val badgeFg = if (isTelebirr) {
        MaterialTheme.colorScheme.onTertiaryContainer
    } else {
        MaterialTheme.colorScheme.onSecondaryContainer
    }

    val methodSourceBadge = when (transaction.source) {
        TransactionSource.AUTO_TELEBIRR -> appString(R.string.badge_auto_telebirr)
        TransactionSource.MANUAL_TELEBIRR -> appString(R.string.badge_manual_telebirr)
        TransactionSource.MANUAL_CASH -> appString(R.string.badge_manual_cash)
    }

    val passengerLabel = transaction.passengerName.ifBlank {
        appString(R.string.passenger_unknown)
    }
    val paymentTime = EthiopicCalendarConverter.formatDateTime(
        transaction.timestamp,
        calendarSystem,
        language,
    )

    Card(
        modifier = Modifier
            .fillMaxWidth()
            .testTag("transaction_card_${transaction.id}"),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.5f)),
        shape = MaterialTheme.shapes.medium,
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 14.dp, vertical = 14.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Box(
                modifier = Modifier
                    .size(48.dp)
                    .clip(CircleShape)
                    .background(badgeBg),
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    imageVector = if (isTelebirr) Icons.Rounded.PhoneAndroid else Icons.Rounded.Payments,
                    contentDescription = null,
                    tint = badgeFg,
                )
            }

            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Text(
                        text = "${EthiopicCalendarConverter.formatEtb(transaction.amountEtb)} ${appString(R.string.currency_etb)}",
                        style = MaterialTheme.typography.titleLarge.copy(fontWeight = FontWeight.Bold),
                        color = MaterialTheme.colorScheme.onSurface,
                    )
                    Surface(
                        color = badgeBg,
                        shape = MaterialTheme.shapes.small,
                    ) {
                        Text(
                            text = methodSourceBadge,
                            style = MaterialTheme.typography.labelSmall,
                            color = badgeFg,
                            modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp),
                        )
                    }
                }

                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(5.dp),
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Person,
                        contentDescription = null,
                        modifier = Modifier.size(15.dp),
                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    Text(
                        text = passengerLabel,
                        style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.Medium),
                        color = MaterialTheme.colorScheme.onSurface,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }

                if (transaction.passengerPhone.isNotBlank()) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(5.dp),
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Phone,
                            contentDescription = null,
                            modifier = Modifier.size(14.dp),
                            tint = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        Text(
                            text = transaction.passengerPhone,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }

                Text(
                    text = "${appString(R.string.trip_tag, transaction.tripNumber)} • $paymentTime",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )

                val extraDetail = buildList {
                    if (!transaction.telebirrTxId.isNullOrBlank()) add("#${transaction.telebirrTxId}")
                    if (transaction.note.isNotBlank()) add(transaction.note)
                }.joinToString(" • ")

                if (extraDetail.isNotBlank()) {
                    Text(
                        text = extraDetail,
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }

            if (isAuto) {
                Icon(
                    imageVector = Icons.Rounded.Lock,
                    contentDescription = appString(R.string.badge_auto_verified),
                    tint = MaterialTheme.colorScheme.tertiary,
                    modifier = Modifier
                        .size(22.dp)
                        .testTag("immutable_lock_${transaction.id}"),
                )
            } else {
                Row {
                    IconButton(
                        onClick = onEdit,
                        modifier = Modifier.testTag("edit_tx_${transaction.id}"),
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Edit,
                            contentDescription = appString(R.string.action_edit),
                            tint = MaterialTheme.colorScheme.primary,
                        )
                    }
                    IconButton(
                        onClick = onDelete,
                        modifier = Modifier.testTag("delete_tx_${transaction.id}"),
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Delete,
                            contentDescription = appString(R.string.action_delete),
                            tint = MaterialTheme.colorScheme.error,
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun EditTripRouteDialog(
    initialLabel: String,
    onDismiss: () -> Unit,
    onConfirm: (String) -> Unit,
) {
    var routeLabel by remember(initialLabel) { mutableStateOf(initialLabel) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(appString(R.string.trip_edit_route_title)) },
        text = {
            OutlinedTextField(
                value = routeLabel,
                onValueChange = { routeLabel = it },
                label = { Text(appString(R.string.new_trip_route_label)) },
                placeholder = { Text(appString(R.string.new_trip_route_placeholder)) },
                singleLine = true,
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("home_edit_trip_route_input"),
            )
        },
        confirmButton = {
            Button(
                onClick = { onConfirm(routeLabel) },
                modifier = Modifier.testTag("home_edit_trip_route_save"),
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
private fun QuickCashDialog(
    language: AppLanguage,
    calendarSystem: CalendarSystem,
    onDismiss: () -> Unit,
    onConfirm: (amount: Double, passengerName: String, passengerPhone: String, note: String, timestamp: Long) -> Unit,
) {
    var amountText by remember { mutableStateOf("") }
    var nameText by remember { mutableStateOf("") }
    var phoneText by remember { mutableStateOf("") }
    var noteText by remember { mutableStateOf("") }
    var timestamp by remember { mutableLongStateOf(System.currentTimeMillis()) }
    var showError by remember { mutableStateOf(false) }
    var showDatePicker by remember { mutableStateOf(false) }
    var showTimePicker by remember { mutableStateOf(false) }

    val quickAmounts = listOf(10, 15, 20, 30, 50)

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(appString(R.string.quick_cash_title)) },
        text = {
            Column(
                modifier = Modifier.verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    quickAmounts.forEach { preset ->
                        AssistChip(
                            onClick = {
                                amountText = preset.toString()
                                showError = false
                            },
                            label = { Text("$preset ${appString(R.string.currency_etb)}") },
                        )
                    }
                }
                OutlinedTextField(
                    value = amountText,
                    onValueChange = {
                        amountText = it
                        if (showError) showError = false
                    },
                    label = { Text(appString(R.string.amount_etb_label)) },
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                    isError = showError,
                    supportingText = if (showError) {
                        { Text(appString(R.string.invalid_amount_error)) }
                    } else {
                        null
                    },
                    singleLine = true,
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("quick_cash_amount_input"),
                )
                OutlinedTextField(
                    value = nameText,
                    onValueChange = { nameText = it },
                    label = { Text(appString(R.string.passenger_name_label)) },
                    singleLine = true,
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("quick_cash_name_input"),
                )
                OutlinedTextField(
                    value = phoneText,
                    onValueChange = { phoneText = it },
                    label = { Text(appString(R.string.passenger_phone_label)) },
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Phone),
                    singleLine = true,
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("quick_cash_phone_input"),
                )
                Text(
                    text = EthiopicCalendarConverter.formatDateTime(timestamp, calendarSystem, language),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedButton(
                        onClick = { showDatePicker = true },
                        modifier = Modifier.weight(1f),
                    ) {
                        Icon(Icons.Rounded.CalendarMonth, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(4.dp))
                        Text(appString(R.string.action_change_date))
                    }
                    OutlinedButton(
                        onClick = { showTimePicker = true },
                        modifier = Modifier.weight(1f),
                    ) {
                        Icon(Icons.Rounded.Schedule, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(4.dp))
                        Text(appString(R.string.action_change_time))
                    }
                }
                OutlinedTextField(
                    value = noteText,
                    onValueChange = { noteText = it },
                    label = { Text(appString(R.string.note_optional_label)) },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
            }
        },
        confirmButton = {
            Button(
                onClick = {
                    val parsed = amountText.trim().replace(",", "").toDoubleOrNull()
                    if (parsed == null || parsed <= 0.0) {
                        showError = true
                    } else {
                        onConfirm(parsed, nameText, phoneText, noteText, timestamp)
                    }
                },
                modifier = Modifier.testTag("quick_cash_save_button"),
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

    if (showDatePicker) {
        TateDatePickerDialog(
            initialTimestampMillis = timestamp,
            onDismiss = { showDatePicker = false },
            onDateSelected = {
                timestamp = it
                showDatePicker = false
            },
        )
    }

    if (showTimePicker) {
        TateTimePickerDialog(
            initialTimestampMillis = timestamp,
            onDismiss = { showTimePicker = false },
            onTimeSelected = {
                timestamp = it
                showTimePicker = false
            },
        )
    }
}

@Composable
private fun EditManualPaymentDialog(
    transaction: TransactionRecord,
    thresholdEtb: Double,
    language: AppLanguage,
    calendarSystem: CalendarSystem,
    onDismiss: () -> Unit,
    onSave: (
        amount: Double,
        passengerName: String,
        passengerPhone: String,
        note: String,
        timestamp: Long,
        telebirrTxId: String?,
    ) -> Unit,
) {
    val isTelebirr = transaction.paymentMethod == PaymentMethod.TELEBIRR
    var amountText by remember {
        mutableStateOf(EthiopicCalendarConverter.formatEtb(transaction.amountEtb).replace(",", ""))
    }
    var nameText by remember { mutableStateOf(transaction.passengerName) }
    var phoneText by remember { mutableStateOf(transaction.passengerPhone) }
    var txIdText by remember { mutableStateOf(transaction.telebirrTxId.orEmpty()) }
    var noteText by remember { mutableStateOf(transaction.note) }
    var timestamp by remember { mutableLongStateOf(transaction.timestamp) }
    var showError by remember { mutableStateOf(false) }
    var showThresholdError by remember { mutableStateOf(false) }
    var showDatePicker by remember { mutableStateOf(false) }
    var showTimePicker by remember { mutableStateOf(false) }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(appString(R.string.edit_payment_title)) },
        text = {
            Column(
                modifier = Modifier.verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                val errText = when {
                    showError -> appString(R.string.invalid_amount_error)
                    showThresholdError -> appString(
                        R.string.telebirr_threshold_exceeded_error,
                        EthiopicCalendarConverter.formatEtb(thresholdEtb),
                    )
                    else -> null
                }
                OutlinedTextField(
                    value = amountText,
                    onValueChange = {
                        amountText = it
                        if (showError) showError = false
                        if (showThresholdError) showThresholdError = false
                    },
                    label = { Text(appString(R.string.amount_etb_label)) },
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                    isError = errText != null,
                    supportingText = errText?.let { msg -> { Text(msg) } },
                    singleLine = true,
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("cash_amount_input"),
                )
                OutlinedTextField(
                    value = nameText,
                    onValueChange = { nameText = it },
                    label = { Text(appString(R.string.passenger_name_label)) },
                    singleLine = true,
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("edit_passenger_name_input"),
                )
                OutlinedTextField(
                    value = phoneText,
                    onValueChange = { phoneText = it },
                    label = { Text(appString(R.string.passenger_phone_label)) },
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Phone),
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
                if (isTelebirr) {
                    OutlinedTextField(
                        value = txIdText,
                        onValueChange = { txIdText = it },
                        label = { Text(appString(R.string.telebirr_tx_id_optional_label)) },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth(),
                    )
                }
                Text(
                    text = EthiopicCalendarConverter.formatDateTime(timestamp, calendarSystem, language),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedButton(
                        onClick = { showDatePicker = true },
                        modifier = Modifier.weight(1f),
                    ) {
                        Text(appString(R.string.action_change_date))
                    }
                    OutlinedButton(
                        onClick = { showTimePicker = true },
                        modifier = Modifier.weight(1f),
                    ) {
                        Text(appString(R.string.action_change_time))
                    }
                }
                OutlinedTextField(
                    value = noteText,
                    onValueChange = { noteText = it },
                    label = { Text(appString(R.string.note_optional_label)) },
                    singleLine = true,
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("cash_note_input"),
                )
            }
        },
        confirmButton = {
            Button(
                onClick = {
                    val parsed = amountText.trim().replace(",", "").toDoubleOrNull()
                    if (parsed == null || parsed <= 0.0) {
                        showError = true
                    } else if (isTelebirr && parsed >= thresholdEtb) {
                        showThresholdError = true
                    } else {
                        onSave(
                            parsed,
                            nameText,
                            phoneText,
                            noteText,
                            timestamp,
                            if (isTelebirr) txIdText.trim() else null,
                        )
                    }
                },
                modifier = Modifier.testTag("save_cash_button"),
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

    if (showDatePicker) {
        TateDatePickerDialog(
            initialTimestampMillis = timestamp,
            onDismiss = { showDatePicker = false },
            onDateSelected = {
                timestamp = it
                showDatePicker = false
            },
        )
    }

    if (showTimePicker) {
        TateTimePickerDialog(
            initialTimestampMillis = timestamp,
            onDismiss = { showTimePicker = false },
            onTimeSelected = {
                timestamp = it
                showTimePicker = false
            },
        )
    }
}
