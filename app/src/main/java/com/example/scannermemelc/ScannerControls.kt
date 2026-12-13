package com.example.scannermemelc

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.example.scannermemelc.ui.theme.ScanGreen
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

internal enum class ScannerDialog { Manual, Settings }

@Composable
internal fun ManualButton(onClick: () -> Unit) {
    OutlinedButton(
        onClick = onClick,
        modifier = Modifier.widthIn(max = 440.dp).fillMaxWidth().heightIn(min = 52.dp),
        contentPadding = PaddingValues(horizontal = 8.dp),
        shape = RoundedCornerShape(16.dp),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline)
    ) {
        Icon(painterResource(R.drawable.ic_keyboard), null, Modifier.size(21.dp))
        Spacer(Modifier.width(10.dp))
        Text(stringResource(R.string.manual))
    }
}

@Composable
internal fun ScannerControls(
    mode: ScannerDialog,
    server: String = DEFAULT_SERVER,
    onDismiss: () -> Unit,
    onSubmit: (String) -> Unit,
    initialVersion: ServerVersionCheck? = null
) {
    val settings = mode == ScannerDialog.Settings
    var value by if (settings) {
        androidx.compose.runtime.saveable.rememberSaveable { mutableStateOf(server) }
    } else {
        remember { mutableStateOf("") }
    }
    val raw = value.trim().trimEnd('/')
    val input = when {
        !settings -> value.trim()
        raw == "hackstage-gate.local" || raw == "hackstage-gate.local:8443" -> DEFAULT_SERVER
        "://" in raw -> raw
        else -> "http://$raw" + if (':' in raw) "" else ":8000"
    }
    val valid = if (settings) validServer(input) else input.length in 1..128
    val scope = rememberCoroutineScope()
    var health by remember(input) { mutableStateOf<Int?>(null) }
    var versionCheck by remember(input) {
        mutableStateOf<ServerVersionCheck?>(null)
    }
    val colors = MaterialTheme.colorScheme
    val focus = remember { FocusRequester() }
    fun submit() {
        if (!valid) return
        onSubmit(input)
        onDismiss()
    }

    Dialog(onDismissRequest = onDismiss, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        Surface(
            modifier = Modifier.padding(20.dp).widthIn(max = 400.dp).fillMaxWidth(),
            shape = RoundedCornerShape(24.dp),
            color = colors.surface,
            contentColor = colors.onBackground,
            border = BorderStroke(1.dp, colors.surfaceVariant)
        ) {
            Column(Modifier.verticalScroll(rememberScrollState()).padding(22.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(
                        painterResource(if (settings) R.drawable.ic_settings else R.drawable.ic_keyboard),
                        null, Modifier.size(40.dp).background(colors.surfaceVariant, CircleShape).padding(9.dp),
                        tint = colors.primary
                    )
                    Spacer(Modifier.width(12.dp))
                    Text(stringResource(if (settings) R.string.server else R.string.manual),
                        style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.SemiBold)
                }
                Spacer(Modifier.height(22.dp))
                Text(stringResource(if (settings) R.string.address else R.string.query_hint),
                    style = MaterialTheme.typography.bodyMedium, color = colors.onSurfaceVariant)
                Spacer(Modifier.height(8.dp))
                OutlinedTextField(
                    value = value, onValueChange = { value = it }, singleLine = true,
                    isError = value.isNotBlank() && !valid,
                    supportingText = when {
                        settings && !valid -> ({ Text(stringResource(R.string.invalid_address)) })
                        settings && input != value -> ({ Text(input) })
                        !settings && input.length > 128 -> ({ Text(stringResource(R.string.query_limit)) })
                        else -> null
                    },
                    modifier = Modifier.fillMaxWidth().focusRequester(focus),
                    shape = RoundedCornerShape(14.dp),
                    placeholder = { Text(if (settings) DEFAULT_SERVER else "PASS-0001") },
                    colors = OutlinedTextFieldDefaults.colors(
                        focusedContainerColor = colors.background,
                        unfocusedContainerColor = colors.background,
                        focusedTextColor = colors.onBackground,
                        unfocusedTextColor = colors.onBackground,
                        focusedPlaceholderColor = colors.onSurfaceVariant,
                        unfocusedPlaceholderColor = colors.onSurfaceVariant
                    ),
                    keyboardOptions = KeyboardOptions(
                        keyboardType = if (settings) KeyboardType.Uri else KeyboardType.Ascii,
                        imeAction = if (settings) ImeAction.Done else ImeAction.Search
                    ),
                    keyboardActions = KeyboardActions(onDone = { submit() }, onSearch = { submit() })
                )
                if (!settings) LaunchedEffect(Unit) { focus.requestFocus() }
                if (settings) {
                    TextButton(onClick = { value = DEFAULT_SERVER }, modifier = Modifier.align(Alignment.End)) {
                        Text(stringResource(R.string.default_address))
                    }
                    OutlinedButton(
                        enabled = valid && health != R.string.loading,
                        modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp),
                        shape = RoundedCornerShape(14.dp),
                        onClick = {
                            health = R.string.loading
                            scope.launch {
                                val probe = withContext(Dispatchers.IO) { FestivalApi(input).probeVersion() }
                                versionCheck = probe.version
                                health = if (probe.healthy) R.string.connected else R.string.offline
                            }
                        }
                    ) {
                        if (health == R.string.loading) CircularProgressIndicator(Modifier.size(18.dp), strokeWidth = 2.dp)
                        else Text(stringResource(R.string.test_server))
                    }
                    health?.takeUnless { it == R.string.loading }?.let {
                        Text(stringResource(it), modifier = Modifier.padding(top = 12.dp),
                            color = if (it == R.string.connected) ScanGreen else colors.error,
                            style = MaterialTheme.typography.bodyMedium)
                    }
                    Surface(
                        modifier = Modifier.fillMaxWidth().padding(top = 12.dp),
                        shape = RoundedCornerShape(14.dp),
                        color = colors.background,
                        border = BorderStroke(1.dp, colors.surfaceVariant)
                    ) {
                        Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                            Text(
                                "Gate app: v${GateAppVersion.appVersion} (build ${GateAppVersion.appCode})",
                                style = MaterialTheme.typography.bodySmall,
                                fontWeight = FontWeight.Medium
                            )
                            Text(
                                stringResource(R.string.requires_server, GateAppVersion.requiredServerVersion),
                                style = MaterialTheme.typography.bodySmall,
                                color = colors.onSurfaceVariant
                            )
                            val check = versionCheck ?: initialVersion?.takeIf { input == server && health == null }
                            if (check != null) {
                                check.info?.let { info ->
                                    val gatewayText = if (info.viaGateway && !info.gatewayVersion.isNullOrBlank()) {
                                        " · Gateway v${info.gatewayVersion}"
                                    } else {
                                        " · Direct API"
                                    }
                                    Text(
                                        "Server API: v${info.apiVersion}$gatewayText",
                                        style = MaterialTheme.typography.bodySmall
                                    )
                                    info.minGateVersion?.let { minGate ->
                                        Text(
                                            stringResource(R.string.requires_gate, minGate),
                                            style = MaterialTheme.typography.bodySmall,
                                            color = colors.onSurfaceVariant
                                        )
                                    }
                                }
                                Text(
                                    check.detail,
                                    style = MaterialTheme.typography.bodySmall,
                                    fontWeight = FontWeight.Medium,
                                    color = if (check.isCompatible) ScanGreen else colors.error
                                )
                            } else {
                                Text(
                                    stringResource(R.string.untested_version),
                                    style = MaterialTheme.typography.bodySmall,
                                    color = colors.onSurfaceVariant
                                )
                            }
                        }
                    }
                }
                Spacer(Modifier.height(22.dp))
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    TextButton(onClick = onDismiss, modifier = Modifier.weight(1f)) {
                        Text(stringResource(R.string.cancel), color = colors.onSurfaceVariant)
                    }
                    Button(onClick = ::submit, enabled = valid, shape = RoundedCornerShape(14.dp),
                        modifier = Modifier.weight(1.3f).heightIn(min = 48.dp)) {
                        Text(stringResource(if (settings) R.string.save else R.string.check))
                    }
                }
            }
        }
    }
}
