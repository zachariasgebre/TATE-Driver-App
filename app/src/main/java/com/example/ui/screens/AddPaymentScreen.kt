package com.example.ui.screens

import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.CalendarMonth
import androidx.compose.material.icons.rounded.Payments
import androidx.compose.material.icons.rounded.Person
import androidx.compose.material.icons.rounded.Phone
import androidx.compose.material.icons.rounded.PhoneAndroid
import androidx.compose.material.icons.rounded.Schedule
import androidx.compose.material.icons.rounded.Tag
import androidx.compose.material3.AssistChip
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import com.example.R
import com.example.domain.calendar.EthiopicCalendarConverter
import com.example.domain.model.AppLanguage
import com.example.domain.model.CalendarSystem
import com.example.domain.model.PaymentMethod
import com.example.domain.model.TripRecord
import com.example.ui.ManualPaymentError
import com.example.ui.appString
import com.example.ui.components.TateDatePickerDialog
import com.example.ui.components.TateTimePickerDialog

@Composable
fun AddPaymentScreen(
    activeTrip: TripRecord?,
    thresholdEtb: Double,
    language: AppLanguage,
    calendarSystem: CalendarSystem,
    manualPaymentError: ManualPaymentError?,
    onClearError: () -> Unit,
    onSaveCashPayment: (
        amountEtb: Double,
        passengerName: String,
        passengerPhone: String,
        note: String,
        timestamp: Long,
    ) -> Unit,
    onSaveManualTelebirrPayment: (
        amountEtb: Double,
        passengerName: String,
        passengerPhone: String,
        transactionId: String?,
        note: String,
        timestamp: Long,
    ) -> Unit,
    modifier: Modifier = Modifier,
) {
    var selectedMethod by rememberSaveable { mutableStateOf(PaymentMethod.CASH) }
    var amountText by rememberSaveable { mutableStateOf("") }
    var passengerName by rememberSaveable { mutableStateOf("") }
    var passengerPhone by rememberSaveable { mutableStateOf("") }
    var transactionId by rememberSaveable { mutableStateOf("") }
    var noteText by rememberSaveable { mutableStateOf("") }
    var selectedTimestamp by rememberSaveable { mutableLongStateOf(System.currentTimeMillis()) }

    var showAmountError by rememberSaveable { mutableStateOf(false) }
    var thresholdErrorAmount by rememberSaveable { mutableStateOf<Double?>(null) }
    var showDatePicker by rememberSaveable { mutableStateOf(false) }
    var showTimePicker by rememberSaveable { mutableStateOf(false) }

    val quickAmounts = listOf(10, 15, 20, 30, 50)
    val isTelebirr = selectedMethod == PaymentMethod.TELEBIRR

    Box(
        modifier = modifier.fillMaxSize(),
        contentAlignment = Alignment.TopCenter,
    ) {
        Column(
            modifier = Modifier
                .widthIn(max = 600.dp)
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 16.dp, vertical = 14.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            Text(
                text = appString(R.string.add_payment_screen_title),
                style = MaterialTheme.typography.headlineMedium,
            )

            // Payment Method Switch: Quick Cash vs Manual Telebirr
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                FilterChip(
                    selected = selectedMethod == PaymentMethod.CASH,
                    onClick = {
                        selectedMethod = PaymentMethod.CASH
                        thresholdErrorAmount = null
                        onClearError()
                    },
                    label = { Text(appString(R.string.payment_mode_quick_cash)) },
                    leadingIcon = { Icon(Icons.Rounded.Payments, contentDescription = null) },
                    modifier = Modifier
                        .weight(1f)
                        .testTag("add_payment_mode_cash"),
                )
                FilterChip(
                    selected = selectedMethod == PaymentMethod.TELEBIRR,
                    onClick = {
                        selectedMethod = PaymentMethod.TELEBIRR
                        thresholdErrorAmount = null
                        onClearError()
                    },
                    label = { Text(appString(R.string.payment_mode_manual_telebirr)) },
                    leadingIcon = { Icon(Icons.Rounded.PhoneAndroid, contentDescription = null) },
                    modifier = Modifier
                        .weight(1f)
                        .testTag("add_payment_mode_telebirr"),
                )
            }

            Text(
                text = if (isTelebirr) {
                    appString(
                        R.string.manual_telebirr_subtitle,
                        EthiopicCalendarConverter.formatEtb(thresholdEtb),
                    )
                } else {
                    appString(R.string.quick_cash_subtitle)
                },
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )

            if (activeTrip != null) {
                Surface(
                    color = MaterialTheme.colorScheme.primaryContainer,
                    shape = MaterialTheme.shapes.small,
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    val label = if (activeTrip.label.isNotBlank()) {
                        appString(R.string.home_trip_label_with_name, activeTrip.tripNumber, activeTrip.label)
                    } else {
                        appString(R.string.home_active_trip, activeTrip.tripNumber)
                    }
                    Text(
                        text = label,
                        style = MaterialTheme.typography.labelLarge,
                        color = MaterialTheme.colorScheme.onPrimaryContainer,
                        modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp),
                    )
                }
            }

            // Quick amount preset chips for rapid driver entry
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                quickAmounts.forEach { preset ->
                    AssistChip(
                        onClick = {
                            amountText = preset.toString()
                            showAmountError = false
                            thresholdErrorAmount = null
                            onClearError()
                        },
                        label = { Text("$preset ${appString(R.string.currency_etb)}") },
                        modifier = Modifier.testTag("quick_amount_chip_$preset"),
                    )
                }
            }

            Card(
                modifier = Modifier.fillMaxWidth(),
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                shape = MaterialTheme.shapes.medium,
            ) {
                Column(
                    modifier = Modifier.padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    val activeThresholdError = thresholdErrorAmount
                        ?: (manualPaymentError as? ManualPaymentError.ThresholdExceeded)?.thresholdEtb
                    val amountErrorMessage = when {
                        showAmountError -> appString(R.string.invalid_amount_error)
                        activeThresholdError != null -> appString(
                            R.string.telebirr_threshold_exceeded_error,
                            EthiopicCalendarConverter.formatEtb(activeThresholdError),
                        )
                        else -> null
                    }

                    OutlinedTextField(
                        value = amountText,
                        onValueChange = {
                            amountText = it
                            if (showAmountError) showAmountError = false
                            if (thresholdErrorAmount != null) thresholdErrorAmount = null
                            if (manualPaymentError != null) onClearError()
                        },
                        label = { Text(appString(R.string.amount_etb_label)) },
                        leadingIcon = {
                            Icon(
                                if (isTelebirr) Icons.Rounded.PhoneAndroid else Icons.Rounded.Payments,
                                contentDescription = null,
                            )
                        },
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                        isError = amountErrorMessage != null,
                        supportingText = amountErrorMessage?.let { msg ->
                            {
                                Text(
                                    text = msg,
                                    modifier = Modifier.testTag("add_payment_amount_error"),
                                )
                            }
                        },
                        singleLine = true,
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("add_payment_amount_input"),
                    )

                    OutlinedTextField(
                        value = passengerName,
                        onValueChange = { passengerName = it },
                        label = { Text(appString(R.string.passenger_name_label)) },
                        placeholder = { Text(appString(R.string.passenger_name_placeholder)) },
                        leadingIcon = { Icon(Icons.Rounded.Person, contentDescription = null) },
                        singleLine = true,
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("add_payment_passenger_name_input"),
                    )

                    OutlinedTextField(
                        value = passengerPhone,
                        onValueChange = { passengerPhone = it },
                        label = { Text(appString(R.string.passenger_phone_label)) },
                        placeholder = { Text(appString(R.string.passenger_phone_placeholder)) },
                        leadingIcon = { Icon(Icons.Rounded.Phone, contentDescription = null) },
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Phone),
                        singleLine = true,
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("add_payment_passenger_phone_input"),
                    )

                    if (isTelebirr) {
                        val dupErr = manualPaymentError as? ManualPaymentError.DuplicateTransactionId
                        OutlinedTextField(
                            value = transactionId,
                            onValueChange = {
                                transactionId = it
                                if (dupErr != null) onClearError()
                            },
                            label = { Text(appString(R.string.telebirr_tx_id_optional_label)) },
                            placeholder = { Text(appString(R.string.telebirr_tx_id_placeholder)) },
                            leadingIcon = { Icon(Icons.Rounded.Tag, contentDescription = null) },
                            isError = dupErr != null,
                            supportingText = dupErr?.let { err ->
                                { Text(appString(R.string.telebirr_duplicate_tx_error, err.txId)) }
                            },
                            singleLine = true,
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("add_payment_tx_id_input"),
                        )
                    }

                    // Date and Time Picker Row
                    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Text(
                            text = appString(R.string.payment_datetime_label),
                            style = MaterialTheme.typography.labelLarge,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        Text(
                            text = EthiopicCalendarConverter.formatDateTime(
                                selectedTimestamp,
                                calendarSystem,
                                language,
                            ),
                            style = MaterialTheme.typography.bodyMedium,
                            modifier = Modifier.testTag("add_payment_datetime_display"),
                        )
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            OutlinedButton(
                                onClick = { showDatePicker = true },
                                modifier = Modifier
                                    .weight(1f)
                                    .testTag("add_payment_change_date_button"),
                            ) {
                                Icon(Icons.Rounded.CalendarMonth, contentDescription = null)
                                Spacer(Modifier.padding(horizontal = 3.dp))
                                Text(appString(R.string.action_change_date))
                            }
                            OutlinedButton(
                                onClick = { showTimePicker = true },
                                modifier = Modifier
                                    .weight(1f)
                                    .testTag("add_payment_change_time_button"),
                            ) {
                                Icon(Icons.Rounded.Schedule, contentDescription = null)
                                Spacer(Modifier.padding(horizontal = 3.dp))
                                Text(appString(R.string.action_change_time))
                            }
                        }
                    }

                    OutlinedTextField(
                        value = noteText,
                        onValueChange = { noteText = it },
                        label = { Text(appString(R.string.note_optional_label)) },
                        singleLine = true,
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("add_payment_note_input"),
                    )
                }
            }

            Button(
                onClick = {
                    val parsed = amountText.trim().replace(",", "").toDoubleOrNull()
                    if (parsed == null || parsed <= 0.0) {
                        showAmountError = true
                    } else if (isTelebirr && parsed >= thresholdEtb) {
                        thresholdErrorAmount = thresholdEtb
                    } else if (isTelebirr) {
                        onSaveManualTelebirrPayment(
                            parsed,
                            passengerName,
                            passengerPhone,
                            transactionId.trim().takeIf { it.isNotEmpty() },
                            noteText,
                            selectedTimestamp,
                        )
                    } else {
                        onSaveCashPayment(
                            parsed,
                            passengerName,
                            passengerPhone,
                            noteText,
                            selectedTimestamp,
                        )
                        amountText = ""
                        passengerName = ""
                        passengerPhone = ""
                        noteText = ""
                        selectedTimestamp = System.currentTimeMillis()
                    }
                },
                modifier = Modifier
                    .fillMaxWidth()
                    .height(54.dp)
                    .testTag("add_payment_save_button"),
                shape = MaterialTheme.shapes.medium,
            ) {
                Text(
                    text = appString(R.string.action_save),
                    style = MaterialTheme.typography.titleMedium,
                )
            }

            Spacer(Modifier.height(12.dp))
        }
    }

    if (showDatePicker) {
        TateDatePickerDialog(
            initialTimestampMillis = selectedTimestamp,
            onDismiss = { showDatePicker = false },
            onDateSelected = {
                selectedTimestamp = it
                showDatePicker = false
            },
        )
    }

    if (showTimePicker) {
        TateTimePickerDialog(
            initialTimestampMillis = selectedTimestamp,
            onDismiss = { showTimePicker = false },
            onTimeSelected = {
                selectedTimestamp = it
                showTimePicker = false
            },
        )
    }
}
