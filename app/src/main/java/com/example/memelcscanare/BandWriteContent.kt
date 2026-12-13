package com.example.memelcscanare

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Nfc
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.runtime.key
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.example.memelcscanare.BandWrite.Verify.Reason
import com.example.scannermemelc.ui.theme.GateButton
import com.example.scannermemelc.ui.theme.ScanGreen

private fun BandWrite.Verify.instructions(): String = when {
    readerOff -> "Enable NFC, then resume verification with the original wristband."
    reason == Reason.WrongBand -> "That was a different band. Remove it and tap the original wristband."
    reason == Reason.Unreadable -> "The phone couldn’t read the ticket. Lift the band and tap again. If this keeps happening, inspect the band."
    reason == Reason.Mismatch -> "The ticket on this band doesn’t match the one issued. Keep the band and inspect it before handing it out."
    reason == Reason.FirstFormat -> "A new band needs a second read. Lift it away from the phone, then tap it again."
    else -> "The ticket may already be on the band. Lift it away from the phone, then tap it again."
}

@Composable
internal fun BandWriteContent(
    state: CheckInUiState,
    onRepair: () -> Unit,
    onRetry: () -> Unit,
    onClose: () -> Unit
) {
    val step = state.bandWrite
    val ticket = state.validateResult?.ticket
    val colors = MaterialTheme.colorScheme
    val mismatch = step is BandWrite.Verify && step.reason == Reason.Mismatch
    val warning = step is BandWrite.Stopped || mismatch
    val title = when (step) {
        BandWrite.Ready -> "Tap a blank wristband"
        BandWrite.Linking -> "Linking ticket…"
        is BandWrite.Writing -> "Writing and checking…"
        is BandWrite.Verify -> when {
            step.readerOff -> "Verification paused"
            mismatch -> "Ticket mismatch"
            else -> "Tap the same band to verify"
        }
        is BandWrite.Stopped -> if (step.canRetry) "Write hasn’t started" else "Check the wristband"
        is BandWrite.Verified -> "Wristband verified"
    }
    val instruction = when (step) {
        BandWrite.Ready -> if (state.faceTemplate == null && state.selectedRevision == null) {
            "Hold one blank NTAG215 against the back of the phone. Keep it still until prompted."
        } else {
            "Use a formatted NTAG215 or larger for face enrollment. Keep it still against the phone."
        }
        BandWrite.Linking -> "Keep the band still while the server checks in the guest."
        is BandWrite.Writing -> "Ticket linked. Keep holding the band against the phone."
        is BandWrite.Verify -> step.instructions()
        is BandWrite.Stopped -> step.message
        is BandWrite.Verified -> "You can lift the band and give it to the guest."
    }
    val scroll = key(step) { rememberScrollState() }
    Column(
        Modifier.fillMaxWidth().verticalScroll(scroll),
        verticalArrangement = Arrangement.spacedBy(16.dp)
    ) {
        Card(
            modifier = Modifier.fillMaxWidth(),
            shape = MaterialTheme.shapes.extraLarge,
            colors = CardDefaults.cardColors(containerColor = when {
                warning -> colors.errorContainer
                step is BandWrite.Verified -> ScanGreen.copy(alpha = 0.12f)
                else -> colors.primaryContainer
            })
        ) {
            Column(Modifier.padding(20.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                when {
                    step is BandWrite.Verified -> Icon(Icons.Default.CheckCircle, null, Modifier.size(40.dp), tint = ScanGreen)
                    warning -> Icon(Icons.Default.Warning, null, Modifier.size(36.dp))
                    else -> Icon(Icons.Default.Nfc, null, Modifier.size(36.dp))
                }
                Text(title, style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Bold)
                Text(instruction, style = MaterialTheme.typography.bodyLarge)
                if (step.busy) LinearProgressIndicator(Modifier.fillMaxWidth())
                if (step is BandWrite.Verify) {
                    HorizontalDivider()
                    Text("Ticket linked · Verification only", style = MaterialTheme.typography.labelLarge)
                    Text("This tap won’t write to the band or check the guest in again.",
                        style = MaterialTheme.typography.bodyMedium)
                }
            }
        }
        Column(Modifier.padding(horizontal = 8.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            val name = ticket?.fullName.orEmpty().ifBlank { state.ceiReadResult?.fullName.orEmpty() }
            if (name.isNotBlank()) Text(name, style = MaterialTheme.typography.titleLarge)
            val pass = ticket?.passId.orEmpty().ifBlank { state.scannedQuery }
            val age = when (ticket?.ageBand) {
                "ADULT_18_PLUS" -> "Adult (18+)"
                "MINOR_15_17" -> "Minor (15–17)"
                "UNDER_15" -> "Under 15"
                else -> ticket?.ageBand
            }
            Text(listOfNotNull(pass, ticket?.tier, age).filter { it.isNotBlank() }.joinToString(" · "))
            if (state.guardianOverride) Text("Guardian co-sign confirmed", style = MaterialTheme.typography.labelLarge)
            val uid = when (step) {
                is BandWrite.Writing -> step.band.uid
                is BandWrite.Verify -> step.band.uid
                is BandWrite.Verified -> step.result.wristbandUid
                else -> null
            }
            if (uid != null) Text("Band ID · $uid", style = MaterialTheme.typography.bodyMedium)
            if (step is BandWrite.Verified) {
                Text("RAW v2 · ${step.result.bytesWritten} bytes", style = MaterialTheme.typography.bodySmall,
                    color = colors.onSurfaceVariant)
            }
        }
        when (step) {
            is BandWrite.Verified -> GateButton(onClick = onClose, modifier = Modifier.fillMaxWidth()) {
                Text("Next guest")
            }
            is BandWrite.Verify, is BandWrite.Stopped -> {
                val retry = (step is BandWrite.Verify && step.readerOff) ||
                    (step is BandWrite.Stopped && step.canRetry)
                if (retry) {
                    GateButton(onClick = onRetry, modifier = Modifier.fillMaxWidth()) {
                        Text(if (step is BandWrite.Verify) "Resume verification" else "Try again")
                    }
                }
                if (mismatch || (step is BandWrite.Stopped && !step.canRetry)) {
                    GateButton(onClick = onRepair, modifier = Modifier.fillMaxWidth()) {
                        Text("Inspect or repair wristband")
                    }
                } else {
                    OutlinedButton(onClick = onRepair, modifier = Modifier.fillMaxWidth()) {
                        Text("Inspect or repair wristband")
                    }
                }
                TextButton(onClick = onClose, modifier = Modifier.align(Alignment.CenterHorizontally)) {
                    Text(if (step is BandWrite.Verify) "Leave without verifying" else "Back to home")
                }
            }
            BandWrite.Ready -> OutlinedButton(onClick = onClose, modifier = Modifier.fillMaxWidth()) {
                Text("Cancel")
            }
            else -> Unit
        }
    }
}
