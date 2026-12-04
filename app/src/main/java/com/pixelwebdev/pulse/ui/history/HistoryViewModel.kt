package com.pixelwebdev.pulse.ui.history

import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.pixelwebdev.pulse.AppGraph
import com.pixelwebdev.pulse.data.db.SampleEntity
import com.pixelwebdev.pulse.data.db.SessionEntity
import com.pixelwebdev.pulse.data.monitor.ChartPoint
import com.pixelwebdev.pulse.domain.HeartRateZone
import com.pixelwebdev.pulse.domain.ZoneTimes
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

data class HistoryItem(
    val id: Long,
    val title: String,
    val startedAt: Long,
    val elapsedMs: Long,
    val avgBpm: Int,
    val maxBpm: Int,
    val minBpm: Int,
    val zones: ZoneTimes,
    val deviceName: String?,
    val source: String,
)

data class SessionDetail(
    val item: HistoryItem,
    val age: Int,
    val maxHr: Int,
    val chart: List<ChartPoint>,
    val rrCount: Int,
    val avgRrMs: Double?,
)

class HistoryViewModel(private val graph: AppGraph) : ViewModel() {
    val sessions: StateFlow<List<HistoryItem>> = graph.database.sessions().observeFinished()
        .map { rows -> rows.map { it.toItem() } }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    fun detail(id: Long): StateFlow<SessionDetail?> {
        val samples = graph.database.sessions().observeSamples(id)
        val session = graph.database.sessions().observe(id)
        return kotlinx.coroutines.flow.combine(session, samples) { row, points ->
            row?.toDetail(points)
        }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)
    }

    fun delete(id: Long) {
        viewModelScope.launch { graph.database.sessions().delete(id) }
    }

    fun export(id: Long, onReady: (Uri) -> Unit) {
        viewModelScope.launch {
            val uri = graph.exporter.export(id) ?: return@launch
            onReady(uri)
        }
    }

    companion object {
        fun factory(graph: AppGraph): ViewModelProvider.Factory =
            object : ViewModelProvider.Factory {
                @Suppress("UNCHECKED_CAST")
                override fun <T : ViewModel> create(modelClass: Class<T>): T = HistoryViewModel(graph) as T
            }
    }
}

private fun SessionEntity.toItem() = HistoryItem(
    id = id,
    title = title,
    startedAt = startedAt,
    elapsedMs = elapsedMs,
    avgBpm = avgBpm,
    maxBpm = maxBpm,
    minBpm = minBpm,
    zones = ZoneTimes(restMs, fatBurnMs, cardioMs, peakMs),
    deviceName = deviceName,
    source = source,
)

private fun SessionEntity.toDetail(samples: List<SampleEntity>): SessionDetail {
    val rr = samples.flatMap { sample ->
        if (sample.rr.isBlank()) emptyList() else sample.rr.split(',').mapNotNull { it.toDoubleOrNull() }
    }
    return SessionDetail(
        item = toItem(),
        age = age,
        maxHr = maxHr,
        chart = samples.map { ChartPoint(it.timestamp, it.bpm) },
        rrCount = rr.size,
        avgRrMs = if (rr.isEmpty()) null else rr.average(),
    )
}

fun shareCsv(context: Context, uri: Uri, title: String = "Export workout") {
    val send = Intent(Intent.ACTION_SEND)
        .setType("text/csv")
        .putExtra(Intent.EXTRA_STREAM, uri)
        .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
    context.startActivity(Intent.createChooser(send, title))
}
