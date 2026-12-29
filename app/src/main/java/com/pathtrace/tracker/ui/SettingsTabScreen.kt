package com.pathtrace.tracker.ui

import android.Manifest
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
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
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.pathtrace.tracker.BuildConfig
import com.pathtrace.tracker.R
import com.pathtrace.tracker.data.EnginePreference
import com.pathtrace.tracker.data.ThemeMode
import com.pathtrace.tracker.data.TrackingPreset
import com.pathtrace.tracker.ui.components.GlassCard
import com.pathtrace.tracker.ui.components.GradientHeroCard
import com.pathtrace.tracker.ui.components.PulsingDot
import com.pathtrace.tracker.ui.components.SectionHeader
import com.pathtrace.tracker.ui.components.StatusPill
import com.pathtrace.tracker.ui.theme.BrandColors
import com.pathtrace.tracker.util.Formatters
import com.pathtrace.tracker.util.PermissionHelper
import java.util.Locale

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun SettingsTabScreen(viewModel: MainViewModel) {
    val context = LocalContext.current
    val config by viewModel.config.collectAsStateWithLifecycle()
    val themeMode by viewModel.themeMode.collectAsStateWithLifecycle()
    val runtime by viewModel.trackingState.collectAsStateWithLifecycle()
    val updater by viewModel.updaterState.collectAsStateWithLifecycle()
    val sbSession by viewModel.supabaseSession.collectAsStateWithLifecycle()
    val syncStatus by viewModel.syncStatus.collectAsStateWithLifecycle()
    val cloudAuth by viewModel.cloudAuthState.collectAsStateWithLifecycle()
    val unsyncedCount by viewModel.unsyncedPointCount.collectAsStateWithLifecycle()
    val lifecycleOwner = LocalLifecycleOwner.current
    var refreshTick by remember { mutableIntStateOf(0) }
    var showTokenBox by remember { mutableStateOf(false) }
    var tokenInput by remember(updater.githubToken) { mutableStateOf(updater.githubToken) }
    var emailInput by remember { mutableStateOf(sbSession.email) }
    var passwordInput by remember { mutableStateOf("") }
    var showStopConfirm by remember { mutableStateOf(false) }
    var showBackgroundDialog by remember { mutableStateOf(false) }
    var showDeniedDialog by remember { mutableStateOf(false) }

    val notificationLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission()
    ) {
        viewModel.startTracking()
        if (!PermissionHelper.hasBackgroundLocationPermission(context)) showBackgroundDialog = true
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
                if (!PermissionHelper.hasBackgroundLocationPermission(context)) showBackgroundDialog = true
            }
        } else {
            showDeniedDialog = true
        }
    }

    val backgroundPermissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission()
    ) {}

    fun onStartTrackingClicked() {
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

    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) refreshTick++
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    val hasFine = remember(refreshTick) { PermissionHelper.hasFineLocationPermission(context) }
    val hasBackground = remember(refreshTick) { PermissionHelper.hasBackgroundLocationPermission(context) }
    val hasNotifications = remember(refreshTick) { PermissionHelper.hasNotificationPermission(context) }
    val batteryUnrestricted = remember(refreshTick) { PermissionHelper.isIgnoringBatteryOptimizations(context) }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .statusBarsPadding()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 16.dp, vertical = 14.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        Column {
            Text(
                text = "Settings",
                style = MaterialTheme.typography.headlineSmall,
                fontWeight = FontWeight.ExtraBold
            )
            Text(
                text = "Updates, cloud sync, accuracy & battery health",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }

        // Dedicated Tracking Recorder Control Card (kept away from Map to prevent accidental stops!)
        GradientHeroCard(
            colors = if (runtime.isTracking) {
                listOf(BrandColors.Coral, BrandColors.RoseDark)
            } else {
                listOf(BrandColors.Emerald, BrandColors.TealDeep)
            }
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = if (runtime.isTracking) "Recording Active" else "Trip Recorder",
                        style = MaterialTheme.typography.titleMedium,
                        color = Color.White,
                        fontWeight = FontWeight.ExtraBold
                    )
                    Text(
                        text = if (runtime.isTracking) {
                            "${Formatters.formatDistance(runtime.totalDistanceMeters)} • ${runtime.pointCount} fixes • Cache ${runtime.cachedHitCount}"
                        } else {
                            "Safely separated from Map so stray taps never stop recording"
                        },
                        style = MaterialTheme.typography.bodySmall,
                        color = Color.White.copy(alpha = 0.88f)
                    )
                }
                if (runtime.isTracking) {
                    PulsingDot(color = Color.White, isPulsing = true, size = 9.dp)
                }
            }
            Spacer(modifier = Modifier.height(14.dp))
            Button(
                onClick = {
                    if (runtime.isTracking) showStopConfirm = true else onStartTrackingClicked()
                },
                shape = RoundedCornerShape(14.dp),
                colors = ButtonDefaults.buttonColors(
                    containerColor = Color.White,
                    contentColor = if (runtime.isTracking) BrandColors.RoseDark else BrandColors.TealDeep
                ),
                modifier = Modifier.fillMaxWidth()
            ) {
                Icon(
                    painter = painterResource(if (runtime.isTracking) R.drawable.ic_stop else R.drawable.ic_play),
                    contentDescription = null,
                    modifier = Modifier.size(18.dp)
                )
                Spacer(modifier = Modifier.width(8.dp))
                Text(
                    text = if (runtime.isTracking) "Stop Tracking" else "Start Tracking",
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.ExtraBold
                )
            }
        }

        // Appearance (Light / Dark / System — Dark Mode saves AMOLED battery!)
        SectionHeader(
            title = "Appearance",
            subtitle = "Dark Mode reduces screen power draw on AMOLED phones"
        )
        GlassCard(cornerRadius = 18.dp, elevation = 1.dp) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(10.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                ThemeMode.entries.forEach { mode ->
                    val selected = themeMode == mode
                    Surface(
                        shape = RoundedCornerShape(12.dp),
                        color = if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.6f),
                        modifier = Modifier
                            .weight(1f)
                            .clip(RoundedCornerShape(12.dp))
                            .clickable { viewModel.setThemeMode(mode) }
                    ) {
                        Box(
                            modifier = Modifier.padding(vertical = 10.dp),
                            contentAlignment = Alignment.Center
                        ) {
                            Text(
                                text = when (mode) {
                                    ThemeMode.SYSTEM -> "Auto"
                                    ThemeMode.LIGHT -> "Light"
                                    ThemeMode.DARK -> "Dark"
                                },
                                style = MaterialTheme.typography.labelLarge,
                                fontWeight = FontWeight.Bold,
                                color = if (selected) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                }
            }
        }

        // Branded App Updates Hero Card
        GradientHeroCard(
            colors = if (updater.availableUpdate != null) {
                listOf(Color(0xFF0F766E), Color(0xFF0284C7), Color(0xFF6366F1))
            } else {
                listOf(Color(0xFF0F172A), Color(0xFF1E293B), Color(0xFF0F766E))
            }
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = "PathTrace v${BuildConfig.VERSION_NAME}",
                        style = MaterialTheme.typography.titleMedium,
                        color = Color.White,
                        fontWeight = FontWeight.ExtraBold
                    )
                    Text(
                        text = "Build code ${BuildConfig.VERSION_CODE} • GitHub OTA",
                        style = MaterialTheme.typography.labelSmall,
                        color = Color.White.copy(alpha = 0.78f)
                    )
                }
                StatusPill(
                    text = if (updater.availableUpdate != null) "Update Ready" else "Up to date",
                    dotColor = if (updater.availableUpdate != null) Color(0xFFFDE047) else BrandColors.Emerald,
                    containerColor = Color.White.copy(alpha = 0.16f),
                    contentColor = Color.White,
                    pulsing = updater.availableUpdate != null
                )
            }

            updater.availableUpdate?.let { release ->
                Spacer(modifier = Modifier.height(10.dp))
                val sizeText = if (release.asset.sizeBytes > 0L) {
                    "${String.format(Locale.US, "%.1f", release.asset.sizeBytes / (1024.0 * 1024.0))} MB • "
                } else ""
                Text(
                    text = "${release.tagName} ($sizeText${release.asset.name})",
                    style = MaterialTheme.typography.bodyMedium,
                    color = Color.White,
                    fontWeight = FontWeight.Bold
                )
                if (release.releaseNotes.isNotBlank()) {
                    Text(
                        text = release.releaseNotes,
                        style = MaterialTheme.typography.bodySmall,
                        color = Color.White.copy(alpha = 0.85f)
                    )
                }
            }

            if (updater.isDownloading) {
                Spacer(modifier = Modifier.height(10.dp))
                LinearProgressIndicator(
                    progress = { updater.downloadProgress },
                    modifier = Modifier.fillMaxWidth().clip(RoundedCornerShape(999.dp)),
                    color = BrandColors.CyanBright,
                    trackColor = Color.White.copy(alpha = 0.25f)
                )
                Spacer(modifier = Modifier.height(4.dp))
                Text(
                    text = "Downloading ${(updater.downloadProgress * 100).toInt()}%",
                    style = MaterialTheme.typography.labelSmall,
                    color = Color.White
                )
            }

            updater.statusText?.let {
                Spacer(modifier = Modifier.height(6.dp))
                Text(it, style = MaterialTheme.typography.labelSmall, color = Color.White.copy(alpha = 0.88f))
            }
            updater.errorText?.let {
                Spacer(modifier = Modifier.height(6.dp))
                Text(it, style = MaterialTheme.typography.labelSmall, color = Color(0xFFFECDD3))
            }

            Spacer(modifier = Modifier.height(12.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                OutlinedButton(
                    enabled = !updater.isChecking && !updater.isDownloading,
                    onClick = { viewModel.checkForUpdate(silent = false) },
                    shape = RoundedCornerShape(12.dp),
                    border = BorderStroke(1.dp, Color.White.copy(alpha = 0.45f)),
                    colors = ButtonDefaults.outlinedButtonColors(contentColor = Color.White)
                ) {
                    Text(if (updater.isChecking) "Checking..." else "Check Updates")
                }
                if (updater.availableUpdate != null) {
                    Button(
                        enabled = !updater.isDownloading,
                        onClick = {
                            if (updater.pendingInstallApk != null) viewModel.retryPendingInstall(context)
                            else viewModel.startUpdateDownload(context)
                        },
                        shape = RoundedCornerShape(12.dp),
                        colors = ButtonDefaults.buttonColors(containerColor = Color.White, contentColor = BrandColors.TealDeep)
                    ) {
                        Text(
                            when {
                                updater.isDownloading -> "Downloading..."
                                updater.pendingInstallApk != null -> "Install Update"
                                else -> "Update Now"
                            },
                            fontWeight = FontWeight.Bold
                        )
                    }
                }
                Spacer(modifier = Modifier.weight(1f))
                TextButton(onClick = { showTokenBox = !showTokenBox }) {
                    Text(if (showTokenBox) "Hide" else "Token", color = Color.White.copy(alpha = 0.78f))
                }
            }

            if (showTokenBox) {
                Spacer(modifier = Modifier.height(8.dp))
                OutlinedTextField(
                    value = tokenInput,
                    onValueChange = { tokenInput = it },
                    label = { Text("GitHub token (private repo only)") },
                    singleLine = true,
                    shape = RoundedCornerShape(12.dp),
                    colors = OutlinedTextFieldDefaults.colors(
                        focusedTextColor = Color.White,
                        unfocusedTextColor = Color.White,
                        focusedBorderColor = Color.White,
                        unfocusedBorderColor = Color.White.copy(alpha = 0.5f),
                        focusedLabelColor = Color.White,
                        unfocusedLabelColor = Color.White.copy(alpha = 0.78f),
                        cursorColor = Color.White
                    ),
                    visualTransformation = PasswordVisualTransformation(),
                    modifier = Modifier.fillMaxWidth()
                )
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    TextButton(onClick = { viewModel.saveGitHubToken(tokenInput) }) { Text("Save", color = Color.White) }
                    if (updater.githubToken.isNotBlank()) {
                        TextButton(onClick = {
                            tokenInput = ""
                            viewModel.saveGitHubToken("")
                        }) { Text("Clear", color = Color.White.copy(alpha = 0.8f)) }
                    }
                }
            }
        }

        // Supabase Cloud Sync Card
        SectionHeader(title = "Cloud Sync", subtitle = "Private per-user backup on Supabase PostGIS")
        GlassCard(
            cornerRadius = 20.dp,
            elevation = 2.dp,
            borderColor = if (sbSession.isSignedIn) BrandColors.Emerald.copy(alpha = 0.35f) else MaterialTheme.colorScheme.outline.copy(alpha = 0.28f)
        ) {
            Column(
                modifier = Modifier.padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                if (!viewModel.isSupabaseConfigured) {
                    Text(
                        text = "Supabase credentials not bundled in this build. Local Room tracking works fully offline.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                } else if (sbSession.isSignedIn) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(sbSession.email, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
                            Text(
                                text = if (syncStatus.lastSyncUtcMs > 0L) "Last sync: ${Formatters.formatDateTimeLocal(syncStatus.lastSyncUtcMs)}" else "Not synced yet",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        StatusPill(
                            text = if (syncStatus.isSyncing) "Syncing" else "$unsyncedCount pending",
                            dotColor = if (unsyncedCount > 0) BrandColors.Amber else BrandColors.Emerald,
                            pulsing = syncStatus.isSyncing
                        )
                    }
                    syncStatus.lastMessage?.let { Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant) }
                    syncStatus.lastError?.let { Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error) }
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Button(
                            enabled = !syncStatus.isSyncing,
                            onClick = { viewModel.syncNowToSupabase() },
                            shape = RoundedCornerShape(12.dp)
                        ) { Text(if (syncStatus.isSyncing) "Syncing..." else "Sync Now") }
                        OutlinedButton(
                            enabled = !syncStatus.isSyncing,
                            onClick = { viewModel.restoreFromSupabase() },
                            shape = RoundedCornerShape(12.dp)
                        ) { Text("Restore Data") }
                        Spacer(modifier = Modifier.weight(1f))
                        TextButton(onClick = { viewModel.signOutSupabase() }) { Text("Sign Out") }
                    }
                } else {
                    Text(
                        text = "Sign in (or tap Create Account first time) to securely sync every path, stay, and named place.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    OutlinedTextField(
                        value = emailInput,
                        onValueChange = { emailInput = it },
                        label = { Text("Email") },
                        singleLine = true,
                        shape = RoundedCornerShape(14.dp),
                        modifier = Modifier.fillMaxWidth()
                    )
                    OutlinedTextField(
                        value = passwordInput,
                        onValueChange = { passwordInput = it },
                        label = { Text("Password (6+ chars)") },
                        singleLine = true,
                        shape = RoundedCornerShape(14.dp),
                        visualTransformation = PasswordVisualTransformation(),
                        modifier = Modifier.fillMaxWidth()
                    )
                    cloudAuth.message?.let { Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.primary) }
                    cloudAuth.error?.let { Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error) }
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Button(
                            enabled = !cloudAuth.isBusy,
                            onClick = { viewModel.signInSupabase(emailInput, passwordInput) },
                            shape = RoundedCornerShape(12.dp)
                        ) { Text(if (cloudAuth.isBusy) "Wait..." else "Sign In") }
                        OutlinedButton(
                            enabled = !cloudAuth.isBusy,
                            onClick = { viewModel.signUpSupabase(emailInput, passwordInput) },
                            shape = RoundedCornerShape(12.dp)
                        ) { Text("Create Account") }
                    }
                }
            }
        }

        // Tracking Accuracy & Cache Presets
        SectionHeader(title = "Tracking & Battery", subtitle = "Tune displacement filter & 2-second cache loop")
        GlassCard(cornerRadius = 20.dp, elevation = 1.dp) {
            Column(modifier = Modifier.padding(16.dp)) {
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    TrackingPreset.entries.forEach { preset ->
                        FilterChip(
                            selected = config.preset == preset,
                            onClick = { viewModel.applyPreset(preset) },
                            shape = RoundedCornerShape(12.dp),
                            label = { Text(preset.label) }
                        )
                    }
                }
                Spacer(modifier = Modifier.height(6.dp))
                Text(
                    text = config.preset.description,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Spacer(modifier = Modifier.height(14.dp))

                SliderHeader("Min displacement", "${config.minDisplacementMeters.toInt()} m")
                Slider(
                    value = config.minDisplacementMeters,
                    onValueChange = { viewModel.updateCustomConfig(minDisplacementMeters = it) },
                    valueRange = 2f..100f
                )

                SliderHeader("Min update interval", "${config.minIntervalMs / 1000L} s")
                Slider(
                    value = (config.minIntervalMs / 1000f),
                    onValueChange = { viewModel.updateCustomConfig(minIntervalMs = it.toLong() * 1000L) },
                    valueRange = 1f..60f
                )

                SliderHeader("Max allowed GPS error", "±${config.maxAccuracyMeters.toInt()} m")
                Slider(
                    value = config.maxAccuracyMeters,
                    onValueChange = { viewModel.updateCustomConfig(maxAccuracyMeters = it) },
                    valueRange = 10f..100f
                )

                Text(
                    text = "Applied next time you press Start Tracking.",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }

        // Location Engine Selector Cards
        SectionHeader(
            title = "Location Engine",
            subtitle = if (viewModel.playServicesAvailable) "Google Play Services detected" else "Using built-in Android LocationManager"
        )
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            EnginePreference.entries.forEach { option ->
                val selected = config.enginePreference == option
                GlassCard(
                    cornerRadius = 16.dp,
                    elevation = 0.dp,
                    borderColor = if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outline.copy(alpha = 0.3f),
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable { viewModel.updateEngine(option) }
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        RadioButton(selected = selected, onClick = { viewModel.updateEngine(option) })
                        Column(modifier = Modifier.padding(start = 6.dp)) {
                            Text(option.label, style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.SemiBold)
                            Text(option.subtitle, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                    }
                }
            }
        }

        // Background Health Checklist
        SectionHeader(title = "Background Health", subtitle = "Keep tracking alive when your screen is off")
        GlassCard(cornerRadius = 20.dp, elevation = 1.dp) {
            Column(
                modifier = Modifier.padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                HealthRow("Precise Location", hasFine, "Open") { PermissionHelper.openAppSettings(context) }
                HealthRow("Background Location (All time)", hasBackground, "Fix") { PermissionHelper.openAppSettings(context) }
                HealthRow("Tracking Notification", hasNotifications, "Fix") { PermissionHelper.openAppSettings(context) }
                HealthRow("Battery Unrestricted", batteryUnrestricted, "Allow") { PermissionHelper.requestIgnoreBatteryOptimization(context) }
                Text(
                    text = "Tip for Xiaomi/MIUI: Also enable Autostart and set Battery saver to 'No restrictions' in App Info.",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }

        // Clean Architecture Footer
        Surface(
            shape = RoundedCornerShape(18.dp),
            color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.65f)
        ) {
            Text(
                text = "100% Free & Open Stack  •  MapLibre + OpenFreeMap  •  Room SQLite v2  •  Supabase PostGIS (RLS)  •  GPX / GeoJSON / CSV Export",
                modifier = Modifier.padding(14.dp),
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }

        Spacer(modifier = Modifier.height(12.dp))
    }

    if (showStopConfirm) {
        AlertDialog(
            onDismissRequest = { showStopConfirm = false },
            title = { Text("Stop Recording?") },
            text = {
                Text(
                    "You have recorded ${Formatters.formatDistance(runtime.totalDistanceMeters)} " +
                        "(${runtime.pointCount} GPS fixes). Are you sure you want to stop this trip?"
                )
            },
            confirmButton = {
                Button(
                    onClick = {
                        showStopConfirm = false
                        viewModel.stopTracking()
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.error)
                ) { Text("Stop Recording") }
            },
            dismissButton = {
                TextButton(onClick = { showStopConfirm = false }) { Text("Keep Recording") }
            }
        )
    }

    if (showBackgroundDialog && Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
        AlertDialog(
            onDismissRequest = { showBackgroundDialog = false },
            title = { Text("Allow Background Location") },
            text = {
                Text(
                    "To keep recording your displacement accurately when your screen is off or " +
                        "another app is open, select \"Allow all the time\" for PathTrace."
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
                ) { Text(if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) "Open Settings" else "Allow") }
            },
            dismissButton = { TextButton(onClick = { showBackgroundDialog = false }) { Text("Not now") } }
        )
    }

    if (showDeniedDialog) {
        AlertDialog(
            onDismissRequest = { showDeniedDialog = false },
            title = { Text("Location Permission Needed") },
            text = {
                Text("Please grant location permission in app settings so PathTrace can map your movement.")
            },
            confirmButton = {
                Button(
                    onClick = {
                        showDeniedDialog = false
                        PermissionHelper.openAppSettings(context)
                    }
                ) { Text("Open Settings") }
            },
            dismissButton = { TextButton(onClick = { showDeniedDialog = false }) { Text("Cancel") } }
        )
    }
}

@Composable
private fun SliderHeader(label: String, value: String) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween
    ) {
        Text(label, style = MaterialTheme.typography.labelLarge)
        Text(value, style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.primary, fontWeight = FontWeight.Bold)
    }
}

@Composable
private fun HealthRow(
    title: String,
    ok: Boolean,
    actionLabel: String,
    onAction: () -> Unit
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween
    ) {
        Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.weight(1f)) {
            Box(
                modifier = Modifier
                    .size(10.dp)
                    .background(if (ok) BrandColors.Emerald else BrandColors.Amber, CircleShape)
            )
            Spacer(modifier = Modifier.width(10.dp))
            Text(title, style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.Medium)
        }
        if (ok) {
            StatusPill(text = "OK", dotColor = BrandColors.Emerald)
        } else {
            OutlinedButton(
                onClick = onAction,
                shape = RoundedCornerShape(10.dp)
            ) { Text(actionLabel) }
        }
    }
}
