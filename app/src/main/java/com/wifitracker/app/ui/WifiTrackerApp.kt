package com.wifitracker.app.ui

import android.content.Context
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.Image
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.core.graphics.drawable.toBitmap
import com.wifitracker.app.data.AppUsage
import com.wifitracker.app.diagnostics.DebugLog
import com.wifitracker.app.data.DailyNetworkUsage
import com.wifitracker.app.data.MonthlyNetworkUsage
import com.wifitracker.app.data.UsageNetwork
import com.wifitracker.app.data.UsagePeriod
import com.wifitracker.app.data.WifiSpeedSample
import com.wifitracker.app.data.WifiUsageRepository
import com.wifitracker.app.data.NetworkUsageReport
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import kotlinx.coroutines.CancellationException

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun WifiTrackerApp(
    hasUsageAccess: Boolean,
    onRequestUsageAccess: () -> Unit,
    hasWifiNamePermission: Boolean = false,
    onRequestWifiNamePermission: () -> Unit = {},
    hasNotificationPermission: Boolean = false,
    onRequestNotificationPermission: () -> Unit = {},
    isAppInForeground: Boolean = true
) {
    val context = LocalContext.current
    val repository = remember { WifiUsageRepository(context) }

    val settingsPreferences = remember {
        context.getSharedPreferences("wifi_tracker_settings", Context.MODE_PRIVATE)
    }
    var defaultPeriod by remember {
        mutableStateOf(
            settingsPreferences.getString("default_usage_period", UsagePeriod.TODAY.name)
                ?.let { saved -> runCatching { UsagePeriod.valueOf(saved) }.getOrNull() }
                ?: UsagePeriod.TODAY
        )
    }
    var selectedPeriod by remember { mutableStateOf(defaultPeriod) }
    var selectedNetwork by remember { mutableStateOf(UsageNetwork.WIFI) }
    var showSettings by remember { mutableStateOf(false) }
    var selectedApp by remember { mutableStateOf<AppUsage?>(null) }
    var selectedAppNetwork by remember { mutableStateOf(UsageNetwork.WIFI) }
    var selectedDayStart by remember { mutableStateOf(startOfTodayMillis()) }
    var selectedWeekStartMillis by remember { mutableStateOf(startOfWeekMillis()) }
    var selectedMonthStart by remember { mutableStateOf(startOfMonthMillis()) }
    var dailyUsage by remember { mutableStateOf(emptyList<DailyNetworkUsage>()) }
    var monthlyUsage by remember { mutableStateOf(emptyList<MonthlyNetworkUsage>()) }
    var isLoadingDailyUsage by remember { mutableStateOf(false) }
    var isLoadingMonthlyUsage by remember { mutableStateOf(false) }
    var speedSample by remember {
        mutableStateOf(
            WifiSpeedSample(
                0L,
                0L,
                isAvailable = false,
                note = "Sampling Wi-Fi throughput; rates will appear after another reading."
            )
        )
    }
    var currentSsid by remember { mutableStateOf("Not connected") }
    var signalStrength by remember { mutableStateOf(0) }
    var usageReport by remember { mutableStateOf<NetworkUsageReport?>(null) }
    var usageReportNetwork by remember { mutableStateOf<UsageNetwork?>(null) }
    var usageReportPeriod by remember { mutableStateOf<UsagePeriod?>(null) }
    var usageReportMonthStart by remember { mutableStateOf<Long?>(null) }
    var usageReportWeekStart by remember { mutableStateOf<Long?>(null) }
    var isRefreshing by remember { mutableStateOf(false) }
    var manualRefreshRequest by remember { mutableIntStateOf(0) }
    val selectedDayReport = dailyUsage
        .firstOrNull { it.dayStartMillis == selectedDayStart }
        ?.report
    val displayedUsageReport = usageReport.takeIf {
        usageReportNetwork == selectedNetwork &&
        usageReportPeriod == selectedPeriod &&
            (selectedPeriod != UsagePeriod.MONTH || usageReportMonthStart == selectedMonthStart) &&
            (selectedPeriod != UsagePeriod.WEEK || usageReportWeekStart == selectedWeekStartMillis)
    }

    suspend fun refreshUsage(
        network: UsageNetwork,
        period: UsagePeriod,
        monthStartMillis: Long = selectedMonthStart,
        weekStartMillis: Long = selectedWeekStartMillis
    ) {
        isRefreshing = true
        DebugLog.record("usage_refresh.started network=${network.name.lowercase()} period=${period.name.lowercase()}", screen = "main")
        try {
            usageReport = withContext(Dispatchers.IO) {
                when (period) {
                    UsagePeriod.TODAY -> repository.getUsageReport(network, period)
                    UsagePeriod.WEEK -> repository.getUsageReportForWeek(network, weekStartMillis)
                    UsagePeriod.MONTH -> repository.getUsageReportForMonth(network, monthStartMillis)
                }
            }
            usageReportNetwork = network
            usageReportPeriod = period
            usageReportMonthStart = if (period == UsagePeriod.MONTH) monthStartMillis else null
            usageReportWeekStart = if (period == UsagePeriod.WEEK) weekStartMillis else null
            DebugLog.record("usage_refresh.completed network=${network.name.lowercase()} period=${period.name.lowercase()}", screen = "main")
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (error: Exception) {
            DebugLog.recordError("usage_refresh", error, screen = "main")
            usageReport = NetworkUsageReport(
                totalBytes = 0L,
                rows = emptyList(),
                isAvailable = false,
                note = "Could not load ${network.label} usage. Please refresh and try again."
            )
            usageReportNetwork = network
            usageReportPeriod = period
            usageReportMonthStart = if (period == UsagePeriod.MONTH) monthStartMillis else null
            usageReportWeekStart = if (period == UsagePeriod.WEEK) weekStartMillis else null
        } finally {
            isRefreshing = false
        }
    }

    // Real-time speed + SSID polling
    LaunchedEffect(hasWifiNamePermission, isAppInForeground) {
        if (!isAppInForeground) return@LaunchedEffect
        while (true) {
            try {
                speedSample = withContext(Dispatchers.IO) {
                    repository.getCurrentWifiSpeeds("screen")
                }
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (error: Exception) {
                DebugLog.recordError("wifi_speed.sample", error, screen = "main")
                speedSample = WifiSpeedSample(
                    0L,
                    0L,
                    isAvailable = false,
                    note = "Could not read Wi-Fi interface counters."
                )
            }
            try {
                currentSsid = if (hasWifiNamePermission) {
                    repository.getCurrentSsid()
                } else {
                    "Allow Wi-Fi name access in Settings"
                }
                signalStrength = repository.getSignalStrength()
            } catch (error: Exception) {
                DebugLog.recordError("wifi_status.read", error, screen = "main")
            }
            delay(1000)
        }
    }

    // The week view is daily; month history starts from the December 2025 phone-flash baseline.
    LaunchedEffect(hasUsageAccess, isAppInForeground, selectedNetwork, selectedPeriod, manualRefreshRequest) {
        if (!hasUsageAccess || !isAppInForeground || selectedPeriod != UsagePeriod.MONTH) {
            monthlyUsage = emptyList()
            return@LaunchedEffect
        }
        isLoadingMonthlyUsage = true
        monthlyUsage = try {
            withContext(Dispatchers.IO) { repository.getUsageMonthHistorySincePhoneFlash(selectedNetwork) }
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (error: Exception) {
            DebugLog.recordError("monthly_history.load", error, screen = "main")
            emptyList()
        } finally {
            isLoadingMonthlyUsage = false
        }
    }

    // Refresh totals on return to the app and once a minute while visible. No background polling.
    LaunchedEffect(
        hasUsageAccess,
        isAppInForeground,
        selectedNetwork,
        selectedPeriod,
        selectedMonthStart,
        selectedWeekStartMillis,
        manualRefreshRequest
    ) {
        if (!hasUsageAccess) {
            usageReport = null
            isRefreshing = false
            return@LaunchedEffect
        }
        if (!isAppInForeground) return@LaunchedEffect
        while (true) {
            if (selectedPeriod != UsagePeriod.MONTH) {
                isLoadingDailyUsage = true
                try {
                    val selectedWeek = withContext(Dispatchers.IO) {
                        repository.getUsageForWeek(selectedNetwork, selectedWeekStartMillis)
                    }
                    dailyUsage = selectedWeek
                    if (dailyUsage.none { it.dayStartMillis == selectedDayStart }) {
                        selectedDayStart = if (selectedWeekStartMillis == startOfWeekMillis()) {
                            startOfTodayMillis()
                        } else {
                            selectedWeekStartMillis
                        }
                    }
                } catch (cancelled: CancellationException) {
                    throw cancelled
                } catch (error: Exception) {
                    DebugLog.recordError("daily_history.load", error, screen = "main")
                    dailyUsage = emptyList()
                } finally {
                    isLoadingDailyUsage = false
                }
            }
            refreshUsage(selectedNetwork, selectedPeriod, selectedMonthStart, selectedWeekStartMillis)
            delay(60_000)
        }
    }

    BackHandler(enabled = selectedApp != null || showSettings) {
        if (selectedApp != null) {
            DebugLog.record("app_history.closed", screen = "app_history")
            selectedApp = null
        } else {
            DebugLog.record("settings.closed", screen = "settings")
            showSettings = false
        }
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = {
                    Text(
                        selectedApp?.appName ?: if (showSettings) "Settings & Network Tools" else "Network Usage Tracker",
                        fontWeight = FontWeight.Bold
                    )
                },
                navigationIcon = {
                    if (showSettings || selectedApp != null) {
                        IconButton(onClick = {
                            if (selectedApp != null) {
                                DebugLog.record("app_history.closed", screen = "app_history")
                                selectedApp = null
                            } else {
                                DebugLog.record("settings.closed", screen = "settings")
                                showSettings = false
                            }
                        }) {
                            Icon(Icons.Default.ArrowBack, contentDescription = "Back")
                        }
                    }
                },
                colors = TopAppBarDefaults.topAppBarColors(
                    containerColor = MaterialTheme.colorScheme.surface
                ),
                actions = {
                    if (!showSettings && selectedApp == null) {
                        IconButton(onClick = {
                            DebugLog.record("settings.opened", screen = "main")
                            showSettings = true
                        }) {
                            Icon(Icons.Default.Settings, contentDescription = "Settings and network tools")
                        }
                        IconButton(enabled = !isRefreshing, onClick = {
                            DebugLog.record("usage_refresh.requested", screen = "main")
                            if (hasUsageAccess) {
                                manualRefreshRequest++
                            }
                        }) {
                            Icon(Icons.Default.Refresh, contentDescription = "Refresh")
                        }
                    }
                }
            )
        }
    ) { padding ->
        if (selectedApp != null) {
            AppUsageHistoryScreen(
                app = selectedApp!!,
                network = selectedAppNetwork,
                initialDayStart = selectedDayStart,
                initialWeekStartMillis = selectedWeekStartMillis,
                initialMonthStart = selectedMonthStart,
                modifier = Modifier.padding(padding)
            )
        } else if (showSettings) {
            SettingsAndToolsScreen(
                defaultPeriod = defaultPeriod,
                hasWifiNamePermission = hasWifiNamePermission,
                onRequestWifiNamePermission = onRequestWifiNamePermission,
                hasNotificationPermission = hasNotificationPermission,
                onRequestNotificationPermission = onRequestNotificationPermission,
                isAppInForeground = isAppInForeground,
                onDefaultPeriodChanged = { period ->
                    DebugLog.record("settings.default_period.changed period=${period.name.lowercase()}", screen = "settings")
                    defaultPeriod = period
                    selectedPeriod = period
                    settingsPreferences.edit()
                        .putString("default_usage_period", period.name)
                        .apply()
                },
                modifier = Modifier.padding(padding)
            )
        } else if (!hasUsageAccess) {
            PermissionScreen(
                modifier = Modifier.padding(padding),
                onRequest = onRequestUsageAccess
            )
        } else {
            LazyColumn(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(padding)
                    .padding(horizontal = 16.dp),
                verticalArrangement = Arrangement.spacedBy(16.dp)
            ) {
                item {
                    Spacer(modifier = Modifier.height(8.dp))
                    LiveSpeedCard(
                        sample = speedSample,
                        ssid = currentSsid,
                        signal = signalStrength
                    )
                }

                item {
                    NetworkSelector(
                        selected = selectedNetwork,
                        onSelect = { network ->
                            DebugLog.record("usage_network.changed network=${network.name.lowercase()}", screen = "main")
                            dailyUsage = emptyList()
                            monthlyUsage = emptyList()
                            selectedNetwork = network
                        }
                    )
                }

                item {
                    PeriodSelector(
                        selected = selectedPeriod,
                        onSelect = { period ->
                            DebugLog.record("usage_period.changed period=${period.name.lowercase()}", screen = "main")
                            selectedPeriod = period
                            if (period == UsagePeriod.TODAY) {
                                selectedWeekStartMillis = startOfWeekMillis()
                                selectedDayStart = startOfTodayMillis()
                            }
                        }
                    )
                }

                item {
                    TotalUsageCard(
                        network = selectedNetwork,
                        period = selectedPeriod,
                        report = displayedUsageReport,
                        isLoading = isRefreshing || isLoadingDailyUsage,
                        weekStartMillis = selectedWeekStartMillis,
                        monthStartMillis = selectedMonthStart
                    )
                }

                if (selectedPeriod == UsagePeriod.MONTH) {
                    item {
                        MonthlyNetworkUsageChart(
                            monthlyUsage = monthlyUsage,
                            network = selectedNetwork,
                            selectedMonthStart = selectedMonthStart,
                            isLoading = isLoadingMonthlyUsage,
                            onSelectMonth = {
                                DebugLog.record("history.month.selected", screen = "main")
                                selectedMonthStart = it
                            },
                            title = "Monthly ${selectedNetwork.label} history"
                        )
                    }
                    item {
                        Text(
                            text = "History starts in December 2025, when this phone was flashed. Android may not retain every older ${selectedNetwork.label} record, and discarded history cannot be recovered.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    item {
                        Text(
                            text = "Apps and system usage · ${selectedNetwork.label} · ${formatMonth(selectedMonthStart)}",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    val monthReport = displayedUsageReport
                    if (monthReport == null || !monthReport.isAvailable) {
                        item {
                            Text(
                                text = monthReport?.note ?: "Loading monthly ${selectedNetwork.label} history…",
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.padding(vertical = 12.dp)
                            )
                        }
                    } else {
                        if (monthReport.rows.isNotEmpty()) {
                            item { AppUsageBreakdown(monthReport.rows, monthReport.totalBytes) }
                            itemsIndexed(monthReport.rows, key = { index, app -> "month-${app.packageName}-$index" }) { _, app ->
                                AppUsageRow(
                                    appName = app.appName,
                                    bytes = app.bytes,
                                    iconPackageNames = app.iconPackageNames,
                                    onClick = {
                                        DebugLog.record("app_history.opened network=${selectedNetwork.name.lowercase()}", screen = "main")
                                        selectedAppNetwork = selectedNetwork
                                        selectedApp = app
                                    }
                                )
                            }
                        } else {
                            item {
                                Text(
                                    monthReport.note ?: "Android reported no ${selectedNetwork.label} usage for this month.",
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        }
                    }
                } else {
                    item {
                        DailyNetworkUsageChart(
                            dailyUsage = dailyUsage,
                            network = selectedNetwork,
                            selectedDayStart = selectedDayStart,
                            isLoading = isLoadingDailyUsage,
                            onSelectDay = { selectedDayStart = it },
                            weekStartMillis = selectedWeekStartMillis.takeIf {
                                selectedPeriod == UsagePeriod.WEEK
                            },
                            onSelectWeek = if (selectedPeriod == UsagePeriod.WEEK) {
                                { weekStart ->
                                    if (weekStart >= earliestWeekStartMillis() &&
                                        weekStart <= startOfWeekMillis()
                                    ) {
                                        DebugLog.record("history.week.changed", screen = "main")
                                        selectedWeekStartMillis = weekStart
                                        selectedDayStart = if (weekStart == startOfWeekMillis()) {
                                            startOfTodayMillis()
                                        } else {
                                            weekStart
                                        }
                                    }
                                }
                            } else null,
                            onSwipe = { direction ->
                                if (selectedPeriod == UsagePeriod.WEEK) {
                                    val weekStart = shiftWeekStartMillis(selectedWeekStartMillis, direction)
                                    if (weekStart >= earliestWeekStartMillis() &&
                                        weekStart <= startOfWeekMillis()
                                    ) {
                                        DebugLog.record("history.week.changed", screen = "main")
                                        selectedWeekStartMillis = weekStart
                                        selectedDayStart = if (weekStart == startOfWeekMillis()) {
                                            startOfTodayMillis()
                                        } else {
                                            weekStart
                                        }
                                    }
                                } else {
                                    val dayStart = shiftDayStartMillis(selectedDayStart, direction)
                                    if (dayStart >= earliestDayStartMillis() &&
                                        dayStart <= startOfTodayMillis()
                                    ) {
                                        selectedDayStart = dayStart
                                        selectedWeekStartMillis = startOfWeekMillis(dayStart)
                                    }
                                }
                            },
                            minimumSelectableDayStartMillis = if (selectedPeriod == UsagePeriod.TODAY)
                                earliestDayStartMillis() else null,
                            title = "Daily ${selectedNetwork.label} usage"
                        )
                    }
                    item {
                        Text(
                            text = "${selectedNetwork.label} usage on ${formatDay(selectedDayStart)}",
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.SemiBold,
                            modifier = Modifier.padding(top = 4.dp)
                        )
                    }

                    if (selectedDayReport == null || !selectedDayReport.isAvailable) {
                        item {
                            Text(
                                text = if (isLoadingDailyUsage) "Loading daily ${selectedNetwork.label} history…" else
                                    selectedDayReport?.note ?: "Daily ${selectedNetwork.label} history is not available yet.",
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.padding(vertical = 12.dp)
                            )
                        }
                    } else if (selectedDayReport.rows.isEmpty()) {
                        item {
                            Text(
                                text = selectedDayReport.note ?: "Android reported no ${selectedNetwork.label} usage on this date.",
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.padding(vertical = 12.dp)
                            )
                        }
                    } else {
                        item {
                            AppUsageBreakdown(
                                rows = selectedDayReport.rows,
                                totalBytes = selectedDayReport.totalBytes
                            )
                        }
                        item {
                            Text(
                                text = "Apps and system usage · ${selectedNetwork.label} · tap an app for its history",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        itemsIndexed(selectedDayReport.rows, key = { index, app -> "${app.packageName}-$index" }) { _, app ->
                            AppUsageRow(
                                appName = app.appName,
                                bytes = app.bytes,
                                iconPackageNames = app.iconPackageNames,
                                onClick = {
                                    DebugLog.record("app_history.opened network=${selectedNetwork.name.lowercase()}", screen = "main")
                                    selectedAppNetwork = selectedNetwork
                                    selectedApp = app
                                }
                            )
                        }
                    }
                }

                item {
                    Spacer(modifier = Modifier.height(32.dp))
                }
            }
        }
    }
}

@Composable
fun PermissionScreen(
    modifier: Modifier = Modifier,
    onRequest: () -> Unit
) {
    Column(
        modifier = modifier
            .fillMaxSize()
            .padding(24.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center
    ) {
        Icon(
            imageVector = Icons.Default.Security,
            contentDescription = null,
            modifier = Modifier.size(72.dp),
            tint = MaterialTheme.colorScheme.primary
        )
        Spacer(modifier = Modifier.height(24.dp))
        Text(
            text = "Usage Access Needed",
            style = MaterialTheme.typography.headlineSmall,
            fontWeight = FontWeight.Bold
        )
        Spacer(modifier = Modifier.height(12.dp))
        Text(
            text = "To show past Wi-Fi and mobile-data usage and which apps use the most data, please grant Usage Access permission.\n\nThis is required by Android for any app that reads network statistics.",
            style = MaterialTheme.typography.bodyLarge,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        Spacer(modifier = Modifier.height(32.dp))
        Button(
            onClick = onRequest,
            modifier = Modifier.fillMaxWidth()
        ) {
            Text("Grant Permission")
        }
    }
}

@Composable
fun LiveSpeedCard(
    sample: WifiSpeedSample,
    ssid: String,
    signal: Int
) {
    Card(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(16.dp),
        colors = CardDefaults.cardColors(
            containerColor = MaterialTheme.colorScheme.primaryContainer
        )
    ) {
        Column(modifier = Modifier.padding(20.dp)) {
            Text(
                text = "WI-FI ONLY · LIVE STATUS AND SPEED",
                style = MaterialTheme.typography.labelSmall,
                fontWeight = FontWeight.Bold,
                color = MaterialTheme.colorScheme.onPrimaryContainer.copy(alpha = 0.8f)
            )
            Spacer(modifier = Modifier.height(8.dp))
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(
                    imageVector = Icons.Default.Wifi,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.onPrimaryContainer
                )
                Spacer(modifier = Modifier.width(8.dp))
                Column {
                    Text(
                        text = ssid,
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.SemiBold,
                        color = MaterialTheme.colorScheme.onPrimaryContainer
                    )
                    Text(
                        text = "Signal: ${"●".repeat(signal)}${"○".repeat(4 - signal)}",
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onPrimaryContainer.copy(alpha = 0.8f)
                    )
                }
            }
            Spacer(modifier = Modifier.height(16.dp))
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceEvenly
            ) {
                val unavailableLabel = if (
                    sample.note?.contains("Sampling", ignoreCase = true) == true
                ) "Sampling…" else "—"
                SpeedItem(label = "Download", speed = sample.downloadBytesPerSecond, isAvailable = sample.isAvailable, unavailableLabel = unavailableLabel, icon = Icons.Default.Download)
                SpeedItem(label = "Upload", speed = sample.uploadBytesPerSecond, isAvailable = sample.isAvailable, unavailableLabel = unavailableLabel, icon = Icons.Default.Upload)
            }
            if (!sample.isAvailable && sample.note != null) {
                Spacer(modifier = Modifier.height(8.dp))
                Text(
                    text = sample.note,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onPrimaryContainer.copy(alpha = 0.8f)
                )
            }
        }
    }
}

@Composable
fun SpeedItem(
    label: String,
    speed: Long,
    isAvailable: Boolean,
    unavailableLabel: String = "—",
    icon: androidx.compose.ui.graphics.vector.ImageVector
) {
    Column(horizontalAlignment = Alignment.CenterHorizontally) {
        Icon(imageVector = icon, contentDescription = null, tint = MaterialTheme.colorScheme.onPrimaryContainer)
        Spacer(modifier = Modifier.height(4.dp))
        Text(
            text = if (isAvailable) formatSpeed(speed) else unavailableLabel,
            style = MaterialTheme.typography.headlineSmall,
            fontWeight = FontWeight.Bold,
            color = MaterialTheme.colorScheme.onPrimaryContainer
        )
        Text(
            text = label,
            style = MaterialTheme.typography.labelMedium,
            color = MaterialTheme.colorScheme.onPrimaryContainer.copy(alpha = 0.8f)
        )
    }
}

@Composable
fun NetworkSelector(
    selected: UsageNetwork,
    onSelect: (UsageNetwork) -> Unit
) {
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Text(
            text = "Usage source",
            style = MaterialTheme.typography.labelLarge,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            UsageNetwork.entries.forEach { network ->
                FilterChip(
                    selected = selected == network,
                    onClick = { onSelect(network) },
                    label = { Text(network.label) },
                    modifier = Modifier.weight(1f)
                )
            }
        }
    }
}

@Composable
fun PeriodSelector(
    selected: UsagePeriod,
    onSelect: (UsagePeriod) -> Unit
) {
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
                selected = selected == period,
                onClick = { onSelect(period) },
                label = { Text(label) },
                modifier = Modifier.weight(1f)
            )
        }
    }
}

@Composable
fun TotalUsageCard(
    network: UsageNetwork,
    period: UsagePeriod,
    report: NetworkUsageReport?,
    isLoading: Boolean,
    weekStartMillis: Long = startOfWeekMillis(),
    monthStartMillis: Long = startOfMonthMillis()
) {
    Card(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(16.dp)
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(20.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Text(
                text = when (period) {
                    UsagePeriod.TODAY -> "Today's ${network.label} usage"
                    UsagePeriod.WEEK -> "${network.label} usage · ${formatWeekRange(weekStartMillis)}"
                    UsagePeriod.MONTH -> "${formatMonth(monthStartMillis)} ${network.label} usage"
                },
                style = MaterialTheme.typography.titleMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            Spacer(modifier = Modifier.height(8.dp))
            if (isLoading) {
                CircularProgressIndicator(modifier = Modifier.size(32.dp))
            } else if (report == null || !report.isAvailable) {
                Text(
                    text = "Unavailable",
                    style = MaterialTheme.typography.titleLarge,
                    fontWeight = FontWeight.SemiBold,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                report?.note?.let { note ->
                    Spacer(modifier = Modifier.height(8.dp))
                    Text(
                        text = note,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            } else {
                Text(
                    text = formatBytes(report.totalBytes),
                    style = MaterialTheme.typography.displaySmall,
                    fontWeight = FontWeight.Bold,
                    color = MaterialTheme.colorScheme.primary
                )
            }
        }
    }
}

@Composable
fun AppUsageRow(
    appName: String,
    bytes: Long,
    iconPackageNames: List<String> = emptyList(),
    onClick: (() -> Unit)? = null,
    valueLabel: String? = null
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(enabled = onClick != null) { onClick?.invoke() }
            .background(
                MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.4f),
                RoundedCornerShape(12.dp)
            )
            .padding(horizontal = 16.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        AppUsageIcon(packageNames = iconPackageNames, appName = appName)
        Spacer(modifier = Modifier.width(12.dp))
        Text(
            text = appName,
            modifier = Modifier.weight(1f),
            style = MaterialTheme.typography.bodyLarge
        )
        Text(
            text = valueLabel ?: formatBytes(bytes),
            style = MaterialTheme.typography.bodyLarge,
            fontWeight = FontWeight.SemiBold,
            color = MaterialTheme.colorScheme.primary
        )
    }
}

fun formatBytes(bytes: Long): String {
    return when {
        bytes < 1024 -> "$bytes B"
        bytes < 1024 * 1024 -> "%.1f KB".format(bytes / 1024.0)
        bytes < 1024 * 1024 * 1024 -> "%.2f MB".format(bytes / (1024.0 * 1024))
        else -> "%.2f GB".format(bytes / (1024.0 * 1024 * 1024))
    }
}

fun formatSpeed(bytesPerSecond: Long): String {
    return when {
        bytesPerSecond < 1024 -> "$bytesPerSecond B/s"
        bytesPerSecond < 1024 * 1024 -> "%.1f KB/s".format(bytesPerSecond / 1024.0)
        else -> "%.1f MB/s".format(bytesPerSecond / (1024.0 * 1024))
    }
}


@Composable
private fun AppUsageIcon(packageNames: List<String>, appName: String) {
    val context = LocalContext.current
    val packageKey = packageNames.joinToString(separator = "|")
    var iconBitmap by remember(packageKey) { mutableStateOf<ImageBitmap?>(null) }

    LaunchedEffect(packageKey) {
        iconBitmap = withContext(Dispatchers.IO) {
            packageNames.firstNotNullOfOrNull { packageName ->
                try {
                    context.packageManager.getApplicationIcon(packageName)
                        .toBitmap(width = 96, height = 96)
                        .asImageBitmap()
                } catch (_: Exception) {
                    null
                }
            }
        }
    }

    val loadedIcon = iconBitmap
    if (loadedIcon != null) {
        Image(
            bitmap = loadedIcon,
            contentDescription = "$appName icon",
            contentScale = ContentScale.Fit,
            modifier = Modifier.size(40.dp).clip(RoundedCornerShape(8.dp))
        )
    } else {
        Icon(
            imageVector = Icons.Default.Android,
            contentDescription = "$appName icon unavailable; showing generic Android icon",
            modifier = Modifier.size(40.dp),
            tint = MaterialTheme.colorScheme.primary
        )
    }
}
