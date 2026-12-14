package com.pixelwebdev.pulse.ui.settings

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.pixelwebdev.pulse.ui.theme.PulsePalette
import com.pixelwebdev.pulse.ui.theme.RajdhaniFont
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter

@Composable
fun DriveSettingsSection(
    enabled: Boolean,
    url: String,
    token: String,
    tokenSaved: Boolean,
    lastSyncMs: Long,
    lastStatus: String,
    testResult: String,
    testing: Boolean,
    onEnabled: (Boolean) -> Unit,
    onUrl: (String) -> Unit,
    onToken: (String) -> Unit,
    onTokenCommit: () -> Unit,
    onForgetToken: () -> Unit,
    onTest: () -> Unit,
) {
    Column(Modifier.fillMaxWidth()) {
        Text(
            "Google Drive",
            color = PulsePalette.text,
            fontFamily = RajdhaniFont,
            fontWeight = FontWeight.SemiBold,
            fontSize = 18.sp,
        )
        Spacer(Modifier.height(4.dp))
        Text(
            "Uploads each day's CSV to your Google Drive, on Wi-Fi only. No export step. Today's file is replaced. The copy on this phone stays where it is.",
            color = PulsePalette.muted,
            fontSize = 13.sp,
        )
        Spacer(Modifier.height(8.dp))
        Text(
            "Folder: PULSE. The script writes a folder you own with that name. To pin a different folder, set the PULSE_FOLDER_ID script property. The phone does not choose it.",
            color = PulsePalette.muted,
            fontSize = 13.sp,
        )
        Spacer(Modifier.height(8.dp))
        DriveField("Web app URL", url, onUrl)
        Spacer(Modifier.height(8.dp))
        DriveField(
            label = "Token",
            value = token,
            onValue = onToken,
            password = true,
            placeholder = if (tokenSaved && token.isEmpty()) "Saved" else null,
            onCommit = onTokenCommit,
        )
        if (tokenSaved) {
            TextButton(onClick = onForgetToken) { Text("Forget token", color = PulsePalette.cyan) }
        }
        Spacer(Modifier.height(8.dp))
        ToggleRow(
            title = "Upload to Google Drive",
            body = "On by default once the URL and token are saved. Missed days are sent later. Uploads wait for Wi-Fi.",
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
            "Last upload  ${formatDriveSync(lastSyncMs)}",
            color = PulsePalette.text,
            fontSize = 14.sp,
        )
        Text(
            lastStatus.ifBlank { "No upload yet" },
            color = PulsePalette.muted,
            fontSize = 13.sp,
        )
    }
}

@Composable
private fun DriveField(
    label: String,
    value: String,
    onValue: (String) -> Unit,
    password: Boolean = false,
    placeholder: String? = null,
    onCommit: (() -> Unit)? = null,
) {
    OutlinedTextField(
        value = value,
        onValueChange = onValue,
        modifier = Modifier
            .fillMaxWidth()
            .onFocusChanged { state -> if (!state.isFocused) onCommit?.invoke() },
        label = { Text(label) },
        placeholder = placeholder?.let { hint -> { Text(hint, color = PulsePalette.textMuted) } },
        singleLine = true,
        visualTransformation = if (password) PasswordVisualTransformation() else VisualTransformation.None,
        keyboardOptions = KeyboardOptions(
            keyboardType = if (password) KeyboardType.Password else KeyboardType.Text,
            imeAction = if (password) ImeAction.Done else ImeAction.Next,
        ),
        keyboardActions = KeyboardActions(onDone = { onCommit?.invoke() }),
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

private fun formatDriveSync(ms: Long): String {
    if (ms <= 0L) return "Never"
    val stamp = Instant.ofEpochMilli(ms).atZone(ZoneId.systemDefault())
    return DateTimeFormatter.ofPattern("d MMM yyyy, HH:mm").format(stamp)
}
