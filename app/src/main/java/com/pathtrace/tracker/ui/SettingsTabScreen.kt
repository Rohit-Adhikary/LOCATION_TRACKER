package com.pathtrace.tracker.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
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
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.pathtrace.tracker.BuildConfig
import com.pathtrace.tracker.data.EnginePreference
import com.pathtrace.tracker.data.TrackingPreset
import com.pathtrace.tracker.util.PermissionHelper

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun SettingsTabScreen(viewModel: MainViewModel) {
    val context = LocalContext.current
    val config by viewModel.config.collectAsStateWithLifecycle()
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

    // Re-check permissions & battery state whenever user returns from Android Settings
    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) {
                refreshTick++
            }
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
            .padding(horizontal = 16.dp, vertical = 12.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        Column {
            Text(
                text = "Tracking Settings",
                style = MaterialTheme.typography.headlineSmall,
                fontWeight = FontWeight.Bold
            )
            Text(
                text = "Tune displacement accuracy, battery life, and OS permissions",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }

        // App Updates (GitHub Releases one-click self-update)
        Card(
            shape = RoundedCornerShape(16.dp),
            colors = CardDefaults.cardColors(
                containerColor = if (updater.availableUpdate != null) {
                    MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.55f)
                } else {
                    MaterialTheme.colorScheme.surface
                }
            )
        ) {
            Column(
                modifier = Modifier.padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column {
                        Text(
                            text = "App Updates",
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.SemiBold
                        )
                        Text(
                            text = "Installed: v${BuildConfig.VERSION_NAME} (code ${BuildConfig.VERSION_CODE})",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    TextButton(onClick = { showTokenBox = !showTokenBox }) {
                        Text(if (showTokenBox) "Hide Token" else "Private Repo")
                    }
                }

                updater.availableUpdate?.let { release ->
                    val sizeText = if (release.asset.sizeBytes > 0L) {
                        "${String.format(java.util.Locale.US, "%.1f", release.asset.sizeBytes / (1024.0 * 1024.0))} MB • "
                    } else {
                        ""
                    }
                    Text(
                        text = "New version ${release.tagName} ($sizeText${release.asset.name})",
                        style = MaterialTheme.typography.bodyMedium,
                        fontWeight = FontWeight.SemiBold,
                        color = MaterialTheme.colorScheme.primary
                    )
                    if (release.releaseNotes.isNotBlank()) {
                        Text(
                            text = release.releaseNotes,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }

                if (updater.isDownloading) {
                    LinearProgressIndicator(
                        progress = { updater.downloadProgress },
                        modifier = Modifier.fillMaxWidth()
                    )
                    Text(
                        text = "Downloading... ${(updater.downloadProgress * 100).toInt()}%",
                        style = MaterialTheme.typography.labelSmall
                    )
                }

                updater.statusText?.let { msg ->
                    Text(
                        text = msg,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                updater.errorText?.let { err ->
                    Text(
                        text = err,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.error
                    )
                }

                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedButton(
                        enabled = !updater.isChecking && !updater.isDownloading,
                        onClick = { viewModel.checkForUpdate(silent = false) }
                    ) {
                        Text(if (updater.isChecking) "Checking..." else "Check for Update")
                    }
                    if (updater.availableUpdate != null) {
                        Button(
                            enabled = !updater.isDownloading,
                            onClick = {
                                if (updater.pendingInstallApk != null) {
                                    viewModel.retryPendingInstall(context)
                                } else {
                                    viewModel.startUpdateDownload(context)
                                }
                            }
                        ) {
                            Text(
                                when {
                                    updater.isDownloading -> "Downloading..."
                                    updater.pendingInstallApk != null -> "Install Update"
                                    else -> "Update Now"
                                }
                            )
                        }
                    }
                }

                if (showTokenBox) {
                    OutlinedTextField(
                        value = tokenInput,
                        onValueChange = { tokenInput = it },
                        label = { Text("GitHub read-only token (optional)") },
                        placeholder = { Text("Only needed if repo stays Private") },
                        singleLine = true,
                        visualTransformation = PasswordVisualTransformation(),
                        modifier = Modifier.fillMaxWidth()
                    )
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedButton(onClick = { viewModel.saveGitHubToken(tokenInput) }) {
                            Text("Save Token")
                        }
                        if (updater.githubToken.isNotBlank()) {
                            TextButton(onClick = {
                                tokenInput = ""
                                viewModel.saveGitHubToken("")
                            }) {
                                Text("Clear")
                            }
                        }
                    }
                }
            }
        }

        // Supabase Cloud Backup & Reuse Card
        Card(
            shape = RoundedCornerShape(16.dp),
            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)
        ) {
            Column(
                modifier = Modifier.padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Text(
                    text = "Supabase Cloud Sync (Backup & Reuse)",
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.SemiBold
                )
                if (!viewModel.isSupabaseConfigured) {
                    Text(
                        text = "Supabase URL/Key not injected in this build. Local Room DB tracking still works 100% offline.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                } else if (sbSession.isSignedIn) {
                    Text(
                        text = "Connected as ${sbSession.email} • Pending points: $unsyncedCount",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.primary,
                        fontWeight = FontWeight.SemiBold
                    )
                    if (syncStatus.lastSyncUtcMs > 0L) {
                        Text(
                            text = "Last sync: ${com.pathtrace.tracker.util.Formatters.formatDateTimeLocal(syncStatus.lastSyncUtcMs)}",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    syncStatus.lastMessage?.let {
                        Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                    syncStatus.lastError?.let {
                        Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error)
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Button(
                            enabled = !syncStatus.isSyncing,
                            onClick = { viewModel.syncNowToSupabase() }
                        ) {
                            Text(if (syncStatus.isSyncing) "Syncing..." else "Sync Now")
                        }
                        OutlinedButton(
                            enabled = !syncStatus.isSyncing,
                            onClick = { viewModel.restoreFromSupabase() }
                        ) {
                            Text("Restore Data")
                        }
                    }
                    TextButton(onClick = { viewModel.signOutSupabase() }) {
                        Text("Sign Out")
                    }
                } else {
                    Text(
                        text = "Sign in or create a free account to securely back up every route, stay episode, and named place with private per-user RLS.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    OutlinedTextField(
                        value = emailInput,
                        onValueChange = { emailInput = it },
                        label = { Text("Email") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                    OutlinedTextField(
                        value = passwordInput,
                        onValueChange = { passwordInput = it },
                        label = { Text("Password (6+ chars)") },
                        singleLine = true,
                        visualTransformation = PasswordVisualTransformation(),
                        modifier = Modifier.fillMaxWidth()
                    )
                    cloudAuth.message?.let {
                        Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.primary)
                    }
                    cloudAuth.error?.let {
                        Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error)
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Button(
                            enabled = !cloudAuth.isBusy,
                            onClick = { viewModel.signInSupabase(emailInput, passwordInput) }
                        ) {
                            Text(if (cloudAuth.isBusy) "Please wait..." else "Sign In")
                        }
                        OutlinedButton(
                            enabled = !cloudAuth.isBusy,
                            onClick = { viewModel.signUpSupabase(emailInput, passwordInput) }
                        ) {
                            Text("Create Account")
                        }
                    }
                }
            }
        }

        // Preset selector
        Card(
            shape = RoundedCornerShape(16.dp),
            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)
        ) {
            Column(modifier = Modifier.padding(16.dp)) {
                Text(
                    text = "Accuracy & Battery Preset",
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.SemiBold
                )
                Spacer(modifier = Modifier.height(8.dp))
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    TrackingPreset.entries.forEach { preset ->
                        FilterChip(
                            selected = config.preset == preset,
                            onClick = { viewModel.applyPreset(preset) },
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

                Text(
                    text = "Min displacement: ${config.minDisplacementMeters.toInt()} m",
                    style = MaterialTheme.typography.labelLarge
                )
                Slider(
                    value = config.minDisplacementMeters,
                    onValueChange = { viewModel.updateCustomConfig(minDisplacementMeters = it) },
                    valueRange = 2f..100f
                )

                Text(
                    text = "Min update interval: ${config.minIntervalMs / 1000L} s",
                    style = MaterialTheme.typography.labelLarge
                )
                Slider(
                    value = (config.minIntervalMs / 1000f),
                    onValueChange = { viewModel.updateCustomConfig(minIntervalMs = (it.toLong()) * 1000L) },
                    valueRange = 1f..60f
                )

                Text(
                    text = "Max allowed GPS error: ±${config.maxAccuracyMeters.toInt()} m",
                    style = MaterialTheme.typography.labelLarge
                )
                Slider(
                    value = config.maxAccuracyMeters,
                    onValueChange = { viewModel.updateCustomConfig(maxAccuracyMeters = it) },
                    valueRange = 10f..100f
                )

                Text(
                    text = "Changes apply the next time you press Start Tracking.",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }

        // Location engine selector
        Card(
            shape = RoundedCornerShape(16.dp),
            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)
        ) {
            Column(modifier = Modifier.padding(16.dp)) {
                Text(
                    text = "Location Engine",
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.SemiBold
                )
                Text(
                    text = if (viewModel.playServicesAvailable) {
                        "Google Play Services detected on this device (recommended)."
                    } else {
                        "Google Play Services not found — app will use LocationManager."
                    },
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Spacer(modifier = Modifier.height(8.dp))

                EnginePreference.entries.forEach { option ->
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(vertical = 4.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        RadioButton(
                            selected = config.enginePreference == option,
                            onClick = { viewModel.updateEngine(option) }
                        )
                        Column(modifier = Modifier.padding(start = 6.dp)) {
                            Text(text = option.label, style = MaterialTheme.typography.bodyMedium)
                            Text(
                                text = option.subtitle,
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                }
            }
        }

        // Permissions & Background Health Checklist
        Card(
            shape = RoundedCornerShape(16.dp),
            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)
        ) {
            Column(
                modifier = Modifier.padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Text(
                    text = "Background Reliability Check",
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.SemiBold
                )
                StatusRow(
                    title = "Precise Location",
                    ok = hasFine,
                    actionLabel = "Settings",
                    onAction = { PermissionHelper.openAppSettings(context) }
                )
                StatusRow(
                    title = "Background Location (All the time)",
                    ok = hasBackground,
                    actionLabel = "Fix",
                    onAction = { PermissionHelper.openAppSettings(context) }
                )
                StatusRow(
                    title = "Tracking Notification",
                    ok = hasNotifications,
                    actionLabel = "Fix",
                    onAction = { PermissionHelper.openAppSettings(context) }
                )
                StatusRow(
                    title = "Battery Unrestricted (Doze bypass)",
                    ok = batteryUnrestricted,
                    actionLabel = "Allow",
                    onAction = { PermissionHelper.requestIgnoreBatteryOptimization(context) }
                )
                Text(
                    text = "On Xiaomi, Realme, Oppo, Vivo, or Samsung phones, also disable auto-sleep / " +
                        "background restrictions for PathTrace so the OS never stops recording.",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }

        // Free & Privacy Summary
        Surface(
            shape = RoundedCornerShape(16.dp),
            color = MaterialTheme.colorScheme.surfaceVariant
        ) {
            Column(modifier = Modifier.padding(16.dp)) {
                Text(
                    text = "100% Free & Private Architecture",
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.SemiBold
                )
                Spacer(modifier = Modifier.height(4.dp))
                Text(
                    text = "• Maps: MapLibre Native + OpenFreeMap (no API key, no credit card)\n" +
                        "• Local Storage: Room SQLite v2 (offline-first with 2s cache loop)\n" +
                        "• Cloud Sync: Supabase Postgres + PostGIS with strict per-user RLS\n" +
                        "• Export: GPX, GeoJSON, CSV via Android share sheet",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }

        Spacer(modifier = Modifier.height(12.dp))
    }
}

@Composable
private fun StatusRow(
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
        Column(modifier = Modifier.weight(1f)) {
            Text(text = title, style = MaterialTheme.typography.bodyMedium)
            Text(
                text = if (ok) "OK" else "Recommended",
                style = MaterialTheme.typography.labelSmall,
                color = if (ok) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.secondary,
                fontWeight = FontWeight.SemiBold
            )
        }
        if (!ok) {
            OutlinedButton(onClick = onAction) {
                Text(actionLabel)
            }
        }
    }
}
