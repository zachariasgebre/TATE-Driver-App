package com.example.ui.components

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.DatePicker
import androidx.compose.material3.DatePickerDialog
import androidx.compose.material3.DateRangePicker
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TimePicker
import androidx.compose.material3.rememberDatePickerState
import androidx.compose.material3.rememberDateRangePickerState
import androidx.compose.material3.rememberTimePickerState
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.example.R
import com.example.domain.calendar.EthiopicCalendarConverter
import com.example.ui.appString
import java.util.Calendar
import java.util.TimeZone

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun TateDatePickerDialog(
    initialTimestampMillis: Long,
    onDismiss: () -> Unit,
    onDateSelected: (updatedTimestampMillis: Long) -> Unit,
) {
    val localCal = Calendar.getInstance().apply { timeInMillis = initialTimestampMillis }
    val utcInitMillis = Calendar.getInstance(TimeZone.getTimeZone("UTC")).apply {
        clear()
        set(
            localCal.get(Calendar.YEAR),
            localCal.get(Calendar.MONTH),
            localCal.get(Calendar.DAY_OF_MONTH),
        )
    }.timeInMillis

    val datePickerState = rememberDatePickerState(initialSelectedDateMillis = utcInitMillis)

    DatePickerDialog(
        onDismissRequest = onDismiss,
        confirmButton = {
            Button(
                onClick = {
                    val selectedUtc = datePickerState.selectedDateMillis
                    if (selectedUtc != null) {
                        val utcCal = Calendar.getInstance(TimeZone.getTimeZone("UTC")).apply {
                            timeInMillis = selectedUtc
                        }
                        val merged = Calendar.getInstance().apply {
                            timeInMillis = initialTimestampMillis
                            set(Calendar.YEAR, utcCal.get(Calendar.YEAR))
                            set(Calendar.MONTH, utcCal.get(Calendar.MONTH))
                            set(Calendar.DAY_OF_MONTH, utcCal.get(Calendar.DAY_OF_MONTH))
                        }.timeInMillis
                        onDateSelected(merged)
                    } else {
                        onDismiss()
                    }
                },
            ) {
                Text(appString(R.string.action_confirm))
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text(appString(R.string.action_cancel))
            }
        },
    ) {
        DatePicker(state = datePickerState)
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun TateTimePickerDialog(
    initialTimestampMillis: Long,
    onDismiss: () -> Unit,
    onTimeSelected: (updatedTimestampMillis: Long) -> Unit,
) {
    val cal = Calendar.getInstance().apply { timeInMillis = initialTimestampMillis }
    val timePickerState = rememberTimePickerState(
        initialHour = cal.get(Calendar.HOUR_OF_DAY),
        initialMinute = cal.get(Calendar.MINUTE),
    )

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(appString(R.string.action_change_time)) },
        text = {
            Column(verticalArrangement = Arrangement.Center) {
                TimePicker(state = timePickerState)
            }
        },
        confirmButton = {
            Button(
                onClick = {
                    val updated = Calendar.getInstance().apply {
                        timeInMillis = initialTimestampMillis
                        set(Calendar.HOUR_OF_DAY, timePickerState.hour)
                        set(Calendar.MINUTE, timePickerState.minute)
                        set(Calendar.SECOND, 0)
                    }.timeInMillis
                    onTimeSelected(updated)
                },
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

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun TateDateRangePickerDialog(
    onDismiss: () -> Unit,
    onRangeSelected: (startDayKey: String?, endDayKey: String?) -> Unit,
) {
    val rangeState = rememberDateRangePickerState()
    val utcTz = TimeZone.getTimeZone("UTC")

    DatePickerDialog(
        onDismissRequest = onDismiss,
        confirmButton = {
            Button(
                onClick = {
                    val startKey = rangeState.selectedStartDateMillis?.let {
                        EthiopicCalendarConverter.dayKeyFromTimestamp(it, utcTz)
                    }
                    val endKey = rangeState.selectedEndDateMillis?.let {
                        EthiopicCalendarConverter.dayKeyFromTimestamp(it, utcTz)
                    } ?: startKey
                    onRangeSelected(startKey, endKey)
                },
            ) {
                Text(appString(R.string.action_confirm))
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text(appString(R.string.action_cancel))
            }
        },
    ) {
        DateRangePicker(
            state = rangeState,
            title = {
                Text(
                    text = appString(R.string.date_range_picker_title),
                    style = MaterialTheme.typography.titleMedium,
                    modifier = Modifier.padding(start = 24.dp, top = 16.dp),
                )
            },
        )
    }
}
