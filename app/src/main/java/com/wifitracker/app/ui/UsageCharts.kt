package com.wifitracker.app.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Card
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.wifitracker.app.data.AppUsage
import com.wifitracker.app.diagnostics.DebugLog
import com.wifitracker.app.data.DailyNetworkUsage
import com.wifitracker.app.data.MonthlyNetworkUsage
import com.wifitracker.app.data.UsageNetwork
import com.wifitracker.app.data.WifiUsageRepository
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale
import kotlin.math.abs

@Composable
internal fun DailyNetworkUsageChart(
    dailyUsage: List<DailyNetworkUsage>,
    network: UsageNetwork,
    selectedDayStart: Long,
    isLoading: Boolean,
    onSelectDay: (Long) -> Unit,
    weekStartMillis: Long? = null,
    onSelectWeek: ((Long) -> Unit)? = null,
    onSwipe: ((Int) -> Unit)? = null,
    minimumSelectableDayStartMillis: Long? = null,
    appPackageKey: String? = null,
    title: String = "This week"
) {
    val todayStart = startOfTodayMillis()
    val swipeThresholdPx = with(LocalDensity.current) { 56.dp.toPx() }
    val latestOnSwipe by rememberUpdatedState(onSwipe)
    val swipeModifier = if (onSwipe == null) Modifier else Modifier.pointerInput(
        selectedDayStart,
        weekStartMillis,
        swipeThresholdPx
    ) {
        var horizontalDrag = 0f
        detectHorizontalDragGestures(
            onHorizontalDrag = { change, dragAmount ->
                change.consume()
                horizontalDrag += dragAmount
            },
            onDragEnd = {
                if (abs(horizontalDrag) >= swipeThresholdPx) {
                    val direction = if (horizontalDrag < 0f) 1 else -1
                    DebugLog.record(
                        if (direction > 0) "history.swipe.next" else "history.swipe.previous",
                        screen = if (appPackageKey == null) "history" else "app_history"
                    )
                    latestOnSwipe?.invoke(direction)
                }
                horizontalDrag = 0f
            },
            onDragCancel = { horizontalDrag = 0f }
        )
    }
    val chartValues = dailyUsage.map { day ->
        val bytes = if (!day.report.isAvailable || day.dayStartMillis > todayStart) {
            null
        } else if (appPackageKey == null) {
            day.report.totalBytes
        } else {
            day.report.rows.firstOrNull { it.packageName == appPackageKey }?.bytes ?: 0L
        }
        day to bytes
    }
    val maxBytes = chartValues.mapNotNull { it.second }.maxOrNull() ?: 0L

    Card(modifier = Modifier.fillMaxWidth()) {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(title, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
                if (isLoading) {
                    CircularProgressIndicator(modifier = Modifier.size(18.dp), strokeWidth = 2.dp)
                }
            }
            if (weekStartMillis != null && onSelectWeek != null) {
                WeekHistoryNavigation(
                    weekStartMillis = weekStartMillis,
                    onSelectWeek = onSelectWeek
                )
            }
            if (chartValues.isEmpty()) {
                Text(
                    if (isLoading) "Daily ${network.label} history is loading…" else "Daily ${network.label} history is unavailable. Check Usage Access and try again.",
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(vertical = 24.dp)
                )
            } else {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(154.dp)
                        .then(swipeModifier),
                    horizontalArrangement = Arrangement.spacedBy(4.dp),
                    verticalAlignment = Alignment.Bottom
                ) {
                    chartValues.forEach { (day, bytes) ->
                        val fraction = if (bytes != null && maxBytes > 0L && bytes > 0L) {
                            (bytes.toDouble() / maxBytes.toDouble()).toFloat().coerceIn(0.035f, 1f)
                        } else 0f
                        val canSelect = day.dayStartMillis <= todayStart &&
                            (minimumSelectableDayStartMillis == null ||
                                day.dayStartMillis >= minimumSelectableDayStartMillis)
                        Column(
                            modifier = Modifier
                                .weight(1f)
                                .fillMaxHeight()
                                .clickable(enabled = canSelect) {
                                    DebugLog.record("history.day.selected", screen = if (appPackageKey == null) "history" else "app_history")
                                    onSelectDay(day.dayStartMillis)
                                },
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.SpaceBetween
                        ) {
                            Text(
                                text = when {
                                    bytes == null -> "—"
                                    bytes > 0L -> formatBytesCompact(bytes)
                                    else -> "0 B"
                                },
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 1
                            )
                            Box(
                                modifier = Modifier
                                    .weight(1f)
                                    .fillMaxWidth(),
                                contentAlignment = Alignment.BottomCenter
                            ) {
                                if (fraction > 0f) {
                                    Box(
                                        modifier = Modifier
                                            .fillMaxWidth(0.56f)
                                            .fillMaxHeight(fraction)
                                            .clip(RoundedCornerShape(topStart = 6.dp, topEnd = 6.dp))
                                            .background(
                                                if (day.dayStartMillis == selectedDayStart)
                                                    MaterialTheme.colorScheme.primary
                                                else MaterialTheme.colorScheme.secondaryContainer
                                            )
                                    )
                                }
                            }
                            Text(
                                text = SimpleDateFormat("EEE", Locale.getDefault()).format(Date(day.dayStartMillis)),
                                style = MaterialTheme.typography.labelSmall,
                                color = if (day.dayStartMillis == selectedDayStart)
                                    MaterialTheme.colorScheme.primary
                                else MaterialTheme.colorScheme.onSurfaceVariant,
                                fontWeight = if (day.dayStartMillis == selectedDayStart)
                                    FontWeight.Bold else FontWeight.Normal
                            )
                        }
                    }
                }
                val selectedBytes = chartValues.firstOrNull {
                    it.first.dayStartMillis == selectedDayStart
                }?.second
                Text(
                    text = if (selectedBytes == null) {
                        "Selected: ${formatDay(selectedDayStart)} · Unavailable"
                    } else {
                        "Selected: ${formatDay(selectedDayStart)} · ${formatBytes(selectedBytes)}"
                    },
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                if (onSwipe != null) {
                    Text(
                        text = if (weekStartMillis == null)
                            "Swipe left or right to move between days (last 36 days); tap a bar to select a date."
                        else "Swipe left or right to browse weeks (up to 52 weeks); tap a bar to select a day.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
        }
    }
}

@Composable
private fun WeekHistoryNavigation(
    weekStartMillis: Long,
    onSelectWeek: (Long) -> Unit
) {
    val currentWeekStartMillis = startOfWeekMillis()
    val earliestWeek = earliestWeekStartMillis()
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween
    ) {
        TextButton(
            enabled = weekStartMillis > earliestWeek,
            onClick = {
                DebugLog.record("history.week.previous", screen = "history")
                onSelectWeek(shiftWeekStartMillis(weekStartMillis, -1))
            }
        ) {
            Text("‹ Previous")
        }
        Text(
            text = formatWeekRange(weekStartMillis),
            modifier = Modifier.weight(1f),
            textAlign = TextAlign.Center,
            style = MaterialTheme.typography.labelLarge,
            fontWeight = FontWeight.Medium
        )
        TextButton(
            enabled = weekStartMillis < currentWeekStartMillis,
            onClick = {
                DebugLog.record("history.week.next", screen = "history")
                onSelectWeek(shiftWeekStartMillis(weekStartMillis, 1))
            }
        ) {
            Text("Next ›")
        }
    }
}

@Composable
internal fun MonthlyNetworkUsageChart(
    monthlyUsage: List<MonthlyNetworkUsage>,
    network: UsageNetwork,
    selectedMonthStart: Long,
    isLoading: Boolean,
    onSelectMonth: (Long) -> Unit,
    title: String = "Monthly network history"
) {
    val maxBytes = monthlyUsage.filter { it.isAvailable }.maxOfOrNull { it.totalBytes } ?: 0L

    Card(modifier = Modifier.fillMaxWidth()) {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(title, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
                if (isLoading) CircularProgressIndicator(modifier = Modifier.size(18.dp), strokeWidth = 2.dp)
            }
            if (monthlyUsage.isEmpty()) {
                Text(
                    if (isLoading) "Monthly ${network.label} history is loading…" else "Monthly ${network.label} history is unavailable. Check Usage Access and refresh.",
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            } else {
                Row(
                    modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.Bottom
                ) {
                    monthlyUsage.asReversed().forEach { month ->
                        val fraction = if (maxBytes > 0L && month.totalBytes > 0L) {
                            (month.totalBytes.toDouble() / maxBytes.toDouble()).toFloat().coerceIn(0.04f, 1f)
                        } else 0.025f
                        Column(
                            modifier = Modifier.width(58.dp).height(148.dp)
                                .clickable(enabled = month.isAvailable) {
                                    onSelectMonth(month.monthStartMillis)
                                },
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.SpaceBetween
                        ) {
                            Text(
                                text = if (month.isAvailable) formatBytesCompact(month.totalBytes) else "—",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 1
                            )
                            Box(
                                modifier = Modifier.weight(1f).fillMaxWidth(),
                                contentAlignment = Alignment.BottomCenter
                            ) {
                                Box(
                                    modifier = Modifier.fillMaxWidth(0.52f).fillMaxHeight(fraction)
                                        .clip(RoundedCornerShape(topStart = 6.dp, topEnd = 6.dp))
                                        .background(
                                            if (month.monthStartMillis == selectedMonthStart)
                                                MaterialTheme.colorScheme.primary
                                            else MaterialTheme.colorScheme.secondaryContainer
                                        )
                                )
                            }
                            Text(
                                text = SimpleDateFormat("MMM yy", Locale.getDefault()).format(Date(month.monthStartMillis)),
                                style = MaterialTheme.typography.labelSmall,
                                color = if (month.monthStartMillis == selectedMonthStart)
                                    MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
                                fontWeight = if (month.monthStartMillis == selectedMonthStart)
                                    FontWeight.Bold else FontWeight.Normal,
                                maxLines = 1
                            )
                        }
                    }
                }
                val selected = monthlyUsage.firstOrNull { it.monthStartMillis == selectedMonthStart }
                Text(
                    text = if (selected?.isAvailable == true)
                        "Selected: ${formatMonth(selectedMonthStart)} · ${formatBytes(selected.totalBytes)}"
                    else "Android usage history is unavailable for ${formatMonth(selectedMonthStart)}.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Text(
                    "Swipe sideways to browse months; tap a bar to view that month's app usage.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }
    }
}

@Composable
internal fun AppUsageBreakdown(rows: List<AppUsage>, totalBytes: Long) {
    val scheme = MaterialTheme.colorScheme
    val chartColors = listOf(
        scheme.primary,
        scheme.tertiary,
        scheme.secondary,
        scheme.error,
        scheme.primaryContainer,
        scheme.tertiaryContainer,
        scheme.secondaryContainer,
        scheme.inversePrimary
    )
    val positiveRows = rows.filter { it.bytes > 0L }
    val displayedRows = positiveRows.take(5).toMutableList()
    val otherBytes = positiveRows.drop(5).fold(0L) { total, row ->
        if (Long.MAX_VALUE - total < row.bytes) Long.MAX_VALUE else total + row.bytes
    }

    Card(modifier = Modifier.fillMaxWidth()) {
        Column(
            modifier = Modifier.fillMaxWidth().padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Text("Usage by app", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
            if (positiveRows.isEmpty()) {
                Text("No app or system usage is available for this period.", color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            displayedRows.forEachIndexed { index, row ->
                UsageShareBar(row.appName, row.bytes, totalBytes, chartColors[index % chartColors.size])
            }
            if (otherBytes > 0L) UsageShareBar("Other apps / system", otherBytes, totalBytes, scheme.outline)
        }
    }
}

@Composable
private fun UsageShareBar(label: String, bytes: Long, totalBytes: Long, barColor: Color) {
    val fraction = if (totalBytes > 0L) (bytes.toDouble() / totalBytes.toDouble()).toFloat().coerceIn(0f, 1f) else 0f
    val percent = if (totalBytes > 0L) (fraction * 100).toInt() else 0
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            Row(modifier = Modifier.weight(1f), verticalAlignment = Alignment.CenterVertically) {
                Box(
                    modifier = Modifier.size(10.dp).clip(RoundedCornerShape(3.dp)).background(barColor)
                )
                Spacer(modifier = Modifier.width(8.dp))
                Text(label, maxLines = 1, style = MaterialTheme.typography.bodyMedium)
            }
            Text("${formatBytes(bytes)} · $percent%", style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.SemiBold)
        }
        Box(
            modifier = Modifier.fillMaxWidth().height(8.dp).clip(RoundedCornerShape(4.dp))
                .background(MaterialTheme.colorScheme.surfaceVariant)
        ) {
            Box(
                modifier = Modifier.fillMaxWidth(fraction).fillMaxHeight()
                    .clip(RoundedCornerShape(4.dp)).background(barColor)
            )
        }
    }
}

@Composable
internal fun AppUsageHistoryScreen(
    app: AppUsage,
    network: UsageNetwork,
    initialDayStart: Long,
    initialWeekStartMillis: Long,
    initialMonthStart: Long,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val repository = remember(app.packageName, network) { WifiUsageRepository(context) }
    var dailyUsage by remember(app.packageName, network) { mutableStateOf(emptyList<DailyNetworkUsage>()) }
    var monthlyUsage by remember(app.packageName, network) { mutableStateOf(emptyList<MonthlyNetworkUsage>()) }
    var selectedDayStart by remember(app.packageName, network) { mutableStateOf(initialDayStart) }
    var selectedWeekStartMillis by remember(app.packageName, network) { mutableStateOf(initialWeekStartMillis) }
    var selectedMonthStart by remember(app.packageName, network) { mutableStateOf(initialMonthStart) }
    var isLoadingDaily by remember(app.packageName, network) { mutableStateOf(false) }
    var isLoadingMonthly by remember(app.packageName, network) { mutableStateOf(false) }

    LaunchedEffect(app.packageName, network, selectedWeekStartMillis) {
        isLoadingDaily = true
        try {
            val week = withContext(Dispatchers.IO) {
                repository.getUsageForWeek(network, selectedWeekStartMillis)
            }
            dailyUsage = week
            if (week.none { it.dayStartMillis == selectedDayStart }) {
                selectedDayStart = if (selectedWeekStartMillis == startOfWeekMillis()) {
                    startOfTodayMillis()
                } else {
                    selectedWeekStartMillis
                }
            }
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (error: Exception) {
            DebugLog.recordError("app_daily_history.load network=${network.name.lowercase()}", error, screen = "app_history")
            dailyUsage = emptyList()
        } finally {
            isLoadingDaily = false
        }
    }
    LaunchedEffect(app.packageName, network) {
        isLoadingMonthly = true
        try {
            monthlyUsage = withContext(Dispatchers.IO) {
                repository.getAppUsageMonthHistorySincePhoneFlash(network, app.packageName)
            }
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (error: Exception) {
            DebugLog.recordError("app_monthly_history.load network=${network.name.lowercase()}", error, screen = "app_history")
            monthlyUsage = emptyList()
        } finally {
            isLoadingMonthly = false
        }
    }

    val selectedDay = dailyUsage.firstOrNull { it.dayStartMillis == selectedDayStart }
    val selectedRow = selectedDay?.report?.rows?.firstOrNull { it.packageName == app.packageName }
    val selectedBytes = selectedRow?.bytes ?: 0L
    val selectedUsageLabel = when {
        selectedDay?.report?.isAvailable == true -> formatBytes(selectedBytes)
        isLoadingDaily -> "Loading…"
        else -> "Unavailable"
    }

    Column(
        modifier = modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp)
    ) {
        AppUsageRow(
            appName = app.appName,
            bytes = selectedBytes,
            iconPackageNames = app.iconPackageNames,
            valueLabel = selectedUsageLabel
        )
        Text(
            text = "${network.label} data on ${formatDay(selectedDayStart)}",
            style = MaterialTheme.typography.titleMedium,
            fontWeight = FontWeight.SemiBold
        )
        Text(
            text = selectedUsageLabel,
            style = MaterialTheme.typography.displaySmall,
            color = MaterialTheme.colorScheme.primary,
            fontWeight = FontWeight.Bold
        )
        DailyNetworkUsageChart(
            dailyUsage = dailyUsage,
            network = network,
            selectedDayStart = selectedDayStart,
            isLoading = isLoadingDaily,
            onSelectDay = { selectedDayStart = it },
            weekStartMillis = selectedWeekStartMillis,
            onSelectWeek = { weekStart ->
                if (weekStart >= earliestWeekStartMillis() && weekStart <= startOfWeekMillis()) {
                    DebugLog.record("app_history.week.changed", screen = "app_history")
                    selectedWeekStartMillis = weekStart
                    selectedDayStart = if (weekStart == startOfWeekMillis()) {
                        startOfTodayMillis()
                    } else {
                        weekStart
                    }
                }
            },
            onSwipe = { direction ->
                val weekStart = shiftWeekStartMillis(selectedWeekStartMillis, direction)
                if (weekStart >= earliestWeekStartMillis() && weekStart <= startOfWeekMillis()) {
                    DebugLog.record("app_history.week.changed", screen = "app_history")
                    selectedWeekStartMillis = weekStart
                    selectedDayStart = if (weekStart == startOfWeekMillis()) {
                        startOfTodayMillis()
                    } else {
                        weekStart
                    }
                }
            },
            minimumSelectableDayStartMillis = earliestWeekStartMillis(),
            appPackageKey = app.packageName,
            title = "Daily app ${network.label} usage"
        )
        MonthlyNetworkUsageChart(
            monthlyUsage = monthlyUsage,
            network = network,
            selectedMonthStart = selectedMonthStart,
            isLoading = isLoadingMonthly,
            onSelectMonth = {
                DebugLog.record("app_history.month.selected", screen = "app_history")
                selectedMonthStart = it
            },
            title = "Monthly app ${network.label} history"
        )
        Text(
            "Swipe sideways and tap a month to view this app's ${network.label} usage from December 2025 onward. Android only provides history it still retains; shared UIDs remain combined.",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        Text(
            "Values show ${network.label} only. Per-app history may be unavailable if Android has discarded older network buckets.",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        Spacer(modifier = Modifier.height(8.dp))
    }
}

internal fun startOfTodayMillis(): Long = Calendar.getInstance().apply {
    set(Calendar.HOUR_OF_DAY, 0)
    set(Calendar.MINUTE, 0)
    set(Calendar.SECOND, 0)
    set(Calendar.MILLISECOND, 0)
}.timeInMillis

internal fun startOfWeekMillis(timeMillis: Long = System.currentTimeMillis()): Long =
    Calendar.getInstance().apply {
        timeInMillis = timeMillis
        set(Calendar.HOUR_OF_DAY, 0)
        set(Calendar.MINUTE, 0)
        set(Calendar.SECOND, 0)
        set(Calendar.MILLISECOND, 0)
        set(Calendar.DAY_OF_WEEK, firstDayOfWeek)
    }.timeInMillis

internal fun shiftWeekStartMillis(weekStartMillis: Long, weeks: Int): Long =
    Calendar.getInstance().apply {
        timeInMillis = weekStartMillis
        add(Calendar.DAY_OF_MONTH, weeks * 7)
        set(Calendar.HOUR_OF_DAY, 0)
        set(Calendar.MINUTE, 0)
        set(Calendar.SECOND, 0)
        set(Calendar.MILLISECOND, 0)
        set(Calendar.DAY_OF_WEEK, firstDayOfWeek)
    }.timeInMillis

internal fun shiftDayStartMillis(dayStartMillis: Long, days: Int): Long =
    Calendar.getInstance().apply {
        timeInMillis = dayStartMillis
        add(Calendar.DAY_OF_MONTH, days)
        set(Calendar.HOUR_OF_DAY, 0)
        set(Calendar.MINUTE, 0)
        set(Calendar.SECOND, 0)
        set(Calendar.MILLISECOND, 0)
    }.timeInMillis

internal fun earliestWeekStartMillis(): Long =
    shiftWeekStartMillis(startOfWeekMillis(), -51)

internal fun earliestDayStartMillis(): Long =
    shiftDayStartMillis(startOfTodayMillis(), -35)

internal fun startOfMonthMillis(): Long = Calendar.getInstance().apply {
    set(Calendar.DAY_OF_MONTH, 1)
    set(Calendar.HOUR_OF_DAY, 0)
    set(Calendar.MINUTE, 0)
    set(Calendar.SECOND, 0)
    set(Calendar.MILLISECOND, 0)
}.timeInMillis

internal fun formatDay(timeMillis: Long): String =
    SimpleDateFormat("EEE, MMM d", Locale.getDefault()).format(Date(timeMillis))

internal fun formatMonth(timeMillis: Long): String =
    SimpleDateFormat("MMMM yyyy", Locale.getDefault()).format(Date(timeMillis))

internal fun formatWeekRange(weekStartMillis: Long): String {
    val start = Calendar.getInstance().apply { timeInMillis = weekStartMillis }
    val end = (start.clone() as Calendar).apply { add(Calendar.DAY_OF_MONTH, 6) }
    val locale = Locale.getDefault()
    val startDay = SimpleDateFormat("MMM d", locale).format(Date(start.timeInMillis))
    val endDay = SimpleDateFormat("MMM d", locale).format(Date(end.timeInMillis))
    val startYear = SimpleDateFormat("yyyy", locale).format(Date(start.timeInMillis))
    val endYear = SimpleDateFormat("yyyy", locale).format(Date(end.timeInMillis))
    return if (startYear == endYear) "$startDay – $endDay, $endYear"
    else "$startDay, $startYear – $endDay, $endYear"
}

private fun formatBytesCompact(bytes: Long): String = when {
    bytes >= 1024L * 1024L * 1024L -> "%.1fG".format(bytes / (1024.0 * 1024 * 1024))
    bytes >= 1024L * 1024L -> "%.0fM".format(bytes / (1024.0 * 1024))
    bytes >= 1024L -> "%.0fK".format(bytes / 1024.0)
    bytes > 0L -> "${bytes}B"
    else -> "0"
}
