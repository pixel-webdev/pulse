package com.pixelwebdev.pulse.ui.live

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.pixelwebdev.pulse.AppGraph
import com.pixelwebdev.pulse.data.ble.BlePermissions
import com.pixelwebdev.pulse.data.monitor.ChartPoint
import com.pixelwebdev.pulse.data.monitor.ConnectionStatus
import com.pixelwebdev.pulse.data.monitor.DiscoveredDevice
import com.pixelwebdev.pulse.data.workout.WorkoutPhase
import com.pixelwebdev.pulse.domain.HeartRateZone
import com.pixelwebdev.pulse.domain.SensorContact
import com.pixelwebdev.pulse.domain.ZoneMath
import com.pixelwebdev.pulse.domain.ZoneTimes
import com.pixelwebdev.pulse.service.RecordingService
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.launch

data class RecentWorkout(
    val id: Long,
    val title: String,
    val startedAt: Long,
    val elapsedMs: Long,
    val avgBpm: Int,
)

data class WorkoutUi(
    val phase: WorkoutPhase,
    val elapsedMs: Long,
    val avgBpm: Int,
    val maxBpm: Int,
    val minBpm: Int,
    val zones: ZoneTimes,
)

data class LiveUiState(
    val age: Int = ZoneMath.DEFAULT_AGE,
    val maxHr: Int = ZoneMath.maxHeartRate(ZoneMath.DEFAULT_AGE),
    val connection: ConnectionStatus = ConnectionStatus.Idle,
    val statusMessage: String? = null,
    val deviceName: String? = null,
    val batteryPercent: Int? = null,
    val simulator: Boolean = false,
    val bluetoothAvailable: Boolean = true,
    val bluetoothEnabled: Boolean = false,
    val needsBlePermission: Boolean = false,
    val needsLocation: Boolean = false,
    val reduceMotion: Boolean = false,
    val allDay: Boolean = true,
    val readingAtMs: Long? = null,
    val savedName: String? = null,
    val savedAddress: String? = null,
    val devices: List<DiscoveredDevice> = emptyList(),
    val bpm: Int? = null,
    val zone: HeartRateZone? = null,
    val percentOfMax: Int? = null,
    val rrMs: List<Double> = emptyList(),
    val contact: SensorContact = SensorContact.Unsupported,
    val chart: List<ChartPoint> = emptyList(),
    val workout: WorkoutUi? = null,
    val recent: List<RecentWorkout> = emptyList(),
) {
    val connected: Boolean get() = connection == ConnectionStatus.Connected
    val scanning: Boolean get() = connection == ConnectionStatus.Scanning
}

sealed interface LiveAction {
    data object Scan : LiveAction
    data object StopScan : LiveAction
    data class Connect(val address: String, val name: String?) : LiveAction
    data object Reconnect : LiveAction
    data object Disconnect : LiveAction
    data object StartWorkout : LiveAction
    data object PauseWorkout : LiveAction
    data object ResumeWorkout : LiveAction
    data object StopWorkout : LiveAction
    data object PermissionsUpdated : LiveAction
}

class LiveViewModel(private val graph: AppGraph) : ViewModel() {
    private val _ui = MutableStateFlow(LiveUiState())
    val ui: StateFlow<LiveUiState> = _ui.asStateFlow()

    init {
        viewModelScope.launch {
            combine(
                graph.monitor.state,
                graph.recorder.workout,
                graph.settings.settings,
                graph.database.sessions().observeFinished(),
            ) { monitor, workout, settings, sessions ->
                val maxHr = ZoneMath.maxHeartRate(settings.age)
                val bpm = monitor.reading?.bpm
                val zone = bpm?.let { ZoneMath.zoneFor(it, maxHr) }
                LiveUiState(
                    age = settings.age,
                    maxHr = maxHr,
                    connection = monitor.connection,
                    statusMessage = monitor.statusMessage,
                    deviceName = monitor.deviceName,
                    batteryPercent = monitor.batteryPercent,
                    simulator = monitor.simulator,
                    bluetoothAvailable = monitor.bluetoothAvailable,
                    bluetoothEnabled = monitor.bluetoothEnabled,
                    needsBlePermission = !monitor.simulator && !monitor.permissionsGranted,
                    needsLocation = !monitor.simulator &&
                        monitor.permissionsGranted &&
                        !BlePermissions.locationReadyForScan(graph.appContext),
                    reduceMotion = settings.reduceMotion,
                    allDay = settings.allDay,
                    readingAtMs = monitor.reading?.timestampMs,
                    savedName = monitor.savedName,
                    savedAddress = monitor.savedAddress,
                    devices = monitor.devices,
                    bpm = bpm,
                    zone = zone,
                    percentOfMax = bpm?.let { ZoneMath.percentOfMax(it, maxHr) },
                    rrMs = monitor.reading?.rrMs.orEmpty(),
                    contact = monitor.contact,
                    chart = monitor.chart,
                    workout = workout?.let {
                        WorkoutUi(
                            phase = it.phase,
                            elapsedMs = it.elapsedMs,
                            avgBpm = it.summary.avgBpm,
                            maxBpm = it.summary.maxBpm,
                            minBpm = it.summary.minBpm,
                            zones = it.summary.zones,
                        )
                    },
                    recent = sessions.take(2).map { session ->
                        RecentWorkout(
                            id = session.id,
                            title = session.title,
                            startedAt = session.startedAt,
                            elapsedMs = session.elapsedMs,
                            avgBpm = session.avgBpm,
                        )
                    },
                )
            }.collect { _ui.value = it }
        }
    }

    fun onAction(action: LiveAction) {
        val context = graph.appContext
        when (action) {
            LiveAction.Scan -> graph.monitor.startScan()
            LiveAction.StopScan -> graph.monitor.stopScan()
            is LiveAction.Connect -> {
                graph.dailyLogger.allowRecording()
                graph.monitor.connect(action.address, action.name)
            }
            LiveAction.Reconnect -> {
                val state = graph.monitor.state.value
                val address = state.savedAddress ?: return
                graph.dailyLogger.allowRecording()
                graph.monitor.connect(address, state.savedName)
            }
            LiveAction.Disconnect -> graph.monitor.disconnect()
            LiveAction.StartWorkout -> RecordingService.start(context)
            LiveAction.PauseWorkout -> RecordingService.send(context, RecordingService.ACTION_PAUSE)
            LiveAction.ResumeWorkout -> RecordingService.send(context, RecordingService.ACTION_RESUME)
            LiveAction.StopWorkout -> RecordingService.send(context, RecordingService.ACTION_STOP)
            LiveAction.PermissionsUpdated -> graph.monitor.permissionsChanged()
        }
    }

    companion object {
        fun factory(graph: AppGraph): ViewModelProvider.Factory =
            object : ViewModelProvider.Factory {
                @Suppress("UNCHECKED_CAST")
                override fun <T : ViewModel> create(modelClass: Class<T>): T = LiveViewModel(graph) as T
            }
    }
}
