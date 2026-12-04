package com.pixelwebdev.pulse.ui.settings

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.pixelwebdev.pulse.ui.theme.RajdhaniFont
import com.pixelwebdev.pulse.ui.theme.PulsePalette
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter

@Composable
fun NasSettingsSection(
    enabled: Boolean,
    host: String,
    share: String,
    folder: String,
    username: String,
    password: String,
    domain: String,
    lastSyncMs: Long,
    lastStatus: String,
    testResult: String,
    testing: Boolean,
    onEnabled: (Boolean) -> Unit,
    onHost: (String) -> Unit,
    onShare: (String) -> Unit,
    onFolder: (String) -> Unit,
    onUsername: (String) -> Unit,
    onPassword: (String) -> Unit,
    onDomain: (String) -> Unit,
    onTest: () -> Unit,
) {
    Column(Modifier.fillMaxWidth()) {
        Text(
            "Save to NAS (SMB)",
            color = PulsePalette.text,
            fontFamily = RajdhaniFont,
            fontWeight = FontWeight.SemiBold,
            fontSize = 18.sp,
        )
        Spacer(Modifier.height(4.dp))
        Text(
            "Uploads the daily CSV on its own. Export now is not required. The copy on this phone stays where it is.",
            color = PulsePalette.muted,
            fontSize = 13.sp,
        )
        Spacer(Modifier.height(8.dp))
        NasField("Host", host, onHost)
        Spacer(Modifier.height(8.dp))
        NasField("Share", share, onShare)
        Spacer(Modifier.height(8.dp))
        NasField("Folder", folder, onFolder)
        Spacer(Modifier.height(8.dp))
        NasField("Username", username, onUsername)
        Spacer(Modifier.height(8.dp))
        NasField("Password", password, onPassword, password = true)
        Spacer(Modifier.height(8.dp))
        NasField("Domain", domain, onDomain, placeholder = "Optional")
        Spacer(Modifier.height(8.dp))
        ToggleRow(
            title = "Upload to the NAS",
            body = "After the midnight export, again about once an hour on Wi-Fi, and as soon as Wi-Fi reconnects. The same day’s file is replaced. Missed days are sent later.",
            checked = enabled,
            onChecked = onEnabled,
        )
        Spacer(Modifier.height(8.dp))
        Button(
            onClick = onTest,
            enabled = !testing,
            colors = ButtonDefaults.buttonColors(
                containerColor = PulsePalette.surfaceHigh,
                contentColor = PulsePalette.neonCyan,
            ),
        ) { Text(if (testing) "Testing…" else "Test connection") }
        if (testResult.isNotBlank()) {
            Text(
                testResult,
                color = if (testResult == "Connected") PulsePalette.zoneFatBurn else PulsePalette.zoneCardio,
                fontSize = 13.sp,
                modifier = Modifier.padding(top = 6.dp),
            )
        }
        Spacer(Modifier.height(8.dp))
        Text(
            "Last sync  ${formatSync(lastSyncMs)}",
            color = PulsePalette.text,
            fontSize = 14.sp,
        )
        Text(
            lastStatus.ifBlank { "No sync yet" },
            color = PulsePalette.muted,
            fontSize = 13.sp,
        )
    }
}

@Composable
private fun NasField(
    label: String,
    value: String,
    onValue: (String) -> Unit,
    password: Boolean = false,
    placeholder: String? = null,
) {
    OutlinedTextField(
        value = value,
        onValueChange = onValue,
        modifier = Modifier.fillMaxWidth(),
        label = { Text(label) },
        placeholder = placeholder?.let { hint -> { Text(hint, color = PulsePalette.textMuted) } },
        singleLine = true,
        visualTransformation = if (password) PasswordVisualTransformation() else androidx.compose.ui.text.input.VisualTransformation.None,
        keyboardOptions = KeyboardOptions(keyboardType = if (password) KeyboardType.Password else KeyboardType.Text),
        colors = OutlinedTextFieldDefaults.colors(
            focusedTextColor = PulsePalette.text,
            unfocusedTextColor = PulsePalette.text,
            focusedBorderColor = PulsePalette.cyan,
            unfocusedBorderColor = PulsePalette.grid,
            cursorColor = PulsePalette.cyan,
            focusedLabelColor = PulsePalette.cyan,
            unfocusedLabelColor = PulsePalette.muted,
        ),
    )
}

private fun formatSync(ms: Long): String {
    if (ms <= 0L) return "Never"
    val stamp = Instant.ofEpochMilli(ms).atZone(ZoneId.systemDefault())
    return DateTimeFormatter.ofPattern("d MMM yyyy, HH:mm").format(stamp)
}
