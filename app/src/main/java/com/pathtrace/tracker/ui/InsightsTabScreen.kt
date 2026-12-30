package com.pathtrace.tracker.ui

import android.graphics.Color as AndroidColor
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.spring
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.rememberScrollState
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
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import kotlinx.coroutines.delay
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.pathtrace.tracker.analytics.DailyTravelSummary
import com.pathtrace.tracker.analytics.PlaceVisitAggregate
import com.pathtrace.tracker.analytics.TimelineEntry
import com.pathtrace.tracker.analytics.TravelAnalytics
import com.pathtrace.tracker.ui.components.ColoredMetricTile
import com.pathtrace.tracker.ui.components.GlassCard
import com.pathtrace.tracker.ui.components.GradientHeroCard
import com.pathtrace.tracker.ui.components.HeroMetricPill
import com.pathtrace.tracker.ui.components.RatioProgressBar
import com.pathtrace.tracker.ui.components.SectionHeader
import com.pathtrace.tracker.ui.components.StatusPill
import com.pathtrace.tracker.ui.theme.BrandColors
import com.pathtrace.tracker.util.Formatters
import java.util.Locale

@Composable
fun InsightsTabScreen(viewModel: MainViewModel) {
    val state by viewModel.insightsState.collectAsStateWithLifecycle()
    val sbSession by viewModel.supabaseSession.collectAsStateWithLifecycle()
    val syncStatus by viewModel.syncStatus.collectAsStateWithLifecycle()
    val unsyncedCount by viewModel.unsyncedPointCount.collectAsStateWithLifecycle()
    val cloudRollup by viewModel.cloudRollupState.collectAsStateWithLifecycle()
    val stoppedAnchor by viewModel.stoppedAnchor.collectAsStateWithLifecycle()
    val runtime by viewModel.trackingState.collectAsStateWithLifecycle()

    var placeToName by remember { mutableStateOf<PlaceVisitAggregate?>(null) }
    var placeNameInput by remember { mutableStateOf("") }
    var nowMs by remember { mutableLongStateOf(System.currentTimeMillis()) }

    LaunchedEffect(stoppedAnchor, runtime.isTracking) {
        while (!runtime.isTracking && stoppedAnchor != null) {
            nowMs = System.currentTimeMillis()
            delay(5_000L)
        }
    }

    val selected = state.selectedSummary
    val todayKey = TravelAnalytics.dateKeyOf(System.currentTimeMillis())

    LazyColumn(
        modifier = Modifier
            .fillMaxSize()
            .statusBarsPadding()
            .padding(horizontal = 16.dp),
        contentPadding = PaddingValues(top = 14.dp, bottom = 28.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        item {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = "Insights",
                        style = MaterialTheme.typography.headlineSmall,
                        fontWeight = FontWeight.ExtraBold
                    )
                    Text(
                        text = "Your daily movement & stays",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                StatusPill(
                    text = when {
                        !sbSession.isSignedIn -> "Local Only"
                        syncStatus.isSyncing -> "Syncing"
                        unsyncedCount > 0 -> "$unsyncedCount Pending"
                        else -> "Cloud Synced"
                    },
                    dotColor = when {
                        !sbSession.isSignedIn -> BrandColors.SlateMuted
                        syncStatus.isSyncing -> BrandColors.Cyan
                        unsyncedCount > 0 -> BrandColors.Amber
                        else -> BrandColors.Emerald
                    },
                    pulsing = syncStatus.isSyncing,
                    onClick = {
                        if (sbSession.isSignedIn) viewModel.syncNowToSupabase()
                        else viewModel.selectTab(AppTab.SETTINGS)
                    }
                )
            }
        }

        // Sleek Day Picker Pill
        item {
            GlassCard(cornerRadius = 18.dp, elevation = 1.dp) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 6.dp, vertical = 4.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    TextButton(onClick = { viewModel.shiftInsightsDate(-1) }) {
                        Text("‹ Prev", fontWeight = FontWeight.Bold)
                    }
                    Column(
                        horizontalAlignment = Alignment.CenterHorizontally,
                        modifier = Modifier
                            .clip(RoundedCornerShape(10.dp))
                            .clickable { viewModel.resetInsightsToToday() }
                            .padding(horizontal = 12.dp, vertical = 4.dp)
                    ) {
                        Text(
                            text = TravelAnalytics.prettyDateLabel(state.selectedDateKey),
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.ExtraBold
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
                        Text("Next ›", fontWeight = FontWeight.Bold)
                    }
                }
            }
        }

        // Horizontal scrollable strip of ALL recorded days (tap any day -> inspect, or open on Map!)
        if (state.recordedDateKeys.isNotEmpty()) {
            item {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    state.recordedDateKeys.forEach { dayKey ->
                        val isSelected = dayKey == state.selectedDateKey
                        val dotColor = Color(AndroidColor.parseColor(TravelAnalytics.dayColorHex(dayKey)))
                        Surface(
                            shape = RoundedCornerShape(999.dp),
                            color = if (isSelected) MaterialTheme.colorScheme.onBackground else MaterialTheme.colorScheme.surface,
                            border = BorderStroke(
                                1.dp,
                                if (isSelected) dotColor else MaterialTheme.colorScheme.outline.copy(alpha = 0.35f)
                            ),
                            modifier = Modifier.clickable { viewModel.setInsightsDate(dayKey) }
                        ) {
                            Row(
                                modifier = Modifier.padding(horizontal = 12.dp, vertical = 7.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                Box(modifier = Modifier.size(8.dp).background(dotColor, CircleShape))
                                Text(
                                    text = TravelAnalytics.prettyDateLabel(dayKey),
                                    style = MaterialTheme.typography.labelMedium,
                                    fontWeight = FontWeight.Bold,
                                    color = if (isSelected) MaterialTheme.colorScheme.background else MaterialTheme.colorScheme.onSurface
                                )
                            }
                        }
                    }
                }
            }
        }

        // Live Paused Anchor Stay Banner (counts stay time automatically while stopped!)
        if (!runtime.isTracking && stoppedAnchor != null) {
            val anchor = stoppedAnchor!!
            val pausedMs = (nowMs - anchor.stoppedAtUtcMs).coerceAtLeast(0L)
            item {
                GlassCard(
                    cornerRadius = 18.dp,
                    elevation = 1.dp,
                    borderColor = BrandColors.Amber.copy(alpha = 0.45f),
                    modifier = Modifier.clickable {
                        viewModel.focusLocationOnMap(anchor.latitude, anchor.longitude, "Last Stop")
                    }
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(14.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = "Paused at Last Stop",
                                style = MaterialTheme.typography.titleSmall,
                                fontWeight = FontWeight.Bold,
                                color = BrandColors.Amber
                            )
                            Text(
                                text = "Stopped since ${Formatters.formatTimeOnlyLocal(anchor.stoppedAtUtcMs)} • Auto-added when you Start again",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        Text(
                            text = Formatters.formatDuration(pausedMs),
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.ExtraBold,
                            color = BrandColors.Amber
                        )
                    }
                }
            }
        }

        // Vibrant Gradient Hero Card
        item {
            GradientHeroCard {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = "${TravelAnalytics.prettyDateLabel(state.selectedDateKey).uppercase()} DISTANCE",
                        style = MaterialTheme.typography.labelSmall,
                        color = Color.White.copy(alpha = 0.8f),
                        fontWeight = FontWeight.Bold
                    )
                    Surface(
                        shape = RoundedCornerShape(999.dp),
                        color = Color.White.copy(alpha = 0.2f),
                        modifier = Modifier.clickable { viewModel.viewDayOnMap(state.selectedDateKey) }
                    ) {
                        Text(
                            text = "View Day on Map ›",
                            modifier = Modifier.padding(horizontal = 11.dp, vertical = 5.dp),
                            style = MaterialTheme.typography.labelMedium,
                            fontWeight = FontWeight.Bold,
                            color = Color.White
                        )
                    }
                }
                Spacer(modifier = Modifier.height(2.dp))
                Text(
                    text = Formatters.formatDistance(selected?.totalDistanceMeters ?: 0.0),
                    style = MaterialTheme.typography.displaySmall,
                    color = Color.White
                )
                Spacer(modifier = Modifier.height(12.dp))

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Text(
                        text = "Travel ${Formatters.formatDuration(selected?.movingDurationMs ?: 0L)}",
                        style = MaterialTheme.typography.labelMedium,
                        color = BrandColors.CyanBright,
                        fontWeight = FontWeight.Bold
                    )
                    Text(
                        text = "Stayed ${Formatters.formatDuration(selected?.stoppedDurationMs ?: 0L)}",
                        style = MaterialTheme.typography.labelMedium,
                        color = Color(0xFFFDE68A),
                        fontWeight = FontWeight.Bold
                    )
                }
                Spacer(modifier = Modifier.height(6.dp))
                RatioProgressBar(
                    firstValue = selected?.movingDurationMs ?: 0L,
                    secondValue = selected?.stoppedDurationMs ?: 0L,
                    firstColor = BrandColors.CyanBright,
                    secondColor = BrandColors.Amber
                )
                Spacer(modifier = Modifier.height(14.dp))

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    HeroMetricPill("Trips", "${selected?.sessionCount ?: 0}", Modifier.weight(1f))
                    HeroMetricPill("Avg Spd", Formatters.formatSpeed(selected?.avgSpeedMps ?: 0f), Modifier.weight(1f))
                    HeroMetricPill("Max Spd", Formatters.formatSpeed(selected?.maxSpeedMps ?: 0f), Modifier.weight(1f))
                    HeroMetricPill("Cache", "${selected?.cachedHitCount ?: 0}", Modifier.weight(1f))
                }
            }
        }

        // Animated 7-Day Gradient Bar Chart
        item {
            WeeklyTravelChartCard(
                summaries = state.weeklySummaries,
                selectedDateKey = state.selectedDateKey,
                onSelectDay = { viewModel.setInsightsDate(it) }
            )
        }

        // 2x2 All-Time Colored Accent Grid
        item {
            SectionHeader(title = "All-Time Overview")
            Spacer(modifier = Modifier.height(8.dp))
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp), modifier = Modifier.fillMaxWidth()) {
                    ColoredMetricTile("Total Distance", Formatters.formatDistance(state.totalAllTimeDistanceMeters), BrandColors.Teal, Modifier.weight(1f))
                    ColoredMetricTile("Total Trips", "${state.totalAllTimeTrips}", BrandColors.Cyan, Modifier.weight(1f))
                }
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp), modifier = Modifier.fillMaxWidth()) {
                    ColoredMetricTile("Time Traveling", Formatters.formatDuration(state.totalAllTimeMovingMs), BrandColors.Violet, Modifier.weight(1f))
                    ColoredMetricTile("Time Staying", Formatters.formatDuration(state.totalAllTimeStoppedMs), BrandColors.Amber, Modifier.weight(1f))
                }
            }
        }

        // On-demand Vercel Serverless Rollup (saves phone CPU for large historical datasets)
        if (sbSession.isSignedIn) {
            item {
                GlassCard(
                    cornerRadius = 18.dp,
                    elevation = 1.dp,
                    borderColor = BrandColors.Cyan.copy(alpha = 0.30f)
                ) {
                    Column(
                        modifier = Modifier.padding(14.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = "Cloud Analytics (Vercel • bom1)",
                                    style = MaterialTheme.typography.titleSmall,
                                    fontWeight = FontWeight.Bold
                                )
                                Text(
                                    text = "Offloads 30-day & all-time rollup from phone CPU",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                            OutlinedButton(
                                enabled = !cloudRollup.isLoading,
                                onClick = { viewModel.refreshCloudRollup() },
                                shape = RoundedCornerShape(10.dp)
                            ) {
                                Text(if (cloudRollup.isLoading) "Loading..." else "Refresh")
                            }
                        }
                        cloudRollup.summary?.let { s ->
                            Text(
                                text = "${s.trips} trips • ${Formatters.formatDistance(s.totalDistanceMeters)} • Move ${Formatters.formatDuration(s.totalMovingMs)} • Stay ${Formatters.formatDuration(s.totalStoppedMs)}" +
                                    (s.topPlaceName?.let { " • Top: $it" } ?: ""),
                                style = MaterialTheme.typography.bodySmall,
                                fontWeight = FontWeight.Medium,
                                color = MaterialTheme.colorScheme.primary
                            )
                        }
                        cloudRollup.error?.let { err ->
                            Text(err, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.error)
                        }
                    }
                }
            }
        }

        // Places Where You Stayed
        item {
            SectionHeader(
                title = "Places You Stayed",
                subtitle = "Tap any detected stop to name it (e.g. Home, Campus)"
            )
        }

        if (state.placeVisits.isEmpty()) {
            item {
                GlassCard(cornerRadius = 18.dp, elevation = 0.dp) {
                    Row(
                        modifier = Modifier.padding(16.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Box(
                            modifier = Modifier
                                .size(40.dp)
                                .clip(CircleShape)
                                .background(BrandColors.Amber.copy(alpha = 0.16f)),
                            contentAlignment = Alignment.Center
                        ) {
                            Box(
                                modifier = Modifier
                                    .size(12.dp)
                                    .background(BrandColors.Amber, CircleShape)
                            )
                        }
                        Spacer(modifier = Modifier.width(12.dp))
                        Text(
                            text = "Stay anywhere for 1+ minute while tracking and PathTrace will automatically record visit counts and dwell duration.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            }
        } else {
            itemsIndexed(state.placeVisits, key = { _, p -> p.key }) { idx, place ->
                PlaceStayCard(
                    place = place,
                    accent = when (idx % 3) {
                        0 -> BrandColors.Emerald
                        1 -> BrandColors.Amber
                        else -> BrandColors.Violet
                    },
                    onNameClick = {
                        placeToName = place
                        placeNameInput = if (place.isNamed) place.name else ""
                    },
                    onShowMap = { viewModel.focusLocationOnMap(place.centerLat, place.centerLon, place.name) }
                )
            }
        }

        // Arc-style Vertical Daily Timeline
        item {
            SectionHeader(
                title = "Daily Timeline",
                subtitle = TravelAnalytics.prettyDateLabel(state.selectedDateKey)
            )
        }

        if (state.dayTimeline.isEmpty()) {
            item {
                GlassCard(cornerRadius = 18.dp, elevation = 0.dp) {
                    Text(
                        text = "No trips or stays recorded on ${state.selectedDateKey} yet.",
                        modifier = Modifier.padding(16.dp),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
        } else {
            itemsIndexed(
                state.dayTimeline,
                key = { _, e -> "${e::class.simpleName}-${e.sortTimeMs}" }
            ) { idx, entry ->
                TimelineRailItem(
                    entry = entry,
                    isLast = idx == state.dayTimeline.lastIndex,
                    onOpenSession = { sessionId -> viewModel.viewSessionOnMap(sessionId) },
                    onFocusPlace = { lat, lon, label -> viewModel.focusLocationOnMap(lat, lon, label) }
                )
            }
        }
    }

    placeToName?.let { place ->
        AlertDialog(
            onDismissRequest = { placeToName = null },
            title = { Text(if (place.isNamed) "Rename Place" else "Name This Place") },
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
                        shape = RoundedCornerShape(14.dp),
                        label = { Text("Home, RUET, Office...") }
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
                ) { Text("Save") }
            },
            dismissButton = { TextButton(onClick = { placeToName = null }) { Text("Cancel") } }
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
    GlassCard(cornerRadius = 20.dp, elevation = 2.dp) {
        Column(modifier = Modifier.padding(16.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = "7-Day Activity",
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.Bold
                )
                Text(
                    text = "Tap a day",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            Spacer(modifier = Modifier.height(14.dp))
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(122.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.Bottom
            ) {
                for (day in summaries) {
                    val ratio = (day.totalDistanceMeters / maxDist).toFloat().coerceIn(0.08f, 1f)
                    val targetHeight = (74f * ratio).dp
                    val animatedHeight by animateDpAsState(
                        targetValue = targetHeight,
                        animationSpec = spring(stiffness = Spring.StiffnessMediumLow),
                        label = "barHeight"
                    )
                    val isSelected = day.dateKey == selectedDateKey
                    Column(
                        horizontalAlignment = Alignment.CenterHorizontally,
                        modifier = Modifier
                            .weight(1f)
                            .clip(RoundedCornerShape(10.dp))
                            .clickable { onSelectDay(day.dateKey) }
                            .padding(vertical = 4.dp)
                    ) {
                        Text(
                            text = when {
                                day.totalDistanceMeters >= 1000.0 -> "${"%.1f".format(Locale.US, day.totalDistanceMeters / 1000.0)}k"
                                day.totalDistanceMeters > 0.0 -> "${day.totalDistanceMeters.toInt()}"
                                else -> "·"
                            },
                            style = MaterialTheme.typography.labelSmall,
                            fontWeight = if (isSelected) FontWeight.Bold else FontWeight.Normal,
                            color = if (isSelected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1
                        )
                        Spacer(modifier = Modifier.height(6.dp))
                        Box(
                            modifier = Modifier
                                .width(22.dp)
                                .height(animatedHeight)
                                .clip(RoundedCornerShape(999.dp))
                                .background(
                                    if (isSelected) {
                                        Brush.verticalGradient(listOf(BrandColors.CyanBright, BrandColors.TealDeep))
                                    } else {
                                        Brush.verticalGradient(
                                            listOf(
                                                MaterialTheme.colorScheme.primary.copy(alpha = 0.28f),
                                                MaterialTheme.colorScheme.primary.copy(alpha = 0.14f)
                                            )
                                        )
                                    }
                                )
                        )
                        Spacer(modifier = Modifier.height(6.dp))
                        Text(
                            text = day.label,
                            style = MaterialTheme.typography.labelSmall,
                            fontWeight = if (isSelected) FontWeight.ExtraBold else FontWeight.Medium,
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
    accent: Color,
    onNameClick: () -> Unit,
    onShowMap: () -> Unit
) {
    GlassCard(
        cornerRadius = 20.dp,
        elevation = 2.dp,
        borderColor = accent.copy(alpha = 0.22f)
    ) {
        Column(modifier = Modifier.padding(14.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Box(
                    modifier = Modifier
                        .size(42.dp)
                        .clip(CircleShape)
                        .background(accent.copy(alpha = 0.15f)),
                    contentAlignment = Alignment.Center
                ) {
                    Text(
                        text = place.name.take(1).uppercase(),
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.ExtraBold,
                        color = accent
                    )
                }
                Spacer(modifier = Modifier.width(12.dp))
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
                    shape = RoundedCornerShape(999.dp),
                    color = accent.copy(alpha = 0.14f),
                    border = BorderStroke(1.dp, accent.copy(alpha = 0.28f))
                ) {
                    Text(
                        text = "${place.visitCount}× visits",
                        modifier = Modifier.padding(horizontal = 9.dp, vertical = 4.dp),
                        style = MaterialTheme.typography.labelSmall,
                        fontWeight = FontWeight.Bold,
                        color = accent
                    )
                }
            }
            Spacer(modifier = Modifier.height(10.dp))
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Text(
                    text = "Total: ${Formatters.formatDuration(place.totalDurationMs)}",
                    style = MaterialTheme.typography.bodySmall,
                    fontWeight = FontWeight.Bold
                )
                Text(
                    text = "Selected day: ${Formatters.formatDuration(place.selectedDayDurationMs)}",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            Spacer(modifier = Modifier.height(8.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedButton(
                    onClick = onNameClick,
                    shape = RoundedCornerShape(12.dp),
                    contentPadding = PaddingValues(horizontal = 12.dp, vertical = 4.dp)
                ) { Text(if (place.isNamed) "Rename" else "Name Place") }
                TextButton(onClick = onShowMap) { Text("Show on Map") }
            }
        }
    }
}

@Composable
private fun TimelineRailItem(
    entry: TimelineEntry,
    isLast: Boolean,
    onOpenSession: (Long) -> Unit,
    onFocusPlace: (Double, Double, String) -> Unit
) {
    val dotColor = when (entry) {
        is TimelineEntry.Stay -> BrandColors.Amber
        is TimelineEntry.Travel -> BrandColors.Teal
    }
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.Top
    ) {
        Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            modifier = Modifier.width(24.dp)
        ) {
            Spacer(modifier = Modifier.height(14.dp))
            Box(
                modifier = Modifier
                    .size(16.dp)
                    .clip(CircleShape)
                    .background(dotColor.copy(alpha = 0.22f)),
                contentAlignment = Alignment.Center
            ) {
                Box(modifier = Modifier.size(8.dp).background(dotColor, CircleShape))
            }
            if (!isLast) {
                Box(
                    modifier = Modifier
                        .width(2.dp)
                        .height(48.dp)
                        .background(MaterialTheme.colorScheme.outline.copy(alpha = 0.4f))
                )
            }
        }
        Spacer(modifier = Modifier.width(8.dp))

        when (entry) {
            is TimelineEntry.Stay -> {
                GlassCard(
                    cornerRadius = 16.dp,
                    elevation = 0.dp,
                    borderColor = BrandColors.Amber.copy(alpha = 0.28f),
                    modifier = Modifier
                        .weight(1f)
                        .clickable { onFocusPlace(entry.centerLat, entry.centerLon, entry.placeName) }
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(13.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = "Stayed • ${entry.placeName}",
                                style = MaterialTheme.typography.titleSmall,
                                fontWeight = FontWeight.Bold
                            )
                            Text(
                                text = "${Formatters.formatTimeOnlyLocal(entry.arrivedAtUtcMs)} – ${Formatters.formatTimeOnlyLocal(entry.departedAtUtcMs)}",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        Surface(
                            shape = RoundedCornerShape(10.dp),
                            color = BrandColors.Amber.copy(alpha = 0.14f)
                        ) {
                            Text(
                                text = Formatters.formatDuration(entry.durationMs),
                                modifier = Modifier.padding(horizontal = 9.dp, vertical = 4.dp),
                                style = MaterialTheme.typography.labelMedium,
                                fontWeight = FontWeight.Bold,
                                color = Color(0xFFB45309)
                            )
                        }
                    }
                }
            }
            is TimelineEntry.Travel -> {
                GlassCard(
                    cornerRadius = 16.dp,
                    elevation = 1.dp,
                    borderColor = BrandColors.Teal.copy(alpha = 0.28f),
                    modifier = Modifier
                        .weight(1f)
                        .clickable { onOpenSession(entry.sessionId) }
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(13.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = entry.title,
                                style = MaterialTheme.typography.titleSmall,
                                fontWeight = FontWeight.Bold,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            Text(
                                text = "${Formatters.formatTimeOnlyLocal(entry.startTimeUtcMs)} – ${Formatters.formatTimeOnlyLocal(entry.endTimeUtcMs)} • ${Formatters.formatSpeed(entry.avgSpeedMps)}",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        Spacer(modifier = Modifier.width(8.dp))
                        Column(horizontalAlignment = Alignment.End) {
                            Text(
                                text = Formatters.formatDistance(entry.distanceMeters),
                                style = MaterialTheme.typography.titleSmall,
                                fontWeight = FontWeight.ExtraBold,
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
}
