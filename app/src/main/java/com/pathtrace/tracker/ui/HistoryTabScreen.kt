package com.pathtrace.tracker.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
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
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.pathtrace.tracker.R
import com.pathtrace.tracker.data.db.LocationPointEntity
import com.pathtrace.tracker.data.db.TrackingSessionEntity
import com.pathtrace.tracker.export.ExportFormat
import com.pathtrace.tracker.ui.components.ColoredMetricTile
import com.pathtrace.tracker.ui.components.GlassCard
import com.pathtrace.tracker.ui.components.GradientHeroCard
import com.pathtrace.tracker.ui.components.HeroMetricPill
import com.pathtrace.tracker.ui.components.StatusPill
import com.pathtrace.tracker.ui.theme.BrandColors
import com.pathtrace.tracker.util.Formatters
import java.util.Locale

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun HistoryTabScreen(viewModel: MainViewModel) {
    val context = LocalContext.current
    val sessions by viewModel.sessions.collectAsStateWithLifecycle()
    val timelineSession by viewModel.timelineSession.collectAsStateWithLifecycle()
    val timelinePoints by viewModel.timelinePoints.collectAsStateWithLifecycle()
    val timelineDetail by viewModel.timelineSessionDetail.collectAsStateWithLifecycle()

    var renameTarget by remember { mutableStateOf<TrackingSessionEntity?>(null) }
    var renameText by remember { mutableStateOf("") }
    var deleteTarget by remember { mutableStateOf<TrackingSessionEntity?>(null) }

    val totalDistance = remember(sessions) { sessions.sumOf { it.totalDistanceMeters } }
    val totalPoints = remember(sessions) { sessions.sumOf { it.pointCount } }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .statusBarsPadding()
            .padding(horizontal = 16.dp)
    ) {
        Spacer(modifier = Modifier.height(14.dp))
        Text(
            text = "Route History",
            style = MaterialTheme.typography.headlineSmall,
            fontWeight = FontWeight.ExtraBold
        )
        Text(
            text = "Every path recorded locally & synced to cloud",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        Spacer(modifier = Modifier.height(14.dp))

        GradientHeroCard(
            colors = listOf(Color(0xFF0F172A), Color(0xFF0F766E), Color(0xFF0D9488))
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                HeroMetricPill("Trips", "${sessions.size}", Modifier.weight(1f))
                HeroMetricPill("Total Distance", Formatters.formatDistance(totalDistance), Modifier.weight(1.3f))
                HeroMetricPill("Saved Fixes", "$totalPoints", Modifier.weight(1f))
            }
        }

        Spacer(modifier = Modifier.height(14.dp))

        if (sessions.isEmpty()) {
            Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                GlassCard(cornerRadius = 22.dp, elevation = 1.dp) {
                    Column(
                        modifier = Modifier.padding(24.dp),
                        horizontalAlignment = Alignment.CenterHorizontally
                    ) {
                        Text(
                            text = "No trips recorded yet",
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.Bold
                        )
                        Spacer(modifier = Modifier.height(6.dp))
                        Text(
                            text = "Head to the Map tab and tap Start Tracking to capture your first route.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            }
        } else {
            LazyColumn(
                contentPadding = PaddingValues(bottom = 26.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                items(sessions, key = { it.id }) { session ->
                    SessionCard(
                        session = session,
                        onOpenMap = { viewModel.viewSessionOnMap(session.id) },
                        onOpenTimeline = { viewModel.openTimeline(session) },
                        onExport = { format -> viewModel.exportSession(context, session, format) },
                        onRename = {
                            renameTarget = session
                            renameText = session.title
                        },
                        onDelete = { deleteTarget = session }
                    )
                }
            }
        }
    }

    timelineSession?.let { session ->
        val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
        ModalBottomSheet(
            onDismissRequest = { viewModel.closeTimeline() },
            sheetState = sheetState,
            containerColor = MaterialTheme.colorScheme.surface
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp)
            ) {
                Text(
                    text = session.title,
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.ExtraBold
                )
                Text(
                    text = "${timelinePoints.size} positions • ${Formatters.formatDateTimeLocal(session.startTimeUtcMs)}",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                timelineDetail?.let { detail ->
                    Spacer(modifier = Modifier.height(10.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                        ColoredMetricTile("Move", Formatters.formatDuration(detail.movingDurationMs), BrandColors.Teal, Modifier.weight(1f))
                        ColoredMetricTile("Stay", Formatters.formatDuration(detail.stoppedDurationMs), BrandColors.Amber, Modifier.weight(1f))
                    }
                    Spacer(modifier = Modifier.height(8.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                        ColoredMetricTile("Avg Spd", Formatters.formatSpeed(detail.avgMovingSpeedMps), BrandColors.Cyan, Modifier.weight(1f))
                        ColoredMetricTile("Max Spd", Formatters.formatSpeed(detail.maxSpeedMps), BrandColors.Violet, Modifier.weight(1f))
                    }
                }
                Spacer(modifier = Modifier.height(12.dp))

                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    ExportFormat.entries.forEach { format ->
                        OutlinedButton(
                            onClick = { viewModel.exportSession(context, session, format) },
                            shape = RoundedCornerShape(12.dp),
                            contentPadding = PaddingValues(horizontal = 14.dp, vertical = 6.dp)
                        ) { Text(format.label, fontWeight = FontWeight.SemiBold) }
                    }
                }
                Spacer(modifier = Modifier.height(10.dp))
                HorizontalDivider(color = MaterialTheme.colorScheme.outline.copy(alpha = 0.25f))

                if (timelinePoints.isEmpty()) {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(vertical = 32.dp),
                        contentAlignment = Alignment.Center
                    ) {
                        Text(
                            text = "No valid GPS points recorded in this session yet.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                } else {
                    LazyColumn(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(340.dp),
                        contentPadding = PaddingValues(vertical = 8.dp)
                    ) {
                        items(timelinePoints, key = { it.id }) { point ->
                            TimelinePointRow(point = point)
                            HorizontalDivider(color = MaterialTheme.colorScheme.outline.copy(alpha = 0.16f))
                        }
                    }
                }
                Spacer(modifier = Modifier.height(16.dp))
            }
        }
    }

    renameTarget?.let { session ->
        AlertDialog(
            onDismissRequest = { renameTarget = null },
            title = { Text("Rename Route") },
            text = {
                OutlinedTextField(
                    value = renameText,
                    onValueChange = { renameText = it },
                    singleLine = true,
                    shape = RoundedCornerShape(14.dp),
                    label = { Text("Title") }
                )
            },
            confirmButton = {
                Button(onClick = {
                    viewModel.renameSession(session.id, renameText)
                    renameTarget = null
                }) { Text("Save") }
            },
            dismissButton = { TextButton(onClick = { renameTarget = null }) { Text("Cancel") } }
        )
    }

    deleteTarget?.let { session ->
        AlertDialog(
            onDismissRequest = { deleteTarget = null },
            title = { Text("Delete Route?") },
            text = { Text("\"${session.title}\" and all ${session.pointCount} saved GPS points will be permanently deleted.") },
            confirmButton = {
                Button(
                    onClick = {
                        viewModel.deleteSession(session.id)
                        deleteTarget = null
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.error)
                ) { Text("Delete") }
            },
            dismissButton = { TextButton(onClick = { deleteTarget = null }) { Text("Cancel") } }
        )
    }
}

@Composable
private fun SessionCard(
    session: TrackingSessionEntity,
    onOpenMap: () -> Unit,
    onOpenTimeline: () -> Unit,
    onExport: (ExportFormat) -> Unit,
    onRename: () -> Unit,
    onDelete: () -> Unit
) {
    var showExportMenu by remember { mutableStateOf(false) }
    val durationMs = ((session.endTimeUtcMs ?: System.currentTimeMillis()) - session.startTimeUtcMs).coerceAtLeast(0L)
    val accentBrush = if (session.isActive) {
        Brush.verticalGradient(listOf(BrandColors.Emerald, BrandColors.Cyan))
    } else {
        Brush.verticalGradient(listOf(BrandColors.Teal, BrandColors.Cyan.copy(alpha = 0.7f)))
    }

    GlassCard(
        cornerRadius = 20.dp,
        elevation = 3.dp,
        borderColor = if (session.isActive) BrandColors.Emerald.copy(alpha = 0.45f) else MaterialTheme.colorScheme.outline.copy(alpha = 0.28f),
        modifier = Modifier
            .fillMaxWidth()
            .clickable { onOpenMap() }
    ) {
        Row(modifier = Modifier.fillMaxWidth()) {
            Box(
                modifier = Modifier
                    .width(6.dp)
                    .height(142.dp)
                    .background(accentBrush)
            )
            Column(
                modifier = Modifier
                    .weight(1f)
                    .padding(horizontal = 14.dp, vertical = 12.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Text(
                        text = session.title,
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.Bold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f)
                    )
                    if (session.isActive) {
                        Spacer(modifier = Modifier.width(8.dp))
                        StatusPill(text = "LIVE", dotColor = BrandColors.Emerald, pulsing = true)
                    } else if (session.isSynced) {
                        Spacer(modifier = Modifier.width(8.dp))
                        Surface(
                            shape = RoundedCornerShape(999.dp),
                            color = BrandColors.Cyan.copy(alpha = 0.14f)
                        ) {
                            Text(
                                text = "Synced",
                                modifier = Modifier.padding(horizontal = 8.dp, vertical = 2.dp),
                                style = MaterialTheme.typography.labelSmall,
                                color = BrandColors.Cyan,
                                fontWeight = FontWeight.Bold
                            )
                        }
                    }
                }

                Text(
                    text = Formatters.formatDateTimeLocal(session.startTimeUtcMs),
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )

                Spacer(modifier = Modifier.height(10.dp))

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = Formatters.formatDistance(session.totalDistanceMeters),
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.ExtraBold,
                        color = MaterialTheme.colorScheme.primary
                    )
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        MetricChip(Formatters.formatDuration(durationMs))
                        MetricChip("${session.pointCount} pts")
                    }
                }

                Spacer(modifier = Modifier.height(6.dp))

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                        TextButton(onClick = onOpenMap, contentPadding = PaddingValues(horizontal = 8.dp)) {
                            Text("Map", fontWeight = FontWeight.Bold)
                        }
                        TextButton(onClick = onOpenTimeline, contentPadding = PaddingValues(horizontal = 8.dp)) {
                            Text("Details", fontWeight = FontWeight.SemiBold)
                        }
                    }
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Box {
                            IconButton(onClick = { showExportMenu = true }) {
                                Icon(painterResource(R.drawable.ic_share), contentDescription = "Export")
                            }
                            DropdownMenu(expanded = showExportMenu, onDismissRequest = { showExportMenu = false }) {
                                ExportFormat.entries.forEach { format ->
                                    DropdownMenuItem(
                                        text = { Text("Export ${format.label}") },
                                        onClick = {
                                            showExportMenu = false
                                            onExport(format)
                                        }
                                    )
                                }
                            }
                        }
                        IconButton(onClick = onRename) {
                            Icon(painterResource(R.drawable.ic_edit), contentDescription = "Rename")
                        }
                        IconButton(onClick = onDelete) {
                            Icon(
                                painterResource(R.drawable.ic_delete),
                                contentDescription = "Delete",
                                tint = MaterialTheme.colorScheme.error
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun MetricChip(text: String) {
    Surface(
        shape = RoundedCornerShape(8.dp),
        color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.7f)
    ) {
        Text(
            text = text,
            modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
            style = MaterialTheme.typography.labelSmall,
            fontWeight = FontWeight.SemiBold,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
    }
}

@Composable
private fun TimelinePointRow(point: LocationPointEntity) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 8.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Text(
                text = Formatters.formatTimeOnlyLocal(point.timestampUtcMs),
                style = MaterialTheme.typography.labelLarge,
                fontWeight = FontWeight.Bold
            )
            Text(
                text = "+${String.format(Locale.US, "%.1f", point.displacementMeters)} m • ${Formatters.formatSpeed(point.speedMps)}",
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.primary
            )
        }
        Spacer(modifier = Modifier.height(2.dp))
        Text(
            text = "${Formatters.formatCoord(point.latitude)}, ${Formatters.formatCoord(point.longitude)}",
            style = MaterialTheme.typography.bodySmall,
            fontFamily = FontFamily.Monospace
        )
        Text(
            text = "Acc ${Formatters.formatAccuracy(point.accuracyMeters)} • ${point.provider}",
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
    }
}
