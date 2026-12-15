package com.wifitracker.app.ui

import android.content.Intent
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import android.provider.Settings
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Dns
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Router
import androidx.compose.material.icons.filled.Wifi
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Security
import androidx.compose.material.icons.filled.Stop
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.Switch
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.wifitracker.app.data.InternetCheckResult
import com.wifitracker.app.diagnostics.DebugLog
import com.wifitracker.app.data.NetworkToolsRepository
import com.wifitracker.app.data.UsagePeriod
import com.wifitracker.app.data.WifiNetworkDetails
import com.wifitracker.app.networkusage.WifiNetworkUsageService
import com.wifitracker.app.networkusage.WifiNetworkUsageStore
import com.wifitracker.app.networkusage.WifiNetworkUsageTotal
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.net.UnknownHostException

@Composable
fun SettingsAndToolsScreen(
    defaultPeriod: UsagePeriod,
    onDefaultPeriodChanged: (UsagePeriod) -> Unit,
    hasWifiNamePermission: Boolean,
    onRequestWifiNamePermission: () -> Unit,
    hasNotificationPermission: Boolean,
    onRequestNotificationPermission: () -> Unit,
    isAppInForeground: Boolean,
    modifier: Modifier = Modifier
) {
    val context = androidx.compose.ui.platform.LocalContext.current
    val repository = remember { NetworkToolsRepository(context.applicationContext) }
    val scope = rememberCoroutineScope()

    var wifiDetails by remember { mutableStateOf(WifiNetworkDetails()) }
    var isRefreshingWifi by remember { mutableStateOf(true) }
    var internetResult by remember { mutableStateOf<InternetCheckResult?>(null) }
    var isCheckingInternet by remember { mutableStateOf(false) }
    var hostname by remember { mutableStateOf("example.com") }
    var dnsResult by remember { mutableStateOf<String?>(null) }
    var isLookingUpDns by remember { mutableStateOf(false) }

    suspend fun refreshWifiDetails() {
        isRefreshingWifi = true
        try {
            wifiDetails = withContext(Dispatchers.IO) {
                repository.getWifiNetworkDetails()
            }
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (error: Exception) {
            DebugLog.recordError("wifi_details.refresh", error, screen = "settings")
            wifiDetails = WifiNetworkDetails()
        } finally {
            isRefreshingWifi = false
        }
    }

    LaunchedEffect(hasWifiNamePermission, isAppInForeground) {
        if (isAppInForeground) refreshWifiDetails()
    }

    Column(
        modifier = modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp)
    ) {
        Text(
            text = "Settings",
            style = MaterialTheme.typography.headlineSmall,
            fontWeight = FontWeight.Bold
        )

        Card(modifier = Modifier.fillMaxWidth()) {
            Column(
                modifier = Modifier.padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Text(
                    text = "Default usage period",
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.SemiBold
                )
                Text(
                    text = "Choose which period WiFi Tracker selects when it opens.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    listOf(
                        UsagePeriod.TODAY to "Today",
                        UsagePeriod.WEEK to "Week",
                        UsagePeriod.MONTH to "Month"
                    ).forEach { (period, label) ->
                        FilterChip(
                            selected = defaultPeriod == period,
                            onClick = { onDefaultPeriodChanged(period) },
                            label = { Text(label) },
                            modifier = Modifier.weight(1f)
                        )
                    }
                }
            }
        }

        NetworkUsageTrackingCard(
            hasWifiNamePermission = hasWifiNamePermission,
            onRequestWifiNamePermission = onRequestWifiNamePermission,
            hasNotificationPermission = hasNotificationPermission,
            onRequestNotificationPermission = onRequestNotificationPermission,
            isAppInForeground = isAppInForeground
        )

        Text(
            text = "Network tools",
            style = MaterialTheme.typography.titleLarge,
            fontWeight = FontWeight.Bold
        )

        Card(modifier = Modifier.fillMaxWidth()) {
            Column(
                modifier = Modifier.padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    androidx.compose.material3.Icon(
                        imageVector = Icons.Default.Wifi,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.primary
                    )
                    Text(
                        text = "Wi-Fi connection",
                        modifier = Modifier.padding(start = 8.dp),
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.SemiBold
                    )
                }
                if (isRefreshingWifi) {
                    CircularProgressIndicator(modifier = Modifier.align(Alignment.CenterHorizontally))
                } else {
                    DetailLine("Status", if (wifiDetails.isConnected) "Connected" else "Not connected")
                    if (wifiDetails.isConnected) {
                        DetailLine("Network", wifiDetails.ssid)
                        if (wifiDetails.ssidPermissionRequired) {
                            Text(
                                "Android hides the Wi-Fi name until Location permission is granted. WiFi Tracker does not read GPS coordinates.",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                            OutlinedButton(
                                onClick = onRequestWifiNamePermission,
                                modifier = Modifier.fillMaxWidth()
                            ) { Text("Allow Wi-Fi name access") }
                        } else if (wifiDetails.locationServicesRequired) {
                            Text(
                                "Location Services are off. Android requires them enabled to reveal the connected Wi-Fi name; no GPS location is collected.",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                            OutlinedButton(
                                onClick = {
                                    runCatching {
                                        context.startActivity(Intent(Settings.ACTION_LOCATION_SOURCE_SETTINGS))
                                    }
                                },
                                modifier = Modifier.fillMaxWidth()
                            ) { Text("Open Location Settings") }
                        }
                        DetailLine("Local IP", wifiDetails.localAddress)
                        DetailLine("Gateway", wifiDetails.gatewayAddress)
                        DetailLine(
                            "Signal",
                            wifiDetails.signalDbm?.let { "$it dBm" } ?: "Unavailable"
                        )
                        DetailLine(
                            "Link speed",
                            wifiDetails.linkSpeedMbps?.let { "$it Mbps" } ?: "Unavailable"
                        )
                        DetailLine(
                            "DNS servers",
                            wifiDetails.dnsServers.takeIf { it.isNotEmpty() }
                                ?.joinToString(", ") ?: "Unavailable"
                        )
                    }
                }
                OutlinedButton(
                    onClick = {
                    DebugLog.record("wifi_details.refresh_requested", screen = "settings")
                    scope.launch { refreshWifiDetails() }
                },
                    enabled = !isRefreshingWifi,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    androidx.compose.material3.Icon(Icons.Default.Refresh, contentDescription = null)
                    Text("Refresh connection details", modifier = Modifier.padding(start = 8.dp))
                }
            }
        }

        Card(modifier = Modifier.fillMaxWidth()) {
            Column(
                modifier = Modifier.padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    androidx.compose.material3.Icon(
                        imageVector = Icons.Default.Router,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.primary
                    )
                    Text(
                        text = "Wi-Fi internet reachability",
                        modifier = Modifier.padding(start = 8.dp),
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.SemiBold
                    )
                }
                Text(
                    text = "A quick Wi-Fi round-trip check, not a full download speed test. It makes a brief request to Google's connectivity-check service.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                internetResult?.let { result ->
                    Text(
                        text = buildString {
                            append(result.detail)
                            result.latencyMillis?.let { append(" · ${it} ms") }
                        },
                        color = if (result.isReachable) MaterialTheme.colorScheme.primary
                        else MaterialTheme.colorScheme.error,
                        style = MaterialTheme.typography.bodyMedium
                    )
                }
                Button(
                    onClick = {
                        scope.launch {
                            isCheckingInternet = true
                            internetResult = null
                            DebugLog.record("network_check.started", screen = "settings")
                            try {
                                internetResult = withContext(Dispatchers.IO) {
                                    repository.testInternetConnectivity()
                                }
                                DebugLog.record(
                                    "network_check.completed reachable=${internetResult?.isReachable == true}",
                                    screen = "settings"
                                )
                            } catch (cancelled: CancellationException) {
                                throw cancelled
                            } catch (error: Exception) {
                                DebugLog.recordError("network_check", error, screen = "settings")
                                internetResult = InternetCheckResult(false, null, "Check failed")
                            } finally {
                                isCheckingInternet = false
                            }
                        }
                    },
                    enabled = !isCheckingInternet,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    if (isCheckingInternet) {
                        CircularProgressIndicator(
                            modifier = Modifier.size(18.dp),
                            strokeWidth = 2.dp
                        )
                    } else {
                        Text("Check Wi-Fi internet")
                    }
                }
            }
        }

        Card(modifier = Modifier.fillMaxWidth()) {
            Column(
                modifier = Modifier.padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    androidx.compose.material3.Icon(
                        imageVector = Icons.Default.Dns,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.primary
                    )
                    Text(
                        text = "DNS lookup",
                        modifier = Modifier.padding(start = 8.dp),
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.SemiBold
                    )
                }
                Text(
                    text = "Resolve a hostname using your device's configured DNS, including Private DNS when enabled.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                OutlinedTextField(
                    value = hostname,
                    onValueChange = {
                        hostname = it
                        dnsResult = null
                    },
                    label = { Text("Hostname") },
                    placeholder = { Text("example.com") },
                    singleLine = true,
                    enabled = !isLookingUpDns,
                    modifier = Modifier.fillMaxWidth()
                )
                dnsResult?.let { result ->
                    Text(
                        text = result,
                        style = MaterialTheme.typography.bodyMedium,
                        color = if (result.startsWith("Resolved:")) MaterialTheme.colorScheme.primary
                        else MaterialTheme.colorScheme.error
                    )
                }
                Button(
                    onClick = {
                        scope.launch {
                            isLookingUpDns = true
                            dnsResult = null
                            val requestedHost = hostname.trim()
                            DebugLog.record("dns_lookup.started", screen = "settings")
                            try {
                                val addresses = withContext(Dispatchers.IO) {
                                    repository.lookupDns(requestedHost)
                                }
                                DebugLog.record("dns_lookup.completed has_results=${addresses.isNotEmpty()}", screen = "settings")
                                dnsResult = if (addresses.isNotEmpty()) {
                                    "Resolved: ${addresses.joinToString(", ")}"
                                } else {
                                    "No addresses were returned for $requestedHost."
                                }
                            } catch (cancelled: CancellationException) {
                                throw cancelled
                            } catch (unknownHost: UnknownHostException) {
                                DebugLog.recordError("dns_lookup", unknownHost, screen = "settings")
                                dnsResult = "No DNS result for $requestedHost. Check the name or connection."
                            } catch (error: IllegalArgumentException) {
                                DebugLog.recordError("dns_lookup.input", error, screen = "settings")
                                dnsResult = "Enter a valid hostname."
                            } catch (error: Exception) {
                                DebugLog.recordError("dns_lookup", error, screen = "settings")
                                dnsResult = "DNS lookup failed. Check your connection and try again."
                            } finally {
                                isLookingUpDns = false
                            }
                        }
                    },
                    enabled = !isLookingUpDns,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    if (isLookingUpDns) {
                        CircularProgressIndicator(
                            modifier = Modifier.size(18.dp),
                            strokeWidth = 2.dp
                        )
                    } else {
                        Text("Look up hostname")
                    }
                }
            }
        }
        DiagnosticsCard()
        ReleaseSigningHelpCard()
        Spacer(modifier = Modifier.height(8.dp))
    }
}

@Composable
private fun DiagnosticsCard() {
    val context = androidx.compose.ui.platform.LocalContext.current
    val scope = rememberCoroutineScope()
    var enabled by remember { mutableStateOf(DebugLog.isEnabled()) }
    var status by remember { mutableStateOf<String?>(null) }
    val saveLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.CreateDocument("text/plain")
    ) { uri ->
        if (uri == null) {
            DebugLog.record("diagnostics.export_cancelled", screen = "settings")
            status = "Export cancelled."
        } else {
            scope.launch {
                try {
                    DebugLog.exportTo(context, uri)
                    DebugLog.record("diagnostics.export_succeeded", screen = "settings")
                    status = "Debug log saved to the location you selected."
                } catch (cancelled: CancellationException) {
                    throw cancelled
                } catch (error: Exception) {
                    DebugLog.recordError("diagnostics.export", error, screen = "settings")
                    status = "Could not save the log. Please choose another location and try again."
                }
            }
        }
    }

    Card(modifier = Modifier.fillMaxWidth()) {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Text("Debug logs", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
            Text(
                "Logs app screens and actions, permission outcomes, and error/crash details to this device only. It does not record Wi-Fi names, app names, addresses, traffic amounts, or text you enter. Nothing is uploaded; use Save debug log to choose a file location and share it yourself.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("Record diagnostic events", modifier = Modifier.weight(1f))
                Switch(
                    checked = enabled,
                    onCheckedChange = { value ->
                        DebugLog.setEnabled(context, value)
                        enabled = value
                        status = if (value) "Logging enabled." else "Logging paused."
                    }
                )
            }
            OutlinedButton(
                onClick = { saveLauncher.launch("wifi-tracker-debug.txt") },
                modifier = Modifier.fillMaxWidth()
            ) { Text("Save debug log") }
            OutlinedButton(
                onClick = {
                    DebugLog.clear(context)
                    status = "Debug log cleared."
                },
                modifier = Modifier.fillMaxWidth()
            ) { Text("Clear debug log") }
            status?.let { Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.primary) }
        }
    }
}

@Composable
private fun NetworkUsageTrackingCard(
    hasWifiNamePermission: Boolean,
    onRequestWifiNamePermission: () -> Unit,
    hasNotificationPermission: Boolean,
    onRequestNotificationPermission: () -> Unit,
    isAppInForeground: Boolean
) {
    val context = androidx.compose.ui.platform.LocalContext.current
    val store = remember { WifiNetworkUsageStore(context.applicationContext) }
    val scope = rememberCoroutineScope()
    val settingsPreferences = remember {
        context.getSharedPreferences(WifiNetworkUsageStore.SETTINGS_PREFERENCES, android.content.Context.MODE_PRIVATE)
    }
    var retentionDays by remember {
        mutableStateOf(
            settingsPreferences.getInt(
                WifiNetworkUsageStore.PREF_RETENTION_DAYS,
                WifiNetworkUsageStore.DEFAULT_RETENTION_DAYS
            )
        )
    }
    var totals by remember { mutableStateOf(emptyList<WifiNetworkUsageTotal>()) }
    var isTracking by remember { mutableStateOf(false) }
    var isLoading by remember { mutableStateOf(false) }
    var message by remember { mutableStateOf<String?>(null) }

    suspend fun refresh() {
        isLoading = true
        try {
            val snapshot = withContext(Dispatchers.IO) {
                store.pruneExpired(retentionDays)
                store.getTotals() to store.isTracking()
            }
            totals = snapshot.first
            isTracking = snapshot.second
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (error: Exception) {
            DebugLog.recordError("network_tracker.refresh", error, screen = "settings")
            totals = emptyList()
            isTracking = false
        } finally {
            isLoading = false
        }
    }

    LaunchedEffect(isAppInForeground) {
        if (isAppInForeground) refresh()
    }

    Card(modifier = Modifier.fillMaxWidth()) {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                androidx.compose.material3.Icon(
                    imageVector = Icons.Default.Router,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.primary
                )
                Text(
                    text = "Track usage by Wi-Fi name",
                    modifier = Modifier.padding(start = 8.dp),
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.SemiBold
                )
            }
            Text(
                "Tracking is optional and local-only. After you tap Start, the foreground service keeps sampling while you use other apps, with an ongoing notification and Stop action. If it is still running when the phone reboots, WiFi Tracker tries to resume it after startup; tap Stop first if you do not want it to resume. Per-network totals start with the first valid sample—Android cannot provide older per-Wi-Fi history—and sampled RX/TX totals are approximate and may have gaps.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            if (!hasWifiNamePermission) {
                Text(
                    "Android requires location-sensitive Wi-Fi permission and may require Location Services to be enabled to reveal the connected network name. WiFi Tracker does not collect GPS location.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                OutlinedButton(onClick = onRequestWifiNamePermission, modifier = Modifier.fillMaxWidth()) {
                    Text("Allow Wi-Fi name access")
                }
            }
            if (!hasNotificationPermission) {
                Text(
                    "Allow notifications before starting so Android can keep the required visible tracker notification.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                OutlinedButton(onClick = onRequestNotificationPermission, modifier = Modifier.fillMaxWidth()) {
                    Text("Allow notifications")
                }
            }
            Text("Per-network history retention", style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.SemiBold)
            Text(
                if (retentionDays == 0) "Daily totals are kept indefinitely."
                else "Daily totals older than ${retentionDays} days are removed automatically. A shorter setting deletes older saved totals during refresh.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                listOf(90 to "90 days", 365 to "1 year", 0 to "Keep all").forEach { (days, label) ->
                    FilterChip(
                        selected = retentionDays == days,
                        onClick = {
                            retentionDays = days
                            settingsPreferences.edit()
                                .putInt(WifiNetworkUsageStore.PREF_RETENTION_DAYS, days)
                                .apply()
                            message = if (days == 0) "Per-network history will be kept indefinitely."
                            else "History is now retained for $days days; older daily rows are pruned."
                            scope.launch { refresh() }
                        },
                        label = { Text(label) },
                        modifier = Modifier.weight(1f)
                    )
                }
            }
            message?.let {
                Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.primary)
            }
            Button(
                onClick = {
                    if (isTracking) {
                        DebugLog.record("network_tracker.stop_requested", screen = "settings")
                        WifiNetworkUsageService.stopTracking(context)
                        isTracking = false
                        message = "Tracking stopped. Your saved local totals are kept."
                        scope.launch { refresh() }
                    } else if (!hasWifiNamePermission) {
                        onRequestWifiNamePermission()
                    } else if (!hasNotificationPermission) {
                        onRequestNotificationPermission()
                    } else {
                        DebugLog.record("network_tracker.start_requested", screen = "settings")
                        runCatching { WifiNetworkUsageService.startTracking(context) }
                            .onSuccess {
                                DebugLog.record("network_tracker.start_succeeded", screen = "settings")
                                isTracking = true
                                message = "Tracker started. It will wait until Wi-Fi and a readable network name are available."
                            }
                            .onFailure { error ->
                                DebugLog.recordError("network_tracker.start", error, screen = "settings")
                                message = "Could not start the tracker. Check notification permission and try again."
                            }
                    }
                },
                enabled = isTracking || (hasWifiNamePermission && hasNotificationPermission),
                modifier = Modifier.fillMaxWidth()
            ) {
                androidx.compose.material3.Icon(
                    imageVector = if (isTracking) Icons.Default.Stop else Icons.Default.PlayArrow,
                    contentDescription = null
                )
                Text(
                    if (isTracking) "Stop Wi-Fi name tracking" else "Start Wi-Fi name tracking",
                    modifier = Modifier.padding(start = 8.dp)
                )
            }
            if (isLoading) {
                CircularProgressIndicator(modifier = Modifier.align(Alignment.CenterHorizontally))
            } else if (totals.isEmpty()) {
                Text(
                    "No per-network totals yet. They appear after tracking has collected valid samples.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            } else {
                Text("Saved on this device", style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.SemiBold)
                totals.forEach { network -> DetailLine(network.ssid, formatBytes(network.totalBytes)) }
            }
            OutlinedButton(
                onClick = { scope.launch { refresh() } },
                enabled = !isLoading,
                modifier = Modifier.fillMaxWidth()
            ) {
                androidx.compose.material3.Icon(Icons.Default.Refresh, contentDescription = null)
                Text("Refresh tracked totals", modifier = Modifier.padding(start = 8.dp))
            }
        }
    }
}

@Composable
private fun ReleaseSigningHelpCard() {
    val uriHandler = LocalUriHandler.current
    Card(modifier = Modifier.fillMaxWidth()) {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                androidx.compose.material3.Icon(
                    imageVector = Icons.Default.Security,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.primary
                )
                Text(
                    "Release signing help",
                    modifier = Modifier.padding(start = 8.dp),
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.SemiBold
                )
            }
            Text(
                "Signing keys and passwords are not stored in WiFi Tracker. Manage them in the repository's GitHub Actions secrets; this app only provides a shortcut and the secret names.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            Text(
                "Required secret names: KEYSTORE_BASE64, STORE_PASSWORD, KEY_ALIAS, KEY_PASSWORD",
                style = MaterialTheme.typography.bodySmall
            )
            OutlinedButton(
                onClick = {
                    runCatching {
                        uriHandler.openUri("https://github.com/shonibareakanni009-ctrl/Wifi-Tracker/settings/secrets/actions")
                    }
                },
                modifier = Modifier.fillMaxWidth()
            ) { Text("Open GitHub Actions secrets") }
        }
    }
}

@Composable
private fun DetailLine(label: String, value: String) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.Top
    ) {
        Text(
            text = label,
            modifier = Modifier.weight(0.36f),
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        Text(
            text = value,
            modifier = Modifier
                .weight(0.64f)
                .padding(start = 12.dp),
            style = MaterialTheme.typography.bodyMedium,
            textAlign = TextAlign.End
        )
    }
}
