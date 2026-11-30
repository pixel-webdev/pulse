package com.pixelwebdev.pulse.ui.history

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
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Share
import androidx.compose.material3.AlertDialog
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
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.pixelwebdev.pulse.AppGraph
import com.pixelwebdev.pulse.domain.HeartRateZone
import com.pixelwebdev.pulse.domain.ZoneMath
import com.pixelwebdev.pulse.domain.formatElapsed
import com.pixelwebdev.pulse.ui.components.HeartRateChart
import com.pixelwebdev.pulse.ui.components.StatCell
import com.pixelwebdev.pulse.ui.components.ZoneBar
import com.pixelwebdev.pulse.ui.theme.OrbitronFont
import com.pixelwebdev.pulse.ui.theme.RajdhaniFont
import com.pixelwebdev.pulse.ui.theme.PulsePalette
import com.pixelwebdev.pulse.ui.theme.color
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.temporal.ChronoUnit
import kotlin.math.roundToInt

@Composable
fun HistoryRoute(graph: AppGraph, onOpen: (Long) -> Unit) {
    val viewModel: HistoryViewModel = viewModel(factory = HistoryViewModel.factory(graph))
    val sessions by viewModel.sessions.collectAsStateWithLifecycle()
    HistoryScreen(sessions = sessions, onOpen = onOpen)
}

@Composable
fun HistoryScreen(sessions: List<HistoryItem>, onOpen: (Long) -> Unit) {
    Column(Modifier.fillMaxSize().padding(horizontal = 20.dp, vertical = 12.dp)) {
        Text("HISTORY", color = PulsePalette.cyan, fontFamily = RajdhaniFont, fontWeight = androidx.compose.ui.text.font.FontWeight.SemiBold, letterSpacing = 3.sp, fontSize = 12.sp)
        Text("Workouts", color = PulsePalette.text, fontFamily = RajdhaniFont, fontWeight = androidx.compose.ui.text.font.FontWeight.SemiBold, fontSize = 28.sp)
        Spacer(Modifier.height(12.dp))
        if (sessions.isEmpty()) {
            Column(
                Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(20.dp))
                    .background(PulsePalette.surface)
                    .padding(20.dp),
            ) {
                Text("No workouts yet", color = PulsePalette.text, fontSize = 18.sp)
                Text(
                    "Start one from the live screen. It keeps recording while the phone is locked, then lands here.",
                    color = PulsePalette.muted,
                    modifier = Modifier.padding(top = 6.dp),
                )
            }
        } else {
            LazyColumn(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                items(sessions, key = { it.id }) { session ->
                    SessionCard(session, onClick = { onOpen(session.id) })
                }
            }
        }
    }
}

@Composable
private fun SessionCard(session: HistoryItem, onClick: () -> Unit) {
    Column(
        Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(18.dp))
            .background(PulsePalette.surface)
            .border(1.dp, PulsePalette.stroke, RoundedCornerShape(18.dp))
            .clickable(onClick = onClick)
            .padding(14.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text(session.title, color = PulsePalette.text, fontSize = 16.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text(
                    "${dayLabel(session.startedAt)} · ${formatElapsed(session.elapsedMs)}",
                    color = PulsePalette.muted,
                    fontSize = 12.sp,
                )
            }
            Text(
                if (session.avgBpm > 0) session.avgBpm.toString() else "--",
                color = PulsePalette.neonCyan,
                fontFamily = OrbitronFont,
                fontSize = 28.sp,
            )
        }
        Text(
            "avg bpm" + (session.maxBpm.takeIf { it > 0 }?.let { "  ·  max $it" } ?: "") +
                (if (session.source == "demo" || session.source == "simulator") "  ·  simulated" else ""),
            color = PulsePalette.muted,
            fontSize = 12.sp,
        )
        Spacer(Modifier.height(10.dp))
        ZoneBar(session.zones)
    }
}

@Composable
fun SessionDetailRoute(graph: AppGraph, sessionId: Long, onBack: () -> Unit) {
    val viewModel: HistoryViewModel = viewModel(factory = HistoryViewModel.factory(graph))
    val detailFlow = remember(sessionId) { viewModel.detail(sessionId) }
    val detail by detailFlow.collectAsStateWithLifecycle()
    val context = LocalContext.current
    var confirmDelete by remember { mutableStateOf(false) }
    SessionDetailScreen(
        detail = detail,
        onBack = onBack,
        onExport = {
            viewModel.export(sessionId) { uri -> shareCsv(context, uri) }
        },
        onDelete = { confirmDelete = true },
    )
    if (confirmDelete) {
        AlertDialog(
            onDismissRequest = { confirmDelete = false },
            title = { Text("Delete this workout?") },
            text = { Text("The samples stay on this phone until you delete them. This cannot be undone.") },
            confirmButton = {
                TextButton(onClick = {
                    confirmDelete = false
                    viewModel.delete(sessionId)
                    onBack()
                }) { Text("Delete") }
            },
            dismissButton = {
                TextButton(onClick = { confirmDelete = false }) { Text("Keep") }
            },
        )
    }
}

@Composable
fun SessionDetailScreen(
    detail: SessionDetail?,
    onBack: () -> Unit,
    onExport: () -> Unit,
    onDelete: () -> Unit,
) {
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
            Text("Workout", color = PulsePalette.text, fontFamily = RajdhaniFont, fontWeight = androidx.compose.ui.text.font.FontWeight.SemiBold, fontSize = 20.sp, modifier = Modifier.weight(1f))
            IconButton(onClick = onExport, enabled = detail != null) {
                Icon(Icons.Filled.Share, contentDescription = "Export CSV", tint = PulsePalette.neonCyan)
            }
            IconButton(onClick = onDelete, enabled = detail != null) {
                Icon(Icons.Filled.Delete, contentDescription = "Delete", tint = PulsePalette.neonPink)
            }
        }
        if (detail == null) {
            Text("That workout is no longer on this phone.", color = PulsePalette.muted, modifier = Modifier.padding(16.dp))
            return
        }
        Text(detail.item.title, color = PulsePalette.text, fontSize = 26.sp, fontFamily = RajdhaniFont, fontWeight = androidx.compose.ui.text.font.FontWeight.SemiBold)
        Text(
            "${dayLabel(detail.item.startedAt)} · ${clockLabel(detail.item.startedAt)}",
            color = PulsePalette.muted,
            fontSize = 13.sp,
        )
        detail.item.deviceName?.let {
            Text(it, color = PulsePalette.muted, fontSize = 13.sp)
        }
        Spacer(Modifier.height(14.dp))
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            StatCell("TIME", formatElapsed(detail.item.elapsedMs))
            StatCell("AVG", detail.item.avgBpm.toString())
            StatCell("MAX", detail.item.maxBpm.toString())
            StatCell("MIN", detail.item.minBpm.toString())
        }
        Spacer(Modifier.height(14.dp))
        Column(
            Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(20.dp))
                .background(PulsePalette.surface)
                .border(1.dp, PulsePalette.stroke, RoundedCornerShape(20.dp))
                .padding(14.dp),
        ) {
            Text("SESSION", color = PulsePalette.textSecondary, fontFamily = RajdhaniFont, fontWeight = androidx.compose.ui.text.font.FontWeight.SemiBold, fontSize = 12.sp, letterSpacing = 2.sp)
            HeartRateChart(
                points = detail.chart,
                windowMs = null,
                modifier = Modifier.fillMaxWidth().height(180.dp),
            )
        }
        Spacer(Modifier.height(14.dp))
        Text("Time in zone", color = PulsePalette.text, fontSize = 16.sp)
        Text("Max ${detail.maxHr} · age ${detail.age}", color = PulsePalette.muted, fontSize = 12.sp)
        Spacer(Modifier.height(8.dp))
        ZoneBar(detail.item.zones)
        Spacer(Modifier.height(8.dp))
        HeartRateZone.entries.forEach { zone ->
            val ms = detail.item.zones.of(zone)
            Row(Modifier.fillMaxWidth().padding(vertical = 3.dp), verticalAlignment = Alignment.CenterVertically) {
                Text(zone.label, color = zone.color(), modifier = Modifier.weight(1f), fontSize = 14.sp)
                Text(ZoneMath.zonePercentLabel(zone), color = PulsePalette.muted, fontSize = 12.sp)
                Text(
                    formatElapsed(ms),
                    color = PulsePalette.text,
                    fontFamily = OrbitronFont,
                    fontSize = 14.sp,
                    modifier = Modifier.padding(start = 12.dp),
                )
            }
        }
        detail.avgRrMs?.let { avg ->
            Spacer(Modifier.height(8.dp))
            Text(
                "RR intervals ${detail.rrCount} · avg ${avg.roundToInt()} ms",
                color = PulsePalette.muted,
                fontSize = 13.sp,
            )
        }
    }
}

private fun dayLabel(epochMs: Long): String {
    val zone = ZoneId.systemDefault()
    val day = Instant.ofEpochMilli(epochMs).atZone(zone).toLocalDate()
    val today = java.time.LocalDate.now(zone)
    return when (day) {
        today -> "Today"
        today.minus(1, ChronoUnit.DAYS) -> "Yesterday"
        else -> day.format(DateTimeFormatter.ofPattern("EEE d MMM"))
    }
}

private fun clockLabel(epochMs: Long): String =
    Instant.ofEpochMilli(epochMs)
        .atZone(ZoneId.systemDefault())
        .format(DateTimeFormatter.ofPattern("h:mm a"))
