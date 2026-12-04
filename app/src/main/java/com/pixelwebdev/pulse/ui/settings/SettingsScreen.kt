package com.pixelwebdev.pulse.ui.settings

import android.Manifest
import android.app.Activity
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.provider.DocumentsContract
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.border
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
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Slider
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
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
import com.pixelwebdev.pulse.domain.LogDestination
import com.pixelwebdev.pulse.domain.LogExport
import com.pixelwebdev.pulse.domain.ZoneMath
import com.pixelwebdev.pulse.ui.history.shareCsv
import com.pixelwebdev.pulse.ui.theme.OrbitronFont
import com.pixelwebdev.pulse.ui.theme.RajdhaniFont
import com.pixelwebdev.pulse.ui.theme.PulsePalette
import com.pixelwebdev.pulse.ui.theme.color
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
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
    val logDestination: LogDestination = LogDestination.APP,
    val folderLabel: String? = null,
    val folderNotice: Boolean = false,
    val autoExport: Boolean = false,
    val nasEnabled: Boolean = false,
    val nasHost: String = "",
    val nasShare: String = "",
    val nasFolder: String = "",
    val nasHomeSsid: String = "",
    val nasLastSyncMs: Long = 0L,
    val nasLastStatus: String = "",
    val deviceName: String? = null,
    val deviceAddress: String? = null,
    val showDebug: Boolean = BuildConfig.DEBUG,
)

class SettingsViewModel(private val graph: AppGraph) : ViewModel() {
    var nasUsername by mutableStateOf("")
        private set
    var nasPassword by mutableStateOf("")
        private set
    var nasDomain by mutableStateOf("")
        private set
    var nasTestResult by mutableStateOf("")
        private set
    var nasTesting by mutableStateOf(false)
        private set
    var passwordSaved by mutableStateOf(false)
        private set
    var homeWifiMessage by mutableStateOf("")
        private set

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
                logDestination = settings.logDestination,
                folderLabel = settings.treeLabel,
                folderNotice = settings.folderNotice,
                autoExport = settings.autoExport,
                nasEnabled = settings.nasEnabled,
                nasHost = settings.nasHost,
                nasShare = settings.nasShare,
                nasFolder = settings.nasFolder,
                nasHomeSsid = settings.nasHomeSsid,
                nasLastSyncMs = settings.nasLastSyncMs,
                nasLastStatus = settings.nasLastStatus,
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

    init {
        viewModelScope.launch { reconcileFolder() }
        runCatching {
            val (username, domain) = graph.nasCredentials.readIdentity()
            nasUsername = username
            nasDomain = domain
            passwordSaved = graph.nasCredentials.hasPassword()
        }
    }

    fun useAppStorage() {
        viewModelScope.launch { graph.settings.useAppStorage() }
    }

    fun selectPhoneFolder(openPicker: () -> Unit) {
        viewModelScope.launch {
            val prefs = graph.settings.current()
            val uri = prefs.treeUri?.let(Uri::parse)
            if (uri != null && graph.logFiles.hasWritePermission(uri)) {
                graph.settings.useSavedFolder()
            } else {
                openPicker()
            }
        }
    }

    fun persistFolder(context: android.content.Context, uri: Uri, flags: Int) {
        val granted = flags and (Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION)
        val take = if (granted != 0) {
            granted
        } else {
            Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION
        }
        try {
            context.contentResolver.takePersistableUriPermission(uri, take)
        } catch (_: SecurityException) {
            return
        }
        val label = runCatching { LogExport.folderLabel(DocumentsContract.getTreeDocumentId(uri)) }
            .getOrDefault("Selected folder")
        viewModelScope.launch { graph.settings.setFolder(uri.toString(), label) }
    }

    fun setAutoExport(enabled: Boolean) {
        viewModelScope.launch {
            graph.settings.setAutoExport(enabled)
            if (enabled) graph.exportScheduler.ensureScheduled() else graph.exportScheduler.cancel()
            graph.nasScheduler.ensureScheduled()
        }
    }

    fun setNasEnabled(enabled: Boolean) {
        viewModelScope.launch {
            graph.settings.setNasEnabled(enabled)
            graph.nasScheduler.ensureScheduled()
        }
    }

    fun setNasHost(value: String) {
        viewModelScope.launch { graph.settings.setNasHost(value) }
    }

    fun setNasShare(value: String) {
        viewModelScope.launch { graph.settings.setNasShare(value) }
    }

    fun setNasFolder(value: String) {
        viewModelScope.launch { graph.settings.setNasFolder(value) }
    }

    fun changeNasUsername(value: String) {
        nasUsername = value
        graph.nasCredentials.write(username = value)
    }

    fun changeNasPassword(value: String) {
        nasPassword = value
    }

    fun commitNasPassword() {
        val draft = nasPassword
        nasPassword = ""
        if (draft.isEmpty()) return
        graph.nasCredentials.write(password = draft)
        passwordSaved = true
    }

    fun rememberHomeWifi() {
        viewModelScope.launch {
            val snapshot = withContext(Dispatchers.IO) { graph.homeWifi.capture() }
            val cidr = snapshot?.let {
                com.pixelwebdev.pulse.domain.HomeNetwork.networkCidr(it.ipv4, it.prefixLength)
            }
            if (snapshot == null || cidr == null) {
                homeWifiMessage = "Could not read this Wi-Fi. Allow location and stay connected."
                return@launch
            }
            graph.settings.setHomeWifi(snapshot.ssid, snapshot.bssid, cidr)
            homeWifiMessage = "Home Wi-Fi saved"
        }
    }

    fun homeWifiDenied() {
        homeWifiMessage = "Location permission is required to read the Wi-Fi name."
    }

    fun changeNasDomain(value: String) {
        nasDomain = value
        graph.nasCredentials.write(domain = value)
    }

    fun testNas() {
        if (nasTesting) return
        viewModelScope.launch {
            nasTesting = true
            nasTestResult = ""
            nasTestResult = withContext(Dispatchers.IO) { graph.nasSync.test() }
            nasTesting = false
        }
    }

    fun exportNow(onShare: (Uri) -> Unit) {
        viewModelScope.launch {
            onShare(graph.dailyExport.exportToday())
        }
    }

    private suspend fun reconcileFolder() {
        val prefs = graph.settings.current()
        if (prefs.logDestination != LogDestination.FOLDER) return
        val uri = prefs.treeUri?.let(Uri::parse)
        if (uri == null || !graph.logFiles.hasWritePermission(uri)) {
            graph.settings.fallBackToAppStorage()
        }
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
    val context = LocalContext.current
    val picker = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) { result ->
        if (result.resultCode != Activity.RESULT_OK) return@rememberLauncherForActivityResult
        val uri = result.data?.data ?: return@rememberLauncherForActivityResult
        viewModel.persistFolder(context, uri, result.data?.flags ?: 0)
    }
    val wifiPermission = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestMultiplePermissions(),
    ) { granted ->
        if (granted.values.all { it }) viewModel.rememberHomeWifi() else viewModel.homeWifiDenied()
    }
    val openPicker = {
        picker.launch(
            Intent(Intent.ACTION_OPEN_DOCUMENT_TREE).apply {
                addFlags(
                    Intent.FLAG_GRANT_READ_URI_PERMISSION or
                        Intent.FLAG_GRANT_WRITE_URI_PERMISSION or
                        Intent.FLAG_GRANT_PERSISTABLE_URI_PERMISSION or
                        Intent.FLAG_GRANT_PREFIX_URI_PERMISSION,
                )
            },
        )
    }
    SettingsScreen(
        state = state,
        onAge = viewModel::setAge,
        onAutoReconnect = viewModel::setAutoReconnect,
        onSimulator = viewModel::setSimulator,
        onReduceMotion = viewModel::setReduceMotion,
        onAllDay = viewModel::setAllDay,
        onKeepDays = viewModel::setKeepDays,
        onAppStorage = viewModel::useAppStorage,
        onPhoneFolder = { viewModel.selectPhoneFolder(openPicker) },
        onChangeFolder = openPicker,
        onAutoExport = viewModel::setAutoExport,
        onExportNow = { viewModel.exportNow { uri -> shareCsv(context, uri, "Export daily log") } },
        nasSection = {
            NasSettingsSection(
                enabled = state.nasEnabled,
                host = state.nasHost,
                share = state.nasShare,
                folder = state.nasFolder,
                username = viewModel.nasUsername,
                password = viewModel.nasPassword,
                passwordSaved = viewModel.passwordSaved,
                domain = viewModel.nasDomain,
                homeSsid = state.nasHomeSsid,
                homeMessage = viewModel.homeWifiMessage,
                lastSyncMs = state.nasLastSyncMs,
                lastStatus = state.nasLastStatus,
                testResult = viewModel.nasTestResult,
                testing = viewModel.nasTesting,
                onEnabled = viewModel::setNasEnabled,
                onHost = viewModel::setNasHost,
                onShare = viewModel::setNasShare,
                onFolder = viewModel::setNasFolder,
                onUsername = viewModel::changeNasUsername,
                onPassword = viewModel::changeNasPassword,
                onPasswordCommit = viewModel::commitNasPassword,
                onDomain = viewModel::changeNasDomain,
                onUseHomeWifi = {
                    val needed = buildList {
                        add(Manifest.permission.ACCESS_FINE_LOCATION)
                        if (Build.VERSION.SDK_INT >= 33) add(Manifest.permission.NEARBY_WIFI_DEVICES)
                    }
                    wifiPermission.launch(needed.toTypedArray())
                },
                onTest = viewModel::testNas,
            )
        },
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
    onAppStorage: () -> Unit,
    onPhoneFolder: () -> Unit,
    onChangeFolder: () -> Unit,
    onAutoExport: (Boolean) -> Unit,
    onExportNow: () -> Unit,
    nasSection: @Composable () -> Unit,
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
        Spacer(Modifier.height(18.dp))
        Text("Log file location", color = PulsePalette.text, fontFamily = RajdhaniFont, fontWeight = androidx.compose.ui.text.font.FontWeight.SemiBold, fontSize = 18.sp)
        Spacer(Modifier.height(8.dp))
        Text("Save logs to", color = PulsePalette.text, fontSize = 16.sp)
        Text(
            "App storage keeps the CSV inside Pulse. Phone folder copies it into a folder you pick. The database on this phone is unchanged either way.",
            color = PulsePalette.muted,
            fontSize = 13.sp,
        )
        Row(Modifier.fillMaxWidth().padding(top = 4.dp), horizontalArrangement = androidx.compose.foundation.layout.Arrangement.spacedBy(8.dp)) {
            TextButton(onClick = onAppStorage) {
                Text(
                    "App storage",
                    color = if (state.logDestination == LogDestination.APP) PulsePalette.cyan else PulsePalette.muted,
                )
            }
            TextButton(onClick = onPhoneFolder) {
                Text(
                    "Phone folder",
                    color = if (state.logDestination == LogDestination.FOLDER) PulsePalette.cyan else PulsePalette.muted,
                )
            }
        }
        if (state.logDestination == LogDestination.FOLDER && state.folderLabel != null) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(state.folderLabel, color = PulsePalette.text, fontSize = 14.sp, modifier = Modifier.weight(1f))
                TextButton(onClick = onChangeFolder) { Text("Change", color = PulsePalette.cyan) }
            }
        }
        if (state.folderNotice) {
            Text(
                "That folder permission was lost. Logs are saving to app storage until you choose a folder again.",
                color = PulsePalette.zoneCardio,
                fontSize = 13.sp,
                modifier = Modifier.padding(top = 4.dp),
            )
        }
        Spacer(Modifier.height(8.dp))
        ToggleRow(
            title = "Auto-export daily CSV at midnight",
            body = "Writes the previous day as pulse-YYYY-MM-DD.csv into the chosen folder. If the phone is off at midnight, missed days are written the next time it runs. Running it again replaces that day’s file.",
            checked = state.autoExport,
            onChecked = onAutoExport,
        )
        Spacer(Modifier.height(8.dp))
        Button(
            onClick = onExportNow,
            colors = ButtonDefaults.buttonColors(
                containerColor = PulsePalette.surfaceHigh,
                contentColor = PulsePalette.neonCyan,
            ),
        ) { Text("Export now") }
        Spacer(Modifier.height(12.dp))
        Column(
            Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(16.dp))
                .background(PulsePalette.panel)
                .border(1.dp, PulsePalette.grid, RoundedCornerShape(16.dp))
                .padding(14.dp),
        ) {
            Text(
                "Proton Drive isn't in Android's folder picker, so PULSE can't save there automatically. Use Export now and choose Proton Drive in the share sheet.",
                color = PulsePalette.textSecondary,
                fontSize = 13.sp,
            )
        }
        Spacer(Modifier.height(18.dp))
        nasSection()
        Spacer(Modifier.height(18.dp))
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
            "Heart-rate logs stay in a private database on this phone. A CSV copy can be written to a folder you choose. Nothing is uploaded.",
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
internal fun ToggleRow(title: String, body: String, checked: Boolean, onChecked: (Boolean) -> Unit) {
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
