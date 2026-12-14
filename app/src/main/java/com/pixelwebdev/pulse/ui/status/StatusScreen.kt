package com.pixelwebdev.pulse.ui.status

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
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
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.compose.LifecycleStartEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.compose.viewModel
import com.pixelwebdev.pulse.AppGraph
import com.pixelwebdev.pulse.data.monitor.ConnectionStatus
import com.pixelwebdev.pulse.domain.DriveUpload
import com.pixelwebdev.pulse.domain.StrapStatus
import com.pixelwebdev.pulse.ui.theme.InterFont
import com.pixelwebdev.pulse.ui.theme.OrbitronFont
import com.pixelwebdev.pulse.ui.theme.PulsePalette
import com.pixelwebdev.pulse.ui.theme.RajdhaniFont
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import java.text.NumberFormat
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale

data class StatusUi(
    val deviceName: String = "No strap",
    val connection: ConnectionStatus = ConnectionStatus.Idle,
    val rssi: Int? = null,
    val bpm: Int? = null,
    val readingAtMs: Long? = null,
    val batteryPercent: Int? = null,
    val sampleCount: Int = 0,
    val driveEnabled: Boolean = true,
    val driveConfigured: Boolean = false,
    val driveLastSyncMs: Long = 0L,
    val driveLastStatus: String = "",
    val nasEnabled: Boolean = false,
    val nasHost: String = "",
)

class StatusViewModel(private val graph: AppGraph) : ViewModel() {
    private val _ui = MutableStateFlow(StatusUi())
    val ui: StateFlow<StatusUi> = _ui.asStateFlow()
    @Volatile
    private var sampleCount = 0

    init {
        viewModelScope.launch {
            combine(graph.monitor.state, graph.settings.settings) { monitor, settings ->
                monitor to settings
            }.collect { (monitor, settings) ->
                publish(monitor, settings)
            }
        }
    }

    private var pollJob: Job? = null

    /** The sample count is read from the database only while the Status screen is on screen. */
    fun setVisible(visible: Boolean) {
        if (!visible) {
            pollJob?.cancel()
            pollJob = null
            return
        }
        if (pollJob?.isActive == true) return
        pollJob = viewModelScope.launch {
            while (isActive) {
                val day = LocalDate.now().toString()
                val stored = graph.database.daily().totals(day).sampleCount
                val pending = graph.dailyLogger.bufferedToday(day)
                sampleCount = stored + pending
                val settings = graph.settings.current()
                publish(graph.monitor.state.value, settings)
                delay(POLL_MS)
            }
        }
    }

    private fun publish(
        monitor: com.pixelwebdev.pulse.data.monitor.MonitorState,
        settings: com.pixelwebdev.pulse.data.settings.UserSettings,
    ) {
        val hasToken = graph.driveTokens.hasToken()
        _ui.value = StatusUi(
            deviceName = monitor.deviceName ?: monitor.savedName ?: "No strap",
            connection = monitor.connection,
            rssi = monitor.rssi,
            bpm = monitor.reading?.bpm,
            readingAtMs = monitor.reading?.timestampMs,
            batteryPercent = monitor.batteryPercent,
            sampleCount = sampleCount,
            driveEnabled = settings.driveEnabled,
            driveConfigured = settings.driveUrl.isNotBlank() && hasToken,
            driveLastSyncMs = settings.driveLastSyncMs,
            driveLastStatus = settings.driveLastStatus,
            nasEnabled = settings.nasEnabled,
            nasHost = settings.nasHost,
        )
    }

    fun setNasEnabled(enabled: Boolean) {
        viewModelScope.launch {
            graph.settings.setNasEnabled(enabled)
            graph.nasScheduler.ensureScheduled()
        }
    }

    fun retryUpload() {
        graph.driveScheduler.enqueueNow(force = true)
    }

    companion object {
        private const val POLL_MS = 10_000L

        fun factory(graph: AppGraph): ViewModelProvider.Factory =
            object : ViewModelProvider.Factory {
                @Suppress("UNCHECKED_CAST")
                override fun <T : ViewModel> create(modelClass: Class<T>): T = StatusViewModel(graph) as T
            }
    }
}

@Composable
fun StatusRoute(graph: AppGraph, onBack: () -> Unit) {
    val viewModel: StatusViewModel = viewModel(factory = StatusViewModel.factory(graph))
    val state by viewModel.ui.collectAsStateWithLifecycle()
    LifecycleStartEffect(viewModel) {
        viewModel.setVisible(true)
        onStopOrDispose { viewModel.setVisible(false) }
    }
    StatusScreen(
        state = state,
        onBack = onBack,
        onNas = viewModel::setNasEnabled,
        onRetry = viewModel::retryUpload,
    )
}

@Composable
fun StatusScreen(
    state: StatusUi,
    onBack: () -> Unit,
    onNas: (Boolean) -> Unit,
    onRetry: () -> Unit,
) {
    var now by remember { mutableLongStateOf(System.currentTimeMillis()) }
    LaunchedEffect(Unit) {
        while (true) {
            now = System.currentTimeMillis()
            delay(1_000)
        }
    }
    Column(
        Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(bottom = 24.dp),
    ) {
        Row(
            Modifier
                .fillMaxWidth()
                .height(64.dp)
                .padding(end = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            IconButton(onClick = onBack, modifier = Modifier.size(48.dp)) {
                Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back", tint = PulsePalette.text)
            }
            Text(
                "Strap & sync status",
                color = PulsePalette.text,
                fontFamily = RajdhaniFont,
                fontWeight = FontWeight.SemiBold,
                fontSize = 24.sp,
            )
        }
        Column(
            Modifier.padding(horizontal = 16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            StrapCard(state, now)
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                BatteryCard(state.batteryPercent, Modifier.weight(1f))
                TodayCard(state.sampleCount, Modifier.weight(1f))
            }
            SyncCard(state, onRetry)
            NasCard(state, onNas)
        }
    }
}

@Composable
private fun StrapCard(state: StatusUi, now: Long) {
    val connected = state.connection == ConnectionStatus.Connected
    val linking = state.connection == ConnectionStatus.Connecting || state.connection == ConnectionStatus.Reconnecting
    val chipColor = when {
        connected -> PulsePalette.zoneFatBurn
        linking -> PulsePalette.zoneCardio
        else -> PulsePalette.textMuted
    }
    val chipLabel = when (state.connection) {
        ConnectionStatus.Connected -> "Connected"
        ConnectionStatus.Connecting -> "Connecting"
        ConnectionStatus.Reconnecting -> "Reconnecting"
        ConnectionStatus.Scanning -> "Scanning"
        ConnectionStatus.Unavailable -> "No Bluetooth"
        ConnectionStatus.Idle -> "Not connected"
    }
    Card {
        Label("Strap connection")
        Row(Modifier.padding(top = 10.dp), verticalAlignment = Alignment.CenterVertically) {
            StrapGlyph()
            Spacer(Modifier.width(12.dp))
            Text(
                state.deviceName,
                color = PulsePalette.text,
                fontFamily = RajdhaniFont,
                fontWeight = FontWeight.SemiBold,
                fontSize = 21.sp,
                modifier = Modifier.weight(1f, fill = false),
            )
            Spacer(Modifier.width(8.dp))
            StatusChip(chipLabel, chipColor)
            Spacer(Modifier.width(8.dp))
            SignalBars(StrapStatus.signalBars(state.rssi))
            Text(
                StrapStatus.signalLabel(state.rssi),
                color = PulsePalette.textSecondary,
                fontFamily = InterFont,
                fontSize = 12.sp,
                modifier = Modifier.padding(start = 6.dp),
            )
        }
        Row(
            Modifier
                .fillMaxWidth()
                .padding(top = 14.dp),
            verticalAlignment = Alignment.Bottom,
        ) {
            Text(
                state.bpm?.toString() ?: "—",
                color = PulsePalette.text,
                fontFamily = OrbitronFont,
                fontWeight = FontWeight.Bold,
                fontSize = 46.sp,
                letterSpacing = (-1).sp,
            )
            Text(
                "BPM",
                color = PulsePalette.textSecondary,
                fontFamily = OrbitronFont,
                fontWeight = FontWeight.Medium,
                fontSize = 13.sp,
                modifier = Modifier.padding(start = 10.dp, bottom = 6.dp),
            )
            Spacer(Modifier.weight(1f))
            Text(
                StrapStatus.readingAge(now, if (connected || state.readingAtMs != null) state.readingAtMs else null),
                color = PulsePalette.textSecondary,
                fontFamily = InterFont,
                fontSize = 13.sp,
                modifier = Modifier.padding(bottom = 5.dp),
            )
        }
    }
}

@Composable
private fun BatteryCard(percent: Int?, modifier: Modifier) {
    Card(modifier) {
        Label("Strap battery")
        Row(Modifier.padding(top = 12.dp), verticalAlignment = Alignment.CenterVertically) {
            BatteryGlyph(percent)
            Spacer(Modifier.width(10.dp))
            if (percent == null) {
                Text("unknown", color = PulsePalette.textSecondary, fontFamily = InterFont, fontSize = 16.sp)
            } else {
                Text(
                    percent.toString(),
                    color = PulsePalette.text,
                    fontFamily = OrbitronFont,
                    fontWeight = FontWeight.Bold,
                    fontSize = 24.sp,
                )
                Text("%", color = PulsePalette.textSecondary, fontFamily = OrbitronFont, fontSize = 14.sp)
            }
        }
        Text(
            StrapStatus.batteryWord(percent),
            color = PulsePalette.textSecondary,
            fontFamily = InterFont,
            fontSize = 12.5.sp,
            modifier = Modifier.padding(top = 8.dp),
        )
    }
}

@Composable
private fun TodayCard(samples: Int, modifier: Modifier) {
    val count = NumberFormat.getIntegerInstance(Locale.US).format(samples)
    Card(modifier) {
        Label("Today")
        Text(
            count,
            color = PulsePalette.text,
            fontFamily = OrbitronFont,
            fontWeight = FontWeight.Bold,
            fontSize = 24.sp,
            modifier = Modifier.padding(top = 12.dp),
        )
        Text("readings logged", color = PulsePalette.textSecondary, fontFamily = InterFont, fontSize = 13.sp)
        Text(
            StrapStatus.sessionLabel(samples),
            color = PulsePalette.textSecondary,
            fontFamily = InterFont,
            fontSize = 12.5.sp,
            modifier = Modifier.padding(top = 4.dp),
        )
    }
}

@Composable
private fun SyncCard(state: StatusUi, onRetry: () -> Unit) {
    val success = state.driveLastStatus.startsWith("Uploaded") || state.driveLastStatus == "Connected"
    val pill = when {
        !state.driveEnabled -> "OFF"
        state.driveConfigured -> "ACTIVE"
        else -> "SET UP"
    }
    Card {
        Label("Sync")
        Row(
            Modifier
                .padding(top = 12.dp)
                .fillMaxWidth()
                .clip(RoundedCornerShape(12.dp))
                .background(PulsePalette.panel2)
                .padding(horizontal = 12.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            DriveGlyph()
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f)) {
                Text("Google Drive", color = PulsePalette.text, fontFamily = InterFont, fontWeight = FontWeight.Medium, fontSize = 15.sp)
                Text("Folder: PULSE", color = PulsePalette.textSecondary, fontFamily = InterFont, fontSize = 13.sp)
            }
            Text(
                pill,
                color = PulsePalette.cyan,
                fontFamily = RajdhaniFont,
                fontWeight = FontWeight.SemiBold,
                fontSize = 11.sp,
                letterSpacing = 1.2.sp,
                modifier = Modifier
                    .border(1.dp, PulsePalette.cyan.copy(alpha = 0.4f), RoundedCornerShape(99.dp))
                    .padding(horizontal = 8.dp, vertical = 1.dp),
            )
        }
        Column(Modifier.padding(top = 8.dp)) {
            KvRow("Last upload") {
                if (state.driveLastSyncMs > 0L && success) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        CheckDot()
                        Spacer(Modifier.width(6.dp))
                        Text(formatUpload(state.driveLastSyncMs), color = PulsePalette.zoneFatBurn, fontFamily = InterFont, fontWeight = FontWeight.Medium, fontSize = 14.sp)
                    }
                } else {
                    Text(
                        state.driveLastStatus.ifBlank { "Never" },
                        color = if (state.driveLastStatus.isBlank()) PulsePalette.text else PulsePalette.zoneCardio,
                        fontFamily = InterFont,
                        fontSize = 14.sp,
                    )
                }
            }
            KvRow("Next upload") {
                Text(
                    DriveUpload.nextNote(state.driveEnabled, state.driveConfigured, state.driveLastStatus),
                    color = PulsePalette.text,
                    fontFamily = InterFont,
                    fontSize = 14.sp,
                )
            }
        }
        Row(Modifier.fillMaxWidth().padding(top = 10.dp), horizontalArrangement = Arrangement.End) {
            androidx.compose.material3.Button(
                onClick = onRetry,
                enabled = state.driveEnabled && state.driveConfigured,
                shape = RoundedCornerShape(20.dp),
                colors = androidx.compose.material3.ButtonDefaults.buttonColors(
                    containerColor = PulsePalette.panel2,
                    contentColor = PulsePalette.cyan,
                    disabledContainerColor = PulsePalette.panel2,
                    disabledContentColor = PulsePalette.textMuted,
                ),
                border = androidx.compose.foundation.BorderStroke(1.dp, PulsePalette.cyan.copy(alpha = 0.35f)),
                modifier = Modifier.height(40.dp),
            ) {
                Text("Retry upload", fontFamily = RajdhaniFont, fontWeight = FontWeight.Bold, fontSize = 16.sp, letterSpacing = 0.4.sp)
            }
        }
    }
}

@Composable
private fun NasCard(state: StatusUi, onNas: (Boolean) -> Unit) {
    val detail = state.nasHost.ifBlank { "Optional second copy" }
    Row(
        Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(16.dp))
            .background(PulsePalette.panel)
            .border(1.dp, PulsePalette.grid, RoundedCornerShape(16.dp))
            .padding(horizontal = 16.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        NasGlyph()
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f)) {
            Text("Copy to NAS", color = PulsePalette.text, fontFamily = InterFont, fontWeight = FontWeight.Medium, fontSize = 15.sp)
            Text(detail, color = PulsePalette.textSecondary, fontFamily = InterFont, fontSize = 12.5.sp)
        }
        Text(
            if (state.nasEnabled) "On" else "Off",
            color = PulsePalette.textSecondary,
            fontFamily = InterFont,
            fontSize = 13.sp,
            modifier = Modifier.padding(end = 8.dp),
        )
        Switch(
            checked = state.nasEnabled,
            onCheckedChange = onNas,
            colors = SwitchDefaults.colors(
                checkedTrackColor = PulsePalette.neonCyan,
                checkedThumbColor = Color(0xFF042026),
                uncheckedTrackColor = Color(0xFF2A3348),
                uncheckedThumbColor = PulsePalette.textSecondary,
                uncheckedBorderColor = Color(0xFF3A4664),
            ),
        )
    }
}

@Composable
private fun Card(modifier: Modifier = Modifier, content: @Composable () -> Unit) {
    Column(
        modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(16.dp))
            .background(PulsePalette.panel)
            .border(1.dp, PulsePalette.grid, RoundedCornerShape(16.dp))
            .padding(horizontal = 16.dp, vertical = 14.dp),
    ) { content() }
}

@Composable
private fun Label(text: String) {
    Text(
        text.uppercase(),
        color = PulsePalette.cyan,
        fontFamily = RajdhaniFont,
        fontWeight = FontWeight.SemiBold,
        fontSize = 12.sp,
        letterSpacing = 2.sp,
    )
}

@Composable
private fun StatusChip(text: String, color: Color) {
    Row(
        Modifier
            .border(1.dp, color.copy(alpha = 0.55f), RoundedCornerShape(99.dp))
            .background(color.copy(alpha = 0.1f), RoundedCornerShape(99.dp))
            .padding(start = 8.dp, end = 10.dp, top = 3.dp, bottom = 3.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(
            Modifier
                .size(8.dp)
                .clip(RoundedCornerShape(99.dp))
                .background(color),
        )
        Text(
            text.uppercase(),
            color = color,
            fontFamily = RajdhaniFont,
            fontWeight = FontWeight.SemiBold,
            fontSize = 13.sp,
            letterSpacing = 1.sp,
            modifier = Modifier.padding(start = 6.dp),
        )
    }
}

@Composable
private fun KvRow(label: String, value: @Composable () -> Unit) {
    Row(
        Modifier
            .fillMaxWidth()
            .padding(vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(label, color = PulsePalette.textSecondary, fontFamily = InterFont, fontSize = 14.sp, modifier = Modifier.weight(1f))
        value()
    }
}

@Composable
private fun SignalBars(lit: Int) {
    Row(verticalAlignment = Alignment.Bottom, modifier = Modifier.height(18.dp)) {
        repeat(4) { index ->
            val height = (5 + index * 4).dp
            Box(
                Modifier
                    .padding(start = if (index == 0) 0.dp else 2.dp)
                    .width(4.dp)
                    .height(height)
                    .clip(RoundedCornerShape(1.dp))
                    .background(if (index < lit) PulsePalette.cyan else PulsePalette.grid),
            )
        }
    }
}

@Composable
private fun StrapGlyph() {
    Canvas(Modifier.size(26.dp)) {
        val stroke = Stroke(width = 1.6.dp.toPx(), cap = StrokeCap.Round)
        drawArc(
            color = PulsePalette.cyan,
            startAngle = 200f,
            sweepAngle = 140f,
            useCenter = false,
            topLeft = Offset(size.width * 0.08f, size.height * 0.05f),
            size = Size(size.width * 0.35f, size.height * 0.9f),
            style = stroke,
        )
        drawArc(
            color = PulsePalette.cyan,
            startAngle = -20f,
            sweepAngle = 140f,
            useCenter = false,
            topLeft = Offset(size.width * 0.57f, size.height * 0.05f),
            size = Size(size.width * 0.35f, size.height * 0.9f),
            style = stroke,
        )
        drawRoundRect(
            color = PulsePalette.cyan,
            topLeft = Offset(size.width * 0.28f, size.height * 0.36f),
            size = Size(size.width * 0.44f, size.height * 0.28f),
            cornerRadius = CornerRadius(6f, 6f),
        )
    }
}

@Composable
private fun BatteryGlyph(percent: Int?) {
    Canvas(Modifier.size(width = 34.dp, height = 18.dp)) {
        val body = Size(size.width * 0.86f, size.height)
        drawRoundRect(
            color = PulsePalette.textSecondary,
            size = body,
            cornerRadius = CornerRadius(8f, 8f),
            style = Stroke(width = 1.5.dp.toPx()),
        )
        drawRoundRect(
            color = PulsePalette.textSecondary,
            topLeft = Offset(size.width * 0.9f, size.height * 0.28f),
            size = Size(size.width * 0.08f, size.height * 0.44f),
            cornerRadius = CornerRadius(3f, 3f),
        )
        val fraction = (percent ?: 0) / 100f
        if (percent != null && fraction > 0f) {
            val fillColor = if (percent >= 20) PulsePalette.zoneFatBurn else PulsePalette.zoneCardio
            drawRoundRect(
                color = fillColor,
                topLeft = Offset(3.2.dp.toPx(), 3.2.dp.toPx()),
                size = Size((body.width - 6.4.dp.toPx()) * fraction, body.height - 6.4.dp.toPx()),
                cornerRadius = CornerRadius(4f, 4f),
            )
        }
    }
}

@Composable
private fun DriveGlyph() {
    Canvas(Modifier.size(width = 22.dp, height = 20.dp)) {
        fun triangle(a: Offset, b: Offset, c: Offset, color: Color) {
            drawPath(Path().apply { moveTo(a.x, a.y); lineTo(b.x, b.y); lineTo(c.x, c.y); close() }, color)
        }
        val w = size.width
        val h = size.height
        triangle(Offset(w * 0.5f, 0f), Offset(w * 0.18f, h * 0.55f), Offset(w * 0.82f, h * 0.55f), Color(0xFF00AC47))
        triangle(Offset(w * 0.18f, h * 0.55f), Offset(0f, h), Offset(w * 0.42f, h), Color(0xFF2684FC))
        triangle(Offset(w * 0.82f, h * 0.55f), Offset(w, h), Offset(w * 0.58f, h), Color(0xFFFFBA00))
        triangle(Offset(w * 0.42f, h), Offset(w * 0.58f, h), Offset(w * 0.5f, h * 0.72f), Color(0xFF0066DA))
    }
}

@Composable
private fun CheckDot() {
    Canvas(Modifier.size(16.dp)) {
        drawCircle(PulsePalette.zoneFatBurn)
        val path = Path().apply {
            moveTo(size.width * 0.28f, size.height * 0.52f)
            lineTo(size.width * 0.44f, size.height * 0.68f)
            lineTo(size.width * 0.74f, size.height * 0.34f)
        }
        drawPath(path, PulsePalette.void, style = Stroke(width = 1.6.dp.toPx(), cap = StrokeCap.Round))
    }
}

@Composable
private fun NasGlyph() {
    Canvas(Modifier.size(24.dp)) {
        val stroke = Stroke(width = 1.6.dp.toPx())
        drawRoundRect(
            color = PulsePalette.textSecondary,
            size = Size(size.width, size.height),
            cornerRadius = CornerRadius(6f, 6f),
            style = stroke,
        )
        drawLine(
            PulsePalette.textSecondary,
            Offset(0f, size.height / 2f),
            Offset(size.width, size.height / 2f),
            strokeWidth = 1.6.dp.toPx(),
        )
        drawCircle(PulsePalette.textSecondary, 1.6.dp.toPx(), Offset(size.width * 0.72f, size.height * 0.28f))
        drawCircle(PulsePalette.textSecondary, 1.6.dp.toPx(), Offset(size.width * 0.72f, size.height * 0.72f))
    }
}

private fun formatUpload(ms: Long): String {
    val zone = ZoneId.systemDefault()
    val stamp = Instant.ofEpochMilli(ms).atZone(zone)
    val today = LocalDate.now(zone)
    val pattern = if (stamp.toLocalDate() == today) "'Today' h:mm a" else "d MMM, h:mm a"
    return DateTimeFormatter.ofPattern(pattern).format(stamp)
}
