package com.example.scannermemelc

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.navigationevent.NavigationEventInfo
import androidx.navigationevent.compose.NavigationBackHandler
import androidx.navigationevent.compose.rememberNavigationEventState

@Composable
internal fun ToolsButton(enabled: Boolean = true, onClick: () -> Unit) {
    FilledTonalButton(enabled = enabled, onClick = onClick, contentPadding = PaddingValues(horizontal = 14.dp)) {
        Icon(Icons.Default.Settings, null, Modifier.size(18.dp))
        Spacer(Modifier.width(6.dp))
        Text("Tools")
    }
}

@Composable
internal fun GateAction(icon: ImageVector, title: String, subtitle: String, onClick: () -> Unit) {
    val colors = MaterialTheme.colorScheme
    Surface(
        onClick = onClick,
        shape = MaterialTheme.shapes.large,
        color = colors.surfaceContainer,
        border = BorderStroke(1.dp, colors.outlineVariant),
        modifier = Modifier.fillMaxWidth()
    ) {
        Row(
            Modifier.padding(16.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            Box(Modifier.size(44.dp).background(colors.secondaryContainer, CircleShape),
                contentAlignment = Alignment.Center) {
                Icon(icon, null, tint = colors.onSecondaryContainer)
            }
            Column(Modifier.weight(1f)) {
                Text(title, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                Text(subtitle, style = MaterialTheme.typography.bodyMedium, color = colors.onSurfaceVariant)
            }
            Icon(Icons.Default.ChevronRight, null, tint = colors.onSurfaceVariant)
        }
    }
}

@Composable
internal fun GateHeader(title: String, enabled: Boolean = true, onBack: () -> Unit) {
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        IconButton(onClick = onBack, enabled = enabled) { Icon(Icons.AutoMirrored.Filled.ArrowBack, "Back") }
        Text(title, style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Bold)
    }
}

@Composable
internal fun ToolColumn(content: @Composable ColumnScope.() -> Unit) {
    Box(Modifier.fillMaxSize().safeDrawingPadding(), contentAlignment = Alignment.TopCenter) {
        Column(
            Modifier.widthIn(max = 520.dp).fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
            content = content
        )
    }
}

@Composable
internal fun DeveloperTools(
    server: String,
    version: ServerVersionCheck?,
    onSave: (String) -> Unit,
    onCache: () -> Unit,
    onRepair: () -> Unit,
    onBack: () -> Unit,
    onTestMrz: (() -> Unit)? = null
) {
    var editing by rememberSaveable { mutableStateOf(false) }
    NavigationBackHandler(
        state = rememberNavigationEventState(NavigationEventInfo.None),
        isBackEnabled = !editing,
        onBackCompleted = onBack
    )
    if (editing) {
        ScannerControls(
            mode = ScannerDialog.Settings, server = server, initialVersion = version,
            onDismiss = { editing = false }, onSubmit = onSave
        )
    }
    val colors = MaterialTheme.colorScheme
    Surface(Modifier.fillMaxSize(), color = colors.background) {
        ToolColumn {
            GateHeader("Developer tools", onBack = onBack)
            Text("Connection & storage", style = MaterialTheme.typography.labelLarge, color = colors.primary)
            GateAction(Icons.Default.Dns, "Server settings", server) { editing = true }
            GateAction(Icons.Default.Sync, "Ticket cache & sync", "Offline tickets and pending scans", onCache)
            Text("Diagnostics", style = MaterialTheme.typography.labelLarge, color = colors.primary,
                modifier = Modifier.padding(top = 8.dp))
            GateAction(Icons.Default.Build, "Repair wristband", "Inspect, restore or clear a band", onRepair)
            if (onTestMrz != null) {
                GateAction(Icons.Default.Science, "Quick Test MRZ", "Use a sample ID for NFC testing", onTestMrz)
            }
            HorizontalDivider(Modifier.padding(top = 8.dp))
            Text("Gate v${GateAppVersion.appVersion} · Requires server v${GateAppVersion.requiredServerVersion} or later",
                style = MaterialTheme.typography.bodySmall, color = colors.onSurfaceVariant)
            if (version != null) {
                Text(version.detail, style = MaterialTheme.typography.bodySmall,
                    color = if (version.isCompatible) colors.onSurfaceVariant else colors.error)
            }
        }
    }
}
