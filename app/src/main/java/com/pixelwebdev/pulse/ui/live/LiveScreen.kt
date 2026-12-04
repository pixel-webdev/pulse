package com.pixelwebdev.pulse.ui.live

import android.Manifest
import android.bluetooth.BluetoothAdapter
import android.content.Intent
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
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
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.pixelwebdev.pulse.AppGraph
import com.pixelwebdev.pulse.data.ble.BlePermissions
import com.pixelwebdev.pulse.data.monitor.ConnectionStatus
import com.pixelwebdev.pulse.data.workout.WorkoutPhase
import com.pixelwebdev.pulse.domain.SensorContact
import com.pixelwebdev.pulse.domain.formatElapsed
import com.pixelwebdev.pulse.ui.components.EcgStrip
import com.pixelwebdev.pulse.ui.components.LiveHeart
import com.pixelwebdev.pulse.ui.components.StatCell
import com.pixelwebdev.pulse.ui.components.ZoneChip
import com.pixelwebdev.pulse.ui.theme.InterFont
import com.pixelwebdev.pulse.ui.theme.OrbitronFont
import com.pixelwebdev.pulse.ui.theme.PulsePalette
import com.pixelwebdev.pulse.ui.theme.RajdhaniFont
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.temporal.ChronoUnit
import kotlin.math.roundToInt

@Composable
fun LiveRoute(graph: AppGraph, onOpenSession: (Long) -> Unit) {
    val viewModel: LiveViewModel = viewModel(factory = LiveViewModel.factory(graph))
    val state by viewModel.ui.collectAsStateWithLifecycle()
    val permissionLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestMultiplePermissions(),
    ) {
        viewModel.onAction(LiveAction.PermissionsUpdated)
    }
    val enableBluetooth = rememberLauncherForActivityResult(
        ActivityResultContracts.StartActivityForResult(),
    ) {
        viewModel.onAction(LiveAction.PermissionsUpdated)
    }
    val notifications = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission(),
    ) { }
    LaunchedEffect(state.allDay) {
        if (state.allDay && Build.VERSION.SDK_INT >= 33) {
            notifications.launch(Manifest.permission.POST_NOTIFICATIONS)
        }
    }
    LiveScreen(
        state = state,
        onOpenSession = onOpenSession,
        onAction = { action ->
            when (action) {
                LiveAction.Scan, LiveAction.Reconnect -> {
                    val needed = BlePermissions.scanAndConnect()
                    if (!BlePermissions.allGranted(graph.appContext, needed)) {
                        permissionLauncher.launch(needed.toTypedArray())
                    } else {
                        viewModel.onAction(action)
                    }
                }
                else -> viewModel.onAction(action)
            }
        },
        onEnableBluetooth = {
            enableBluetooth.launch(Intent(BluetoothAdapter.ACTION_REQUEST_ENABLE))
        },
        onRequestPermissions = {
            permissionLauncher.launch(BlePermissions.scanAndConnect().toTypedArray())
        },
    )
}

@Composable
fun LiveScreen(
    state: LiveUiState,
    onOpenSession: (Long) -> Unit,
    onAction: (LiveAction) -> Unit,
    onEnableBluetooth: () -> Unit,
    onRequestPermissions: () -> Unit,
) {
    val pulse = rememberLivePulse(state)
    val alive = pulse.mode == PulseMode.Live
    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 22.dp, vertical = 6.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        DeviceHeader(state, pulse)
        LiveHeart(
            scale = pulse.scale,
            glowAlpha = pulse.glowAlpha,
            bodyAlpha = pulse.bodyAlpha,
            tint = pulse.tint,
        )
        Text(
            text = pulse.bpmText,
            color = if (pulse.bpmMuted) PulsePalette.textMuted else pulse.tint,
            fontFamily = OrbitronFont,
            fontWeight = FontWeight.Bold,
            fontSize = 76.sp,
            letterSpacing = (-2).sp,
        )
        Text(
            "BPM",
            color = PulsePalette.textSecondary,
            fontFamily = OrbitronFont,
            fontWeight = FontWeight.Medium,
            letterSpacing = 3.sp,
            fontSize = 13.sp,
        )
        if (pulse.zone != null) {
            Spacer(Modifier.height(8.dp))
            ZoneChip(pulse.zone, pulse.percent, pulse.tint)
        }
        if (state.rrMs.isNotEmpty()) {
            val shown = state.rrMs.take(2).joinToString(" · ") { "${it.roundToInt()} ms" }
            Text(
                "RR $shown",
                color = PulsePalette.textMuted,
                fontFamily = InterFont,
                fontSize = 12.sp,
                modifier = Modifier.padding(top = 6.dp),
            )
        }
        Spacer(Modifier.height(8.dp))
        EcgStrip(
            beats = pulse.beats,
            nowSec = pulse.nowSec,
            color = pulse.tint,
            animate = pulse.showSweep,
            modifier = Modifier.fillMaxWidth(),
        )
        Spacer(Modifier.height(8.dp))
        StatsRow(state)
        Spacer(Modifier.height(14.dp))
        if (alive) {
            WorkoutControls(state, onAction)
        } else {
            ConnectionPanel(state, onAction, onEnableBluetooth, onRequestPermissions)
        }
        if (state.connected && !state.simulator && state.workout == null) {
            TextButton(onClick = { onAction(LiveAction.Disconnect) }) {
                Text("Forget strap", fontFamily = InterFont)
            }
        }
        state.statusMessage?.let { message ->
            Text(
                message,
                color = PulsePalette.zoneCardio,
                fontFamily = InterFont,
                fontSize = 13.sp,
                textAlign = TextAlign.Center,
                modifier = Modifier.padding(top = 8.dp),
            )
        }
        if (state.contact == SensorContact.NotDetected && state.connected && !state.simulator) {
            Text(
                "Strap contact lost. Wet the electrodes and snug the band.",
                color = PulsePalette.zoneCardio,
                fontFamily = InterFont,
                fontSize = 13.sp,
                textAlign = TextAlign.Center,
                modifier = Modifier.padding(top = 6.dp),
            )
        }
        Spacer(Modifier.height(18.dp))
        RecentSessions(state.recent, onOpenSession)
        Spacer(Modifier.height(12.dp))
    }
}

@Composable
private fun DeviceHeader(state: LiveUiState, pulse: PulseVisual) {
    val name = when {
        state.simulator -> "SIMULATOR"
        !state.deviceName.isNullOrBlank() -> state.deviceName.uppercase()
        !state.savedName.isNullOrBlank() -> state.savedName.uppercase()
        else -> "NO STRAP"
    }
    val pillColor = if (pulse.pillLive) PulsePalette.cyan else PulsePalette.textMuted
    Row(
        Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f)) {
            Text(
                name,
                color = if (state.connected || state.simulator) PulsePalette.cyan else PulsePalette.textSecondary,
                fontFamily = RajdhaniFont,
                fontWeight = FontWeight.SemiBold,
                fontSize = 16.sp,
                letterSpacing = 1.4.sp,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            if (state.batteryPercent != null) {
                Text(
                    "BATT ${state.batteryPercent}%",
                    color = PulsePalette.textMuted,
                    fontFamily = RajdhaniFont,
                    fontWeight = FontWeight.Medium,
                    fontSize = 11.sp,
                    letterSpacing = 1.sp,
                )
            }
        }
        Text(
            pulse.pill,
            color = pillColor,
            fontFamily = RajdhaniFont,
            fontWeight = FontWeight.SemiBold,
            fontSize = 11.sp,
            letterSpacing = 1.2.sp,
            modifier = Modifier
                .clip(RoundedCornerShape(99.dp))
                .border(1.dp, pillColor.copy(alpha = 0.85f), RoundedCornerShape(99.dp))
                .background(pillColor.copy(alpha = 0.12f))
                .padding(horizontal = 10.dp, vertical = 4.dp),
        )
    }
}

@Composable
private fun StatsRow(state: LiveUiState) {
    val workout = state.workout
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceEvenly) {
        StatCell("TIME", workout?.let { formatElapsed(it.elapsedMs) } ?: "00:00")
        StatCell("AVG", workout?.takeIf { it.avgBpm > 0 }?.avgBpm?.toString() ?: "--")
        StatCell("MAX", workout?.takeIf { it.maxBpm > 0 }?.maxBpm?.toString() ?: "--")
    }
}

@Composable
private fun RecentSessions(recent: List<RecentWorkout>, onOpen: (Long) -> Unit) {
    Column(Modifier.fillMaxWidth()) {
        Text(
            "RECENT",
            color = PulsePalette.textSecondary,
            fontFamily = RajdhaniFont,
            fontWeight = FontWeight.SemiBold,
            letterSpacing = 1.8.sp,
            fontSize = 13.sp,
        )
        Spacer(Modifier.height(8.dp))
        if (recent.isEmpty()) {
            Text(
                "No workouts yet. Start one and it will land here.",
                color = PulsePalette.textMuted,
                fontFamily = InterFont,
                fontSize = 14.sp,
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(16.dp))
                    .background(PulsePalette.panel)
                    .padding(16.dp),
            )
        } else {
            recent.forEach { session ->
                Row(
                    Modifier
                        .fillMaxWidth()
                        .padding(bottom = 8.dp)
                        .clip(RoundedCornerShape(16.dp))
                        .background(PulsePalette.panel)
                        .clickable { onOpen(session.id) }
                        .padding(horizontal = 16.dp, vertical = 14.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Column(Modifier.weight(1f)) {
                        Text(
                            session.title,
                            color = PulsePalette.text,
                            fontFamily = InterFont,
                            fontWeight = FontWeight.Medium,
                            fontSize = 16.sp,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                        Text(
                            "${dayLabel(session.startedAt)}  ·  ${durationLabel(session.elapsedMs)}",
                            color = PulsePalette.textMuted,
                            fontFamily = InterFont,
                            fontSize = 13.sp,
                        )
                    }
                    Text(
                        if (session.avgBpm > 0) session.avgBpm.toString() else "--",
                        color = PulsePalette.cyan,
                        fontFamily = OrbitronFont,
                        fontWeight = FontWeight.Bold,
                        fontSize = 22.sp,
                    )
                }
            }
        }
    }
}

@Composable
private fun WorkoutControls(state: LiveUiState, onAction: (LiveAction) -> Unit) {
    val phase = state.workout?.phase
    when (phase) {
        WorkoutPhase.Running -> Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            OutlinedButton(onClick = { onAction(LiveAction.PauseWorkout) }, modifier = Modifier.weight(1f)) {
                Text("Pause", fontFamily = RajdhaniFont, fontWeight = FontWeight.SemiBold, letterSpacing = 1.sp)
            }
            Button(
                onClick = { onAction(LiveAction.StopWorkout) },
                modifier = Modifier.weight(1f),
                colors = ButtonDefaults.buttonColors(
                    containerColor = PulsePalette.magenta,
                    contentColor = Color.White,
                ),
            ) {
                Text("Stop", fontFamily = RajdhaniFont, fontWeight = FontWeight.SemiBold, letterSpacing = 1.sp)
            }
        }
        WorkoutPhase.Paused -> Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            Button(
                onClick = { onAction(LiveAction.ResumeWorkout) },
                modifier = Modifier.weight(1f),
                colors = ButtonDefaults.buttonColors(
                    containerColor = PulsePalette.cyan,
                    contentColor = PulsePalette.void,
                ),
            ) {
                Text("Resume", fontFamily = RajdhaniFont, fontWeight = FontWeight.SemiBold, letterSpacing = 1.sp)
            }
            OutlinedButton(onClick = { onAction(LiveAction.StopWorkout) }, modifier = Modifier.weight(1f)) {
                Text("Stop", fontFamily = RajdhaniFont, fontWeight = FontWeight.SemiBold, letterSpacing = 1.sp)
            }
        }
        else -> Button(
            onClick = { onAction(LiveAction.StartWorkout) },
            enabled = state.connected,
            modifier = Modifier.fillMaxWidth().height(48.dp),
            colors = ButtonDefaults.buttonColors(
                containerColor = PulsePalette.cyan,
                contentColor = PulsePalette.void,
                disabledContainerColor = PulsePalette.panel2,
                disabledContentColor = PulsePalette.textMuted,
            ),
        ) {
            Icon(Icons.Filled.PlayArrow, contentDescription = null)
            Text(
                "  Start workout",
                fontFamily = RajdhaniFont,
                fontWeight = FontWeight.Bold,
                fontSize = 16.sp,
                letterSpacing = 0.6.sp,
            )
        }
    }
}

@Composable
private fun ConnectionPanel(
    state: LiveUiState,
    onAction: (LiveAction) -> Unit,
    onEnableBluetooth: () -> Unit,
    onRequestPermissions: () -> Unit,
) {
    when {
        state.needsBlePermission -> InfoCard(
            title = "Bluetooth access",
            body = "PULSE needs Bluetooth to find the chest strap. On Android 12 and later that is Nearby devices. On older versions it is location, used only for the scan.",
            button = "Allow Bluetooth",
            onClick = onRequestPermissions,
        )
        !state.bluetoothAvailable -> InfoCard(
            title = "No Bluetooth radio",
            body = "This phone cannot connect to a heart-rate strap. A debug build can still simulate one from Settings.",
            button = null,
            onClick = {},
        )
        !state.bluetoothEnabled -> InfoCard(
            title = "Bluetooth is off",
            body = "Turn Bluetooth on, then scan for the Polar strap.",
            button = "Turn on Bluetooth",
            onClick = onEnableBluetooth,
        )
        state.needsLocation -> InfoCard(
            title = "Location is off",
            body = "Android 11 and earlier require location services for a Bluetooth scan. PULSE does not record where you are.",
            button = null,
            onClick = {},
        )
        else -> ScanSection(state, onAction)
    }
}

@Composable
private fun InfoCard(title: String, body: String, button: String?, onClick: () -> Unit) {
    Column(
        Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(16.dp))
            .background(PulsePalette.panel)
            .padding(16.dp),
    ) {
        Text(title, color = PulsePalette.text, fontFamily = RajdhaniFont, fontWeight = FontWeight.SemiBold, fontSize = 18.sp)
        Text(body, color = PulsePalette.textSecondary, fontFamily = InterFont, fontSize = 14.sp, modifier = Modifier.padding(top = 6.dp))
        if (button != null) {
            Button(
                onClick = onClick,
                modifier = Modifier.padding(top = 12.dp),
                colors = ButtonDefaults.buttonColors(
                    containerColor = PulsePalette.cyan,
                    contentColor = PulsePalette.void,
                ),
            ) {
                Text(button, fontFamily = RajdhaniFont, fontWeight = FontWeight.SemiBold)
            }
        }
    }
}

@Composable
private fun ScanSection(state: LiveUiState, onAction: (LiveAction) -> Unit) {
    Column(Modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally) {
        Text(
            "Wet the electrodes and fasten the Polar strap. PULSE connects over the heart-rate service. You do not need to pair it in system settings.",
            color = PulsePalette.textSecondary,
            fontFamily = InterFont,
            fontSize = 14.sp,
            textAlign = TextAlign.Center,
        )
        Spacer(Modifier.height(12.dp))
        if (state.savedAddress != null) {
            Button(
                onClick = { onAction(LiveAction.Reconnect) },
                modifier = Modifier.fillMaxWidth(),
                colors = ButtonDefaults.buttonColors(
                    containerColor = PulsePalette.cyan,
                    contentColor = PulsePalette.void,
                ),
            ) {
                Text(
                    "Reconnect ${state.savedName ?: "last strap"}",
                    fontFamily = RajdhaniFont,
                    fontWeight = FontWeight.SemiBold,
                )
            }
            Spacer(Modifier.height(8.dp))
        }
        if (state.scanning) {
            OutlinedButton(onClick = { onAction(LiveAction.StopScan) }, modifier = Modifier.fillMaxWidth()) {
                Text("Stop scan", fontFamily = RajdhaniFont, fontWeight = FontWeight.SemiBold)
            }
        } else {
            OutlinedButton(onClick = { onAction(LiveAction.Scan) }, modifier = Modifier.fillMaxWidth()) {
                Text("Scan for strap", fontFamily = RajdhaniFont, fontWeight = FontWeight.SemiBold)
            }
        }
        state.devices.forEach { device ->
            Row(
                Modifier
                    .fillMaxWidth()
                    .padding(top = 8.dp)
                    .clip(RoundedCornerShape(14.dp))
                    .background(PulsePalette.panel2)
                    .clickable { onAction(LiveAction.Connect(device.address, device.name)) }
                    .padding(horizontal = 14.dp, vertical = 12.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(Modifier.weight(1f)) {
                    Text(
                        device.name ?: "Heart rate sensor",
                        color = PulsePalette.text,
                        fontFamily = InterFont,
                        fontWeight = FontWeight.Medium,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Text(
                        device.address,
                        color = PulsePalette.textMuted,
                        fontSize = 12.sp,
                        fontFamily = OrbitronFont,
                    )
                }
                Text(
                    "${device.rssi}",
                    color = PulsePalette.cyan,
                    fontFamily = OrbitronFont,
                    fontSize = 12.sp,
                )
            }
        }
    }
}

private fun dayLabel(epochMs: Long): String {
    val zone = ZoneId.systemDefault()
    val day = Instant.ofEpochMilli(epochMs).atZone(zone).toLocalDate()
    val today = java.time.LocalDate.now(zone)
    return when (day) {
        today -> "TODAY"
        today.minus(1, ChronoUnit.DAYS) -> "YESTERDAY"
        else -> day.format(DateTimeFormatter.ofPattern("d MMM")).uppercase()
    }
}

private fun durationLabel(elapsedMs: Long): String {
    val minutes = (elapsedMs / 60_000L).toInt()
    return if (minutes >= 60) formatElapsed(elapsedMs) else "$minutes MIN"
}
