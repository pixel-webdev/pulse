package com.pixelwebdev.pulse.ui.log

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Share
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.compose.viewModel
import com.pixelwebdev.pulse.AppGraph
import com.pixelwebdev.pulse.data.db.DayAggregate
import com.pixelwebdev.pulse.data.db.ZoneAggregate
import com.pixelwebdev.pulse.domain.HeartRateZone
import com.pixelwebdev.pulse.domain.ZoneTimes
import com.pixelwebdev.pulse.data.monitor.ChartPoint
import com.pixelwebdev.pulse.domain.DailyLog
import com.pixelwebdev.pulse.domain.DayReading
import com.pixelwebdev.pulse.domain.DayStats
import com.pixelwebdev.pulse.domain.RrCodec
import com.pixelwebdev.pulse.domain.ZoneMath
import com.pixelwebdev.pulse.domain.formatElapsed
import com.pixelwebdev.pulse.ui.components.HeartRateChart
import com.pixelwebdev.pulse.ui.components.StatCell
import com.pixelwebdev.pulse.ui.components.ZoneBar
import com.pixelwebdev.pulse.ui.history.shareCsv
import com.pixelwebdev.pulse.ui.theme.OrbitronFont
import com.pixelwebdev.pulse.ui.theme.PulsePalette
import com.pixelwebdev.pulse.ui.theme.RajdhaniFont
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.buffer
import kotlinx.coroutines.flow.channelFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import java.time.LocalDate
import java.time.format.DateTimeFormatter

data class DayListItem(
    val day: String,
    val stats: DayStats,
)

data class DayDetailUi(
    val sampleCount: Int,
    val stats: DayStats,
    val chart: List<ChartPoint>,
)

class DailyLogViewModel(private val graph: AppGraph) : ViewModel() {
    /**
     * SQL aggregates only. The flow is cold, so it runs while the Log tab is started.
     * The first list paints immediately. Later invalidations wait out a short burst.
     */
    val days: Flow<List<DayListItem>> = combine(
        graph.database.daily().observeSummary(),
        graph.database.daily().observeZoneCounts(),
    ) { days, zones ->
        days.map { aggregate -> DayListItem(aggregate.day, statsFor(aggregate, zones)) }
    }
        .debounceExceptFirst(1_500)
        .flowOn(Dispatchers.Default)

    fun exportDay(day: String, onReady: (android.net.Uri) -> Unit) {
        viewModelScope.launch {
            val uri = graph.exporter.exportDay(day, graph.settings.current().age) ?: return@launch
            onReady(uri)
        }
    }

    fun exportAll(onReady: (android.net.Uri) -> Unit) {
        viewModelScope.launch {
            val uri = graph.exporter.exportAllDays(graph.settings.current().age) ?: return@launch
            onReady(uri)
        }
    }

    /**
     * One day, off the main thread. Resting is computed here, when the day is open.
     * The full row list is not kept for composition. The chart is already downsampled.
     */
    fun detail(day: String): Flow<DayDetailUi> = combine(
        graph.database.daily().observeDay(day),
        graph.settings.settings.map { ZoneMath.maxHeartRate(it.age) }.distinctUntilChanged(),
    ) { rows, maxHr -> rows to maxHr }
        .debounceExceptFirst(1_000)
        .map { (rows, maxHr) ->
            val readings = rows.map { row ->
                DayReading(row.timestamp, row.bpm, RrCodec.decode(row.rr), row.sessionId != null)
            }
            val stats = DailyLog.summarize(readings, maxHr)
            DayDetailUi(stats.sampleCount, stats, downsample(readings))
        }
        .flowOn(Dispatchers.Default)

    private fun statsFor(aggregate: DayAggregate, zones: List<ZoneAggregate>): DayStats {
        var times = ZoneTimes()
        zones.filter { it.day == aggregate.day }.forEach { row ->
            val zone = runCatching { HeartRateZone.valueOf(row.zone) }.getOrNull() ?: return@forEach
            times = times.plus(zone, row.sampleCount * 1_000L)
        }
        return DayStats(
            recordedMs = aggregate.recordedMs,
            minBpm = aggregate.minBpm,
            avgBpm = aggregate.avgBpm,
            maxBpm = aggregate.maxBpm,
            restingBpm = 0,
            zones = times,
            sampleCount = aggregate.sampleCount,
        )
    }

    companion object {
        fun factory(graph: AppGraph): ViewModelProvider.Factory =
            object : ViewModelProvider.Factory {
                @Suppress("UNCHECKED_CAST")
                override fun <T : ViewModel> create(modelClass: Class<T>): T = DailyLogViewModel(graph) as T
            }
    }
}

@Composable
fun DailyLogRoute(graph: AppGraph, onOpen: (String) -> Unit) {
    val viewModel: DailyLogViewModel = viewModel(factory = DailyLogViewModel.factory(graph))
    val days by viewModel.days.collectAsStateWithLifecycle(emptyList())
    val context = LocalContext.current
    DailyLogScreen(
        days = days,
        onOpen = onOpen,
        onExportAll = { viewModel.exportAll { uri -> shareCsv(context, uri) } },
    )
}

@Composable
fun DailyLogScreen(
    days: List<DayListItem>,
    onOpen: (String) -> Unit,
    onExportAll: () -> Unit,
) {
    Column(Modifier.fillMaxSize().padding(horizontal = 20.dp, vertical = 12.dp)) {
        Text("LOG", color = PulsePalette.cyan, fontFamily = RajdhaniFont, fontWeight = FontWeight.SemiBold, letterSpacing = 3.sp, fontSize = 12.sp)
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text("Daily log", color = PulsePalette.text, fontFamily = RajdhaniFont, fontWeight = FontWeight.SemiBold, fontSize = 28.sp, modifier = Modifier.weight(1f))
            if (days.isNotEmpty()) {
                TextButton(onClick = onExportAll) { Text("Export all", color = PulsePalette.cyan) }
            }
        }
        Spacer(Modifier.height(8.dp))
        if (days.isEmpty()) {
            Text(
                "No all-day readings yet. Connect the strap with “Record all day while connected” on, and samples land here.",
                color = PulsePalette.textSecondary,
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(16.dp))
                    .background(PulsePalette.panel)
                    .padding(16.dp),
            )
        } else {
            LazyColumn(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                items(days, key = { it.day }) { item ->
                    DayCard(item, onClick = { onOpen(item.day) })
                }
            }
        }
    }
}

@Composable
private fun DayCard(item: DayListItem, onClick: () -> Unit) {
    val stats = item.stats
    Column(
        Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(18.dp))
            .background(PulsePalette.panel)
            .border(1.dp, PulsePalette.grid, RoundedCornerShape(18.dp))
            .clickable(onClick = onClick)
            .padding(14.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text(prettyDay(item.day), color = PulsePalette.text, fontSize = 16.sp)
                Text(
                    "${formatElapsed(stats.recordedMs)} recorded  ·  ${stats.sampleCount} readings",
                    color = PulsePalette.textMuted,
                    fontSize = 12.sp,
                )
            }
            Text(stats.avgBpm.toString(), color = PulsePalette.cyan, fontFamily = OrbitronFont, fontWeight = FontWeight.Bold, fontSize = 28.sp)
        }
        Text("avg  ·  ${stats.minBpm}–${stats.maxBpm}", color = PulsePalette.textMuted, fontSize = 12.sp)
        Spacer(Modifier.height(8.dp))
        ZoneBar(stats.zones)
    }
}

@Composable
fun DayDetailRoute(graph: AppGraph, day: String, onBack: () -> Unit) {
    val viewModel: DailyLogViewModel = viewModel(factory = DailyLogViewModel.factory(graph))
    val detail by remember(day) { viewModel.detail(day) }.collectAsStateWithLifecycle(
        DayDetailUi(0, DayStats(0L, 0, 0, 0, 0, ZoneTimes(), 0), emptyList()),
    )
    val context = LocalContext.current
    DayDetailScreen(
        day = day,
        detail = detail,
        onBack = onBack,
        onExport = { viewModel.exportDay(day) { uri -> shareCsv(context, uri) } },
    )
}

@Composable
fun DayDetailScreen(
    day: String,
    detail: DayDetailUi,
    onBack: () -> Unit,
    onExport: () -> Unit,
) {
    val stats = detail.stats
    val chart = detail.chart
    Column(
        Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 20.dp, vertical = 8.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            IconButton(onClick = onBack) {
                Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back", tint = PulsePalette.text)
            }
            Text(prettyDay(day), color = PulsePalette.text, fontFamily = RajdhaniFont, fontWeight = FontWeight.SemiBold, fontSize = 22.sp, modifier = Modifier.weight(1f))
            IconButton(onClick = onExport, enabled = detail.sampleCount > 0) {
                Icon(Icons.Filled.Share, contentDescription = "Export CSV", tint = PulsePalette.cyan)
            }
        }
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            StatCell("TIME", formatElapsed(stats.recordedMs))
            StatCell("AVG", stats.avgBpm.toString())
            StatCell("MIN", stats.minBpm.toString())
            StatCell("MAX", stats.maxBpm.toString())
        }
        Text(
            "Resting estimate ${stats.restingBpm} bpm  ·  lowest 60s average",
            color = PulsePalette.textSecondary,
            fontSize = 13.sp,
            modifier = Modifier.padding(top = 8.dp),
        )
        Spacer(Modifier.height(8.dp))
        ZoneBar(stats.zones)
        Spacer(Modifier.height(12.dp))
        Column(
            Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(20.dp))
                .background(PulsePalette.panel)
                .border(1.dp, PulsePalette.grid, RoundedCornerShape(20.dp))
                .padding(14.dp),
        ) {
            Text("DAY", color = PulsePalette.textSecondary, fontFamily = RajdhaniFont, fontWeight = FontWeight.SemiBold, letterSpacing = 2.sp, fontSize = 12.sp)
            Text("Magenta marks are workout samples.", color = PulsePalette.textMuted, fontSize = 12.sp)
            HeartRateChart(
                points = chart,
                windowMs = null,
                modifier = Modifier.fillMaxWidth().height(200.dp),
            )
        }
        Spacer(Modifier.height(16.dp))
    }
}

private fun downsample(readings: List<DayReading>, maxPoints: Int = 600): List<ChartPoint> {
    if (readings.isEmpty()) return emptyList()
    val sorted = readings.sortedBy { it.timestampMs }
    if (sorted.size <= maxPoints) {
        return sorted.map { ChartPoint(it.timestampMs, it.bpm, it.inWorkout) }
    }
    val step = sorted.size / maxPoints
    return sorted.filterIndexed { index, _ -> index % step == 0 }
        .map { ChartPoint(it.timestampMs, it.bpm, it.inWorkout) }
}

private fun prettyDay(day: String): String =
    LocalDate.parse(day).format(DateTimeFormatter.ofPattern("EEE d MMM yyyy"))

/** First value is immediate. Later values wait until the burst of writes goes quiet. */
private fun <T> Flow<T>.debounceExceptFirst(windowMs: Long): Flow<T> = channelFlow {
    var first = true
    var trailing: kotlinx.coroutines.Job? = null
    collect { value ->
        if (first) {
            first = false
            send(value)
        } else {
            trailing?.cancel()
            trailing = launch {
                kotlinx.coroutines.delay(windowMs)
                send(value)
            }
        }
    }
}.buffer(Channel.RENDEZVOUS)
