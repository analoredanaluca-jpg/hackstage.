package com.example.memelcscanare

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Badge
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.Nfc
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ContainedLoadingIndicator
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.SuggestionChip
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.LifecycleResumeEffect
import com.example.scannermemelc.DeveloperTools
import com.example.scannermemelc.GateAction
import com.example.scannermemelc.GateHeader
import com.example.scannermemelc.ToolsButton
import com.example.scannermemelc.ui.theme.GateButton
import com.example.scannermemelc.ui.theme.ScanGreen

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
    onOpenCache: () -> Unit,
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
    val home = uiState.state == CheckInState.IDLE
    var tools by rememberSaveable { mutableStateOf(false) }
    if (home) {
        LifecycleResumeEffect(uiState.apiBaseUrl, hasLocalNetworkPermission) {
            if (hasLocalNetworkPermission) onCheckHealth()
            onPauseOrDispose { }
        }
    }
    if (home && tools) {
        DeveloperTools(
            server = uiState.apiBaseUrl,
            version = uiState.serverVersion,
            onSave = onApiBaseUrlChange,
            onCache = onOpenCache,
            onRepair = onRepair,
            onTestMrz = onFillTestMrz,
            onBack = { tools = false }
        )
        return
    }
    Column(
        modifier = modifier.widthIn(max = 520.dp).fillMaxSize().imePadding()
            .then(if (home) Modifier.verticalScroll(rememberScrollState()) else Modifier)
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        if (home) {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text("Hackstage Gate", style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Bold)
                    val mismatch = uiState.serverVersion?.isCompatible == false
                    Text(
                        if (!hasLocalNetworkPermission) "Local network access off" else when (uiState.apiHealthy) {
                            true -> when {
                                mismatch -> "Version mismatch"
                                !uiState.apiBaseUrl.startsWith("https://") -> "Online · Photos require HTTPS"
                                else -> "Online"
                            }
                            false -> "Offline · Check connection"
                            null -> "Connecting…"
                        },
                        style = MaterialTheme.typography.labelMedium,
                        color = when {
                            mismatch || uiState.apiHealthy == false -> MaterialTheme.colorScheme.error
                            uiState.apiHealthy == true -> ScanGreen
                            else -> MaterialTheme.colorScheme.onSurfaceVariant
                        }
                    )
                }
                ToolsButton { tools = true }
            }
        } else {
            GateHeader(if (tools) "Quick Test MRZ" else "Guest check-in", onBack = onBack)
        }
        if (home && hasLocalNetworkPermission &&
            (uiState.apiHealthy == false || uiState.serverVersion?.isCompatible == false)
        ) {
            Card(
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.errorContainer),
                shape = MaterialTheme.shapes.large,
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
                            if (uiState.apiHealthy == false) "Check-in needs a connection. The scanner can use saved tickets."
                            else uiState.serverVersion?.detail.orEmpty(),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onErrorContainer
                        )
                    }
                    androidx.compose.material3.TextButton(onClick = onCheckHealth) { Text("Retry") }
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
                    text = "Allow local network access to reach the gate server.",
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
                    onStartIdMrzScan()
                    if (!hasCameraPermission) onRequestCameraPermission()
                },
                onStartManualLookup = onStartManualLookup,
                onOpenScanner = onOpenScanner,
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
                if (tools) Text("Sample ID · This cannot unlock a real card.", color = MaterialTheme.colorScheme.primary)
                CeiNfcContent(
                    mrzData = uiState.mrzData,
                    status = ceiStatus,
                    onRescan = { tools = false; onStartIdMrzScan() },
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
    onStartIdMrzScan: () -> Unit,
    onStartManualLookup: () -> Unit,
    onOpenScanner: () -> Unit,
    onStartDocumentCheck: () -> Unit
) {
    val colors = MaterialTheme.colorScheme
    Card(
        colors = CardDefaults.cardColors(containerColor = colors.primaryContainer),
        shape = MaterialTheme.shapes.extraLarge
    ) {
        Column(Modifier.fillMaxWidth().padding(20.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Text("Guest check-in", style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Bold)
            Text("Start with the guest’s ID. Scan the ticket QR only when prompted.",
                style = MaterialTheme.typography.bodyMedium)
            GateButton(onClick = onStartIdMrzScan, modifier = Modifier.fillMaxWidth()) {
                Icon(Icons.Default.Badge, null)
                Spacer(Modifier.size(10.dp))
                Text("Scan ID", style = MaterialTheme.typography.titleMedium)
            }
            OutlinedButton(onClick = onStartDocumentCheck, modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp)) {
                Icon(Icons.Default.Edit, null, Modifier.size(18.dp), tint = colors.onPrimaryContainer)
                Spacer(Modifier.size(8.dp))
                Text("Check a document manually", color = colors.onPrimaryContainer)
            }
        }
    }
    GateAction(Icons.Default.Search, "Ticket lookup", "Find a guest by name, code or ID", onStartManualLookup)
    Text("Entry & exit", style = MaterialTheme.typography.labelLarge, color = colors.primary,
        modifier = Modifier.padding(top = 8.dp))
    GateAction(Icons.Default.Nfc, "Wristband scanner", "Scan in, scan out or add a brand stamp", onOpenScanner)
}

@Composable
internal fun PrecheckedIdContent(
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
    val query = input.trim()
    val matches = remember(tickets, query) {
        if (query.isEmpty()) tickets else tickets.filter {
            it.fullName.contains(query, ignoreCase = true) || it.passId.contains(query, ignoreCase = true) ||
                it.ticketCode.contains(query, ignoreCase = true) || it.ceiRef.contains(query, ignoreCase = true)
        }
    }
    val focus = LocalFocusManager.current
    LazyColumn(
        modifier = modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        item {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text(
                    text = "Find a prechecked guest",
                    style = MaterialTheme.typography.titleMedium
                )
                OutlinedTextField(
                    value = input,
                    onValueChange = onInputChange,
                    label = { Text("Guest name, ticket code, pass ID or CEI") },
                    keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                    keyboardActions = KeyboardActions(onSearch = {
                        if (query.isNotEmpty() && matches.none { it.fullName.contains(query, ignoreCase = true) }) {
                            onSubmit()
                        } else {
                            focus.clearFocus()
                        }
                    }),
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
                    Button(onClick = onSubmit, enabled = query.isNotEmpty(), modifier = Modifier.weight(1f)) {
                        Text("Check code")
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
                } else if (matches.isNotEmpty()) {
                    Text(
                        text = "Select a guest to check the ticket",
                        style = MaterialTheme.typography.labelMedium
                    )
                } else {
                    Text("No matching guests in the list. Enter a code or ID to check the server.",
                        style = MaterialTheme.typography.bodyMedium)
                }
            }
        }
        if (!isLoadingTickets) {
            items(matches, key = { it.passId }) { ticket ->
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
                Text("Continue without NFC")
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
        modifier = Modifier.fillMaxWidth().verticalScroll(rememberScrollState())
    ) {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(Icons.Default.Nfc, contentDescription = null)
                Spacer(modifier = Modifier.size(8.dp))
                Text(
                    text = if (errorMessage == null) "Hold the NTAG215 wristband still" else "Writing paused",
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
                    text = "Keep the band against the phone until the write is verified.",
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
        Row(
            Modifier.fillMaxWidth().heightIn(min = 48.dp).toggleable(
                value = check.confirmed, role = Role.Checkbox,
                onValueChange = { onChange(check.copy(confirmed = it)) }
            ),
            verticalAlignment = Alignment.CenterVertically
        ) {
            androidx.compose.material3.Checkbox(checked = check.confirmed, onCheckedChange = null)
            Spacer(Modifier.size(12.dp))
            Text("I checked the photo, details and expiry date.")
        }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            OutlinedButton(onClick = onCancel) { Text("Cancel") }
            Button(onClick = onConfirm, enabled = check.isValid()) { Text("Continue") }
        }
    }
}
