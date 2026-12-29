package com.pathtrace.tracker.ui

import android.graphics.Color as AndroidColor
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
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
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontFamily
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
import com.pathtrace.tracker.data.db.SavedPlaceEntity
import com.pathtrace.tracker.tracking.GeoMath
import com.pathtrace.tracker.ui.components.GlassCard
import com.pathtrace.tracker.ui.components.StatusPill
import com.pathtrace.tracker.ui.theme.BrandColors
import com.pathtrace.tracker.util.Formatters
import kotlinx.coroutines.delay
import org.maplibre.android.camera.CameraPosition
import org.maplibre.android.camera.CameraUpdateFactory
import org.maplibre.android.geometry.LatLng
import org.maplibre.android.geometry.LatLngBounds
import org.maplibre.android.maps.MapLibreMap
import org.maplibre.android.maps.MapView
import org.maplibre.android.maps.Style
import org.maplibre.android.style.expressions.Expression
import org.maplibre.android.style.layers.CircleLayer
import org.maplibre.android.style.layers.LineLayer
import org.maplibre.android.style.layers.Property
import org.maplibre.android.style.layers.PropertyFactory.circleColor
import org.maplibre.android.style.layers.PropertyFactory.circleOpacity
import org.maplibre.android.style.layers.PropertyFactory.circleRadius
import org.maplibre.android.style.layers.PropertyFactory.circleStrokeColor
import org.maplibre.android.style.layers.PropertyFactory.circleStrokeWidth
import org.maplibre.android.style.layers.PropertyFactory.lineCap
import org.maplibre.android.style.layers.PropertyFactory.lineColor
import org.maplibre.android.style.layers.PropertyFactory.lineJoin
import org.maplibre.android.style.layers.PropertyFactory.lineOpacity
import org.maplibre.android.style.layers.PropertyFactory.lineWidth
import org.maplibre.android.style.layers.PropertyFactory.textAllowOverlap
import org.maplibre.android.style.layers.PropertyFactory.textColor
import org.maplibre.android.style.layers.PropertyFactory.textField
import org.maplibre.android.style.layers.PropertyFactory.textFont
import org.maplibre.android.style.layers.PropertyFactory.textHaloColor
import org.maplibre.android.style.layers.PropertyFactory.textHaloWidth
import org.maplibre.android.style.layers.PropertyFactory.textOffset
import org.maplibre.android.style.layers.PropertyFactory.textSize
import org.maplibre.android.style.layers.SymbolLayer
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
private const val SRC_PLACES = "pathtrace-places-source"

private const val LAYER_ROUTE_GLOW = "pathtrace-route-glow"
private const val LAYER_ROUTE_CASING = "pathtrace-route-casing"
private const val LAYER_ROUTE_LINE = "pathtrace-route-line"
private const val LAYER_POINTS = "pathtrace-points-layer"
private const val LAYER_START = "pathtrace-start-layer"
private const val LAYER_END_HALO = "pathtrace-end-halo"
private const val LAYER_END = "pathtrace-end-layer"
private const val LAYER_PLACES_HALO = "pathtrace-places-halo"
private const val LAYER_PLACES_CIRCLE = "pathtrace-places-circle"
private const val LAYER_PLACES_LABEL = "pathtrace-places-label"

private data class PlaceDialogTarget(
    val latitude: Double,
    val longitude: Double,
    val existingPlace: SavedPlaceEntity? = null,
    val hintLabel: String = "Location Circle"
)

@Composable
fun MapTabScreen(viewModel: MainViewModel) {
    val context = LocalContext.current
    val runtime by viewModel.trackingState.collectAsStateWithLifecycle()
    val viewedSessionId by viewModel.viewedSessionId.collectAsStateWithLifecycle()
    val effectiveSession by viewModel.effectiveSession.collectAsStateWithLifecycle()
    val points by viewModel.effectivePoints.collectAsStateWithLifecycle()
    val savedPlaces by viewModel.savedPlaces.collectAsStateWithLifecycle()
    val updater by viewModel.updaterState.collectAsStateWithLifecycle()
    val focusPoint by viewModel.focusPoint.collectAsStateWithLifecycle()

    var mapInstance by remember { mutableStateOf<MapLibreMap?>(null) }
    var styleReady by remember { mutableStateOf(false) }
    var mapError by remember { mutableStateOf<String?>(null) }
    var styleReloadToken by remember { mutableStateOf(0) }
    var autoFollow by remember { mutableStateOf(true) }
    var placeDialogTarget by remember { mutableStateOf<PlaceDialogTarget?>(null) }
    var placeNameInput by remember { mutableStateOf("") }
    var placeRadiusInput by remember { mutableFloatStateOf(50f) }

    var nowMs by remember { mutableLongStateOf(System.currentTimeMillis()) }
    LaunchedEffect(runtime.isTracking) {
        while (runtime.isTracking) {
            nowMs = System.currentTimeMillis()
            delay(1_000L)
        }
    }

    val haloTransition = rememberInfiniteTransition(label = "mapHalo")
    val haloRadius by haloTransition.animateFloat(
        initialValue = 11f,
        targetValue = 26f,
        animationSpec = infiniteRepeatable(
            animation = tween(1400, easing = FastOutSlowInEasing),
            repeatMode = RepeatMode.Restart
        ),
        label = "haloRadius"
    )
    val haloOpacity by haloTransition.animateFloat(
        initialValue = 0.45f,
        targetValue = 0.05f,
        animationSpec = infiniteRepeatable(
            animation = tween(1400, easing = FastOutSlowInEasing),
            repeatMode = RepeatMode.Restart
        ),
        label = "haloOpacity"
    )

    val lifecycleOwner = LocalLifecycleOwner.current
    val mapView = remember {
        MapView(context).apply { onCreate(null) }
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
            if (points.isEmpty() && map.cameraPosition.zoom < 3.0) {
                map.cameraPosition = CameraPosition.Builder()
                    .target(LatLng(23.8103, 90.4125))
                    .zoom(11.5)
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
                updateSavedPlacesGeoJson(style, savedPlaces)
                fitRouteOnMap(map, points)
            }
        }
    }

    // Keep saved place circles & labels synced on the map
    LaunchedEffect(savedPlaces, styleReady, mapInstance) {
        val style = mapInstance?.style ?: return@LaunchedEffect
        if (!styleReady || !style.isFullyLoaded) return@LaunchedEffect
        updateSavedPlacesGeoJson(style, savedPlaces)
    }

    // Tap ANY location circle (saved place, start, current/end, or waypoint) to name/rename it!
    // Long-press anywhere on the map to create a named place there too.
    DisposableEffect(mapInstance, savedPlaces) {
        val map = mapInstance ?: return@DisposableEffect onDispose {}
        val clickListener = MapLibreMap.OnMapClickListener { latLng ->
            val screenPoint = map.projection.toScreenLocation(latLng)
            val hitFeatures = map.queryRenderedFeatures(
                screenPoint,
                LAYER_PLACES_CIRCLE,
                LAYER_PLACES_LABEL,
                LAYER_END,
                LAYER_END_HALO,
                LAYER_START,
                LAYER_POINTS
            )
            val topFeature = hitFeatures.firstOrNull()
            if (topFeature != null) {
                val pt = topFeature.geometry() as? Point
                val lat = pt?.latitude() ?: latLng.latitude
                val lon = pt?.longitude() ?: latLng.longitude
                val placeId = if (topFeature.hasProperty("placeId")) topFeature.getNumberProperty("placeId").toLong() else null
                val matchedExisting = if (placeId != null) {
                    savedPlaces.find { it.id == placeId }
                } else {
                    savedPlaces.firstOrNull {
                        GeoMath.distanceMeters(it.centerLat, it.centerLon, lat, lon) <= it.radiusMeters
                    }
                }
                val hint = if (topFeature.hasProperty("hintLabel")) topFeature.getStringProperty("hintLabel") else "Location Circle"
                placeDialogTarget = PlaceDialogTarget(
                    latitude = matchedExisting?.centerLat ?: lat,
                    longitude = matchedExisting?.centerLon ?: lon,
                    existingPlace = matchedExisting,
                    hintLabel = hint
                )
                placeNameInput = matchedExisting?.name.orEmpty()
                placeRadiusInput = matchedExisting?.radiusMeters ?: 50f
                true
            } else {
                false
            }
        }
        val longClickListener = MapLibreMap.OnMapLongClickListener { latLng ->
            val nearby = savedPlaces.firstOrNull {
                GeoMath.distanceMeters(it.centerLat, it.centerLon, latLng.latitude, latLng.longitude) <= it.radiusMeters
            }
            placeDialogTarget = PlaceDialogTarget(
                latitude = nearby?.centerLat ?: latLng.latitude,
                longitude = nearby?.centerLon ?: latLng.longitude,
                existingPlace = nearby,
                hintLabel = "Pinned Spot"
            )
            placeNameInput = nearby?.name.orEmpty()
            placeRadiusInput = nearby?.radiusMeters ?: 50f
            true
        }
        map.addOnMapClickListener(clickListener)
        map.addOnMapLongClickListener(longClickListener)
        onDispose {
            map.removeOnMapClickListener(clickListener)
            map.removeOnMapLongClickListener(longClickListener)
        }
    }

    LaunchedEffect(runtime.isTracking, styleReady, haloRadius, haloOpacity) {
        if (!runtime.isTracking || !styleReady) return@LaunchedEffect
        val layer = mapInstance?.style?.getLayerAs<CircleLayer>(LAYER_END_HALO) ?: return@LaunchedEffect
        layer.setProperties(circleRadius(haloRadius), circleOpacity(haloOpacity))
    }

    DisposableEffect(mapView) {
        val listener = MapView.OnDidFailLoadingMapListener { errorMessage ->
            mapError = errorMessage
        }
        mapView.addOnDidFailLoadingMapListener(listener)
        onDispose { mapView.removeOnDidFailLoadingMapListener(listener) }
    }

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
    val displayDistance = if (runtime.isTracking && !isViewingHistory) runtime.totalDistanceMeters else effectiveSession?.totalDistanceMeters ?: 0.0
    val displayPoints = if (runtime.isTracking && !isViewingHistory) runtime.pointCount else points.size
    val displayDurationMs = when {
        runtime.isTracking && !isViewingHistory && runtime.startedAtUtcMs > 0L -> (nowMs - runtime.startedAtUtcMs).coerceAtLeast(0L)
        effectiveSession != null -> ((effectiveSession!!.endTimeUtcMs ?: System.currentTimeMillis()) - effectiveSession!!.startTimeUtcMs).coerceAtLeast(0L)
        else -> 0L
    }
    val displaySpeed = if (runtime.isTracking && !isViewingHistory) runtime.lastSpeedMps else points.lastOrNull()?.speedMps ?: 0f
    val displayAccuracy = if (runtime.isTracking && !isViewingHistory) runtime.lastAccuracyMeters else points.lastOrNull()?.accuracyMeters

    Box(modifier = Modifier.fillMaxSize()) {
        AndroidView(
            factory = { mapView },
            modifier = Modifier.fillMaxSize()
        )

        // Top Floating Glass HUD (Start/Stop is intentionally kept in Settings to avoid accidental taps)
        Column(
            modifier = Modifier
                .align(Alignment.TopCenter)
                .fillMaxWidth()
                .statusBarsPadding()
                .padding(horizontal = 14.dp, vertical = 10.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            GlassCard(
                cornerRadius = 22.dp,
                alpha = 0.92f,
                borderColor = if (runtime.isTracking) BrandColors.Emerald.copy(alpha = 0.45f) else MaterialTheme.colorScheme.outline.copy(alpha = 0.35f),
                elevation = 8.dp
            ) {
                Column(modifier = Modifier.padding(horizontal = 16.dp, vertical = 13.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        StatusPill(
                            text = when {
                                isViewingHistory -> "SAVED ROUTE"
                                runtime.isTracking -> "LIVE • 2s"
                                else -> "IDLE"
                            },
                            dotColor = when {
                                isViewingHistory -> BrandColors.Cyan
                                runtime.isTracking -> BrandColors.Emerald
                                else -> BrandColors.SlateMuted
                            },
                            pulsing = runtime.isTracking && !isViewingHistory
                        )

                        if (isViewingHistory) {
                            TextButton(
                                onClick = { viewModel.clearManualSessionSelection() },
                                modifier = Modifier.height(28.dp)
                            ) {
                                Text("Back to Live", style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.Bold)
                            }
                        } else if (runtime.activeEngine.isNotBlank() && runtime.isTracking) {
                            Surface(
                                shape = RoundedCornerShape(999.dp),
                                color = MaterialTheme.colorScheme.tertiaryContainer
                            ) {
                                Text(
                                    text = if (runtime.activeEngine.contains("Fused")) "Fused GPS" else "LocationMgr",
                                    modifier = Modifier.padding(horizontal = 9.dp, vertical = 3.dp),
                                    style = MaterialTheme.typography.labelSmall,
                                    fontWeight = FontWeight.Bold,
                                    color = MaterialTheme.colorScheme.onTertiaryContainer
                                )
                            }
                        } else {
                            Surface(
                                shape = RoundedCornerShape(999.dp),
                                color = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.7f),
                                modifier = Modifier.clickable { viewModel.selectTab(AppTab.SETTINGS) }
                            ) {
                                Text(
                                    text = "Recorder ›",
                                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp),
                                    style = MaterialTheme.typography.labelSmall,
                                    fontWeight = FontWeight.Bold,
                                    color = MaterialTheme.colorScheme.primary
                                )
                            }
                        }
                    }

                    if (isViewingHistory && effectiveSession != null) {
                        Spacer(modifier = Modifier.height(6.dp))
                        Text(
                            text = effectiveSession!!.title,
                            style = MaterialTheme.typography.titleSmall,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }

                    Spacer(modifier = Modifier.height(10.dp))

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.Bottom
                    ) {
                        Column {
                            Text(
                                text = Formatters.formatDistance(displayDistance),
                                style = MaterialTheme.typography.headlineSmall,
                                fontWeight = FontWeight.ExtraBold,
                                color = MaterialTheme.colorScheme.onSurface
                            )
                            Text("Distance", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                        HudMetric(label = "Duration", value = Formatters.formatDuration(displayDurationMs))
                        HudMetric(label = "Speed", value = Formatters.formatSpeed(displaySpeed))
                    }

                    Spacer(modifier = Modifier.height(9.dp))
                    HorizontalDivider(color = MaterialTheme.colorScheme.outline.copy(alpha = 0.25f))
                    Spacer(modifier = Modifier.height(7.dp))

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = "$displayPoints fixes  •  Acc ${Formatters.formatAccuracy(displayAccuracy)}",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        if (runtime.isTracking && !isViewingHistory) {
                            val stayTxt = if (runtime.currentStayDurationMs >= 10_000L) {
                                "Stay ${Formatters.formatDuration(runtime.currentStayDurationMs)}"
                            } else {
                                "Cache ${runtime.cachedHitCount}"
                            }
                            Text(
                                text = "${runtime.lastUpdateSource.ifBlank { "Warming GPS" }} • $stayTxt",
                                style = MaterialTheme.typography.labelSmall,
                                fontWeight = FontWeight.SemiBold,
                                color = MaterialTheme.colorScheme.primary
                            )
                        } else {
                            Text(
                                text = "Start/Stop in Settings",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }

                    runtime.lastError?.let { err ->
                        Spacer(modifier = Modifier.height(6.dp))
                        Text(err, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.error)
                    }
                }
            }

            if (updater.availableUpdate != null && !updater.bannerDismissed) {
                val release = updater.availableUpdate!!
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .shadow(6.dp, RoundedCornerShape(16.dp))
                        .clip(RoundedCornerShape(16.dp))
                        .background(Brush.horizontalGradient(listOf(Color(0xFF0F766E), Color(0xFF0284C7))))
                        .padding(horizontal = 14.dp, vertical = 10.dp)
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = if (updater.isDownloading) {
                                    "Downloading ${release.tagName} (${(updater.downloadProgress * 100).toInt()}%)"
                                } else {
                                    "New Update • ${release.tagName}"
                                },
                                style = MaterialTheme.typography.labelLarge,
                                color = Color.White,
                                fontWeight = FontWeight.Bold
                            )
                            Text(
                                text = if (updater.isDownloading) "Please keep PathTrace open" else "Tap to install seamlessly",
                                style = MaterialTheme.typography.labelSmall,
                                color = Color.White.copy(alpha = 0.85f)
                            )
                        }
                        if (!updater.isDownloading) {
                            TextButton(onClick = { viewModel.dismissUpdateBanner() }) {
                                Text("Later", color = Color.White.copy(alpha = 0.85f))
                            }
                            Surface(
                                shape = RoundedCornerShape(999.dp),
                                color = Color.White,
                                modifier = Modifier.clickable {
                                    if (updater.needsInstallPermission) {
                                        viewModel.retryPendingInstall(context)
                                    } else {
                                        viewModel.startUpdateDownload(context)
                                    }
                                }
                            ) {
                                Text(
                                    text = if (updater.needsInstallPermission) "Install" else "Update",
                                    modifier = Modifier.padding(horizontal = 14.dp, vertical = 6.dp),
                                    style = MaterialTheme.typography.labelLarge,
                                    color = BrandColors.TealDeep,
                                    fontWeight = FontWeight.Bold
                                )
                            }
                        }
                    }
                }
            }

            if (mapError != null) {
                Surface(
                    shape = RoundedCornerShape(14.dp),
                    color = MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 0.96f),
                    border = BorderStroke(1.dp, BrandColors.Orange.copy(alpha = 0.35f))
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 12.dp, vertical = 6.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Text(
                            text = "Map tiles offline — GPS logging continues safely.",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSecondaryContainer,
                            modifier = Modifier.weight(1f)
                        )
                        TextButton(onClick = { styleReloadToken++ }) { Text("Retry") }
                    }
                }
            }
        }

        // Right-side map camera controls (no Start/Stop button here to prevent accidental stops!)
        Column(
            modifier = Modifier
                .align(Alignment.BottomEnd)
                .padding(end = 16.dp, bottom = 28.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            MapControlButton(
                iconRes = R.drawable.ic_fit_route,
                contentDescription = "Fit route",
                active = false,
                onClick = {
                    val map = mapInstance ?: return@MapControlButton
                    autoFollow = false
                    fitRouteOnMap(map, points)
                }
            )
            MapControlButton(
                iconRes = R.drawable.ic_my_location,
                contentDescription = "Center on latest point",
                active = autoFollow,
                onClick = {
                    val map = mapInstance ?: return@MapControlButton
                    autoFollow = true
                    points.lastOrNull()?.let { last ->
                        map.animateCamera(
                            CameraUpdateFactory.newLatLngZoom(LatLng(last.latitude, last.longitude), 16.5),
                            600
                        )
                    }
                }
            )
        }

        // Attribution pill
        Surface(
            modifier = Modifier
                .align(Alignment.BottomStart)
                .padding(start = 10.dp, bottom = 8.dp),
            shape = RoundedCornerShape(6.dp),
            color = MaterialTheme.colorScheme.surface.copy(alpha = 0.80f)
        ) {
            Text(
                text = "Tap any circle to name place  •  © OpenFreeMap",
                modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp),
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
    }

    placeDialogTarget?.let { target ->
        val existing = target.existingPlace
        AlertDialog(
            onDismissRequest = { placeDialogTarget = null },
            title = {
                Text(if (existing != null) "Edit Place" else "Name This Place")
            },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text(
                        text = "${target.hintLabel} • ${Formatters.formatCoord(target.latitude)}, ${Formatters.formatCoord(target.longitude)}",
                        style = MaterialTheme.typography.bodySmall,
                        fontFamily = FontFamily.Monospace,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    OutlinedTextField(
                        value = placeNameInput,
                        onValueChange = { placeNameInput = it },
                        singleLine = true,
                        shape = RoundedCornerShape(14.dp),
                        label = { Text("Place name (e.g. Home, Campus)") },
                        modifier = Modifier.fillMaxWidth()
                    )
                    Column {
                        Text(
                            text = "Match radius: ${placeRadiusInput.toInt()} m",
                            style = MaterialTheme.typography.labelLarge
                        )
                        Slider(
                            value = placeRadiusInput,
                            onValueChange = { placeRadiusInput = it },
                            valueRange = 25f..200f
                        )
                    }
                    Text(
                        text = "Saved places appear on the map, automatically label stays in Insights, and sync to Supabase.",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            },
            confirmButton = {
                Button(
                    enabled = placeNameInput.isNotBlank(),
                    onClick = {
                        viewModel.savePlaceName(
                            name = placeNameInput,
                            centerLat = target.latitude,
                            centerLon = target.longitude,
                            existingPlaceId = existing?.id,
                            radiusMeters = placeRadiusInput
                        )
                        placeDialogTarget = null
                    }
                ) { Text(if (existing != null) "Save" else "Save Place") }
            },
            dismissButton = {
                Row {
                    if (existing != null) {
                        TextButton(
                            onClick = {
                                viewModel.deleteSavedPlace(existing.id)
                                placeDialogTarget = null
                            },
                            colors = ButtonDefaults.textButtonColors(contentColor = MaterialTheme.colorScheme.error)
                        ) { Text("Delete") }
                    }
                    TextButton(onClick = { placeDialogTarget = null }) { Text("Cancel") }
                }
            }
        )
    }
}

@Composable
private fun MapControlButton(
    iconRes: Int,
    contentDescription: String,
    active: Boolean,
    onClick: () -> Unit
) {
    Surface(
        shape = CircleShape,
        color = if (active) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.surface.copy(alpha = 0.94f),
        border = BorderStroke(
            1.dp,
            if (active) MaterialTheme.colorScheme.primary.copy(alpha = 0.45f) else MaterialTheme.colorScheme.outline.copy(alpha = 0.35f)
        ),
        shadowElevation = 6.dp,
        modifier = Modifier
            .size(48.dp)
            .clip(CircleShape)
            .clickable(onClick = onClick)
    ) {
        Box(contentAlignment = Alignment.Center) {
            Icon(
                painter = painterResource(iconRes),
                contentDescription = contentDescription,
                tint = if (active) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface,
                modifier = Modifier.size(22.dp)
            )
        }
    }
}

@Composable
private fun HudMetric(label: String, value: String) {
    Column(horizontalAlignment = Alignment.End) {
        Text(
            text = value,
            style = MaterialTheme.typography.titleMedium,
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
    if (style.getSource(SRC_ROUTE) == null) style.addSource(GeoJsonSource(SRC_ROUTE))
    if (style.getSource(SRC_POINTS) == null) style.addSource(GeoJsonSource(SRC_POINTS))
    if (style.getSource(SRC_START) == null) style.addSource(GeoJsonSource(SRC_START))
    if (style.getSource(SRC_END) == null) style.addSource(GeoJsonSource(SRC_END))
    if (style.getSource(SRC_PLACES) == null) style.addSource(GeoJsonSource(SRC_PLACES))

    if (style.getLayer(LAYER_ROUTE_GLOW) == null) {
        style.addLayer(
            LineLayer(LAYER_ROUTE_GLOW, SRC_ROUTE).apply {
                setProperties(
                    lineColor(AndroidColor.parseColor("#22D3EE")),
                    lineWidth(13f),
                    lineOpacity(0.28f),
                    lineCap(Property.LINE_CAP_ROUND),
                    lineJoin(Property.LINE_JOIN_ROUND)
                )
            }
        )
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
                    lineWidth(5.2f),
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
                    circleRadius(3.4f),
                    circleColor(AndroidColor.parseColor("#06B6D4")),
                    circleStrokeColor(AndroidColor.WHITE),
                    circleStrokeWidth(1.3f)
                )
            }
        )
    }

    if (style.getLayer(LAYER_START) == null) {
        style.addLayer(
            CircleLayer(LAYER_START, SRC_START).apply {
                setProperties(
                    circleRadius(7.5f),
                    circleColor(AndroidColor.parseColor("#10B981")),
                    circleStrokeColor(AndroidColor.WHITE),
                    circleStrokeWidth(2.6f)
                )
            }
        )
    }

    if (style.getLayer(LAYER_END_HALO) == null) {
        style.addLayer(
            CircleLayer(LAYER_END_HALO, SRC_END).apply {
                setProperties(
                    circleRadius(14f),
                    circleColor(AndroidColor.parseColor("#F97316")),
                    circleOpacity(0.28f)
                )
            }
        )
    }

    if (style.getLayer(LAYER_END) == null) {
        style.addLayer(
            CircleLayer(LAYER_END, SRC_END).apply {
                setProperties(
                    circleRadius(8.2f),
                    circleColor(AndroidColor.parseColor("#F97316")),
                    circleStrokeColor(AndroidColor.WHITE),
                    circleStrokeWidth(2.8f)
                )
            }
        )
    }

    if (style.getLayer(LAYER_PLACES_HALO) == null) {
        style.addLayer(
            CircleLayer(LAYER_PLACES_HALO, SRC_PLACES).apply {
                setProperties(
                    circleRadius(18f),
                    circleColor(AndroidColor.parseColor("#8B5CF6")),
                    circleOpacity(0.20f)
                )
            }
        )
    }

    if (style.getLayer(LAYER_PLACES_CIRCLE) == null) {
        style.addLayer(
            CircleLayer(LAYER_PLACES_CIRCLE, SRC_PLACES).apply {
                setProperties(
                    circleRadius(8.5f),
                    circleColor(AndroidColor.parseColor("#8B5CF6")),
                    circleStrokeColor(AndroidColor.WHITE),
                    circleStrokeWidth(2.5f)
                )
            }
        )
    }

    if (style.getLayer(LAYER_PLACES_LABEL) == null) {
        style.addLayer(
            SymbolLayer(LAYER_PLACES_LABEL, SRC_PLACES).apply {
                setProperties(
                    textField(Expression.get("name")),
                    textFont(arrayOf("Noto Sans Bold")),
                    textSize(12.5f),
                    textColor(AndroidColor.parseColor("#1E1B4B")),
                    textHaloColor(AndroidColor.WHITE),
                    textHaloWidth(2.0f),
                    textOffset(arrayOf(0f, -1.6f)),
                    textAllowOverlap(true)
                )
            }
        )
    }
}

private fun updateSavedPlacesGeoJson(style: Style, places: List<SavedPlaceEntity>) {
    val src = style.getSourceAs<GeoJsonSource>(SRC_PLACES) ?: return
    val features = places.map { p ->
        Feature.fromGeometry(Point.fromLngLat(p.centerLon, p.centerLat)).apply {
            addNumberProperty("placeId", p.id)
            addStringProperty("name", p.name)
            addStringProperty("hintLabel", p.name)
        }
    }
    src.setGeoJson(FeatureCollection.fromFeatures(features))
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
        FeatureCollection.fromFeatures(
            coords.mapIndexed { idx, pt ->
                Feature.fromGeometry(pt).apply {
                    addStringProperty("hintLabel", "Waypoint #${idx + 1}")
                }
            }
        )
    )
    startSource?.setGeoJson(
        Feature.fromGeometry(coords.first()).apply {
            addStringProperty("hintLabel", "Trip Start")
        }
    )
    endSource?.setGeoJson(
        Feature.fromGeometry(coords.last()).apply {
            addStringProperty("hintLabel", "Current / End")
        }
    )
}

private fun fitRouteOnMap(map: MapLibreMap, points: List<LocationPointEntity>) {
    if (points.isEmpty()) return
    if (points.size == 1) {
        val p = points.first()
        map.animateCamera(CameraUpdateFactory.newLatLngZoom(LatLng(p.latitude, p.longitude), 16.5), 600)
        return
    }
    val builder = LatLngBounds.Builder()
    var hasDistinct = false
    val first = points.first()
    for (p in points) {
        builder.include(LatLng(p.latitude, p.longitude))
        if (p.latitude != first.latitude || p.longitude != first.longitude) hasDistinct = true
    }
    if (!hasDistinct) {
        map.animateCamera(CameraUpdateFactory.newLatLngZoom(LatLng(first.latitude, first.longitude), 16.5), 600)
        return
    }
    map.animateCamera(CameraUpdateFactory.newLatLngBounds(builder.build(), 150), 700)
}
