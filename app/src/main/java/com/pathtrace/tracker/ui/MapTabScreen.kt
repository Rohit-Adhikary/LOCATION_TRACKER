package com.pathtrace.tracker.ui

import android.Manifest
import android.graphics.Color as AndroidColor
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExtendedFloatingActionButton
import androidx.compose.material3.FloatingActionButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SmallFloatingActionButton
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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.pathtrace.tracker.R
import com.pathtrace.tracker.data.db.LocationPointEntity
import com.pathtrace.tracker.util.Formatters
import com.pathtrace.tracker.util.PermissionHelper
import kotlinx.coroutines.delay
import org.maplibre.android.camera.CameraPosition
import org.maplibre.android.camera.CameraUpdateFactory
import org.maplibre.android.geometry.LatLng
import org.maplibre.android.geometry.LatLngBounds
import org.maplibre.android.maps.MapLibreMap
import org.maplibre.android.maps.MapView
import org.maplibre.android.maps.Style
import org.maplibre.android.style.layers.CircleLayer
import org.maplibre.android.style.layers.LineLayer
import org.maplibre.android.style.layers.Property
import org.maplibre.android.style.layers.PropertyFactory.circleColor
import org.maplibre.android.style.layers.PropertyFactory.circleRadius
import org.maplibre.android.style.layers.PropertyFactory.circleStrokeColor
import org.maplibre.android.style.layers.PropertyFactory.circleStrokeWidth
import org.maplibre.android.style.layers.PropertyFactory.lineCap
import org.maplibre.android.style.layers.PropertyFactory.lineColor
import org.maplibre.android.style.layers.PropertyFactory.lineJoin
import org.maplibre.android.style.layers.PropertyFactory.lineWidth
import org.maplibre.android.style.sources.GeoJsonSource
import org.maplibre.geojson.Feature
import org.maplibre.geojson.FeatureCollection
import org.maplibre.geojson.LineString
import org.maplibre.geojson.Point

private const val OPEN_FREE_MAP_STYLE_URL = "https://tiles.openfreemap.org/styles/liberty"

private const val SRC_ROUTE = "pathtrace-route-source"
private const val SRC_POINTS = "pathtrace-points-source"
private const val SRC_START = "pathtrace-start-source"
private const val SRC_END = "pathtrace-end-source"

private const val LAYER_ROUTE_CASING = "pathtrace-route-casing"
private const val LAYER_ROUTE_LINE = "pathtrace-route-line"
private const val LAYER_POINTS = "pathtrace-points-layer"
private const val LAYER_START = "pathtrace-start-layer"
private const val LAYER_END = "pathtrace-end-layer"

@Composable
fun MapTabScreen(viewModel: MainViewModel) {
    val context = LocalContext.current
    val runtime by viewModel.trackingState.collectAsStateWithLifecycle()
    val viewedSessionId by viewModel.viewedSessionId.collectAsStateWithLifecycle()
    val effectiveSession by viewModel.effectiveSession.collectAsStateWithLifecycle()
    val points by viewModel.effectivePoints.collectAsStateWithLifecycle()
    val updater by viewModel.updaterState.collectAsStateWithLifecycle()
    val focusPoint by viewModel.focusPoint.collectAsStateWithLifecycle()

    var mapInstance by remember { mutableStateOf<MapLibreMap?>(null) }
    var styleReady by remember { mutableStateOf(false) }
    var mapError by remember { mutableStateOf<String?>(null) }
    var styleReloadToken by remember { mutableStateOf(0) }
    var autoFollow by remember { mutableStateOf(true) }
    var showBackgroundDialog by remember { mutableStateOf(false) }
    var showDeniedDialog by remember { mutableStateOf(false) }

    var nowMs by remember { mutableLongStateOf(System.currentTimeMillis()) }
    LaunchedEffect(runtime.isTracking) {
        while (runtime.isTracking) {
            nowMs = System.currentTimeMillis()
            delay(1_000L)
        }
    }

    val notificationLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission()
    ) {
        viewModel.startTracking()
        if (!PermissionHelper.hasBackgroundLocationPermission(context)) {
            showBackgroundDialog = true
        }
    }

    val locationPermissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestMultiplePermissions()
    ) { results ->
        val granted = results[Manifest.permission.ACCESS_FINE_LOCATION] == true ||
            results[Manifest.permission.ACCESS_COARSE_LOCATION] == true
        if (granted) {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
                !PermissionHelper.hasNotificationPermission(context)
            ) {
                notificationLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
            } else {
                viewModel.startTracking()
                if (!PermissionHelper.hasBackgroundLocationPermission(context)) {
                    showBackgroundDialog = true
                }
            }
        } else {
            showDeniedDialog = true
        }
    }

    val backgroundPermissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission()
    ) {
        // User chose Allow all the time or stayed on While using app.
    }

    fun onStartClicked() {
        if (!PermissionHelper.hasLocationPermission(context)) {
            locationPermissionLauncher.launch(
                arrayOf(
                    Manifest.permission.ACCESS_FINE_LOCATION,
                    Manifest.permission.ACCESS_COARSE_LOCATION
                )
            )
            return
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
            !PermissionHelper.hasNotificationPermission(context)
        ) {
            notificationLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
            return
        }
        viewModel.startTracking()
        if (!PermissionHelper.hasBackgroundLocationPermission(context)) {
            showBackgroundDialog = true
        }
    }

    val lifecycleOwner = LocalLifecycleOwner.current
    val mapView = remember {
        MapView(context).apply {
            onCreate(null)
        }
    }

    DisposableEffect(lifecycleOwner, mapView) {
        var isDestroyed = false
        val destroyOnce = {
            if (!isDestroyed) {
                isDestroyed = true
                mapView.onStop()
                mapView.onDestroy()
            }
        }
        val observer = LifecycleEventObserver { _, event ->
            when (event) {
                Lifecycle.Event.ON_START -> if (!isDestroyed) mapView.onStart()
                Lifecycle.Event.ON_RESUME -> if (!isDestroyed) mapView.onResume()
                Lifecycle.Event.ON_PAUSE -> if (!isDestroyed) mapView.onPause()
                Lifecycle.Event.ON_STOP -> if (!isDestroyed) mapView.onStop()
                Lifecycle.Event.ON_DESTROY -> destroyOnce()
                else -> Unit
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose {
            lifecycleOwner.lifecycle.removeObserver(observer)
            destroyOnce()
        }
    }

    LaunchedEffect(mapView, styleReloadToken) {
        mapError = null
        styleReady = false
        mapView.getMapAsync { map ->
            mapInstance = map
            // Default camera centered over South Asia (Dhaka) before any GPS fix arrives
            if (points.isEmpty() && map.cameraPosition.zoom < 3.0) {
                map.cameraPosition = CameraPosition.Builder()
                    .target(LatLng(23.8103, 90.4125))
                    .zoom(11.0)
                    .build()
            }
            map.addOnCameraMoveStartedListener { reason ->
                if (reason == MapLibreMap.OnCameraMoveStartedListener.REASON_API_GESTURE) {
                    autoFollow = false
                }
            }
            map.setStyle(OPEN_FREE_MAP_STYLE_URL) { style ->
                ensureRouteLayers(style)
                styleReady = true
                updateRouteGeoJson(style, points)
                fitRouteOnMap(map, points)
            }
        }
    }

    // Track map tile/style loading errors gracefully (offline mode still records!)
    DisposableEffect(mapView) {
        val listener = MapView.OnDidFailLoadingMapListener { errorMessage ->
            mapError = errorMessage
        }
        mapView.addOnDidFailLoadingMapListener(listener)
        onDispose {
            mapView.removeOnDidFailLoadingMapListener(listener)
        }
    }

    // Push updated polyline and markers to MapLibre whenever new fixes arrive or session changes
    LaunchedEffect(points, styleReady, mapInstance) {
        val map = mapInstance ?: return@LaunchedEffect
        val style = map.style ?: return@LaunchedEffect
        if (!styleReady || !style.isFullyLoaded) return@LaunchedEffect

        updateRouteGeoJson(style, points)

        val last = points.lastOrNull() ?: return@LaunchedEffect
        if (focusPoint != null) return@LaunchedEffect
        if (viewedSessionId != null) {
            fitRouteOnMap(map, points)
        } else if (autoFollow) {
            val target = LatLng(last.latitude, last.longitude)
            val zoom = if (map.cameraPosition.zoom < 14.5) 16.0 else map.cameraPosition.zoom
            map.animateCamera(CameraUpdateFactory.newLatLngZoom(target, zoom), 600)
        }
    }

    LaunchedEffect(focusPoint, mapInstance, styleReady) {
        val target = focusPoint ?: return@LaunchedEffect
        val map = mapInstance ?: return@LaunchedEffect
        if (!styleReady) return@LaunchedEffect
        autoFollow = false
        map.animateCamera(
            CameraUpdateFactory.newLatLngZoom(LatLng(target.latitude, target.longitude), 17.0),
            700
        )
        viewModel.consumeFocusPoint()
    }

    val isViewingHistory = viewedSessionId != null && effectiveSession != null
    val displayDistance = if (runtime.isTracking && !isViewingHistory) {
        runtime.totalDistanceMeters
    } else {
        effectiveSession?.totalDistanceMeters ?: 0.0
    }
    val displayPoints = if (runtime.isTracking && !isViewingHistory) {
        runtime.pointCount
    } else {
        points.size
    }
    val displayDurationMs = when {
        runtime.isTracking && !isViewingHistory && runtime.startedAtUtcMs > 0L ->
            (nowMs - runtime.startedAtUtcMs).coerceAtLeast(0L)
        effectiveSession != null -> {
            val end = effectiveSession!!.endTimeUtcMs ?: System.currentTimeMillis()
            (end - effectiveSession!!.startTimeUtcMs).coerceAtLeast(0L)
        }
        else -> 0L
    }
    val displaySpeed = if (runtime.isTracking && !isViewingHistory) {
        runtime.lastSpeedMps
    } else {
        points.lastOrNull()?.speedMps ?: 0f
    }
    val displayAccuracy = if (runtime.isTracking && !isViewingHistory) {
        runtime.lastAccuracyMeters
    } else {
        points.lastOrNull()?.accuracyMeters
    }

    Box(modifier = Modifier.fillMaxSize()) {
        AndroidView(
            factory = { mapView },
            modifier = Modifier.fillMaxSize()
        )

        // Top floating HUD card
        Column(
            modifier = Modifier
                .align(Alignment.TopCenter)
                .fillMaxWidth()
                .statusBarsPadding()
                .padding(horizontal = 12.dp, vertical = 10.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Card(
                shape = RoundedCornerShape(20.dp),
                colors = CardDefaults.cardColors(
                    containerColor = MaterialTheme.colorScheme.surface.copy(alpha = 0.94f)
                ),
                elevation = CardDefaults.cardElevation(defaultElevation = 4.dp)
            ) {
                Column(modifier = Modifier.padding(horizontal = 16.dp, vertical = 12.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Box(
                                modifier = Modifier
                                    .size(10.dp)
                                    .background(
                                        color = if (runtime.isTracking) Color(0xFF16A34A) else MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.4f),
                                        shape = CircleShape
                                    )
                            )
                            Spacer(modifier = Modifier.width(8.dp))
                            Text(
                                text = when {
                                    isViewingHistory -> effectiveSession?.title ?: "Saved Route"
                                    runtime.isTracking -> "Recording Live"
                                    effectiveSession != null -> effectiveSession?.title ?: "Latest Route"
                                    else -> "Ready to Track"
                                },
                                style = MaterialTheme.typography.titleSmall,
                                fontWeight = FontWeight.SemiBold,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                        if (runtime.activeEngine.isNotBlank() && runtime.isTracking && !isViewingHistory) {
                            Surface(
                                shape = RoundedCornerShape(10.dp),
                                color = MaterialTheme.colorScheme.primaryContainer
                            ) {
                                Text(
                                    text = if (runtime.activeEngine.contains("Fused")) "Fused GPS" else "LocationMgr",
                                    modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp),
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onPrimaryContainer
                                )
                            }
                        } else if (isViewingHistory) {
                            TextButton(
                                onClick = { viewModel.clearManualSessionSelection() },
                                modifier = Modifier.height(28.dp)
                            ) {
                                Text("Live", style = MaterialTheme.typography.labelMedium)
                            }
                        }
                    }

                    Spacer(modifier = Modifier.height(10.dp))

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        HudMetric(label = "Distance", value = Formatters.formatDistance(displayDistance))
                        HudMetric(label = "Duration", value = Formatters.formatDuration(displayDurationMs))
                        HudMetric(label = "Speed", value = Formatters.formatSpeed(displaySpeed))
                        HudMetric(label = "Points", value = "$displayPoints")
                        HudMetric(label = "Acc.", value = Formatters.formatAccuracy(displayAccuracy))
                    }

                    if (runtime.isTracking && !isViewingHistory) {
                        Spacer(modifier = Modifier.height(6.dp))
                        val staySuffix = if (runtime.currentStayDurationMs >= 10_000L) {
                            " • Staying ${Formatters.formatDuration(runtime.currentStayDurationMs)}"
                        } else ""
                        Text(
                            text = "${runtime.lastUpdateSource.ifBlank { "2s loop active" }} • Cache ticks: ${runtime.cachedHitCount} • Skipped: ${runtime.rejectedCount}$staySuffix",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }

                    runtime.lastError?.let { err ->
                        Spacer(modifier = Modifier.height(6.dp))
                        Text(
                            text = err,
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.error
                        )
                    }
                }
            }

            if (updater.availableUpdate != null && !updater.bannerDismissed) {
                val release = updater.availableUpdate!!
                Surface(
                    shape = RoundedCornerShape(14.dp),
                    color = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.96f),
                    shadowElevation = 3.dp
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 12.dp, vertical = 6.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Text(
                            text = if (updater.isDownloading) {
                                "Downloading ${release.tagName} (${(updater.downloadProgress * 100).toInt()}%)..."
                            } else {
                                "Update ${release.tagName} available"
                            },
                            style = MaterialTheme.typography.labelMedium,
                            fontWeight = FontWeight.SemiBold,
                            color = MaterialTheme.colorScheme.onPrimaryContainer,
                            modifier = Modifier.weight(1f)
                        )
                        if (!updater.isDownloading) {
                            TextButton(onClick = { viewModel.dismissUpdateBanner() }) {
                                Text("Later")
                            }
                            Button(
                                onClick = {
                                    if (updater.needsInstallPermission) {
                                        viewModel.retryPendingInstall(context)
                                    } else {
                                        viewModel.startUpdateDownload(context)
                                    }
                                }
                            ) {
                                Text(if (updater.needsInstallPermission) "Install" else "Update")
                            }
                        }
                    }
                }
            }

            if (mapError != null) {
                Surface(
                    shape = RoundedCornerShape(14.dp),
                    color = MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 0.95f)
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 12.dp, vertical = 6.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Text(
                            text = "Map tiles offline. GPS recording still works locally.",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSecondaryContainer,
                            modifier = Modifier.weight(1f)
                        )
                        TextButton(onClick = { styleReloadToken++ }) {
                            Text("Retry")
                        }
                    }
                }
            }
        }

        // Right-side map controls
        Column(
            modifier = Modifier
                .align(Alignment.BottomEnd)
                .padding(end = 16.dp, bottom = 92.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            SmallFloatingActionButton(
                onClick = {
                    val map = mapInstance ?: return@SmallFloatingActionButton
                    autoFollow = false
                    fitRouteOnMap(map, points)
                },
                containerColor = MaterialTheme.colorScheme.surface,
                contentColor = MaterialTheme.colorScheme.onSurface
            ) {
                Icon(
                    painter = painterResource(R.drawable.ic_fit_route),
                    contentDescription = "Fit route"
                )
            }
            SmallFloatingActionButton(
                onClick = {
                    val map = mapInstance ?: return@SmallFloatingActionButton
                    autoFollow = true
                    points.lastOrNull()?.let { last ->
                        map.animateCamera(
                            CameraUpdateFactory.newLatLngZoom(LatLng(last.latitude, last.longitude), 16.5),
                            600
                        )
                    }
                },
                containerColor = if (autoFollow) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.surface,
                contentColor = if (autoFollow) MaterialTheme.colorScheme.onPrimaryContainer else MaterialTheme.colorScheme.onSurface
            ) {
                Icon(
                    painter = painterResource(R.drawable.ic_my_location),
                    contentDescription = "Center on latest point"
                )
            }
        }

        // Primary Start / Stop CTA button
        ExtendedFloatingActionButton(
            onClick = {
                if (runtime.isTracking) viewModel.stopTracking() else onStartClicked()
            },
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .padding(bottom = 20.dp),
            containerColor = if (runtime.isTracking) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.primary,
            contentColor = if (runtime.isTracking) MaterialTheme.colorScheme.onError else MaterialTheme.colorScheme.onPrimary,
            elevation = FloatingActionButtonDefaults.elevation(defaultElevation = 6.dp),
            icon = {
                Icon(
                    painter = painterResource(if (runtime.isTracking) R.drawable.ic_stop else R.drawable.ic_play),
                    contentDescription = null
                )
            },
            text = {
                Text(
                    text = if (runtime.isTracking) "Stop Tracking" else "Start Tracking",
                    fontWeight = FontWeight.SemiBold
                )
            }
        )

        // OpenFreeMap attribution chip (required for OpenStreetMap data credit)
        Surface(
            modifier = Modifier
                .align(Alignment.BottomStart)
                .padding(start = 10.dp, bottom = 6.dp),
            shape = RoundedCornerShape(6.dp),
            color = MaterialTheme.colorScheme.surface.copy(alpha = 0.78f)
        ) {
            Text(
                text = "© OpenStreetMap • OpenFreeMap",
                modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp),
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
    }

    if (showBackgroundDialog && Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
        AlertDialog(
            onDismissRequest = { showBackgroundDialog = false },
            title = { Text("Allow Background Location") },
            text = {
                Text(
                    "To keep recording your displacement accurately when your screen is off or " +
                        "another app is open, select \"Allow all the time\" for PathTrace. " +
                        "You can always stop tracking anytime from the notification."
                )
            },
            confirmButton = {
                Button(
                    onClick = {
                        showBackgroundDialog = false
                        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                            PermissionHelper.openAppSettings(context)
                        } else {
                            backgroundPermissionLauncher.launch(Manifest.permission.ACCESS_BACKGROUND_LOCATION)
                        }
                    }
                ) {
                    Text(if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) "Open Settings" else "Allow")
                }
            },
            dismissButton = {
                TextButton(onClick = { showBackgroundDialog = false }) {
                    Text("Not now")
                }
            }
        )
    }

    if (showDeniedDialog) {
        AlertDialog(
            onDismissRequest = { showDeniedDialog = false },
            title = { Text("Location Permission Needed") },
            text = {
                Text(
                    "PathTrace stores all your location data strictly on your phone. " +
                        "Please grant location permission in app settings to record your movement."
                )
            },
            confirmButton = {
                Button(
                    onClick = {
                        showDeniedDialog = false
                        PermissionHelper.openAppSettings(context)
                    }
                ) {
                    Text("Open Settings")
                }
            },
            dismissButton = {
                TextButton(onClick = { showDeniedDialog = false }) {
                    Text("Cancel")
                }
            }
        )
    }
}

@Composable
private fun HudMetric(label: String, value: String) {
    Column(horizontalAlignment = Alignment.CenterHorizontally) {
        Text(
            text = value,
            style = MaterialTheme.typography.titleSmall,
            fontWeight = FontWeight.Bold,
            color = MaterialTheme.colorScheme.onSurface
        )
        Text(
            text = label,
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
    }
}

private fun ensureRouteLayers(style: Style) {
    if (style.getSource(SRC_ROUTE) == null) {
        style.addSource(GeoJsonSource(SRC_ROUTE))
    }
    if (style.getSource(SRC_POINTS) == null) {
        style.addSource(GeoJsonSource(SRC_POINTS))
    }
    if (style.getSource(SRC_START) == null) {
        style.addSource(GeoJsonSource(SRC_START))
    }
    if (style.getSource(SRC_END) == null) {
        style.addSource(GeoJsonSource(SRC_END))
    }

    if (style.getLayer(LAYER_ROUTE_CASING) == null) {
        style.addLayer(
            LineLayer(LAYER_ROUTE_CASING, SRC_ROUTE).apply {
                setProperties(
                    lineColor(AndroidColor.WHITE),
                    lineWidth(8.5f),
                    lineCap(Property.LINE_CAP_ROUND),
                    lineJoin(Property.LINE_JOIN_ROUND)
                )
            }
        )
    }

    if (style.getLayer(LAYER_ROUTE_LINE) == null) {
        style.addLayer(
            LineLayer(LAYER_ROUTE_LINE, SRC_ROUTE).apply {
                setProperties(
                    lineColor(AndroidColor.parseColor("#0D9488")),
                    lineWidth(5.0f),
                    lineCap(Property.LINE_CAP_ROUND),
                    lineJoin(Property.LINE_JOIN_ROUND)
                )
            }
        )
    }

    if (style.getLayer(LAYER_POINTS) == null) {
        style.addLayer(
            CircleLayer(LAYER_POINTS, SRC_POINTS).apply {
                minZoom = 14.5f
                setProperties(
                    circleRadius(3.2f),
                    circleColor(AndroidColor.parseColor("#14B8A6")),
                    circleStrokeColor(AndroidColor.WHITE),
                    circleStrokeWidth(1.2f)
                )
            }
        )
    }

    if (style.getLayer(LAYER_START) == null) {
        style.addLayer(
            CircleLayer(LAYER_START, SRC_START).apply {
                setProperties(
                    circleRadius(7.5f),
                    circleColor(AndroidColor.parseColor("#16A34A")),
                    circleStrokeColor(AndroidColor.WHITE),
                    circleStrokeWidth(2.5f)
                )
            }
        )
    }

    if (style.getLayer(LAYER_END) == null) {
        style.addLayer(
            CircleLayer(LAYER_END, SRC_END).apply {
                setProperties(
                    circleRadius(8.0f),
                    circleColor(AndroidColor.parseColor("#F97316")),
                    circleStrokeColor(AndroidColor.WHITE),
                    circleStrokeWidth(2.8f)
                )
            }
        )
    }
}

private fun updateRouteGeoJson(style: Style, points: List<LocationPointEntity>) {
    val routeSource = style.getSourceAs<GeoJsonSource>(SRC_ROUTE)
    val pointsSource = style.getSourceAs<GeoJsonSource>(SRC_POINTS)
    val startSource = style.getSourceAs<GeoJsonSource>(SRC_START)
    val endSource = style.getSourceAs<GeoJsonSource>(SRC_END)

    if (points.isEmpty()) {
        val empty = FeatureCollection.fromFeatures(emptyArray())
        routeSource?.setGeoJson(empty)
        pointsSource?.setGeoJson(empty)
        startSource?.setGeoJson(empty)
        endSource?.setGeoJson(empty)
        return
    }

    val coords = points.map { Point.fromLngLat(it.longitude, it.latitude) }

    if (coords.size >= 2) {
        routeSource?.setGeoJson(Feature.fromGeometry(LineString.fromLngLats(coords)))
    } else {
        routeSource?.setGeoJson(FeatureCollection.fromFeatures(emptyArray()))
    }

    pointsSource?.setGeoJson(
        FeatureCollection.fromFeatures(coords.map { Feature.fromGeometry(it) })
    )
    startSource?.setGeoJson(Feature.fromGeometry(coords.first()))
    endSource?.setGeoJson(Feature.fromGeometry(coords.last()))
}

private fun fitRouteOnMap(map: MapLibreMap, points: List<LocationPointEntity>) {
    if (points.isEmpty()) return
    if (points.size == 1) {
        val p = points.first()
        map.animateCamera(CameraUpdateFactory.newLatLngZoom(LatLng(p.latitude, p.longitude), 16.5), 600)
        return
    }
    val builder = LatLngBounds.Builder()
    var hasDistinctBounds = false
    val first = points.first()
    for (p in points) {
        builder.include(LatLng(p.latitude, p.longitude))
        if (p.latitude != first.latitude || p.longitude != first.longitude) {
            hasDistinctBounds = true
        }
    }
    if (!hasDistinctBounds) {
        map.animateCamera(CameraUpdateFactory.newLatLngZoom(LatLng(first.latitude, first.longitude), 16.5), 600)
        return
    }
    map.animateCamera(CameraUpdateFactory.newLatLngBounds(builder.build(), 140), 700)
}
