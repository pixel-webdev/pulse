package com.pixelwebdev.pulse.data.monitor

import android.bluetooth.BluetoothAdapter
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.os.Build
import android.os.Handler
import android.os.HandlerThread
import com.pixelwebdev.pulse.data.ble.BleEvent
import com.pixelwebdev.pulse.data.ble.BlePermissions
import com.pixelwebdev.pulse.data.ble.PolarBleClient
import com.pixelwebdev.pulse.data.settings.SettingsStore
import com.pixelwebdev.pulse.data.settings.UserSettings
import com.pixelwebdev.pulse.data.sim.HrWave
import com.pixelwebdev.pulse.domain.SensorContact
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

enum class ConnectionStatus {
    Unavailable,
    Idle,
    Scanning,
    Connecting,
    Connected,
    Reconnecting,
}

data class ChartPoint(val t: Long, val bpm: Int, val inWorkout: Boolean = false)

data class DiscoveredDevice(val name: String?, val address: String, val rssi: Int)

data class HeartReading(
    val timestampMs: Long,
    val bpm: Int,
    val rrMs: List<Double>,
    val contact: SensorContact,
    val simulated: Boolean,
)

data class MonitorState(
    val connection: ConnectionStatus = ConnectionStatus.Idle,
    val deviceName: String? = null,
    val deviceAddress: String? = null,
    val batteryPercent: Int? = null,
    val reading: HeartReading? = null,
    val contact: SensorContact = SensorContact.Unsupported,
    val devices: List<DiscoveredDevice> = emptyList(),
    val statusMessage: String? = null,
    val simulator: Boolean = false,
    val chart: List<ChartPoint> = emptyList(),
    val bluetoothAvailable: Boolean = true,
    val bluetoothEnabled: Boolean = false,
    val permissionsGranted: Boolean = false,
    val savedName: String? = null,
    val savedAddress: String? = null,
)

class HeartRateMonitor(
    context: Context,
    private val settings: SettingsStore,
) {
    private val appContext = context.applicationContext
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private val bleThread = HandlerThread("pulse-ble").apply { start() }
    private val bleHandler = Handler(bleThread.looper)
    private val ble = PolarBleClient(appContext, bleHandler, ::onBleEvent)

    private val _state = MutableStateFlow(MonitorState())
    val state: StateFlow<MonitorState> = _state.asStateFlow()

    private val chart = ArrayDeque<ChartPoint>()
    private val discovered = LinkedHashMap<String, DiscoveredDevice>()
    private var simJob: Job? = null
    private var scanTimeout: Job? = null
    private var started = false
    private var latestSettings = UserSettings()
    private var sawSimulator = false

    @Volatile
    var suppressAutoReconnect: Boolean = false

    private val bluetoothReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context?, intent: Intent?) {
            if (intent?.action != BluetoothAdapter.ACTION_STATE_CHANGED) return
            refreshRadio()
        }
    }

    fun start() {
        if (started) return
        started = true
        refreshRadio()
        val filter = IntentFilter(BluetoothAdapter.ACTION_STATE_CHANGED)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            appContext.registerReceiver(bluetoothReceiver, filter, Context.RECEIVER_NOT_EXPORTED)
        } else {
            appContext.registerReceiver(bluetoothReceiver, filter)
        }
        scope.launch {
            settings.settings.collect { incoming ->
                applySettings(incoming)
            }
        }
    }

    fun permissionsChanged() {
        refreshRadio()
        scope.launch {
            val current = settings.current()
            if (!suppressAutoReconnect && !current.simulator && current.autoReconnect && current.lastAddress != null && permissionsGranted()) {
                connect(current.lastAddress, current.lastName)
            }
        }
    }

    fun startScan() {
        if (_state.value.simulator) return
        if (!permissionsGranted()) {
            _state.update { it.copy(statusMessage = "Allow Bluetooth to scan for the strap.") }
            return
        }
        if (!BlePermissions.locationReadyForScan(appContext)) {
            _state.update {
                it.copy(statusMessage = "On this Android version, location must be on to scan for the strap.")
            }
            return
        }
        discovered.clear()
        _state.update {
            it.copy(
                connection = ConnectionStatus.Scanning,
                devices = emptyList(),
                statusMessage = null,
            )
        }
        ble.startScan()
        scanTimeout?.cancel()
        scanTimeout = scope.launch {
            delay(20_000)
            if (_state.value.connection == ConnectionStatus.Scanning) {
                ble.stopScan()
                _state.update { current ->
                    current.copy(
                        connection = if (current.devices.isEmpty()) ConnectionStatus.Idle else current.connection,
                        statusMessage = if (current.devices.isEmpty()) {
                            "No strap found. Wet the electrodes, fasten it, and make sure it is not held by a watch."
                        } else {
                            current.statusMessage
                        },
                    )
                }
            }
        }
    }

    fun stopScan() {
        scanTimeout?.cancel()
        ble.stopScan()
        if (_state.value.connection == ConnectionStatus.Scanning) {
            _state.update { it.copy(connection = ConnectionStatus.Idle) }
        }
    }

    fun connect(address: String, name: String?) {
        suppressAutoReconnect = false
        if (!permissionsGranted()) {
            _state.update { it.copy(statusMessage = "Allow Bluetooth, then Pulse will connect.") }
            return
        }
        scanTimeout?.cancel()
        _state.update {
            it.copy(
                connection = ConnectionStatus.Connecting,
                deviceName = name ?: it.deviceName,
                deviceAddress = address,
                statusMessage = null,
                devices = emptyList(),
            )
        }
        scope.launch {
            val current = settings.current()
            if (current.lastAddress != address || current.lastName != name) {
                settings.rememberDevice(name, address)
            }
            ble.connect(address, name)
        }
    }

    fun disconnect() {
        scope.launch {
            settings.forgetDevice()
            ble.disconnect()
            chart.clear()
            _state.update {
                it.copy(
                    connection = ConnectionStatus.Idle,
                    deviceName = null,
                    deviceAddress = null,
                    batteryPercent = null,
                    reading = null,
                    chart = emptyList(),
                    savedAddress = null,
                    savedName = null,
                    statusMessage = null,
                )
            }
        }
    }

    /** Stop the radio without forgetting the strap. Used when all-day recording is stopped. */
    fun releaseConnection() {
        suppressAutoReconnect = true
        ble.disconnect()
        _state.update {
            it.copy(
                connection = ConnectionStatus.Idle,
                batteryPercent = null,
                reading = null,
                chart = emptyList(),
                statusMessage = null,
                devices = emptyList(),
            )
        }
    }

    /** Re-open the saved strap when a workout starts and the radio is idle. */
    fun ensureConnection() {
        val snapshot = _state.value
        if (snapshot.simulator || snapshot.connection == ConnectionStatus.Connected) return
        val address = snapshot.savedAddress ?: latestSettings.lastAddress ?: return
        if (!permissionsGranted()) return
        connect(address, snapshot.savedName ?: latestSettings.lastName)
    }

    private suspend fun applySettings(incoming: UserSettings) {
        latestSettings = incoming
        val turningSimulatorOff = sawSimulator && !incoming.simulator
        sawSimulator = incoming.simulator
        _state.update {
            it.copy(
                simulator = incoming.simulator,
                savedName = incoming.lastName,
                savedAddress = incoming.lastAddress,
                permissionsGranted = permissionsGranted(),
            )
        }
        if (incoming.simulator) {
            if (simJob?.isActive != true) {
                ble.disconnect()
                startSimulator()
            }
            return
        }
        stopSimulator()
        if (turningSimulatorOff) {
            chart.clear()
            _state.update {
                it.copy(
                    connection = ConnectionStatus.Idle,
                    deviceName = null,
                    deviceAddress = null,
                    batteryPercent = null,
                    reading = null,
                    chart = emptyList(),
                    statusMessage = null,
                )
            }
        }
        if (!suppressAutoReconnect && incoming.autoReconnect && incoming.lastAddress != null && permissionsGranted()) {
            val snapshot = _state.value
            val busy = snapshot.connection == ConnectionStatus.Connected ||
                snapshot.connection == ConnectionStatus.Connecting ||
                snapshot.connection == ConnectionStatus.Reconnecting
            if (!busy) connect(incoming.lastAddress, incoming.lastName)
        }
    }

    private fun startSimulator() {
        if (simJob?.isActive == true) return
        val now = System.currentTimeMillis()
        chart.clear()
        for (secondsAgo in CHART_SECONDS downTo 1) {
            val t = now - secondsAgo * 1_000L
            chart.addLast(ChartPoint(t, HrWave.bpmAt(t)))
        }
        emitSimulated(now)
        simJob = scope.launch {
            while (isActive) {
                delay(1_000)
                emitSimulated(System.currentTimeMillis())
            }
        }
    }

    private fun emitSimulated(now: Long) {
        val bpm = HrWave.bpmAt(now)
        pushChart(ChartPoint(now, bpm))
        val reading = HeartReading(
            timestampMs = now,
            bpm = bpm,
            rrMs = HrWave.rrAt(bpm, now),
            contact = SensorContact.Detected,
            simulated = true,
        )
        _state.update {
            it.copy(
                connection = ConnectionStatus.Connected,
                deviceName = "Simulated strap",
                deviceAddress = null,
                batteryPercent = 76,
                reading = reading,
                contact = SensorContact.Detected,
                simulator = true,
                chart = chart.toList(),
                statusMessage = null,
                devices = emptyList(),
            )
        }
    }

    private fun stopSimulator() {
        simJob?.cancel()
        simJob = null
    }

    private fun onBleEvent(event: BleEvent) {
        if (_state.value.simulator) return
        when (event) {
            is BleEvent.ScanResultSeen -> {
                discovered[event.address] = DiscoveredDevice(event.name, event.address, event.rssi)
                val sorted = discovered.values.sortedWith(
                    compareByDescending<DiscoveredDevice> { device ->
                        device.name?.contains("polar", ignoreCase = true) == true
                    }.thenByDescending { it.rssi },
                )
                _state.update { it.copy(devices = sorted, connection = ConnectionStatus.Scanning) }
            }

            is BleEvent.ScanFailed -> _state.update {
                it.copy(connection = ConnectionStatus.Idle, statusMessage = event.message)
            }

            BleEvent.ScanStopped -> Unit

            is BleEvent.Connecting -> _state.update {
                it.copy(
                    connection = ConnectionStatus.Connecting,
                    deviceName = event.name ?: it.deviceName,
                    deviceAddress = event.address,
                    statusMessage = null,
                )
            }

            is BleEvent.Connected -> _state.update {
                it.copy(
                    connection = ConnectionStatus.Connected,
                    deviceName = event.name ?: it.savedName ?: "Heart rate strap",
                    deviceAddress = event.address,
                    statusMessage = null,
                    devices = emptyList(),
                )
            }

            is BleEvent.Disconnected -> _state.update {
                it.copy(
                    connection = if (event.willRetry) ConnectionStatus.Reconnecting else ConnectionStatus.Idle,
                    reading = if (event.willRetry) it.reading else null,
                    statusMessage = if (event.willRetry) "Reconnecting to the strap…" else it.statusMessage,
                )
            }

            is BleEvent.HeartRate -> {
                val reading = HeartReading(event.timestampMs, event.bpm, event.rrMs, event.contact, simulated = false)
                pushChart(ChartPoint(event.timestampMs, event.bpm))
                _state.update {
                    it.copy(
                        connection = ConnectionStatus.Connected,
                        reading = reading,
                        contact = event.contact,
                        chart = chart.toList(),
                        statusMessage = null,
                    )
                }
            }

            is BleEvent.Battery -> _state.update { it.copy(batteryPercent = event.percent) }

            is BleEvent.Failed -> _state.update { it.copy(statusMessage = event.message) }
        }
    }

    private fun pushChart(point: ChartPoint) {
        chart.addLast(point)
        val cutoff = point.t - CHART_SECONDS * 1_000L
        while (chart.isNotEmpty() && chart.first().t < cutoff) chart.removeFirst()
    }

    private fun refreshRadio() {
        val adapter = ble.adapter()
        _state.update {
            it.copy(
                bluetoothAvailable = adapter != null,
                bluetoothEnabled = adapter?.isEnabled == true,
                permissionsGranted = permissionsGranted(),
            )
        }
    }

    private fun permissionsGranted(): Boolean =
        BlePermissions.allGranted(appContext, BlePermissions.scanAndConnect())

    companion object {
        private const val CHART_SECONDS = 90
    }
}
