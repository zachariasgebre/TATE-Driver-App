package com.example.ui.screens

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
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
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Edit
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Route
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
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
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.example.R
import com.example.domain.calendar.EthiopicCalendarConverter
import com.example.domain.model.AppLanguage
import com.example.domain.model.CalendarSystem
import com.example.domain.model.TripRecord
import com.example.ui.appString
import com.example.ui.theme.TateCrimsonLight

@Composable
fun TripsScreen(
    trips: List<TripRecord>,
    language: AppLanguage,
    calendarSystem: CalendarSystem,
    onStartNewTrip: (String) -> Unit,
    onUpdateTripLabel: (tripId: Long, label: String) -> Unit = { _, _ -> },
    modifier: Modifier = Modifier,
) {
    var routeInput by remember { mutableStateOf("") }
    var editingTrip by remember { mutableStateOf<TripRecord?>(null) }

    Box(
        modifier = modifier.fillMaxSize(),
        contentAlignment = Alignment.TopCenter,
    ) {
        Column(
            modifier = Modifier
                .widthIn(max = 680.dp)
                .fillMaxSize(),
        ) {
            Text(
                text = appString(R.string.trips_title),
                style = MaterialTheme.typography.headlineMedium,
                modifier = Modifier.padding(horizontal = 20.dp, vertical = 14.dp),
            )

            // Instant trip launcher card — NO confirmation dialog!
            Card(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp),
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.55f)),
                shape = MaterialTheme.shapes.large,
            ) {
                Column(
                    modifier = Modifier.padding(14.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    OutlinedTextField(
                        value = routeInput,
                        onValueChange = { routeInput = it },
                        label = { Text(appString(R.string.new_trip_route_label)) },
                        placeholder = { Text(appString(R.string.new_trip_route_placeholder)) },
                        singleLine = true,
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("trips_optional_route_input"),
                    )
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        Button(
                            onClick = {
                                val route = routeInput.trim()
                                routeInput = ""
                                onStartNewTrip(route)
                            },
                            modifier = Modifier
                                .weight(1f)
                                .height(48.dp)
                                .testTag("trips_new_trip_button"),
                        ) {
                            Icon(Icons.Rounded.PlayArrow, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(Modifier.width(6.dp))
                            Text(appString(R.string.action_new_trip))
                        }

                        OutlinedButton(
                            onClick = {
                                routeInput = ""
                                onStartNewTrip("")
                            },
                            modifier = Modifier
                                .height(48.dp)
                                .testTag("trips_quick_reset_button"),
                        ) {
                            Icon(Icons.Rounded.Refresh, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(Modifier.width(6.dp))
                            Text(appString(R.string.trips_quick_reset_no_route))
                        }
                    }
                    Text(
                        text = appString(R.string.trips_instant_reset_hint),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }

            Spacer(Modifier.height(8.dp))

            if (trips.isEmpty()) {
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
                            imageVector = Icons.Rounded.Route,
                            contentDescription = null,
                            modifier = Modifier.size(56.dp),
                            tint = MaterialTheme.colorScheme.primary.copy(alpha = 0.65f),
                        )
                        Text(
                            text = appString(R.string.trips_empty),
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
                        .testTag("trips_list"),
                    contentPadding = PaddingValues(horizontal = 16.dp, vertical = 8.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    items(trips, key = { it.id }) { trip ->
                        TripCard(
                            trip = trip,
                            language = language,
                            calendarSystem = calendarSystem,
                            onEditRoute = { editingTrip = trip },
                        )
                    }
                }
            }
        }
    }

    editingTrip?.let { trip ->
        var editedLabel by remember(trip.id) { mutableStateOf(trip.label) }
        AlertDialog(
            onDismissRequest = { editingTrip = null },
            title = { Text(appString(R.string.trip_edit_route_title)) },
            text = {
                OutlinedTextField(
                    value = editedLabel,
                    onValueChange = { editedLabel = it },
                    label = { Text(appString(R.string.new_trip_route_label)) },
                    placeholder = { Text(appString(R.string.new_trip_route_placeholder)) },
                    singleLine = true,
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("trip_edit_route_input"),
                )
            },
            confirmButton = {
                Button(
                    onClick = {
                        onUpdateTripLabel(trip.id, editedLabel)
                        editingTrip = null
                    },
                    modifier = Modifier.testTag("trip_edit_route_save_button"),
                ) {
                    Text(appString(R.string.action_save))
                }
            },
            dismissButton = {
                TextButton(onClick = { editingTrip = null }) {
                    Text(appString(R.string.action_cancel))
                }
            },
        )
    }
}

@Composable
private fun TripCard(
    trip: TripRecord,
    language: AppLanguage,
    calendarSystem: CalendarSystem,
    onEditRoute: () -> Unit,
) {
    val startedFormatted = EthiopicCalendarConverter.formatDateTime(
        trip.startedAt,
        calendarSystem,
        language,
    )
    Card(
        modifier = Modifier
            .fillMaxWidth()
            .testTag("trip_card_${trip.id}"),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        border = BorderStroke(
            width = if (trip.isActive) 1.5.dp else 1.dp,
            color = if (trip.isActive) {
                MaterialTheme.colorScheme.primary
            } else {
                MaterialTheme.colorScheme.outline.copy(alpha = 0.5f)
            },
        ),
        shape = MaterialTheme.shapes.medium,
    ) {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                val title = if (trip.label.isNotBlank()) {
                    appString(R.string.home_trip_label_with_name, trip.tripNumber, trip.label)
                } else {
                    appString(R.string.trip_tag, trip.tripNumber)
                }
                Text(
                    text = title,
                    style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold),
                    modifier = Modifier.weight(1f),
                )
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    IconButton(
                        onClick = onEditRoute,
                        modifier = Modifier
                            .size(48.dp)
                            .testTag("trip_edit_route_${trip.id}"),
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Edit,
                            contentDescription = appString(R.string.trip_edit_route_title),
                            tint = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.size(18.dp),
                        )
                    }
                    Surface(
                        color = if (trip.isActive) {
                            MaterialTheme.colorScheme.primaryContainer
                        } else {
                            MaterialTheme.colorScheme.surfaceVariant
                        },
                        shape = MaterialTheme.shapes.small,
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                        ) {
                            if (trip.isActive) {
                                Box(
                                    modifier = Modifier
                                        .size(7.dp)
                                        .clip(CircleShape)
                                        .background(TateCrimsonLight),
                                )
                            }
                            Text(
                                text = if (trip.isActive) {
                                    appString(R.string.trip_status_active)
                                } else {
                                    appString(R.string.trip_status_completed)
                                },
                                style = MaterialTheme.typography.labelSmall,
                            )
                        }
                    }
                }
            }
            Text(
                text = appString(R.string.trip_started_at, startedFormatted),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            trip.endedAt?.let { end ->
                val endedFormatted = EthiopicCalendarConverter.formatDateTime(
                    end,
                    calendarSystem,
                    language,
                )
                Text(
                    text = appString(R.string.trip_ended_at, endedFormatted),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
    }
}
