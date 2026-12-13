package com.example.memelcscanare

import android.nfc.FormatException
import android.nfc.NfcAdapter
import android.nfc.Tag
import android.nfc.tech.Ndef
import android.nfc.tech.NdefFormatable
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.lifecycle.lifecycleScope
import androidx.navigationevent.NavigationEventInfo
import androidx.navigationevent.compose.NavigationBackHandler
import androidx.navigationevent.compose.rememberNavigationEventState
import com.example.scannermemelc.DEFAULT_SERVER
import com.example.scannermemelc.GateHeader
import com.example.scannermemelc.ToolColumn
import com.example.scannermemelc.ui.theme.GateButton
import com.example.scannermemelc.ui.theme.ScanGreen
import com.example.scannermemelc.ui.theme.ScannerMemelcTheme
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

class BandRepairActivity : ComponentActivity() {
    private val adapter by lazy { NfcAdapter.getDefaultAdapter(this) }
    private val standby by lazy { NfcStandby(this) }
    private val server by lazy { getSharedPreferences("scanner", MODE_PRIVATE).getString("server", null) ?: DEFAULT_SERVER }
    private var report by mutableStateOf<BandReport?>(null)
    private var details by mutableStateOf("")
    private var waiting by mutableStateOf(false)
    private var busy by mutableStateOf(false)
    private var clearingMode by mutableStateOf(false)
    private var confirmClear by mutableStateOf(false)
    private var timeout: Job? = null
    @Volatile private var session = 0

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContent {
            ScannerMemelcTheme {
                NavigationBackHandler(
                    state = rememberNavigationEventState(NavigationEventInfo.None),
                    isBackEnabled = busy,
                    onBackCompleted = { if (!busy) finish() }
                )
                if (confirmClear) {
                    AlertDialog(
                        onDismissRequest = { confirmClear = false },
                        title = { Text("Clear & format card to 0?") },
                        text = {
                            Text(
                                "Erases all user data on the card to 0, formats it as blank, and clears any active server binding for its UID so you can reencode it with a new ID."
                            )
                        },
                        confirmButton = {
                            Button(
                                onClick = { confirmClear = false; arm(null, clear = true) },
                                colors = ButtonDefaults.buttonColors(
                                    containerColor = MaterialTheme.colorScheme.error,
                                    contentColor = MaterialTheme.colorScheme.onError
                                )
                            ) {
                                Text("Clear card")
                            }
                        },
                        dismissButton = {
                            TextButton(onClick = { confirmClear = false }) { Text("Cancel") }
                        }
                    )
                }
                Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
                    ToolColumn {
                        GateHeader("Repair wristband", enabled = !busy) { finish() }
                        val result = report
                        val plan = result?.plan
                        if (!waiting && !busy && result == null) {
                            Text("Inspect the band to sync a queued face encoding or repair the ticket. Review the pass before writing.")
                        }
                        Card(shape = RoundedCornerShape(20.dp),
                            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainer)) {
                            Column(Modifier.fillMaxWidth().padding(20.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                                if (busy || waiting) LinearProgressIndicator(Modifier.fillMaxWidth())
                                Text(when {
                                    busy -> "Keep the band still against the phone…"
                                    waiting && clearingMode -> "Tap the wristband to clear all data to 0 and format it."
                                    waiting && plan != null -> "Tap the same band again and hold it still to repair."
                                    waiting -> "Tap one wristband to inspect it."
                                    result != null -> result.detail
                                    else -> "Inspection leaves the card and scan count unchanged."
                                }, color = if (result?.verified == true) ScanGreen else MaterialTheme.colorScheme.onSurface)
                                if (details.isNotBlank() && !waiting && !busy) {
                                    Text(details, style = MaterialTheme.typography.bodySmall)
                                }
                                if (plan != null && !waiting && !busy) {
                                    Text("Pass ${plan.binding.passId}", style = MaterialTheme.typography.titleMedium)
                                    val used = plan.replacement.byteArrayLength
                                    if (plan.original != null && plan.original.byteArrayLength > used) {
                                        Text("Save ${plan.original.byteArrayLength - used} bytes", color = ScanGreen)
                                    }
                                    Text("Lift the band first. Confirm only if this is the correct pass.")
                                }
                            }
                        }
                        if (!waiting && !busy) {
                            if (plan != null) {
                                GateButton(onClick = { arm(plan) }, modifier = Modifier.fillMaxWidth()) {
                                    Text(if (plan.binding.staged) "Confirm face sync" else "Confirm repair")
                                }
                            }
                            if (plan == null) {
                                GateButton(onClick = { arm(null) }, modifier = Modifier.fillMaxWidth()) {
                                    Text(if (result == null) "Inspect" else "Inspect again")
                                }
                            } else {
                                OutlinedButton(onClick = { arm(null) }, modifier = Modifier.fillMaxWidth()) {
                                    Text("Inspect again")
                                }
                            }
                            HorizontalDivider(Modifier.padding(vertical = 8.dp))
                            Text("Reset for reuse", style = MaterialTheme.typography.titleMedium)
                            Text("Clearing erases the entire card and removes its active server binding.",
                                style = MaterialTheme.typography.bodyMedium)
                            OutlinedButton(
                                onClick = { confirmClear = true },
                                modifier = Modifier.fillMaxWidth(),
                                colors = ButtonDefaults.outlinedButtonColors(contentColor = MaterialTheme.colorScheme.error)
                            ) {
                                Text("Clear & format to 0")
                            }
                        } else if (waiting) {
                            OutlinedButton(onClick = { stopReader(); standby.enter() }, modifier = Modifier.fillMaxWidth()) {
                                Text("Cancel")
                            }
                        }
                    }
                }
            }
        }
    }

    override fun onResume() {
        super.onResume()
        standby.enter()
    }

    private fun stopReader() {
        session++
        timeout?.cancel()
        if (waiting || busy) runCatching { adapter?.disableReaderMode(this) }
        waiting = false
        busy = false
        clearingMode = false
    }

    override fun onPause() {
        if (waiting || busy || report?.plan != null) report = BandReport("Session paused. Inspect the band again.")
        stopReader()
        standby.leave()
        super.onPause()
    }

    private fun arm(approved: RepairPlan?, clear: Boolean = false) {
        if (waiting || busy) return
        if (approved == null) {
            report = null
            details = ""
        }
        val nfc = adapter
        if (nfc == null || !nfc.isEnabled) {
            report = BandReport("NFC unavailable. Enable NFC on a compatible phone and try again.")
            return
        }
        val token = ++session
        standby.leave()
        clearingMode = clear
        waiting = true
        try {
            nfc.enableReaderMode(this, { tag ->
                runOnUiThread {
                    if (token == session && waiting && hasWindowFocus()) process(tag, approved, clear, token)
                }
            }, NfcAdapter.FLAG_READER_NFC_A or NfcAdapter.FLAG_READER_NFC_B or
                NfcAdapter.FLAG_READER_NO_PLATFORM_SOUNDS, null)
            timeout = lifecycleScope.launch {
                delay(30_000)
                if (token == session && waiting) {
                    stopReader()
                    standby.enter()
                    report = BandReport("No card detected. Check the antenna position or try another band.")
                }
            }
        } catch (_: RuntimeException) {
            stopReader()
            standby.enter()
            report = BandReport("Cannot start NFC. Check device settings and try again.")
        }
    }

    private fun process(tag: Tag, approved: RepairPlan?, clear: Boolean, token: Int) {
        timeout?.cancel()
        waiting = false
        busy = true
        val ndef = Ndef.get(tag)
        val uid = tag.bandUid()
        details = "UID ${uid.ifEmpty { "unavailable" }}\n" + when {
            ndef != null -> {
                val access = if (ndef.isWritable) "Writable" else "Read-only"
                val status = localBandStatus(uid, ndef.cachedNdefMessage)
                "${ndef.type} · ${ndef.maxSize} bytes · $access\n$status"
            }
            NdefFormatable.get(tag) != null -> "Unformatted · Can be formatted"
            else -> "No NDEF support detected"
        }
        lifecycleScope.launch {
            val result = withContext(Dispatchers.IO) {
                try {
                    if (clear) {
                        clearAndFormatBand(tag, server) { session == token }
                    } else {
                        serviceBand(tag, server, approved) { session == token }
                    }
                } catch (e: BandProblem) {
                    BandReport(e.message.orEmpty())
                } catch (_: FormatException) {
                    BandReport("Damaged NDEF data. Cannot safely preserve the records. Replace the band.")
                } catch (_: Exception) {
                    BandReport("Could not verify the card. Lift it, inspect again and hold it still. Replace it if this repeats.")
                }
            }
            if (session == token) {
                stopReader()
                standby.enter()
                if (clear && result.verified) {
                    details = "UID ${uid.ifEmpty { "unavailable" }}\nBlank NDEF · Cleared to 0"
                } else if (approved != null) {
                    details = "UID $uid"
                }
                report = result
            }
        }
    }
}
