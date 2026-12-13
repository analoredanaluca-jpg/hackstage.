package com.example.memelcscanare

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Badge
import androidx.compose.material.icons.filled.Build
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Nfc
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ContainedLoadingIndicator
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.background
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.ui.draw.clip
import com.example.scannermemelc.ui.theme.GateButton
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.SuggestionChip
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.filled.ChevronRight
import androidx.compose.material.icons.filled.Search
import androidx.compose.ui.graphics.vector.ImageVector
import com.example.scannermemelc.GateAppVersion
import com.example.scannermemelc.ScannerControls
import com.example.scannermemelc.ScannerDialog
import com.example.scannermemelc.SettingsButton
import com.example.scannermemelc.ui.theme.ScanGreen
import androidx.compose.ui.Alignment
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp

@Composable
fun CheckInScreen(
    ceiStatus: String,
    uiState: CheckInUiState,
    hasCameraPermission: Boolean,
    hasLocalNetworkPermission: Boolean,
    onRequestCameraPermission: () -> Unit,
    onRequestLocalNetworkPermission: () -> Unit,
    onApiBaseUrlChange: (String) -> Unit,
    onCheckHealth: () -> Unit,
    onBack: () -> Unit,
    onResetToIdle: () -> Unit,
    onStartIdMrzScan: () -> Unit,
    onStartManualLookup: () -> Unit,
    onStartRegisterTicket: () -> Unit,
    onTicketQrScanned: (String) -> Unit,
    onPhotoMatch: (ByteArray?) -> Unit,
    onOpenScanner: () -> Unit,
    onRepair: () -> Unit,
    onRegisterFormChange: (ceiRef: String, fullName: String, dob: String, tier: String, guardianVerified: Boolean) -> Unit,
    onSubmitRegisterTicket: () -> Unit,
    onManualInputChange: (String) -> Unit,
    onSelectManualTicket: (TicketInfo) -> Unit,
    onSubmitManualQuery: () -> Unit,
    onMrzCaptured: (MrzData) -> Unit,
    onFillTestMrz: () -> Unit,
    onStartDocumentCheck: () -> Unit,
    onDocumentChange: (DocumentCheck) -> Unit,
    onConfirmDocument: () -> Unit,
    onRetryDbCheck: () -> Unit,
    onCosignGuardian: () -> Unit,
    onRetryNfc: () -> Unit,
    onProceedNonNfc: () -> Unit,
    modifier: Modifier = Modifier
) {
    var settings by remember { mutableStateOf(false) }
    val home = uiState.state == CheckInState.IDLE
    if (home && settings) {
        ScannerControls(
            mode = ScannerDialog.Settings, server = uiState.apiBaseUrl,
            cachePaused = false, clearing = false, clearFailed = false, onCacheAction = {},
            onDismiss = { settings = false }, onSave = onApiBaseUrlChange, onQuery = {}, showCache = false,
            initialVersion = uiState.serverVersion
        )
    }
    if (home && !settings) {
        LifecycleResumeEffect(uiState.apiBaseUrl, hasLocalNetworkPermission) {
            if (hasLocalNetworkPermission) onCheckHealth()
            onPauseOrDispose { }
        }
    }
    Column(
        modifier = modifier.widthIn(max = 480.dp).fillMaxSize().padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text("Gate check-in", style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Bold)
                if (home) {
                    val connected = uiState.apiHealthy
                    val version = uiState.serverVersion
                    val httpsNote = if (connected == true && !uiState.apiBaseUrl.startsWith("https://")) {
                        " · Photos require HTTPS"
                    } else {
                        ""
                    }
                    Text(when (connected) {
                        true -> when {
                            version == null -> "●  Online$httpsNote"
                            version.isCompatible -> "●  Online · ${version.summary}$httpsNote"
                            else -> "●  Online · ${version.summary}"
                        }
                        false -> "●  Offline · Check settings"
                        null -> "Connecting…"
                    }, style = MaterialTheme.typography.labelMedium,
                        color = when {
                            connected == true && version?.isCompatible == false -> MaterialTheme.colorScheme.error
                            connected == true -> ScanGreen
                            connected == false -> MaterialTheme.colorScheme.error
                            else -> MaterialTheme.colorScheme.onSurfaceVariant
                        })
                    Text(
                        "Gate v${GateAppVersion.appVersion} · Requires server >= v${GateAppVersion.requiredServerVersion}",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
            if (home) SettingsButton(Modifier) { settings = true }
            else OutlinedButton(onClick = onBack) {
                Icon(Icons.AutoMirrored.Filled.ArrowBack, null, Modifier.size(18.dp))
                Spacer(Modifier.size(6.dp))
                Text("Back")
            }
        }
        if (home && uiState.apiHealthy == true && uiState.serverVersion?.isCompatible == false) {
            val mismatch = uiState.serverVersion
            Card(
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.errorContainer),
                shape = RoundedCornerShape(16.dp),
                modifier = Modifier.fillMaxWidth()
            ) {
                Row(
                    modifier = Modifier.padding(12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Icon(Icons.Default.Warning, null, tint = MaterialTheme.colorScheme.onErrorContainer)
                    Column(Modifier.weight(1f)) {
                        Text(
                            "Server / Gate version mismatch",
                            style = MaterialTheme.typography.labelLarge,
                            color = MaterialTheme.colorScheme.onErrorContainer
                        )
                        Text(
                            mismatch.detail,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onErrorContainer
                        )
                    }
                }
            }
        }
        if (!hasLocalNetworkPermission) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = "Local network permission required on Android 17 to reach LAN API.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.error,
                    modifier = Modifier.weight(1f)
                )
                Spacer(modifier = Modifier.size(8.dp))
                OutlinedButton(onClick = onRequestLocalNetworkPermission) {
                    Text("Allow LAN")
                }
            }
        }
        when (uiState.state) {
            CheckInState.IDLE -> IdleContent(
                onStartIdMrzScan = {
                    if (hasCameraPermission) onStartIdMrzScan() else onRequestCameraPermission()
                },
                onStartManualLookup = onStartManualLookup,
                onOpenScanner = onOpenScanner,
                onRepair = onRepair,
                onStartDocumentCheck = onStartDocumentCheck
            )

            CheckInState.DOCUMENT_CHECK -> {
                DocumentCheckContent(
                    check = requireNotNull(uiState.documentCheck),
                    onChange = onDocumentChange,
                    onConfirm = onConfirmDocument,
                    onCancel = onResetToIdle
                )
            }

            CheckInState.TICKET_QR_SCAN -> {
                if (uiState.ceiReadResult != null) {
                    Text("No prechecked ticket found for this ID. Scan an issued ticket to continue.")
                }
                if (hasCameraPermission) {
                    QrCodeScannerView(
                        onQrScanned = onTicketQrScanned,
                        onCancel = onResetToIdle,
                        modifier = Modifier.weight(1f)
                    )
                } else {
                    CameraPermissionRequiredCard(onRequestCameraPermission, onResetToIdle)
                }
            }

            CheckInState.ID_MRZ_SCAN -> {
                OutlinedButton(onClick = onStartDocumentCheck, modifier = Modifier.fillMaxWidth()) {
                    Text("No chip or unreadable document? Check manually")
                }
                if (uiState.regTicketCode.isNotBlank()) Text("Ticket scanned. Scan the attendee’s ID.")
                if (hasCameraPermission) {
                    MrzScannerView(
                        onMrzCaptured = onMrzCaptured,
                        onManualTestFill = onFillTestMrz,
                        onCancel = onResetToIdle,
                        modifier = Modifier.weight(1f)
                    )
                } else {
                    CameraPermissionRequiredCard(
                        onRequestPermission = onRequestCameraPermission,
                        onCancel = onResetToIdle
                    )
                }
            }

            CheckInState.ID_CHIP_READ -> {
                CeiNfcContent(
                    mrzData = uiState.mrzData,
                    status = ceiStatus,
                    onRescan = onStartIdMrzScan,
                    onManualCheck = onStartDocumentCheck,
                    onProceedNonNfc = onProceedNonNfc,
                    onCancel = onResetToIdle,
                    onRetryNfc = onRetryNfc
                )
            }

            CheckInState.MANUAL_LOOKUP -> {
                PrecheckedIdContent(
                    input = uiState.precheckedIdInput,
                    tickets = uiState.precheckedTickets,
                    isLoadingTickets = uiState.isLoadingTickets,
                    errorMessage = uiState.errorMessage,
                    onInputChange = onManualInputChange,
                    onSelectTicket = onSelectManualTicket,
                    onSubmit = onSubmitManualQuery,
                    onCancel = onResetToIdle,
                    modifier = Modifier.weight(1f)
                )
            }

            CheckInState.DB_CHECK -> {
                Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    ValidateContent(
                        isLoading = uiState.isLoading,
                        ceiReadResult = uiState.ceiReadResult,
                        validateResult = uiState.validateResult,
                        errorMessage = uiState.errorMessage,
                        onRetry = onRetryDbCheck,
                        onRegisterTicket = onStartRegisterTicket,
                        onCosignGuardian = onCosignGuardian,
                        onReturnToIdle = onResetToIdle
                    )
                    if (!uiState.isLoading && uiState.validateResult?.ticket != null &&
                        uiState.ceiReadResult != null) {
                        PortraitReview(uiState, onPhotoMatch, onResetToIdle)
                    }
                }
            }

            CheckInState.REGISTER_TICKET -> {
                RegisterTicketContent(
                    uiState = uiState,
                    onFormChange = onRegisterFormChange,
                    onSubmit = onSubmitRegisterTicket,
                    onCancel = onResetToIdle
                )
            }

            CheckInState.PHOTO_REVIEW -> PortraitReview(
                uiState, onPhotoMatch, onResetToIdle, hasCameraPermission, onRequestCameraPermission
            )

            CheckInState.BRACELET_WRITE -> {
                NfcWriteBandContent(
                    enrollFace = uiState.faceTemplate != null,
                    onRepair = onRepair,
                    onRetry = onRetryNfc,
                    validateResult = uiState.validateResult,
                    guardianOverride = uiState.guardianOverride,
                    errorMessage = uiState.errorMessage,
                    onCancel = onResetToIdle
                )
            }

            CheckInState.BOUND_CONFIRMATION -> {
                BoundConfirmationContent(
                    bindResult = uiState.bindResult,
                    onNextGuest = onResetToIdle
                )
            }
        }
    }
}

@Composable
private fun IdleContent(
    onRepair: () -> Unit,
    onStartIdMrzScan: () -> Unit,
    onStartManualLookup: () -> Unit,
    onOpenScanner: () -> Unit,
    onStartDocumentCheck: () -> Unit
) {
    val colors = MaterialTheme.colorScheme
    Column(
        Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(vertical = 8.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Card(
            colors = CardDefaults.cardColors(containerColor = colors.primaryContainer),
            shape = RoundedCornerShape(32.dp)
        ) {
            Column(Modifier.fillMaxWidth().padding(20.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Icon(Icons.Default.Badge, null, Modifier.size(36.dp), tint = colors.onPrimaryContainer)
                Text("Guest check-in", style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Bold)
                Text("Check the ID first. If no prechecked ticket matches, scan the guest’s ticket QR.",
                    style = MaterialTheme.typography.bodyMedium, color = colors.onPrimaryContainer)
                GateButton(onClick = onStartIdMrzScan,
                    modifier = Modifier.fillMaxWidth()) {
                    Text("Scan ID", style = MaterialTheme.typography.titleMedium)
                }
            }
        }
        Column(
            modifier = Modifier.fillMaxWidth().clip(MaterialTheme.shapes.extraLarge),
            verticalArrangement = Arrangement.spacedBy(3.dp)
        ) {
            GateAction(Icons.Default.Nfc, "Wristband scanner", "Check a band or ticket", onOpenScanner)
            GateAction(Icons.Default.Search, "Ticket lookup", "Find a pass by code or ID", onStartManualLookup)
            GateAction(Icons.Default.Build, "Repair wristband", "Inspect or restore an NFC ticket", onRepair)
        }
        OutlinedButton(onClick = onStartDocumentCheck, shape = RoundedCornerShape(16.dp),
            modifier = Modifier.fillMaxWidth().height(52.dp)) {
            Text("Check a document manually")
        }
    }
}

@Composable
private fun GateAction(icon: ImageVector, title: String, subtitle: String, onClick: () -> Unit) {
    val colors = MaterialTheme.colorScheme
    Row(Modifier.fillMaxWidth().clip(MaterialTheme.shapes.small)
        .background(colors.surfaceContainer).clickable(onClick = onClick).padding(16.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(14.dp)) {
        Box(Modifier.size(44.dp).background(colors.secondaryContainer, CircleShape),
            contentAlignment = Alignment.Center) {
            Icon(icon, null, Modifier.size(24.dp), tint = colors.onSecondaryContainer)
        }
        Column(Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.titleMedium)
            Text(subtitle, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        Icon(Icons.Default.ChevronRight, null, tint = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

@Composable
private fun PrecheckedIdContent(
    input: String,
    tickets: List<TicketInfo>,
    isLoadingTickets: Boolean,
    errorMessage: String?,
    onInputChange: (String) -> Unit,
    onSelectTicket: (TicketInfo) -> Unit,
    onSubmit: () -> Unit,
    onCancel: () -> Unit,
    modifier: Modifier = Modifier
) {
    Column(
        modifier = modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        Text(
            text = "Pre-Checked Guest Lookup",
            style = MaterialTheme.typography.titleMedium
        )
        OutlinedTextField(
            value = input,
            onValueChange = onInputChange,
            label = { Text("Ticket Code, Pass ID, or CEI Ref") },
            singleLine = true,
            modifier = Modifier.fillMaxWidth()
        )
        if (!errorMessage.isNullOrBlank()) {
            Text(text = errorMessage, color = MaterialTheme.colorScheme.error)
        }
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            OutlinedButton(onClick = onCancel, modifier = Modifier.weight(1f)) {
                Text("Cancel")
            }
            Button(onClick = onSubmit, modifier = Modifier.weight(1f)) {
                Text("Validate")
            }
        }

        if (isLoadingTickets) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                CircularProgressIndicator(modifier = Modifier.size(18.dp))
                Text("Loading guest list…", style = MaterialTheme.typography.bodySmall)
            }
        } else if (tickets.isNotEmpty()) {
            Text(
                text = "Select a guest to check their ticket",
                style = MaterialTheme.typography.labelMedium
            )
            LazyColumn(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                items(tickets, key = { it.passId }) { ticket ->
                    Card(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable { onSelectTicket(ticket) }
                    ) {
                        Column(modifier = Modifier.padding(12.dp)) {
                            Text(
                                text = "${ticket.fullName} (${ticket.tier})",
                                fontWeight = FontWeight.SemiBold
                            )
                            Text(
                                text = "${ticket.passId} • ${ticket.ticketCode} • ${ticket.ceiRef}",
                                style = MaterialTheme.typography.bodySmall
                            )
                            Text(
                                text = "${ticket.ageBand} • ${ticket.status}",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.primary
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun CeiNfcContent(
    mrzData: MrzData?,
    status: String,
    onRescan: () -> Unit,
    onManualCheck: () -> Unit,
    onProceedNonNfc: () -> Unit,
    onCancel: () -> Unit,
    onRetryNfc: () -> Unit
) {
    Card(modifier = Modifier.fillMaxWidth().verticalScroll(rememberScrollState())) {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(Icons.Default.Nfc, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
                Spacer(modifier = Modifier.size(8.dp))
                Text(
                    text = "Tap electronic ID or passport",
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.SemiBold
                )
            }
            if (mrzData != null) {
                Text(
                    text = "MRZ: Doc ${mrzData.documentNumber} • DOB ${mrzData.birthDate} • Exp ${mrzData.expiryDate}",
                    style = MaterialTheme.typography.bodySmall
                )
            }
            Text(
                text = "Hold the top of the phone against the card. Keep still until the ID check finishes.",
                style = MaterialTheme.typography.bodyMedium
            )
            Text(status, style = MaterialTheme.typography.titleSmall)
            Button(
                onClick = onProceedNonNfc,
                modifier = Modifier.fillMaxWidth()
            ) {
                Icon(Icons.Default.Badge, contentDescription = null)
                Spacer(modifier = Modifier.size(8.dp))
                Text("Non-NFC ID (Pull Data & Photo)")
            }
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                OutlinedButton(onClick = onRetryNfc, modifier = Modifier.weight(1f)) {
                    Text("Retry NFC")
                }
                OutlinedButton(onClick = onRescan, modifier = Modifier.weight(1f)) {
                    Text("Rescan MRZ")
                }
            }
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                OutlinedButton(onClick = onCancel, modifier = Modifier.weight(1f)) {
                    Text("Cancel")
                }
                OutlinedButton(onClick = onManualCheck, modifier = Modifier.weight(1f)) {
                    Text("Check manually")
                }
            }
        }
    }
}

@Composable
@OptIn(ExperimentalMaterial3ExpressiveApi::class)
private fun ValidateContent(
    isLoading: Boolean,
    ceiReadResult: CeiReadResult?,
    validateResult: ValidateResult?,
    errorMessage: String?,
    onRetry: () -> Unit,
    onRegisterTicket: () -> Unit,
    onCosignGuardian: () -> Unit,
    onReturnToIdle: () -> Unit
) {
    if (isLoading) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(24.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            ContainedLoadingIndicator()
            if (ceiReadResult != null) Text("ID check complete. You can lift the card.")
            Text("Checking ticket status…")
        }
        return
    }

    val ticket = validateResult?.ticket
    val needsGuardian = validateResult?.needsGuardian == true

    Card(
        colors = CardDefaults.cardColors(
            containerColor = MaterialTheme.colorScheme.errorContainer
        ),
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(
                    imageVector = Icons.Default.Warning,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.onErrorContainer
                )
                Spacer(modifier = Modifier.size(8.dp))
                Text(
                    text = when {
                        needsGuardian -> "GUARDIAN ACTION REQUIRED"
                        validateResult?.isHttpError == true -> "TICKET LOOKUP FAILED"
                        else -> ticket?.status ?: "BLOCKED"
                    },
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold,
                    color = MaterialTheme.colorScheme.onErrorContainer
                )
            }
            if (ticket != null) {
                ticket.scansToday?.let { Text("Scans today · $it") }
                Text(
                    text = "${ticket.fullName} • ${ticket.passId} (${ticket.tier}, ${ticket.ageBand})",
                    style = MaterialTheme.typography.bodyMedium,
                    fontWeight = FontWeight.Medium,
                    color = MaterialTheme.colorScheme.onErrorContainer
                )
            }
            if (ceiReadResult != null) {
                Text(
                    text = "ID: ${ceiReadResult.summary}",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onErrorContainer
                )
            }
            Text(
                text = validateResult?.reason ?: errorMessage ?: "Guest cannot enter.",
                color = MaterialTheme.colorScheme.onErrorContainer
            )
            if (validateResult?.canRegister == true) {
                Button(onClick = onRegisterTicket, modifier = Modifier.fillMaxWidth()) {
                    Text("Scan ticket QR to add ID")
                }
            }
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                OutlinedButton(onClick = onReturnToIdle, modifier = Modifier.weight(1f)) {
                    Text("Back to home")
                }
                if (validateResult?.isHttpError == true) {
                    Button(
                        onClick = onRetry,
                        modifier = Modifier.weight(1f)
                    ) {
                        Text("Retry")
                    }
                }
                if (needsGuardian) {
                    Button(
                        onClick = onCosignGuardian,
                        colors = ButtonDefaults.buttonColors(
                            containerColor = MaterialTheme.colorScheme.primary
                        ),
                        modifier = Modifier.weight(1f)
                    ) {
                        Text("Co-Sign Guardian")
                    }
                }
            }
        }
    }
}

@Composable
private fun NfcWriteBandContent(
    enrollFace: Boolean,
    onRepair: () -> Unit,
    onRetry: () -> Unit,
    validateResult: ValidateResult?,
    guardianOverride: Boolean,
    errorMessage: String?,
    onCancel: () -> Unit
) {
    val ticket = validateResult?.ticket
    val passId = ticket?.passId ?: ""
    val ageCode = ticket?.ageCode ?: "A"
    val tier = ticket?.tier ?: "GA"

    Card(
        colors = CardDefaults.cardColors(
            containerColor = MaterialTheme.colorScheme.primaryContainer
        ),
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(Icons.Default.Nfc, contentDescription = null)
                Spacer(modifier = Modifier.size(8.dp))
                Text(
                    text = if (errorMessage == null) "Tap NTAG215 Wristband to Bind & Write" else "Writing paused",
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold
                )
            }
            if (ticket != null) {
                if (enrollFace) Text("Includes encrypted face template · Use a formatted NTAG215 or larger.")
                Text("Guest: ${ticket.fullName} (${ticket.ageBand})")
                Text("Pass ID: $passId • Age Code: $ageCode • Tier: $tier")
                if (guardianOverride) {
                    Text(
                        text = "Guardian Co-Sign Override: ENABLED",
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.primary,
                        fontWeight = FontWeight.Bold
                    )
                }
                Text(
                    text = "RAW v2 · UID read from chip · Sponsor space reserved",
                    style = MaterialTheme.typography.bodySmall
                )
            }
            if (!errorMessage.isNullOrBlank()) {
                Text(
                    text = errorMessage,
                    color = MaterialTheme.colorScheme.error,
                    style = MaterialTheme.typography.bodySmall
                )
                Button(onClick = onRepair, modifier = Modifier.fillMaxWidth()) { Text("Inspect or repair wristband") }
                OutlinedButton(onClick = onRetry, modifier = Modifier.fillMaxWidth()) { Text("Retry binding") }
            }
            OutlinedButton(onClick = onCancel, modifier = Modifier.fillMaxWidth()) {
                Text("Cancel")
            }
        }
    }
}

@Composable
private fun BoundConfirmationContent(
    bindResult: BindResult?,
    onNextGuest: () -> Unit
) {
    Card(
        colors = CardDefaults.cardColors(
            containerColor = MaterialTheme.colorScheme.secondaryContainer
        ),
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(Icons.Default.CheckCircle, contentDescription = null)
                Spacer(modifier = Modifier.size(8.dp))
                Text(
                    text = if (bindResult?.ok == true) "Wristband Bound & Written!" else "Bind Status",
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold
                )
            }
            if (bindResult != null) {
                Text("Pass ID: ${bindResult.passId}")
                Text("Tag UID: ${bindResult.wristbandUid}", fontWeight = FontWeight.SemiBold)
                Text("RAW v2 · ${bindResult.bytesWritten} bytes", style = MaterialTheme.typography.bodySmall)
                Text(bindResult.message, style = MaterialTheme.typography.bodyMedium)
            }
            Button(
                onClick = onNextGuest,
                modifier = Modifier.fillMaxWidth()
            ) {
                Text("Next Attendee")
            }
        }
    }
}

@Composable
private fun RegisterTicketContent(
    uiState: CheckInUiState,
    onFormChange: (ceiRef: String, fullName: String, dob: String, tier: String, guardianVerified: Boolean) -> Unit,
    onSubmit: () -> Unit,
    onCancel: () -> Unit
) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .verticalScroll(rememberScrollState()),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        Text(
            text = "Link ticket to document",
            style = MaterialTheme.typography.titleMedium,
            fontWeight = FontWeight.SemiBold
        )
        OutlinedTextField(
            value = uiState.regCeiRef,
            readOnly = true,
            onValueChange = {
                onFormChange(it, uiState.regFullName, uiState.regDob, uiState.regTier, uiState.regGuardianVerified)
            },
            label = { Text("Document number") },
            singleLine = true,
            modifier = Modifier.fillMaxWidth()
        )
        OutlinedTextField(
            value = uiState.regFullName,
            readOnly = uiState.documentCheck != null,
            onValueChange = {
                onFormChange(uiState.regCeiRef, it, uiState.regDob, uiState.regTier, uiState.regGuardianVerified)
            },
            label = { Text("Full Name") },
            singleLine = true,
            modifier = Modifier.fillMaxWidth()
        )
        OutlinedTextField(
            value = uiState.regDob,
            readOnly = uiState.documentCheck != null,
            onValueChange = {
                onFormChange(uiState.regCeiRef, uiState.regFullName, it, uiState.regTier, uiState.regGuardianVerified)
            },
            label = { Text("DOB (YYYY-MM-DD)") },
            singleLine = true,
            modifier = Modifier.fillMaxWidth()
        )
        Text("Scanned ticket: ${uiState.regTicketCode}")
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            listOf("GA", "VIP", "BACKSTAGE").forEach { tierOption ->
                SuggestionChip(
                    onClick = {
                        onFormChange(uiState.regCeiRef, uiState.regFullName, uiState.regDob, tierOption, uiState.regGuardianVerified)
                    },
                    label = { Text(if (uiState.regTier == tierOption) "✓ $tierOption" else tierOption) }
                )
            }
        }
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text("Guardian Verified")
            Switch(
                checked = uiState.regGuardianVerified,
                onCheckedChange = {
                    onFormChange(uiState.regCeiRef, uiState.regFullName, uiState.regDob, uiState.regTier, it)
                }
            )
        }
        if (!uiState.errorMessage.isNullOrBlank()) {
            Text(text = uiState.errorMessage, color = MaterialTheme.colorScheme.error)
        }
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            OutlinedButton(onClick = onCancel, modifier = Modifier.weight(1f)) {
                Text("Cancel")
            }
            Button(
                onClick = onSubmit,
                enabled = !uiState.isLoading,
                modifier = Modifier.weight(1f)
            ) {
                Text(if (uiState.isLoading) "Registering..." else "Register & Bind")
            }
        }
    }
}

@Composable
private fun CameraPermissionRequiredCard(
    onRequestPermission: () -> Unit,
    onCancel: () -> Unit
) {
    Card(modifier = Modifier.fillMaxWidth()) {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Text(
                text = "Camera Permission Required",
                style = MaterialTheme.typography.titleMedium
            )
            Text("Grant camera access to scan ticket QR codes and ID MRZ lines.")
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedButton(onClick = onCancel, modifier = Modifier.weight(1f)) {
                    Text("Cancel")
                }
                Button(onClick = onRequestPermission, modifier = Modifier.weight(1f)) {
                    Text("Grant Camera")
                }
            }
        }
    }
}

@Composable
private fun DocumentCheckContent(
    check: DocumentCheck,
    onChange: (DocumentCheck) -> Unit,
    onConfirm: () -> Unit,
    onCancel: () -> Unit
) {
    Column(
        modifier = Modifier.fillMaxWidth().verticalScroll(rememberScrollState()),
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        Text("Visual document check", style = MaterialTheme.typography.titleMedium)
        Text("Compare the original document with the attendee. NFC verification is unavailable in this mode.")
        DocumentKind.values().toList().chunked(2).forEach { kinds ->
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                kinds.forEach { kind ->
                    androidx.compose.material3.FilterChip(
                        selected = kind == check.kind,
                        onClick = { onChange(check.copy(kind = kind)) },
                        label = { Text(kind.label) }
                    )
                }
            }
        }
        OutlinedTextField(
            value = check.number,
            onValueChange = { onChange(check.copy(number = it)) },
            label = { Text("Document number (include series)") },
            singleLine = true, modifier = Modifier.fillMaxWidth()
        )
        OutlinedTextField(
            value = check.name,
            onValueChange = { onChange(check.copy(name = it)) },
            label = { Text("Full name") },
            singleLine = true, modifier = Modifier.fillMaxWidth()
        )
        OutlinedTextField(
            value = check.dob,
            onValueChange = { onChange(check.copy(dob = it)) },
            label = { Text("Date of birth (YYYY-MM-DD)") },
            isError = check.dob.length >= 10 &&
                !check.hasValidDob(),
            singleLine = true, modifier = Modifier.fillMaxWidth()
        )
        Row(verticalAlignment = Alignment.CenterVertically) {
            androidx.compose.material3.Checkbox(
                checked = check.confirmed,
                onCheckedChange = { onChange(check.copy(confirmed = it)) }
            )
            Text("I checked the photo, details and expiry date.")
        }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            OutlinedButton(onClick = onCancel) { Text("Cancel") }
            Button(onClick = onConfirm, enabled = check.isValid()) { Text("Continue") }
        }
    }
}
