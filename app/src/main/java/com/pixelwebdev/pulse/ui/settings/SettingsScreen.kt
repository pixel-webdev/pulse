package com.pixelwebdev.pulse.ui.settings

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Slider
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.compose.viewModel
import com.pixelwebdev.pulse.AppGraph
import com.pixelwebdev.pulse.BuildConfig
import com.pixelwebdev.pulse.data.settings.SettingsStore
import com.pixelwebdev.pulse.domain.HeartRateZone
import com.pixelwebdev.pulse.domain.ZoneMath
import com.pixelwebdev.pulse.ui.theme.OrbitronFont
import com.pixelwebdev.pulse.ui.theme.RajdhaniFont
import com.pixelwebdev.pulse.ui.theme.PulsePalette
import com.pixelwebdev.pulse.ui.theme.color
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlin.math.roundToInt

data class SettingsUi(
    val age: Int = ZoneMath.DEFAULT_AGE,
    val maxHr: Int = ZoneMath.maxHeartRate(ZoneMath.DEFAULT_AGE),
    val bounds: ZoneMath.Bounds = ZoneMath.bounds(ZoneMath.maxHeartRate(ZoneMath.DEFAULT_AGE)),
    val autoReconnect: Boolean = true,
    val simulator: Boolean = false,
    val reduceMotion: Boolean = false,
    val allDay: Boolean = true,
    val keepDays: Int = 0,
    val deviceName: String? = null,
    val deviceAddress: String? = null,
    val showDebug: Boolean = BuildConfig.DEBUG,
)

class SettingsViewModel(private val graph: AppGraph) : ViewModel() {
    val ui: StateFlow<SettingsUi> = graph.settings.settings
        .map { settings ->
            val max = ZoneMath.maxHeartRate(settings.age)
            SettingsUi(
                age = settings.age,
                maxHr = max,
                bounds = ZoneMath.bounds(max),
                autoReconnect = settings.autoReconnect,
                simulator = settings.simulator,
                reduceMotion = settings.reduceMotion,
                allDay = settings.allDay,
                keepDays = settings.keepDays,
                deviceName = settings.lastName,
                deviceAddress = settings.lastAddress,
                showDebug = BuildConfig.DEBUG,
            )
        }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), SettingsUi())

    fun setAge(age: Int) {
        viewModelScope.launch { graph.settings.setAge(age) }
    }

    fun setAutoReconnect(enabled: Boolean) {
        viewModelScope.launch { graph.settings.setAutoReconnect(enabled) }
    }

    fun setSimulator(enabled: Boolean) {
        viewModelScope.launch { graph.settings.setSimulator(enabled) }
    }

    fun setReduceMotion(enabled: Boolean) {
        viewModelScope.launch { graph.settings.setReduceMotion(enabled) }
    }

    fun setAllDay(enabled: Boolean) {
        viewModelScope.launch { graph.settings.setAllDay(enabled) }
    }

    fun setKeepDays(days: Int) {
        viewModelScope.launch { graph.settings.setKeepDays(days) }
    }

    fun forget() {
        graph.monitor.disconnect()
    }

    fun seedDemo() {
        viewModelScope.launch { graph.seeder.seed() }
    }

    companion object {
        fun factory(graph: AppGraph): ViewModelProvider.Factory =
            object : ViewModelProvider.Factory {
                @Suppress("UNCHECKED_CAST")
                override fun <T : ViewModel> create(modelClass: Class<T>): T = SettingsViewModel(graph) as T
            }
    }
}

@Composable
fun SettingsRoute(graph: AppGraph) {
    val viewModel: SettingsViewModel = viewModel(factory = SettingsViewModel.factory(graph))
    val state by viewModel.ui.collectAsStateWithLifecycle()
    SettingsScreen(
        state = state,
        onAge = viewModel::setAge,
        onAutoReconnect = viewModel::setAutoReconnect,
        onSimulator = viewModel::setSimulator,
        onReduceMotion = viewModel::setReduceMotion,
        onAllDay = viewModel::setAllDay,
        onKeepDays = viewModel::setKeepDays,
        onForget = viewModel::forget,
        onSeed = viewModel::seedDemo,
    )
}

@Composable
fun SettingsScreen(
    state: SettingsUi,
    onAge: (Int) -> Unit,
    onAutoReconnect: (Boolean) -> Unit,
    onSimulator: (Boolean) -> Unit,
    onReduceMotion: (Boolean) -> Unit,
    onAllDay: (Boolean) -> Unit,
    onKeepDays: (Int) -> Unit,
    onForget: () -> Unit,
    onSeed: () -> Unit,
) {
    Column(
        Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 20.dp, vertical = 12.dp),
    ) {
        Text("SETTINGS", color = PulsePalette.cyan, fontFamily = RajdhaniFont, fontWeight = androidx.compose.ui.text.font.FontWeight.SemiBold, letterSpacing = 3.sp, fontSize = 12.sp)
        Text("Your monitor", color = PulsePalette.text, fontFamily = RajdhaniFont, fontWeight = androidx.compose.ui.text.font.FontWeight.SemiBold, fontSize = 28.sp)
        Spacer(Modifier.height(18.dp))
        Text("Age  ${state.age}", color = PulsePalette.text, fontFamily = OrbitronFont, fontWeight = androidx.compose.ui.text.font.FontWeight.Medium, fontSize = 18.sp)
        Text("MAX HR ${state.maxHr}  ·  220 − AGE", color = PulsePalette.muted, fontSize = 13.sp)
        Slider(
            value = state.age.toFloat(),
            onValueChange = { onAge(it.roundToInt()) },
            valueRange = SettingsStore.MIN_AGE.toFloat()..SettingsStore.MAX_AGE.toFloat(),
        )
        Spacer(Modifier.height(8.dp))
        Text("Zones", color = PulsePalette.text, fontSize = 16.sp)
        ZoneLine(HeartRateZone.REST, "under ${state.bounds.fatBurnStarts}")
        ZoneLine(HeartRateZone.FAT_BURN, "${state.bounds.fatBurnStarts}–${state.bounds.cardioStarts - 1}")
        ZoneLine(HeartRateZone.CARDIO, "${state.bounds.cardioStarts}–${state.bounds.peakStarts - 1}")
        ZoneLine(HeartRateZone.PEAK, "${state.bounds.peakStarts}+")
        Spacer(Modifier.height(16.dp))
        ToggleRow(
            title = "Record all day while connected",
            body = "Save every reading while the strap is connected, even when a workout is not running. A low-priority notification keeps the link alive with the screen off.",
            checked = state.allDay,
            onChecked = onAllDay,
        )
        Spacer(Modifier.height(8.dp))
        Text("Keep daily logs", color = PulsePalette.text, fontSize = 16.sp)
        Text(
            if (state.keepDays <= 0) "Forever" else "${state.keepDays} days",
            color = PulsePalette.muted,
            fontSize = 13.sp,
        )
        Row(Modifier.fillMaxWidth().padding(top = 4.dp), horizontalArrangement = androidx.compose.foundation.layout.Arrangement.spacedBy(8.dp)) {
            listOf(0 to "Forever", 7 to "7", 30 to "30", 90 to "90").forEach { (days, label) ->
                androidx.compose.material3.TextButton(onClick = { onKeepDays(days) }) {
                    Text(label, color = if (state.keepDays == days) PulsePalette.cyan else PulsePalette.muted)
                }
            }
        }
        Spacer(Modifier.height(12.dp))
        ToggleRow(
            title = "Reduce motion",
            body = "Hold the heart still. The BPM number and zone colors still update.",
            checked = state.reduceMotion,
            onChecked = onReduceMotion,
        )
        Spacer(Modifier.height(12.dp))
        ToggleRow(
            title = "Reconnect automatically",
            body = "When Pulse opens, connect to the last strap.",
            checked = state.autoReconnect,
            onChecked = onAutoReconnect,
        )
        Spacer(Modifier.height(12.dp))
        Text("Strap", color = PulsePalette.text, fontSize = 16.sp)
        Text(
            state.deviceName ?: state.deviceAddress ?: "None remembered",
            color = PulsePalette.muted,
            fontSize = 14.sp,
            modifier = Modifier.padding(top = 4.dp),
        )
        if (state.deviceAddress != null) {
            TextButton(onClick = onForget) { Text("Forget strap") }
        }
        if (state.showDebug) {
            Spacer(Modifier.height(8.dp))
            Text("DEBUG", color = PulsePalette.zoneCardio, fontFamily = RajdhaniFont, fontWeight = androidx.compose.ui.text.font.FontWeight.SemiBold, letterSpacing = 2.sp, fontSize = 12.sp)
            Spacer(Modifier.height(8.dp))
            ToggleRow(
                title = "Simulate heart rate",
                body = "Stream a kettlebell-style curve with RR intervals and a 76% battery. Use this when no strap is nearby.",
                checked = state.simulator,
                onChecked = onSimulator,
            )
            Spacer(Modifier.height(8.dp))
            Button(
                onClick = onSeed,
                colors = ButtonDefaults.buttonColors(
                    containerColor = PulsePalette.surfaceHigh,
                    contentColor = PulsePalette.neonCyan,
                ),
            ) { Text("Add demo workouts") }
        }
        Spacer(Modifier.height(20.dp))
        Text(
            "Workouts stay in a private database on this phone. Nothing is uploaded.",
            color = PulsePalette.muted,
            fontSize = 13.sp,
        )
        Text(
            "Pulse is a training log, not a medical device.",
            color = PulsePalette.muted,
            fontSize = 13.sp,
            modifier = Modifier.padding(top = 6.dp, bottom = 24.dp),
        )
    }
}

@Composable
private fun ZoneLine(zone: HeartRateZone, range: String) {
    Row(Modifier.fillMaxWidth().padding(vertical = 3.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(zone.label, color = zone.color(), modifier = Modifier.weight(1f))
        Text("$range bpm", color = PulsePalette.textSecondary, fontFamily = OrbitronFont, fontSize = 13.sp)
    }
}

@Composable
private fun ToggleRow(title: String, body: String, checked: Boolean, onChecked: (Boolean) -> Unit) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f).padding(end = 12.dp)) {
            Text(title, color = PulsePalette.text, fontSize = 16.sp)
            Text(body, color = PulsePalette.muted, fontSize = 13.sp)
        }
        Switch(
            checked = checked,
            onCheckedChange = onChecked,
            colors = SwitchDefaults.colors(
                checkedTrackColor = PulsePalette.neonCyan,
                checkedThumbColor = Color(0xFF042026),
            ),
        )
    }
}
