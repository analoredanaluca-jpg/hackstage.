package com.example.memelcscanare

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.shape.RoundedCornerShape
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
import androidx.compose.material.icons.filled.Wifi
import androidx.compose.material.icons.filled.WifiOff
import androidx.compose.material3.Surface
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.Nfc
import androidx.compose.material.icons.filled.QrCodeScanner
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
    onPhotoMatch: (ByteArray?, Boolean) -> Unit,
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
                }
                ToolsButton { tools = true }
            }
        } else {
            val title = when (uiState.state) {
                CheckInState.ID_MRZ_SCAN -> "Scan ID"
                CheckInState.ID_CHIP_READ -> if (tools) "Quick Test MRZ" else "Read ID chip"
                CheckInState.DOCUMENT_CHECK -> "Check document"
                CheckInState.MANUAL_LOOKUP -> "Ticket lookup"
                CheckInState.TICKET_QR_SCAN -> "Scan ticket"
                CheckInState.REGISTER_TICKET -> "Register guest"
                CheckInState.DB_CHECK -> "Ticket status"
                CheckInState.PHOTO_REVIEW -> "Confirm identity"
                CheckInState.BRACELET_WRITE -> "Issue wristband"
                CheckInState.BOUND_CONFIRMATION -> "Check-in complete"
                CheckInState.IDLE -> "Guest check-in"
            }
            GateHeader(title, enabled = !uiState.bandWrite.busy, onBack = onBack)
        }
        if (home) {
            GateConnection(
                state = uiState,
                allowed = hasLocalNetworkPermission,
                onAllow = onRequestLocalNetworkPermission,
                onRetry = onCheckHealth
            )
        } else if (!hasLocalNetworkPermission && !uiState.bandWrite.busy &&
            uiState.bandWrite !is BandWrite.Verify && uiState.state != CheckInState.BOUND_CONFIRMATION
        ) {
            OutlinedButton(onClick = onRequestLocalNetworkPermission, modifier = Modifier.fillMaxWidth()) {
                Text("Allow local network access")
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

            CheckInState.BRACELET_WRITE, CheckInState.BOUND_CONFIRMATION -> BandWriteContent(
                state = uiState,
                onRepair = onRepair,
                onRetry = onRetryNfc,
                onClose = onResetToIdle
            )
        }
    }
}

@Composable
internal fun GateConnection(state: CheckInUiState, allowed: Boolean, onAllow: () -> Unit, onRetry: () -> Unit) {
    val colors = MaterialTheme.colorScheme
    val offline = !allowed || state.apiHealthy == false
    val mismatch = state.serverVersion?.isCompatible == false
    val message = when {
        !allowed -> "Allow network access to check in guests."
        offline -> "Offline. Only saved tickets are available."
        mismatch -> requireNotNull(state.serverVersion).detail
        state.apiHealthy == null -> "Connecting to server…"
        !state.apiBaseUrl.startsWith("https://") -> "Online · Photos require HTTPS"
        else -> "Connected to gate server"
    }
    val tint = when {
        offline || mismatch -> colors.onErrorContainer
        state.apiHealthy == true -> ScanGreen
        else -> colors.onSurfaceVariant
    }
    Surface(
        color = if (offline || mismatch) colors.errorContainer else colors.background,
        shape = MaterialTheme.shapes.medium
    ) {
        Row(
            Modifier.fillMaxWidth().padding(horizontal = if (offline || mismatch) 12.dp else 0.dp, vertical = 4.dp),
            verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Icon(if (offline) Icons.Default.WifiOff else Icons.Default.Wifi, null, tint = tint)
            Text(message, Modifier.weight(1f), color = tint, style = MaterialTheme.typography.labelLarge)
            if (offline || mismatch) {
                Button(onClick = if (allowed) onRetry else onAllow) { Text(if (allowed) "Retry" else "Allow") }
            }
        }
    }
}

@Composable
internal fun IdleContent(
    onStartIdMrzScan: () -> Unit,
    onStartManualLookup: () -> Unit,
    onOpenScanner: () -> Unit,
    onStartDocumentCheck: () -> Unit
) {
    val colors = MaterialTheme.colorScheme
    val shape = RoundedCornerShape(20.dp)
    Surface(shape = shape, border = BorderStroke(1.dp, colors.outlineVariant)) {
        Column(Modifier.fillMaxWidth().padding(18.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Text("Check in a guest", style = MaterialTheme.typography.titleLarge)
            Text("Start with their ID to issue a wristband.", color = colors.onSurfaceVariant)
            GateButton(onClick = onStartIdMrzScan, modifier = Modifier.fillMaxWidth()) {
                Icon(Icons.Default.Badge, null)
                Spacer(Modifier.size(10.dp))
                Text("Scan ID", style = MaterialTheme.typography.titleMedium)
            }
            OutlinedButton(
                onClick = onStartDocumentCheck, shape = RoundedCornerShape(16.dp),
                modifier = Modifier.fillMaxWidth().heightIn(min = 52.dp)
            ) {
                Icon(Icons.Default.Edit, null, Modifier.size(20.dp))
                Spacer(Modifier.size(8.dp))
                Text("Enter ID manually")
            }
        }
    }
    Surface(shape = shape, border = BorderStroke(1.dp, colors.outlineVariant)) {
        Column(Modifier.fillMaxWidth().padding(18.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Text("Entry and exit", style = MaterialTheme.typography.titleLarge)
            Text("Check an existing wristband or add a brand stamp.", color = colors.onSurfaceVariant)
            Button(
                onClick = onOpenScanner, modifier = Modifier.fillMaxWidth().heightIn(min = 60.dp),
                shape = RoundedCornerShape(16.dp),
                colors = ButtonDefaults.buttonColors(containerColor = colors.secondary, contentColor = colors.onSecondary)
            ) {
                Icon(Icons.Default.Nfc, null)
                Spacer(Modifier.size(10.dp))
                Text("Scan wristband", style = MaterialTheme.typography.titleMedium)
            }
        }
    }
    GateAction(Icons.Default.Search, "Ticket lookup", "Search by name, code or ID", onStartManualLookup)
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
            if (ceiReadResult?.chipRead == true) Text("ID read. You can lift the card.")
            Text("Checking ticket status…")
        }
        return
    }

    val ticket = validateResult?.ticket
    val needsGuardian = validateResult?.needsGuardian == true
    val canRegister = validateResult?.canRegister == true
    val color = if (canRegister) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.errorContainer

    Card(
        colors = CardDefaults.cardColors(
            containerColor = color
        ),
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(
                    imageVector = if (canRegister) Icons.Default.QrCodeScanner else Icons.Default.Warning,
                    contentDescription = null
                )
                Spacer(modifier = Modifier.size(8.dp))
                Text(
                    text = when {
                        canRegister -> "No matching ticket"
                        needsGuardian -> "Guardian confirmation required"
                        validateResult?.isHttpError == true -> "Couldn’t check the ticket"
                        ticket?.wristbandUid != null -> "Wristband already linked"
                        else -> ticket?.status ?: "Check-in unavailable"
                    },
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold
                )
            }
            if (ticket != null) {
                ticket.scansToday?.let { Text("Scans today · $it") }
                Text(
                    text = "${ticket.fullName} • ${ticket.passId} (${ticket.tier}, ${ticket.ageBand})",
                    style = MaterialTheme.typography.bodyMedium,
                    fontWeight = FontWeight.Medium
                )
            }
            if (ceiReadResult != null) {
                Text(
                    text = "ID: ${ceiReadResult.summary}",
                    style = MaterialTheme.typography.bodySmall
                )
            }
            Text(
                text = validateResult?.reason ?: errorMessage ?: "Guest cannot enter."
            )
            if (canRegister) {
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
                if (!canRegister && validateResult?.isHttpError == true) {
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
            text = "Check the document details before linking this ticket. You’ll issue the wristband after the identity check.",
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
            readOnly = uiState.documentCheck != null || uiState.ceiReadResult?.chipRead == true,
            onValueChange = {
                onFormChange(uiState.regCeiRef, it, uiState.regDob, uiState.regTier, uiState.regGuardianVerified)
            },
            label = { Text("Full Name") },
            singleLine = true,
            modifier = Modifier.fillMaxWidth()
        )
        OutlinedTextField(
            value = uiState.regDob,
            readOnly = uiState.documentCheck != null || uiState.ceiReadResult?.chipRead == true,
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
                Text(if (uiState.isLoading) "Registering…" else "Link ticket")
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
        Text("Compare the original document with the guest. This check skips the NFC chip.")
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
