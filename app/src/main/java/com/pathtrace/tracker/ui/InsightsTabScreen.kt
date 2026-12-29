package com.pathtrace.tracker.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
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
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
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
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.pathtrace.tracker.analytics.DailyTravelSummary
import com.pathtrace.tracker.analytics.PlaceVisitAggregate
import com.pathtrace.tracker.analytics.TimelineEntry
import com.pathtrace.tracker.analytics.TravelAnalytics
import com.pathtrace.tracker.util.Formatters

@Composable
fun InsightsTabScreen(viewModel: MainViewModel) {
    val state by viewModel.insightsState.collectAsStateWithLifecycle()
    val sbSession by viewModel.supabaseSession.collectAsStateWithLifecycle()
    val syncStatus by viewModel.syncStatus.collectAsStateWithLifecycle()
    val unsyncedCount by viewModel.unsyncedPointCount.collectAsStateWithLifecycle()

    var placeToName by remember { mutableStateOf<PlaceVisitAggregate?>(null) }
    var placeNameInput by remember { mutableStateOf("") }

    val selected = state.selectedSummary
    val todayKey = TravelAnalytics.dateKeyOf(System.currentTimeMillis())

    LazyColumn(
        modifier = Modifier
            .fillMaxSize()
            .statusBarsPadding()
            .padding(horizontal = 16.dp),
        contentPadding = PaddingValues(top = 12.dp, bottom = 28.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        item {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = "Travel Insights",
                        style = MaterialTheme.typography.headlineSmall,
                        fontWeight = FontWeight.Bold
                    )
                    Text(
                        text = "Daily travel time, stayed places & path details",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                Surface(
                    shape = RoundedCornerShape(12.dp),
                    color = if (sbSession.isSignedIn) {
                        MaterialTheme.colorScheme.primaryContainer
                    } else {
                        MaterialTheme.colorScheme.surfaceVariant
                    },
                    modifier = Modifier.clickable {
                        if (sbSession.isSignedIn) {
                            viewModel.syncNowToSupabase()
                        } else {
                            viewModel.selectTab(AppTab.SETTINGS)
                        }
                    }
                ) {
                    Text(
                        text = when {
                            !sbSession.isSignedIn -> "Cloud Off"
                            syncStatus.isSyncing -> "Syncing..."
                            unsyncedCount > 0 -> "$unsyncedCount Pending"
                            else -> "Synced"
                        },
                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
                        style = MaterialTheme.typography.labelSmall,
                        fontWeight = FontWeight.SemiBold,
                        color = if (sbSession.isSignedIn) {
                            MaterialTheme.colorScheme.onPrimaryContainer
                        } else {
                            MaterialTheme.colorScheme.onSurfaceVariant
                        }
                    )
                }
            }
        }

        // Day navigator
        item {
            Card(
                shape = RoundedCornerShape(16.dp),
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 8.dp, vertical = 6.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    TextButton(onClick = { viewModel.shiftInsightsDate(-1) }) {
                        Text("‹ Prev")
                    }
                    Column(
                        horizontalAlignment = Alignment.CenterHorizontally,
                        modifier = Modifier.clickable { viewModel.resetInsightsToToday() }
                    ) {
                        Text(
                            text = TravelAnalytics.prettyDateLabel(state.selectedDateKey),
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.Bold
                        )
                        Text(
                            text = state.selectedDateKey,
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    TextButton(
                        enabled = state.selectedDateKey < todayKey,
                        onClick = { viewModel.shiftInsightsDate(1) }
                    ) {
                        Text("Next ›")
                    }
                }
            }
        }

        // Hero stats for the selected day
        item {
            Card(
                shape = RoundedCornerShape(20.dp),
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.primaryContainer)
            ) {
                Column(modifier = Modifier.padding(16.dp)) {
                    Text(
                        text = "${TravelAnalytics.prettyDateLabel(state.selectedDateKey)} Summary",
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.SemiBold,
                        color = MaterialTheme.colorScheme.onPrimaryContainer
                    )
                    Spacer(modifier = Modifier.height(10.dp))
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        InsightBigMetric("Distance", Formatters.formatDistance(selected?.totalDistanceMeters ?: 0.0))
                        InsightBigMetric("Travel Time", Formatters.formatDuration(selected?.movingDurationMs ?: 0L))
                        InsightBigMetric("Stay Time", Formatters.formatDuration(selected?.stoppedDurationMs ?: 0L))
                    }
                    Spacer(modifier = Modifier.height(12.dp))
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        InsightSmallMetric("Trips", "${selected?.sessionCount ?: 0}")
                        InsightSmallMetric("Avg Speed", Formatters.formatSpeed(selected?.avgSpeedMps ?: 0f))
                        InsightSmallMetric("Max Speed", Formatters.formatSpeed(selected?.maxSpeedMps ?: 0f))
                        InsightSmallMetric("GPS / Cache", "${selected?.pointCount ?: 0} / ${selected?.cachedHitCount ?: 0}")
                    }
                }
            }
        }

        // 7-day travel bar chart
        item {
            WeeklyTravelChartCard(
                summaries = state.weeklySummaries,
                selectedDateKey = state.selectedDateKey,
                onSelectDay = { viewModel.setInsightsDate(it) }
            )
        }

        // All-time quick recap
        item {
            Card(
                shape = RoundedCornerShape(16.dp),
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(14.dp),
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Column {
                        Text("All-Time Distance", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        Text(Formatters.formatDistance(state.totalAllTimeDistanceMeters), style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
                    }
                    Column {
                        Text("All Travel", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        Text(Formatters.formatDuration(state.totalAllTimeMovingMs), style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
                    }
                    Column {
                        Text("All Stays", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        Text(Formatters.formatDuration(state.totalAllTimeStoppedMs), style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
                    }
                    Column {
                        Text("Trips", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        Text("${state.totalAllTimeTrips}", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
                    }
                }
            }
        }

        // Places stayed
        item {
            Text(
                text = "Places Where You Stayed",
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.Bold,
                modifier = Modifier.padding(top = 4.dp)
            )
        }

        if (state.placeVisits.isEmpty()) {
            item {
                Surface(
                    shape = RoundedCornerShape(14.dp),
                    color = MaterialTheme.colorScheme.surfaceVariant
                ) {
                    Text(
                        text = "No stay episodes detected yet. Keep tracking while resting or staying at a location for 1+ minute—PathTrace automatically tracks how long and how many times you stay there.",
                        modifier = Modifier.padding(14.dp),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
        } else {
            items(state.placeVisits, key = { it.key }) { place ->
                PlaceStayCard(
                    place = place,
                    onNameClick = {
                        placeToName = place
                        placeNameInput = if (place.isNamed) place.name else ""
                    },
                    onShowMap = {
                        viewModel.focusLocationOnMap(place.centerLat, place.centerLon, place.name)
                    }
                )
            }
        }

        // Chronological daily timeline
        item {
            Text(
                text = "Timeline • ${TravelAnalytics.prettyDateLabel(state.selectedDateKey)}",
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.Bold,
                modifier = Modifier.padding(top = 6.dp)
            )
        }

        if (state.dayTimeline.isEmpty()) {
            item {
                Surface(
                    shape = RoundedCornerShape(14.dp),
                    color = MaterialTheme.colorScheme.surfaceVariant
                ) {
                    Text(
                        text = "No trips or stays recorded on ${state.selectedDateKey}.",
                        modifier = Modifier.padding(14.dp),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
        } else {
            items(state.dayTimeline, key = { "${it::class.simpleName}-${it.sortTimeMs}" }) { entry ->
                TimelineEntryCard(
                    entry = entry,
                    onOpenSession = { sessionId -> viewModel.viewSessionOnMap(sessionId) },
                    onFocusPlace = { lat, lon, label -> viewModel.focusLocationOnMap(lat, lon, label) }
                )
            }
        }
    }

    placeToName?.let { place ->
        AlertDialog(
            onDismissRequest = { placeToName = null },
            title = { Text(if (place.isNamed) "Rename Saved Place" else "Name This Place") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(
                        text = "Visited ${place.visitCount}× • ${Formatters.formatCoord(place.centerLat)}, ${Formatters.formatCoord(place.centerLon)}",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    OutlinedTextField(
                        value = placeNameInput,
                        onValueChange = { placeNameInput = it },
                        singleLine = true,
                        label = { Text("e.g. Home, Campus, Office") }
                    )
                }
            },
            confirmButton = {
                Button(
                    onClick = {
                        viewModel.savePlaceName(
                            name = placeNameInput,
                            centerLat = place.centerLat,
                            centerLon = place.centerLon,
                            existingPlaceId = place.savedPlaceId
                        )
                        placeToName = null
                    }
                ) {
                    Text("Save")
                }
            },
            dismissButton = {
                TextButton(onClick = { placeToName = null }) {
                    Text("Cancel")
                }
            }
        )
    }
}

@Composable
private fun InsightBigMetric(label: String, value: String) {
    Column {
        Text(
            text = value,
            style = MaterialTheme.typography.titleMedium,
            fontWeight = FontWeight.Bold,
            color = MaterialTheme.colorScheme.onPrimaryContainer
        )
        Text(
            text = label,
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onPrimaryContainer.copy(alpha = 0.8f)
        )
    }
}

@Composable
private fun InsightSmallMetric(label: String, value: String) {
    Column(horizontalAlignment = Alignment.CenterHorizontally) {
        Text(
            text = value,
            style = MaterialTheme.typography.labelLarge,
            fontWeight = FontWeight.SemiBold,
            color = MaterialTheme.colorScheme.onPrimaryContainer
        )
        Text(
            text = label,
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onPrimaryContainer.copy(alpha = 0.75f)
        )
    }
}

@Composable
private fun WeeklyTravelChartCard(
    summaries: List<DailyTravelSummary>,
    selectedDateKey: String,
    onSelectDay: (String) -> Unit
) {
    val maxDist = (summaries.maxOfOrNull { it.totalDistanceMeters } ?: 0.0).coerceAtLeast(100.0)
    Card(
        shape = RoundedCornerShape(16.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)
    ) {
        Column(modifier = Modifier.padding(14.dp)) {
            Text(
                text = "7-Day Distance Breakdown",
                style = MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.SemiBold
            )
            Spacer(modifier = Modifier.height(10.dp))
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(108.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.Bottom
            ) {
                for (day in summaries) {
                    val ratio = (day.totalDistanceMeters / maxDist).toFloat().coerceIn(0.05f, 1f)
                    val isSelected = day.dateKey == selectedDateKey
                    Column(
                        horizontalAlignment = Alignment.CenterHorizontally,
                        modifier = Modifier
                            .weight(1f)
                            .clip(RoundedCornerShape(8.dp))
                            .clickable { onSelectDay(day.dateKey) }
                            .padding(vertical = 4.dp)
                    ) {
                        Text(
                            text = if (day.totalDistanceMeters >= 1000.0) {
                                "${"%.1f".format(java.util.Locale.US, day.totalDistanceMeters / 1000.0)}k"
                            } else if (day.totalDistanceMeters > 0.0) {
                                "${day.totalDistanceMeters.toInt()}"
                            } else "",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1
                        )
                        Spacer(modifier = Modifier.height(4.dp))
                        Box(
                            modifier = Modifier
                                .width(20.dp)
                                .height((60f * ratio).dp)
                                .clip(RoundedCornerShape(6.dp))
                                .background(
                                    if (isSelected) MaterialTheme.colorScheme.primary
                                    else MaterialTheme.colorScheme.primary.copy(alpha = 0.28f)
                                )
                        )
                        Spacer(modifier = Modifier.height(4.dp))
                        Text(
                            text = day.label,
                            style = MaterialTheme.typography.labelSmall,
                            fontWeight = if (isSelected) FontWeight.Bold else FontWeight.Normal,
                            color = if (isSelected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun PlaceStayCard(
    place: PlaceVisitAggregate,
    onNameClick: () -> Unit,
    onShowMap: () -> Unit
) {
    Card(
        shape = RoundedCornerShape(16.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)
    ) {
        Column(modifier = Modifier.padding(14.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = place.name,
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.Bold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Text(
                        text = "${Formatters.formatCoord(place.centerLat)}, ${Formatters.formatCoord(place.centerLon)}",
                        style = MaterialTheme.typography.labelSmall,
                        fontFamily = FontFamily.Monospace,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                Surface(
                    shape = RoundedCornerShape(8.dp),
                    color = MaterialTheme.colorScheme.secondaryContainer
                ) {
                    Text(
                        text = "${place.visitCount} visits",
                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp),
                        style = MaterialTheme.typography.labelSmall,
                        fontWeight = FontWeight.SemiBold,
                        color = MaterialTheme.colorScheme.onSecondaryContainer
                    )
                }
            }
            Spacer(modifier = Modifier.height(8.dp))
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Text(
                    text = "Total Stay: ${Formatters.formatDuration(place.totalDurationMs)}",
                    style = MaterialTheme.typography.bodySmall,
                    fontWeight = FontWeight.SemiBold
                )
                Text(
                    text = "Selected day: ${Formatters.formatDuration(place.selectedDayDurationMs)}",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            Spacer(modifier = Modifier.height(6.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedButton(
                    onClick = onNameClick,
                    contentPadding = PaddingValues(horizontal = 12.dp, vertical = 4.dp)
                ) {
                    Text(if (place.isNamed) "Rename" else "Name Place")
                }
                TextButton(onClick = onShowMap) {
                    Text("Show on Map")
                }
            }
        }
    }
}

@Composable
private fun TimelineEntryCard(
    entry: TimelineEntry,
    onOpenSession: (Long) -> Unit,
    onFocusPlace: (Double, Double, String) -> Unit
) {
    when (entry) {
        is TimelineEntry.Stay -> {
            Card(
                shape = RoundedCornerShape(14.dp),
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.65f)),
                modifier = Modifier
                    .fillMaxWidth()
                    .clickable { onFocusPlace(entry.centerLat, entry.centerLon, entry.placeName) }
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(12.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = "Stayed • ${entry.placeName}",
                            style = MaterialTheme.typography.bodyMedium,
                            fontWeight = FontWeight.SemiBold
                        )
                        Text(
                            text = "${Formatters.formatTimeOnlyLocal(entry.arrivedAtUtcMs)} – ${Formatters.formatTimeOnlyLocal(entry.departedAtUtcMs)}",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    Text(
                        text = Formatters.formatDuration(entry.durationMs),
                        style = MaterialTheme.typography.labelLarge,
                        fontWeight = FontWeight.Bold,
                        color = MaterialTheme.colorScheme.secondary
                    )
                }
            }
        }
        is TimelineEntry.Travel -> {
            Card(
                shape = RoundedCornerShape(14.dp),
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                modifier = Modifier
                    .fillMaxWidth()
                    .clickable { onOpenSession(entry.sessionId) }
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(12.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = "Traveled • ${entry.title}",
                            style = MaterialTheme.typography.bodyMedium,
                            fontWeight = FontWeight.SemiBold,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        Text(
                            text = "${Formatters.formatTimeOnlyLocal(entry.startTimeUtcMs)} – ${Formatters.formatTimeOnlyLocal(entry.endTimeUtcMs)} • Avg ${Formatters.formatSpeed(entry.avgSpeedMps)} • ${entry.pointCount} pts",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    Spacer(modifier = Modifier.width(8.dp))
                    Column(horizontalAlignment = Alignment.End) {
                        Text(
                            text = Formatters.formatDistance(entry.distanceMeters),
                            style = MaterialTheme.typography.labelLarge,
                            fontWeight = FontWeight.Bold,
                            color = MaterialTheme.colorScheme.primary
                        )
                        Text(
                            text = Formatters.formatDuration(entry.durationMs),
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            }
        }
    }
}
