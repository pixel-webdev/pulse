package com.pixelwebdev.pulse.data.ble

import android.annotation.SuppressLint
import android.bluetooth.BluetoothAdapter
import android.bluetooth.BluetoothDevice
import android.bluetooth.BluetoothGatt
import android.bluetooth.BluetoothGattCallback
import android.bluetooth.BluetoothGattCharacteristic
import android.bluetooth.BluetoothGattDescriptor
import android.bluetooth.BluetoothManager
import android.bluetooth.BluetoothProfile
import android.bluetooth.le.ScanCallback
import android.bluetooth.le.ScanFilter
import android.bluetooth.le.ScanResult
import android.bluetooth.le.ScanSettings
import android.content.Context
import android.os.Build
import android.os.Handler
import android.util.Log
import com.pixelwebdev.pulse.domain.ConnectGeneration
import com.pixelwebdev.pulse.domain.HeartRateParser
import com.pixelwebdev.pulse.domain.SensorContact
import java.util.ArrayDeque

sealed interface BleEvent {
    data class ScanResultSeen(val name: String?, val address: String, val rssi: Int) : BleEvent
    data class ScanFailed(val message: String) : BleEvent
    data object ScanStopped : BleEvent
    data class Connecting(val name: String?, val address: String) : BleEvent
    data class Connected(val name: String?, val address: String) : BleEvent
    data class Disconnected(val willRetry: Boolean) : BleEvent
    data class HeartRate(
        val bpm: Int,
        val rrMs: List<Double>,
        val contact: SensorContact,
        val timestampMs: Long,
    ) : BleEvent
    data class Battery(val percent: Int) : BleEvent
    data class Rssi(val rssi: Int) : BleEvent
    data class Failed(val message: String) : BleEvent
}

/**
 * GATT client for a strap that exposes the standard Heart Rate Service.
 * All Bluetooth calls are posted onto [handler]. Callers still need the
 * runtime scan/connect permissions; missing permission is reported as [BleEvent.Failed].
 */
class PolarBleClient(
    context: Context,
    private val handler: Handler,
    private val onEvent: (BleEvent) -> Unit,
) {
    private val appContext = context.applicationContext
    private val bluetoothManager = appContext.getSystemService(BluetoothManager::class.java)
    private var gatt: BluetoothGatt? = null
    private var scanCallback: ScanCallback? = null
    private var wantsConnection = false
    private var targetAddress: String? = null
    private var targetName: String? = null
    private val connectGeneration = ConnectGeneration()
    private var directAttempts = 0
    private var passiveConnect = false
    private var lastPassiveAt = 0L
    private var screenOn = true
    private var rssiTickerPosted = false
    private val descriptorQueue: ArrayDeque<Pair<BluetoothGattDescriptor, ByteArray>> = ArrayDeque()

    fun adapter(): BluetoothAdapter? = bluetoothManager?.adapter

    fun isEnabled(): Boolean = adapter()?.isEnabled == true

    fun startScan() {
        handler.post { startScanOnThread() }
    }

    fun stopScan() {
        handler.post { stopScanOnThread(emit = true) }
    }

    fun connect(address: String, name: String?) {
        handler.post {
            connectGeneration.bump()
            wantsConnection = true
            targetAddress = address
            targetName = name
            directAttempts = 1
            passiveConnect = false
            connectOnThread(address, name, autoConnect = false)
        }
    }

    /** Screen on uses balanced. Screen off uses low power. Re-applied on the live connection. */
    fun setScreenOn(on: Boolean) {
        handler.post {
            val changed = screenOn != on
            screenOn = on
            if (gatt != null) {
                applyIdlePriority()
                if (on && changed) readRssiNow()
            }
        }
    }

    fun disconnect() {
        handler.post {
            wantsConnection = false
            targetAddress = null
            passiveConnect = false
            directAttempts = 0
            connectGeneration.bump()
            stopScanOnThread(emit = false)
            closeGatt()
            onEvent(BleEvent.Disconnected(willRetry = false))
        }
    }

    @SuppressLint("MissingPermission")
    private fun startScanOnThread() {
        val adapter = adapter()
        if (adapter == null || !adapter.isEnabled) {
            onEvent(BleEvent.Failed("Turn Bluetooth on to find the strap."))
            return
        }
        val scanner = adapter.bluetoothLeScanner
        if (scanner == null) {
            onEvent(BleEvent.Failed("This phone cannot scan for Bluetooth Low Energy devices."))
            return
        }
        stopScanOnThread(emit = false)
        val callback = object : ScanCallback() {
            override fun onScanResult(callbackType: Int, result: ScanResult) {
                val name = result.scanRecord?.deviceName ?: safeName(result.device)
                onEvent(BleEvent.ScanResultSeen(name, result.device.address, result.rssi))
            }

            override fun onScanFailed(errorCode: Int) {
                onEvent(BleEvent.ScanFailed("Scan failed ($errorCode). Toggle Bluetooth and try again."))
            }
        }
        scanCallback = callback
        val filters = listOf(
            ScanFilter.Builder().setServiceUuid(android.os.ParcelUuid(BleIds.heartRateService)).build(),
        )
        val settings = ScanSettings.Builder()
            .setScanMode(ScanSettings.SCAN_MODE_LOW_LATENCY)
            .build()
        try {
            scanner.startScan(filters, settings, callback)
        } catch (security: SecurityException) {
            onEvent(BleEvent.Failed("Bluetooth permission is required to scan."))
            Log.w(TAG, "startScan denied", security)
        }
    }

    @SuppressLint("MissingPermission")
    private fun stopScanOnThread(emit: Boolean) {
        val callback = scanCallback ?: return
        scanCallback = null
        try {
            adapter()?.bluetoothLeScanner?.stopScan(callback)
        } catch (security: SecurityException) {
            Log.w(TAG, "stopScan denied", security)
        } catch (error: IllegalStateException) {
            Log.w(TAG, "stopScan while Bluetooth was off", error)
        }
        if (emit) onEvent(BleEvent.ScanStopped)
    }

    @SuppressLint("MissingPermission")
    private fun connectOnThread(address: String, name: String?, autoConnect: Boolean) {
        val adapter = adapter()
        if (adapter == null || !adapter.isEnabled) {
            onEvent(BleEvent.Failed("Turn Bluetooth on to connect."))
            return
        }
        stopScanOnThread(emit = false)
        closeGatt()
        val device = try {
            adapter.getRemoteDevice(address)
        } catch (error: IllegalArgumentException) {
            onEvent(BleEvent.Failed("Saved strap address is not valid."))
            return
        }
        onEvent(BleEvent.Connecting(name ?: safeName(device), address))
        val generation = connectGeneration.bump()
        if (!autoConnect) {
            handler.postDelayed({ onConnectTimeout(generation) }, CONNECT_TIMEOUT_MS)
        }
        try {
            gatt = device.connectGatt(
                appContext,
                autoConnect,
                gattCallback,
                BluetoothDevice.TRANSPORT_LE,
                BluetoothDevice.PHY_LE_1M,
                handler,
            )
        } catch (security: SecurityException) {
            onEvent(BleEvent.Failed("Bluetooth permission is required to connect."))
            Log.w(TAG, "connectGatt denied", security)
        }
    }

    private fun onConnectTimeout(generation: Int) {
        if (!connectGeneration.isCurrent(generation) || !wantsConnection) return
        if (gatt == null) return
        Log.i(TAG, "Connect timed out")
        closeGatt()
        onEvent(BleEvent.Failed("Couldn't reach the strap. Move it closer and try again."))
        scheduleReconnect()
    }

    /**
     * A few direct connects with backoff, then one autoConnect and no app timeout.
     * autoConnect stays with the Bluetooth stack instead of waking the app every 15 seconds.
     * A passive client that dies is opened again, but not faster than every 30 seconds.
     */
    private fun scheduleReconnect() {
        if (!wantsConnection) return
        val address = targetAddress ?: return
        if (passiveConnect) {
            val now = android.os.SystemClock.elapsedRealtime()
            val wait = (PASSIVE_RETRY_MS - (now - lastPassiveAt)).coerceAtLeast(0L)
            lastPassiveAt = now + wait
            onEvent(BleEvent.Disconnected(willRetry = true))
            val generation = connectGeneration.current
            handler.postDelayed({
                if (wantsConnection && connectGeneration.isCurrent(generation)) {
                    connectOnThread(address, targetName, autoConnect = true)
                }
            }, wait)
            return
        }
        if (directAttempts >= MAX_DIRECT_ATTEMPTS) {
            passiveConnect = true
            lastPassiveAt = android.os.SystemClock.elapsedRealtime()
            onEvent(BleEvent.Disconnected(willRetry = true))
            val generation = connectGeneration.current
            handler.post {
                if (wantsConnection && connectGeneration.isCurrent(generation)) {
                    connectOnThread(address, targetName, autoConnect = true)
                }
            }
            return
        }
        val delayMs = 1_000L shl (directAttempts - 1).coerceAtLeast(0).coerceAtMost(3)
        directAttempts += 1
        onEvent(BleEvent.Disconnected(willRetry = true))
        val generation = connectGeneration.current
        handler.postDelayed({
            if (wantsConnection && !passiveConnect && connectGeneration.isCurrent(generation)) {
                connectOnThread(address, targetName, autoConnect = false)
            }
        }, delayMs)
    }

    @SuppressLint("MissingPermission")
    private fun closeGatt() {
        val current = gatt ?: return
        gatt = null
        descriptorQueue.clear()
        try {
            current.disconnect()
        } catch (error: SecurityException) {
            Log.w(TAG, "disconnect denied", error)
        }
        try {
            current.close()
        } catch (error: SecurityException) {
            Log.w(TAG, "close denied", error)
        }
    }

    private fun safeName(device: BluetoothDevice): String? =
        try {
            device.name
        } catch (error: SecurityException) {
            null
        }

    private val gattCallback = object : BluetoothGattCallback() {
        @SuppressLint("MissingPermission")
        override fun onConnectionStateChange(gatt: BluetoothGatt, status: Int, newState: Int) {
            // A callback for a client closeGatt already dropped is the self-caused disconnect. Ignore it.
            if (gatt != this@PolarBleClient.gatt) return
            when (newState) {
                BluetoothProfile.STATE_CONNECTED -> {
                    if (status != BluetoothGatt.GATT_SUCCESS) {
                        Log.w(TAG, "Connected with status $status")
                        closeGatt()
                        scheduleReconnect()
                        return
                    }
                    directAttempts = 0
                    passiveConnect = false
                    connectGeneration.bump()
                    onEvent(BleEvent.Connected(targetName ?: safeName(gatt.device), gatt.device.address))
                    try {
                        gatt.requestConnectionPriority(BluetoothGatt.CONNECTION_PRIORITY_HIGH)
                        gatt.discoverServices()
                    } catch (error: SecurityException) {
                        onEvent(BleEvent.Failed("Bluetooth permission was revoked."))
                    }
                }

                BluetoothProfile.STATE_DISCONNECTED -> {
                    Log.i(TAG, "Disconnected status=$status")
                    closeGatt()
                    if (wantsConnection) scheduleReconnect() else onEvent(BleEvent.Disconnected(willRetry = false))
                }
            }
        }

        @SuppressLint("MissingPermission")
        override fun onServicesDiscovered(gatt: BluetoothGatt, status: Int) {
            if (status != BluetoothGatt.GATT_SUCCESS) {
                onEvent(BleEvent.Failed("The strap did not list its services."))
                return
            }
            val heart = gatt.getService(BleIds.heartRateService)
            val measurement = heart?.getCharacteristic(BleIds.heartRateMeasurement)
            if (measurement == null) {
                onEvent(BleEvent.Failed("This device has no Heart Rate Measurement characteristic."))
                return
            }
            enableNotifications(gatt, measurement)
            val battery = gatt.getService(BleIds.batteryService)
                ?.getCharacteristic(BleIds.batteryLevel)
            if (battery != null) {
                val canNotify = battery.properties and BluetoothGattCharacteristic.PROPERTY_NOTIFY != 0
                if (canNotify) enableNotifications(gatt, battery)
            }
            writeNextDescriptor(gatt)
        }

        override fun onDescriptorWrite(gatt: BluetoothGatt, descriptor: BluetoothGattDescriptor, status: Int) {
            if (descriptorQueue.isNotEmpty()) descriptorQueue.removeFirst()
            if (status != BluetoothGatt.GATT_SUCCESS) {
                Log.w(TAG, "Descriptor write failed $status")
            }
            writeNextDescriptor(gatt)
        }

        override fun onCharacteristicChanged(
            gatt: BluetoothGatt,
            characteristic: BluetoothGattCharacteristic,
            value: ByteArray,
        ) {
            handleValue(characteristic, value)
        }

        @Deprecated("Deprecated in API 33")
        override fun onCharacteristicChanged(
            gatt: BluetoothGatt,
            characteristic: BluetoothGattCharacteristic,
        ) {
            if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) {
                @Suppress("DEPRECATION")
                handleValue(characteristic, characteristic.value ?: return)
            }
        }

        override fun onCharacteristicRead(
            gatt: BluetoothGatt,
            characteristic: BluetoothGattCharacteristic,
            value: ByteArray,
            status: Int,
        ) {
            if (status == BluetoothGatt.GATT_SUCCESS) handleValue(characteristic, value)
        }

        @Deprecated("Deprecated in API 33")
        override fun onCharacteristicRead(
            gatt: BluetoothGatt,
            characteristic: BluetoothGattCharacteristic,
            status: Int,
        ) {
            if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU && status == BluetoothGatt.GATT_SUCCESS) {
                @Suppress("DEPRECATION")
                handleValue(characteristic, characteristic.value ?: return)
            }
        }

        override fun onReadRemoteRssi(gatt: BluetoothGatt, rssi: Int, status: Int) {
            if (status == BluetoothGatt.GATT_SUCCESS && gatt == this@PolarBleClient.gatt) {
                onEvent(BleEvent.Rssi(rssi))
            }
        }
    }

    @SuppressLint("MissingPermission")
    private fun enableNotifications(gatt: BluetoothGatt, characteristic: BluetoothGattCharacteristic) {
        val notify = characteristic.properties and BluetoothGattCharacteristic.PROPERTY_NOTIFY != 0
        val indicate = characteristic.properties and BluetoothGattCharacteristic.PROPERTY_INDICATE != 0
        if (!notify && !indicate) return
        try {
            gatt.setCharacteristicNotification(characteristic, true)
        } catch (error: SecurityException) {
            onEvent(BleEvent.Failed("Bluetooth permission was revoked."))
            return
        }
        val descriptor = characteristic.getDescriptor(BleIds.clientCharacteristicConfig) ?: return
        val value = if (notify) {
            BluetoothGattDescriptor.ENABLE_NOTIFICATION_VALUE
        } else {
            BluetoothGattDescriptor.ENABLE_INDICATION_VALUE
        }
        descriptorQueue.add(descriptor to value)
    }

    @SuppressLint("MissingPermission")
    private fun writeNextDescriptor(gatt: BluetoothGatt) {
        val next = descriptorQueue.firstOrNull()
        if (next == null) {
            applyIdlePriority()
            readBattery(gatt)
            readRssiNow()
            return
        }
        val (descriptor, value) = next
        try {
            val started = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                gatt.writeDescriptor(descriptor, value) == android.bluetooth.BluetoothStatusCodes.SUCCESS
            } else {
                @Suppress("DEPRECATION")
                descriptor.value = value
                @Suppress("DEPRECATION")
                gatt.writeDescriptor(descriptor)
            }
            if (!started) {
                descriptorQueue.removeFirst()
                writeNextDescriptor(gatt)
            }
        } catch (error: SecurityException) {
            onEvent(BleEvent.Failed("Bluetooth permission was revoked."))
        }
    }

    @SuppressLint("MissingPermission")
    private fun applyIdlePriority() {
        val current = gatt ?: return
        val priority = if (screenOn) {
            BluetoothGatt.CONNECTION_PRIORITY_BALANCED
        } else {
            BluetoothGatt.CONNECTION_PRIORITY_LOW_POWER
        }
        try {
            current.requestConnectionPriority(priority)
        } catch (error: SecurityException) {
            Log.w(TAG, "connection priority denied", error)
        }
    }

    @SuppressLint("MissingPermission")
    private fun readRssiNow() {
        val current = gatt ?: return
        if (!screenOn) return
        try {
            current.readRemoteRssi()
        } catch (error: SecurityException) {
            Log.w(TAG, "rssi read denied", error)
        }
        if (!rssiTickerPosted) {
            rssiTickerPosted = true
            handler.postDelayed(rssiRunnable, RSSI_INTERVAL_MS)
        }
    }

    private val rssiRunnable = Runnable {
        rssiTickerPosted = false
        if (gatt != null && screenOn) readRssiNow()
    }

    @SuppressLint("MissingPermission")
    private fun readBattery(gatt: BluetoothGatt) {
        val battery = gatt.getService(BleIds.batteryService)
            ?.getCharacteristic(BleIds.batteryLevel) ?: return
        try {
            gatt.readCharacteristic(battery)
        } catch (error: SecurityException) {
            Log.w(TAG, "battery read denied", error)
        }
    }

    private fun handleValue(characteristic: BluetoothGattCharacteristic, value: ByteArray) {
        when (characteristic.uuid) {
            BleIds.heartRateMeasurement -> {
                val parsed = HeartRateParser.parse(value) ?: return
                onEvent(
                    BleEvent.HeartRate(
                        bpm = parsed.bpm,
                        rrMs = parsed.rrIntervalsMs,
                        contact = parsed.sensorContact,
                        timestampMs = System.currentTimeMillis(),
                    ),
                )
            }

            BleIds.batteryLevel -> {
                val percent = value.firstOrNull()?.toInt()?.and(0xFF) ?: return
                onEvent(BleEvent.Battery(percent.coerceIn(0, 100)))
            }
        }
    }

    companion object {
        private const val TAG = "PulseBle"
        private const val CONNECT_TIMEOUT_MS = 15_000L
        private const val MAX_DIRECT_ATTEMPTS = 3
        private const val PASSIVE_RETRY_MS = 30_000L
        private const val RSSI_INTERVAL_MS = 30_000L
    }
}
