package com.example.scannermemelc

import android.content.Context
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.core.content.edit
import androidx.navigationevent.NavigationEventInfo
import androidx.navigationevent.compose.NavigationBackHandler
import androidx.navigationevent.compose.rememberNavigationEventState
import com.example.scannermemelc.ui.theme.GateButton
import com.example.scannermemelc.ui.theme.ScanGreen
import java.text.DateFormat
import java.util.Date

// A cache opened from check-in and the scanner share one snapshot and pause state.
internal var cachePaused by mutableStateOf(false)

internal fun Context.saveScannerServer(server: String) {
    if (server != scannerServer) cachePaused = false
    getSharedPreferences("scanner", Context.MODE_PRIVATE).edit { putString("server", server) }
}

@Composable
internal fun SyncDetails(
    syncLabel: String,
    lastSync: Long?,
    pending: Int,
    rejected: Int,
    version: ServerVersionCheck?
) {
    val colors = MaterialTheme.colorScheme
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text(syncLabel, style = MaterialTheme.typography.titleMedium)
        val time = lastSync?.let { DateFormat.getDateTimeInstance().format(Date(it)) } ?: "—"
        Text(stringResource(R.string.sync_time, time), style = MaterialTheme.typography.bodySmall)
        Text(stringResource(R.string.sync_queue, pending, rejected),
            color = if (rejected > 0) colors.error else colors.onSurface)
        if (rejected > 0) Text(stringResource(R.string.sync_again),
            style = MaterialTheme.typography.bodySmall)
        HorizontalDivider(Modifier.padding(vertical = 4.dp))
        Text("Gate v${GateAppVersion.appVersion} · " + stringResource(R.string.requires_server, GateAppVersion.requiredServerVersion),
            style = MaterialTheme.typography.bodySmall)
        Text(
            version?.detail ?: stringResource(R.string.unknown_version),
            style = MaterialTheme.typography.bodySmall,
            color = when {
                version == null -> colors.onSurfaceVariant
                version.isCompatible -> ScanGreen
                else -> colors.error
            }
        )
    }
}

@Composable
internal fun CacheScreen(
    paused: Boolean,
    clearing: Boolean,
    clearFailed: Boolean,
    refreshing: Boolean,
    onCacheAction: () -> Unit,
    onRefresh: () -> Unit,
    onBack: () -> Unit,
    details: @Composable () -> Unit
) {
    var confirmClear by remember { mutableStateOf(false) }
    val colors = MaterialTheme.colorScheme
    NavigationBackHandler(
        state = rememberNavigationEventState(NavigationEventInfo.None),
        isBackEnabled = !confirmClear,
        onBackCompleted = { if (!clearing) onBack() }
    )
    Surface(Modifier.fillMaxSize(), color = colors.background) {
        ToolColumn {
            GateHeader("Ticket cache & sync", enabled = !clearing, onBack = onBack)
            Card(
                modifier = Modifier.fillMaxWidth(),
                colors = CardDefaults.cardColors(containerColor = colors.surfaceContainer)
            ) {
                Box(Modifier.padding(18.dp)) { details() }
            }
            if (refreshing || clearing) LinearProgressIndicator(Modifier.fillMaxWidth())
            if (paused) {
                Text(stringResource(R.string.cache_cleared))
                GateButton(onClick = onCacheAction, modifier = Modifier.fillMaxWidth()) {
                    Text(stringResource(R.string.cache_resume))
                }
            }
            if (clearFailed) Text(stringResource(R.string.clear_failed), color = colors.error)
            Button(onClick = onRefresh, enabled = !clearing && !refreshing, modifier = Modifier.fillMaxWidth()) {
                Text(if (paused) stringResource(R.string.retry_scans) else stringResource(R.string.sync_now))
            }
            if (!paused) {
                HorizontalDivider()
                Text(stringResource(R.string.cache_note),
                    style = MaterialTheme.typography.bodyMedium, color = colors.onSurfaceVariant)
                OutlinedButton(onClick = { confirmClear = true }, enabled = !clearing,
                    modifier = Modifier.fillMaxWidth()) {
                    Text(stringResource(R.string.clear_cache), color = colors.error)
                }
            }
        }
    }
    if (confirmClear) {
        AlertDialog(
            onDismissRequest = { confirmClear = false },
            title = { Text(stringResource(R.string.clear_cache)) },
            text = { Text(stringResource(R.string.clear_message)) },
            confirmButton = {
                TextButton(onClick = { confirmClear = false; onCacheAction() }) {
                    Text(stringResource(R.string.clear_confirm), color = colors.error)
                }
            },
            dismissButton = {
                TextButton(onClick = { confirmClear = false }) { Text(stringResource(R.string.cancel)) }
            }
        )
    }
}
