package com.example.ui.screens

import android.Manifest
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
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
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowRight
import androidx.compose.material.icons.automirrored.rounded.Logout
import androidx.compose.material.icons.rounded.BugReport
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material.icons.rounded.ErrorOutline
import androidx.compose.material.icons.rounded.FavoriteBorder
import androidx.compose.material.icons.rounded.LocationOn
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Rule
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material.icons.rounded.Sync
import androidx.compose.material.icons.rounded.VerifiedUser
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import com.example.BuildConfig
import com.example.data.WibTime
import com.example.health.HealthChecker
import com.example.ui.WalletUiState
import kotlin.math.roundToInt

@Composable
fun MoreScreen(
    state: WalletUiState,
    userEmail: String?,
    onOpenRules: () -> Unit,
    onOpenPlaces: () -> Unit,
    onOpenHealth: () -> Unit,
    onOpenSetup: () -> Unit,
    onOpenSettings: () -> Unit,
    modifier: Modifier = Modifier
) {
    Box(
        modifier = modifier.fillMaxSize(),
        contentAlignment = Alignment.TopCenter
    ) {
        Column(
            modifier = Modifier
                .widthIn(max = 640.dp)
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Text("More", style = MaterialTheme.typography.headlineMedium)

            if (userEmail != null) {
                Surface(
                    shape = RoundedCornerShape(16.dp),
                    color = MaterialTheme.colorScheme.surfaceVariant,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text(
                        text = "Signed in as $userEmail",
                        style = MaterialTheme.typography.bodyMedium,
                        modifier = Modifier.padding(14.dp)
                    )
                }
            }

            MoreNavRow(
                icon = Icons.Rounded.Rule,
                title = "Rules",
                subtitle = "${state.rules.count { it.enabled }} active rules",
                tag = "more_rules_row",
                onClick = onOpenRules
            )
            MoreNavRow(
                icon = Icons.Rounded.LocationOn,
                title = "Places",
                subtitle = "${state.places.size} saved spots",
                tag = "more_places_row",
                onClick = onOpenPlaces
            )
            MoreNavRow(
                icon = Icons.Rounded.FavoriteBorder,
                title = "Capture health",
                subtitle = if (state.health?.isHealthy == true) "Healthy" else "Attention needed",
                tag = "more_health_row",
                onClick = onOpenHealth
            )
            MoreNavRow(
                icon = Icons.Rounded.VerifiedUser,
                title = "Setup checklist",
                subtitle = if (state.health?.coreSetupDone == true) "Core permissions granted" else "Action needed",
                tag = "more_setup_row",
                onClick = onOpenSetup
            )
            MoreNavRow(
                icon = Icons.Rounded.Settings,
                title = "Settings",
                subtitle = "Allowlist, learned merchants, retention, sign out",
                tag = "more_settings_row",
                onClick = onOpenSettings
            )
        }
    }
}

@Composable
private fun MoreNavRow(
    icon: ImageVector,
    title: String,
    subtitle: String,
    tag: String,
    onClick: () -> Unit
) {
    Surface(
        shape = RoundedCornerShape(18.dp),
        color = MaterialTheme.colorScheme.surface,
        tonalElevation = 1.dp,
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(18.dp))
            .clickable(onClick = onClick)
            .testTag(tag)
    ) {
        Row(
            modifier = Modifier.padding(16.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            Icon(icon, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
            Column(modifier = Modifier.weight(1f)) {
                Text(title, style = MaterialTheme.typography.titleMedium)
                Text(subtitle, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            Icon(Icons.AutoMirrored.Rounded.KeyboardArrowRight, contentDescription = null)
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SetupChecklistScreen(
    state: WalletUiState,
    userEmail: String?,
    onBack: () -> Unit,
    onRefreshHealth: () -> Unit,
    onTogglePackage: (String, Boolean) -> Unit
) {
    val context = LocalContext.current
    LaunchedEffect(Unit) { onRefreshHealth() }

    val fineLocationLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { onRefreshHealth() }

    val bgLocationLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { onRefreshHealth() }

    val postNotifsLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { onRefreshHealth() }

    val health = state.health

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("Setup checklist") },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(Icons.AutoMirrored.Rounded.ArrowBack, contentDescription = "Back")
                    }
                }
            )
        }
    ) { innerPadding ->
        Box(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding),
            contentAlignment = Alignment.TopCenter
        ) {
            Column(
                modifier = Modifier
                    .widthIn(max = 640.dp)
                    .fillMaxSize()
                    .verticalScroll(rememberScrollState())
                    .padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Text(
                    text = "Rows 1–3 make capture usable. Refresh after granting system permissions.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )

                ChecklistItemRow(
                    title = "1. Signed in with Google",
                    subtitle = userEmail ?: "Connected",
                    done = true,
                    actionLabel = "Done",
                    onAction = {}
                )

                ChecklistItemRow(
                    title = "2. Notification access",
                    subtitle = "Required to read payment alerts from allowed banking apps",
                    done = health?.notificationAccessEnabled == true,
                    actionLabel = "Open settings",
                    onAction = { HealthChecker.openNotificationListenerSettings(context) }
                )

                ChecklistItemRow(
                    title = "3. Location \"Allow all the time\"",
                    subtitle = "Captures where each payment happened in the background",
                    done = health?.backgroundLocationEnabled == true,
                    actionLabel = if (health?.fineLocationEnabled == true) "Allow all time" else "Grant location",
                    onAction = {
                        if (health?.fineLocationEnabled != true) {
                            fineLocationLauncher.launch(Manifest.permission.ACCESS_FINE_LOCATION)
                        } else if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                            bgLocationLauncher.launch(Manifest.permission.ACCESS_BACKGROUND_LOCATION)
                        }
                    }
                )

                ChecklistItemRow(
                    title = "4. Post notifications",
                    subtitle = "Shows quiet category chips & evening digest",
                    done = health?.postNotificationsEnabled == true,
                    actionLabel = "Allow",
                    onAction = {
                        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                            postNotifsLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
                        }
                    }
                )

                ChecklistItemRow(
                    title = "5. Battery usage Unrestricted",
                    subtitle = "Prevents Android from pausing the capture listener",
                    done = health?.batteryUnrestricted == true,
                    actionLabel = "Configure",
                    onAction = { HealthChecker.openBatteryOptimizationSettings(context) }
                )

                if (health?.oemNeedsAutostartGuide == true) {
                    ChecklistItemRow(
                        title = "6. Autostart & lock in recents (${health.manufacturer})",
                        subtitle = "Enable Autostart so ${health.manufacturer} keeps the listener alive",
                        done = false,
                        actionLabel = "Open OEM guide",
                        onAction = { HealthChecker.openOemAutostartSettings(context) }
                    )
                }

                Text("7. Payment apps to listen to", style = MaterialTheme.typography.titleMedium, modifier = Modifier.padding(top = 8.dp))
                state.allowlistApps.forEach { app ->
                    Surface(
                        shape = RoundedCornerShape(14.dp),
                        color = MaterialTheme.colorScheme.surface,
                        tonalElevation = 1.dp,
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 16.dp, vertical = 10.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text(app.displayName, style = MaterialTheme.typography.titleSmall)
                                Text(app.packageName, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            }
                            Switch(
                                checked = app.packageName in state.enabledPackages,
                                onCheckedChange = { onTogglePackage(app.packageName, it) }
                            )
                        }
                    }
                }

                OutlinedButton(
                    onClick = onRefreshHealth,
                    modifier = Modifier.fillMaxWidth().minimumInteractiveComponentSize()
                ) {
                    Text("Re-check permissions")
                }
            }
        }
    }
}

@Composable
private fun ChecklistItemRow(
    title: String,
    subtitle: String,
    done: Boolean,
    actionLabel: String,
    onAction: () -> Unit
) {
    Surface(
        shape = RoundedCornerShape(16.dp),
        color = MaterialTheme.colorScheme.surface,
        tonalElevation = 1.dp,
        modifier = Modifier.fillMaxWidth()
    ) {
        Row(
            modifier = Modifier.padding(14.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Icon(
                imageVector = if (done) Icons.Rounded.CheckCircle else Icons.Rounded.ErrorOutline,
                contentDescription = null,
                tint = if (done) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.secondary
            )
            Column(modifier = Modifier.weight(1f)) {
                Text(title, style = MaterialTheme.typography.titleSmall)
                Text(subtitle, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            if (!done) {
                FilledTonalButton(onClick = onAction, modifier = Modifier.minimumInteractiveComponentSize()) {
                    Text(actionLabel)
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun HealthScreen(
    state: WalletUiState,
    onBack: () -> Unit,
    onRefreshHealth: () -> Unit,
    onRetrySync: () -> Unit,
    onAddPackageToAllowlist: (String) -> Unit,
    onSimulateCapture: (String, String, String) -> Unit
) {
    val context = LocalContext.current
    val health = state.health
    var simTitle by remember { mutableStateOf("myBCA") }
    var simText by remember { mutableStateOf("You spent IDR 47,500.00 at QRIS Indomaret Kemang") }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("Capture health") },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(Icons.AutoMirrored.Rounded.ArrowBack, contentDescription = "Back")
                    }
                }
            )
        }
    ) { innerPadding ->
        Box(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding),
            contentAlignment = Alignment.TopCenter
        ) {
            LazyColumn(
                modifier = Modifier
                    .widthIn(max = 680.dp)
                    .fillMaxSize(),
                contentPadding = PaddingValues(16.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                item {
                    val isHealthy = health?.isHealthy == true
                    Surface(
                        shape = RoundedCornerShape(20.dp),
                        color = if (isHealthy) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.errorContainer,
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Column(
                            modifier = Modifier.padding(18.dp),
                            verticalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            Text(
                                text = if (isHealthy) "Capture is healthy" else "Capture may be paused",
                                style = MaterialTheme.typography.titleLarge,
                                color = if (isHealthy) MaterialTheme.colorScheme.onPrimaryContainer else MaterialTheme.colorScheme.onErrorContainer
                            )
                            val hbText = health?.lastHeartbeatMs?.takeIf { it > 0L }?.let { WibTime.formatDateTimeWib(it) } ?: "None yet"
                            val syncText = health?.lastSyncMs?.takeIf { it > 0L }?.let { WibTime.formatDateTimeWib(it) } ?: "Not synced yet"
                            Text("Last notification seen: $hbText", style = MaterialTheme.typography.bodyMedium)
                            Text("Last successful sync: $syncText", style = MaterialTheme.typography.bodyMedium)
                            Text("Queued locally: ${state.localOutboxPendingCount} · Unparsed: ${state.failedCaptures.size}", style = MaterialTheme.typography.bodyMedium)
                        }
                    }
                }

                item {
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Button(
                            onClick = {
                                HealthChecker.requestListenerRebind(context)
                                onRefreshHealth()
                            },
                            modifier = Modifier.weight(1f).minimumInteractiveComponentSize()
                        ) {
                            Text("Rebind listener")
                        }
                        FilledTonalButton(
                            onClick = onRetrySync,
                            modifier = Modifier.weight(1f).minimumInteractiveComponentSize()
                        ) {
                            Icon(Icons.Rounded.Sync, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(modifier = Modifier.size(6.dp))
                            Text("Retry queue")
                        }
                    }
                }

                if (state.failedCaptures.isNotEmpty()) {
                    item {
                        Text("Unparsed captures (${state.failedCaptures.size})", style = MaterialTheme.typography.titleMedium)
                    }
                    items(state.failedCaptures, key = { it.id }) { cap ->
                        Surface(
                            shape = RoundedCornerShape(14.dp),
                            color = MaterialTheme.colorScheme.surface,
                            tonalElevation = 1.dp,
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Column(modifier = Modifier.padding(12.dp)) {
                                Text(cap.sourcePackage, style = MaterialTheme.typography.labelSmall)
                                Text(cap.rawText, style = MaterialTheme.typography.bodyMedium)
                            }
                        }
                    }
                }

                if (BuildConfig.DEBUG) {
                    item {
                        Surface(
                            shape = RoundedCornerShape(18.dp),
                            color = MaterialTheme.colorScheme.surfaceVariant,
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Column(
                                modifier = Modifier.padding(16.dp),
                                verticalArrangement = Arrangement.spacedBy(10.dp)
                            ) {
                                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                    Icon(Icons.Rounded.BugReport, contentDescription = null)
                                    Text("Debug Capture Simulator & Sniffer", style = MaterialTheme.typography.titleMedium)
                                }
                                OutlinedTextField(
                                    value = simTitle,
                                    onValueChange = { simTitle = it },
                                    label = { Text("Sample notification title") },
                                    singleLine = true,
                                    modifier = Modifier.fillMaxWidth()
                                )
                                OutlinedTextField(
                                    value = simText,
                                    onValueChange = { simText = it },
                                    label = { Text("Sample notification text") },
                                    modifier = Modifier.fillMaxWidth()
                                )
                                Button(
                                    onClick = { onSimulateCapture(simTitle, simText, "com.bca.mybca.omni.android") },
                                    modifier = Modifier.fillMaxWidth().testTag("simulate_capture_button")
                                ) {
                                    Icon(Icons.Rounded.PlayArrow, contentDescription = null)
                                    Spacer(modifier = Modifier.size(6.dp))
                                    Text("Run sample through pipeline")
                                }
                            }
                        }
                    }

                    if (state.snifferEvents.isNotEmpty()) {
                        item {
                            Text("Recent notifications (Sniffer)", style = MaterialTheme.typography.titleMedium)
                        }
                        items(state.snifferEvents.take(25), key = { it.id }) { ev ->
                            Surface(
                                shape = RoundedCornerShape(14.dp),
                                color = MaterialTheme.colorScheme.surface,
                                tonalElevation = 1.dp,
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Column(
                                    modifier = Modifier.padding(12.dp),
                                    verticalArrangement = Arrangement.spacedBy(4.dp)
                                ) {
                                    Text(ev.sourcePackage, style = MaterialTheme.typography.labelSmall)
                                    Text("${ev.title}: ${ev.text}", style = MaterialTheme.typography.bodyMedium)
                                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                        if (ev.sourcePackage !in state.enabledPackages) {
                                            TextButton(onClick = { onAddPackageToAllowlist(ev.sourcePackage) }) {
                                                Text("Add to allowlist")
                                            }
                                        }
                                        TextButton(onClick = { onSimulateCapture(ev.title, ev.text, ev.sourcePackage) }) {
                                            Text("Replay as fixture")
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SettingsScreen(
    state: WalletUiState,
    onBack: () -> Unit,
    onTogglePackage: (String, Boolean) -> Unit,
    onRetentionChange: (Int) -> Unit,
    onUpdateMemory: (String, String, String) -> Unit,
    onDeleteMemory: (String) -> Unit,
    onDeleteAllRawCaptures: () -> Unit,
    onSignOut: () -> Unit
) {
    var confirmClearRaw by remember { mutableStateOf(false) }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("Settings") },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(Icons.AutoMirrored.Rounded.ArrowBack, contentDescription = "Back")
                    }
                }
            )
        }
    ) { innerPadding ->
        Box(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding),
            contentAlignment = Alignment.TopCenter
        ) {
            LazyColumn(
                modifier = Modifier
                    .widthIn(max = 680.dp)
                    .fillMaxSize(),
                contentPadding = PaddingValues(16.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                item {
                    Text("Payment apps allowlist", style = MaterialTheme.typography.titleMedium)
                }
                items(state.allowlistApps, key = { it.id }) { app ->
                    Surface(
                        shape = RoundedCornerShape(14.dp),
                        color = MaterialTheme.colorScheme.surface,
                        tonalElevation = 1.dp,
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 16.dp, vertical = 10.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text(app.displayName, style = MaterialTheme.typography.titleSmall)
                                Text(app.packageName, style = MaterialTheme.typography.labelSmall)
                            }
                            Switch(
                                checked = app.packageName in state.enabledPackages,
                                onCheckedChange = { onTogglePackage(app.packageName, it) }
                            )
                        }
                    }
                }

                item {
                    Surface(
                        shape = RoundedCornerShape(16.dp),
                        color = MaterialTheme.colorScheme.surface,
                        tonalElevation = 1.dp,
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Column(modifier = Modifier.padding(16.dp)) {
                            Text("Raw capture retention: ${state.rawRetentionDays} days", style = MaterialTheme.typography.titleSmall)
                            Slider(
                                value = state.rawRetentionDays.toFloat(),
                                onValueChange = { onRetentionChange(it.roundToInt()) },
                                valueRange = 7f..180f
                            )
                            OutlinedButton(
                                onClick = { confirmClearRaw = true },
                                colors = ButtonDefaults.outlinedButtonColors(contentColor = MaterialTheme.colorScheme.error),
                                modifier = Modifier.fillMaxWidth().minimumInteractiveComponentSize()
                            ) {
                                Text("Delete all raw captures")
                            }
                        }
                    }
                }

                if (state.merchantMemories.isNotEmpty()) {
                    item {
                        Text("Learned merchants (${state.merchantMemories.size})", style = MaterialTheme.typography.titleMedium)
                    }
                    items(state.merchantMemories, key = { it.id }) { mem ->
                        Surface(
                            shape = RoundedCornerShape(14.dp),
                            color = MaterialTheme.colorScheme.surface,
                            tonalElevation = 1.dp,
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Row(
                                modifier = Modifier.padding(14.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.SpaceBetween
                            ) {
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(mem.displayName, style = MaterialTheme.typography.titleSmall)
                                    Text(
                                        text = "${mem.category} · ${mem.count} confirmations · median ${WibTime.formatIdr(mem.medianAmount, state.currencyPrefix)}",
                                        style = MaterialTheme.typography.bodyMedium,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                                IconButton(onClick = { onDeleteMemory(mem.id) }) {
                                    Icon(Icons.Rounded.Delete, contentDescription = "Delete learned merchant")
                                }
                            }
                        }
                    }
                }

                item {
                    Spacer(modifier = Modifier.height(8.dp))
                    Button(
                        onClick = onSignOut,
                        colors = ButtonDefaults.buttonColors(
                            containerColor = MaterialTheme.colorScheme.errorContainer,
                            contentColor = MaterialTheme.colorScheme.onErrorContainer
                        ),
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(50.dp)
                            .testTag("sign_out_button"),
                        shape = RoundedCornerShape(14.dp)
                    ) {
                        Icon(Icons.AutoMirrored.Rounded.Logout, contentDescription = null)
                        Spacer(modifier = Modifier.size(8.dp))
                        Text("Sign out")
                    }
                }
            }
        }
    }

    if (confirmClearRaw) {
        AlertDialog(
            onDismissRequest = { confirmClearRaw = false },
            title = { Text("Delete all raw captures?") },
            text = { Text("Your expenses and summaries stay intact, but raw notification logs cannot be reprocessed afterward.") },
            confirmButton = {
                TextButton(
                    onClick = {
                        confirmClearRaw = false
                        onDeleteAllRawCaptures()
                    }
                ) { Text("Delete", color = MaterialTheme.colorScheme.error) }
            },
            dismissButton = {
                TextButton(onClick = { confirmClearRaw = false }) { Text("Cancel") }
            }
        )
    }
}
