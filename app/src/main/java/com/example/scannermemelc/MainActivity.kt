package com.example.scannermemelc

import android.media.AudioManager
import android.media.ToneGenerator
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import android.net.NetworkRequest
import android.nfc.NfcAdapter
import android.nfc.NfcManager
import android.nfc.Tag
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.os.VibrationAttributes
import android.os.VibrationEffect
import android.os.Vibrator
import android.os.VibratorManager
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.ui.draw.clip
import com.example.scannermemelc.ui.theme.ScanGreen
import com.example.scannermemelc.ui.theme.ScannerColors
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.remember
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.painter.BitmapPainter
import com.example.memelcscanare.loadPhotos
import com.example.memelcscanare.NfcStandby
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.painter.Painter
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.lifecycleScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.coroutines.delay
import android.os.SystemClock
import kotlinx.coroutines.isActive
import kotlinx.coroutines.withContext
import com.example.scannermemelc.ui.theme.ScannerMemelcTheme

private val sampleTicket = TicketHolder("Mihail Eminovici", "PASS-0001", "Standard (demo)")

data class TicketHolder(val name: String, val passId: String, val ticketType: String)

enum class ScanStatus(val description: Int, val tint: Color) {
    Paused(R.string.nfc_paused, ScannerColors.onSurfaceVariant),
    Waiting(R.string.nfc_waiting, ScannerColors.onSurfaceVariant),
    Success(R.string.nfc_success, ScanGreen),
    Loading(R.string.loading, ScannerColors.primary),
    Active(R.string.active, ScanGreen),
    Guardian(R.string.guardian, ScannerColors.error),
    Denied(R.string.denied, ScannerColors.error),
    Unknown(R.string.unknown, ScannerColors.error),
    ServerError(R.string.server_error, ScannerColors.error),
    Offline(R.string.offline, ScannerColors.error),
    InvalidResponse(R.string.invalid_response, ScannerColors.error),
    Failure(R.string.nfc_failure, ScannerColors.error),
    Disabled(R.string.nfc_disabled, ScannerColors.onSurfaceVariant),
    Unavailable(R.string.nfc_missing, ScannerColors.onSurfaceVariant)
}

private const val readerFlags = NfcAdapter.FLAG_READER_NFC_A or
    NfcAdapter.FLAG_READER_NFC_B or NfcAdapter.FLAG_READER_NFC_F or
    NfcAdapter.FLAG_READER_NFC_V or NfcAdapter.FLAG_READER_NFC_BARCODE

class MainActivity : ComponentActivity() {
    private val networkPermission = registerForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        if (granted) startSync()
    }
    private val adapter by lazy { getSystemService(NfcManager::class.java)?.defaultAdapter }
    private val status = mutableStateOf(ScanStatus.Waiting)
    private var photo by mutableStateOf<Painter?>(null)
    private var photoStatus by mutableStateOf("")
    private var counting by mutableStateOf(false)
    private var scansToday by mutableStateOf<Int?>(null)
    private val ticket = mutableStateOf<TicketHolder?>(null)
    private val preferences by lazy { getSharedPreferences("scanner", MODE_PRIVATE) }
    private var currentLookup: Job? = null
    private var syncJob: Job? = null
    private var syncFailed by mutableStateOf(false)
    private var online by mutableStateOf<Boolean?>(null)
    private val refreshRequests = Channel<Unit>(Channel.CONFLATED)
    private val retryScan = Channel<Unit>(Channel.CONFLATED)
    private var cachedCount by mutableStateOf<Int?>(null)
    private val cacheFile by lazy { java.io.File(noBackupFilesDir, "tickets.zip") }
    private val api get() = FestivalApi(preferences.getString("server", null) ?: DEFAULT_SERVER, cacheFile)
    private var cachePaused by mutableStateOf(false)
    private var clearing by mutableStateOf(false)
    private var clearFailed by mutableStateOf(false)

    private fun changeCache() {
        if (clearing) return
        resetTicket()
        clearFailed = false
        if (cachePaused) {
            cachePaused = false
            startSync()
            return
        }
        syncJob?.cancel()
        clearing = true
        val source = api
        lifecycleScope.launch {
            val deleted = withContext(Dispatchers.IO) { source.clearCache() }
            cachePaused = deleted
            clearFailed = !deleted
            clearing = false
            startSync()
        }
    }
    private val connectivity by lazy { getSystemService(ConnectivityManager::class.java) }
    private var started = false
    private val wifi = object : ConnectivityManager.NetworkCallback() {
        override fun onAvailable(network: Network) {
            runOnUiThread {
                if (started) {
                    retryScan.trySend(Unit)
                    refreshRequests.trySend(Unit)
                }
            }
        }
    }


    override fun onStart() {
        super.onStart()
        started = true
        startSync()
        val request = NetworkRequest.Builder().addTransportType(NetworkCapabilities.TRANSPORT_WIFI).build()
        connectivity?.registerNetworkCallback(request, wifi)
    }

    override fun onStop() {
        started = false
        connectivity?.unregisterNetworkCallback(wifi)
        syncJob?.cancel()
        super.onStop()
    }

    private fun startSync() {
        if (!started || clearing) return
        syncJob?.cancel()
        val source = api
        cachedCount = null
        syncFailed = false
        online = null
        syncJob = lifecycleScope.launch {
            launch {
                while (isActive) {
                    val startedAt = SystemClock.elapsedRealtime()
                    val ok = withContext(Dispatchers.IO) { source.healthy() }
                    if (ok && online == false) {
                        retryScan.trySend(Unit)
                        refreshRequests.trySend(Unit)
                    }
                    online = ok
                    delay((5_000L - (SystemClock.elapsedRealtime() - startedAt)).coerceAtLeast(1L))
                }
            }

            cachedCount = withContext(Dispatchers.IO) { source.ticketCount }
            if (cachePaused) return@launch
            // Give the first scan priority on reconnect. An existing download never gates a lookup.
            while (isActive) {
                delay(500L)
                refreshRequests.tryReceive()
                currentLookup?.join()
                val ok = withContext(Dispatchers.IO) { source.sync() }
                cachedCount = withContext(Dispatchers.IO) { source.ticketCount }
                syncFailed = !ok
                if (ok) refreshRequests.tryReceive()
                withTimeoutOrNull(if (ok) 60_000L else 15_000L) { refreshRequests.receive() }
            }
        }
    }

    private var idleStatus = ScanStatus.Waiting
    private var scanTone: ToneGenerator? = null
    private var brandOpen by mutableStateOf(false)
    private var brandBit by mutableStateOf<Int?>(null)
    private var brandResult by mutableStateOf("")
    private var writing by mutableStateOf(false)

    private var reader: NfcAdapter.ReaderCallback? = null

    private val timer = Handler(Looper.getMainLooper())
    private val clearTicket = Runnable { resetTicket() }

    @Suppress("DEPRECATION")
    private fun vibrateOnScan() {
        val vibrator = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            getSystemService(VibratorManager::class.java)?.defaultVibrator
        } else {
            getSystemService(Vibrator::class.java)
        }
        if (vibrator == null || !vibrator.hasVibrator()) return

        val durationMs = 300L
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            // NFC reader feedback is independent of touchscreen haptics.
            val attributes = VibrationAttributes.createForUsage(
                VibrationAttributes.USAGE_HARDWARE_FEEDBACK
            )
            vibrator.vibrate(VibrationEffect.createOneShot(durationMs, 255), attributes)
        } else if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            vibrator.vibrate(VibrationEffect.createOneShot(durationMs, 255))
        } else {
            vibrator.vibrate(durationMs)
        }
    }

    private fun resetTicket() {
        pauseScanning()
        timer.removeCallbacks(clearTicket)
        currentLookup?.cancel()
        currentLookup = null
        ticket.value = null
        photo = null
        photoStatus = ""
        scansToday = null
        counting = false
        status.value = idleStatus
    }

    private fun lookup(input: Lookup) {
        resetTicket()
        retryScan.tryReceive()
        status.value = ScanStatus.Loading
        val source = api
        currentLookup = lifecycleScope.launch {
            val result = source.scan(input, onMatch = { match ->
                ticket.value = match.holder
                status.value = match.status
                counting = match.holder != null
                timer.postDelayed(clearTicket, 10_000L)
                match.holder?.let { holder ->
                    // Keep the cache responsive while the count and thumbnail load independently.
                    photoStatus = "Se încarcă fotografia…"
                    launch {
                        val photos = loadPhotos(applicationContext, source.server, holder.passId)
                        photo = photos.ticket?.let { BitmapPainter(it.asImageBitmap()) }
                        photoStatus = when {
                            photo != null -> ""
                            photos.failed -> photos.message
                            else -> "Fără fotografie"
                        }
                    }
                }
            }) { waitMs ->
                withTimeoutOrNull(waitMs) { retryScan.receive() }
            }
            scansToday = result.scansToday
            counting = false
        }
    }

    private val quiet by lazy { NfcStandby(this) }
    private var firstOpen = true
    private val pauseAfterWait = Runnable {
        pauseScanning()
        if (brandOpen) {
            brandBit = null
            brandResult = "Timed out. Enable writing to try again."
        } else status.value = ScanStatus.Paused
    }

    private fun pauseScanning() {
        timer.removeCallbacks(pauseAfterWait)
        if (reader != null) {
            reader = null
            runCatching { adapter?.disableReaderMode(this) }
        }
        quiet.enter()
    }

    override fun onResume() {
        super.onResume()
        idleStatus = when {
            adapter == null -> ScanStatus.Unavailable
            adapter?.isEnabled != true -> ScanStatus.Disabled
            else -> ScanStatus.Paused
        }
        status.value = idleStatus
        scanTone = try {
            ToneGenerator(AudioManager.STREAM_MUSIC, 100)
        } catch (_: RuntimeException) {
            null
        }
        quiet.enter()
        if (firstOpen) {
            firstOpen = false
            armReader()
        }
    }

    private fun armReader(bit: Int? = null) {
        resetTicket()
        val nfc = adapter
        if (nfc == null || !nfc.isEnabled) {
            if (brandOpen) {
                brandBit = null
                brandResult = "NFC unavailable. Check device settings."
            }
            return
        }
        quiet.leave()
        if (bit == null) status.value = ScanStatus.Waiting
        val callback = object : NfcAdapter.ReaderCallback {
            override fun onTagDiscovered(tag: Tag) {
                runOnUiThread {
                    if (reader !== this || writing) return@runOnUiThread
                    timer.removeCallbacks(pauseAfterWait)
                    if (bit != null) {
                        if (!brandOpen || brandBit != bit) return@runOnUiThread
                        val owner = this
                        writing = true
                        brandResult = "Hold steady…"
                        lifecycleScope.launch {
                            try {
                                val result = withContext(Dispatchers.IO) {
                                    try {
                                        stamp(tag, bit)
                                    } catch (e: Exception) {
                                        "Failed: ${e.message ?: "Tap again"}"
                                    }
                                }
                                if (reader === owner) {
                                    brandResult = result
                                    brandBit = null
                                    pauseScanning()
                                }
                            } finally {
                                writing = false
                            }
                        }
                    } else {
                        if (!hasWindowFocus() || brandOpen) {
                            resetTicket()
                            return@runOnUiThread
                        }
                        val input = try { readTag(tag) } catch (_: SecurityException) { Lookup() }
                        lookup(input)
                        scanTone?.startTone(ToneGenerator.TONE_PROP_NACK)
                        vibrateOnScan()
                    }
                }
            }
        }
        reader = callback
        try {
            nfc.enableReaderMode(this, callback, readerFlags or NfcAdapter.FLAG_READER_NO_PLATFORM_SOUNDS, null)
            timer.postDelayed(pauseAfterWait, 30_000L)
        } catch (_: RuntimeException) {
            pauseScanning()
            status.value = ScanStatus.Disabled
            brandBit = null
            brandResult = "Could not start NFC."
        }
    }

    override fun onPause() {
        brandOpen = false
        brandBit = null
        resetTicket()
        quiet.leave()
        scanTone?.release()
        scanTone = null
        super.onPause()
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        if (Build.VERSION.SDK_INT >= 37 && savedInstanceState == null &&
            checkSelfPermission(android.Manifest.permission.ACCESS_LOCAL_NETWORK) !=
                android.content.pm.PackageManager.PERMISSION_GRANTED
        ) {
            networkPermission.launch(android.Manifest.permission.ACCESS_LOCAL_NETWORK)
        }
        enableEdgeToEdge(
            statusBarStyle = SystemBarStyle.dark(0),
            navigationBarStyle = SystemBarStyle.dark(0)
        )
        setContent {
            ScannerMemelcTheme {
                val scan = status.value
                if (brandOpen) {
                    var input by remember { mutableStateOf("") }
                    val bit = input.toIntOrNull()?.takeIf { it in 0..62 }
                    val close = { if (!writing) { pauseScanning(); brandOpen = false; brandBit = null } }
                    androidx.compose.material3.AlertDialog(
                        onDismissRequest = close,
                        title = { Text(brandBit?.let { "Writing brand #$it" } ?: "Brand scans") },
                        text = {
                            if (brandBit == null) {
                                Column {
                                    if (brandResult.isNotBlank()) Text(brandResult, modifier = Modifier.padding(bottom = 12.dp))
                                    androidx.compose.material3.OutlinedTextField(
                                        value = input,
                                        onValueChange = { input = it.filter(Char::isDigit).take(2) },
                                        label = { Text("Sponsor bit (0–62)") }
                                    )
                                }
                            } else Text("$brandResult\nTap a band to add this visit.")
                        },
                        confirmButton = {
                            if (brandBit == null) Button(enabled = bit != null, onClick = {
                                brandBit = bit
                                brandResult = "Ready"
                                armReader(bit)
                            }) { Text("Enable writing") }
                        },
                        dismissButton = { Button(enabled = !writing, onClick = close) { Text("Close") } }
                    )
                }
                TicketScreen(
                    onBrand = { resetTicket(); brandResult = ""; brandOpen = true },
                    holder = ticket.value,
                    photo = photo,
                    photoStatus = photoStatus,
                    scansToday = scansToday,
                    counting = counting,
                    syncLabel = when (online) {
                        true -> "Online · "
                        false -> "Offline · "
                        null -> ""
                    } + when {
                        cachePaused -> stringResource(R.string.cache_paused)
                        syncFailed -> stringResource(R.string.sync_failure, cachedCount ?: 0)
                        cachedCount == null -> stringResource(R.string.sync_loading)
                        else -> stringResource(R.string.sync_ok, cachedCount ?: 0)
                    },
                    syncFailed = syncFailed,
                    cachePaused = cachePaused,
                    clearing = clearing,
                    clearFailed = clearFailed,
                    onCacheAction = ::changeCache,
                    initialServer = preferences.getString("server", null) ?: DEFAULT_SERVER,
                    onSave = {
                        resetTicket()
                        if (api.server != it) cachePaused = false
                        preferences.edit().putString("server", it).apply()
                        startSync()
                    },
                    onQuery = { lookup(Lookup(query = it)) },
                    status = scan,
                    onPauseScanner = ::resetTicket,
                    onNextTicket = { armReader() }
                )
            }
        }
    }
}

@Composable
fun TicketScreen(
    holder: TicketHolder?,
    onNextTicket: () -> Unit,
    onPauseScanner: () -> Unit = {},
    syncLabel: String = "",
    syncFailed: Boolean = false,
    cachePaused: Boolean = false,
    clearing: Boolean = false,
    clearFailed: Boolean = false,
    onCacheAction: () -> Unit = {},
    initialServer: String = DEFAULT_SERVER,
    onSave: (String) -> Unit = {},
    onQuery: (String) -> Unit = {},
    photo: Painter? = null,
    onBrand: () -> Unit = {},
    photoStatus: String = "",
    scansToday: Int? = null,
    counting: Boolean = false,
    status: ScanStatus = ScanStatus.Waiting
) {
    var dialog by remember { mutableStateOf<ScannerDialog?>(null) }
    var server by remember(initialServer) { mutableStateOf(initialServer) }
    dialog?.let { mode ->
        ScannerControls(mode, server, cachePaused, clearing, clearFailed, onCacheAction,
            onDismiss = { dialog = null },
            onSave = { server = it; onSave(it) }, onQuery = onQuery)
    }
    val colors = MaterialTheme.colorScheme
    Column(
        modifier = Modifier.fillMaxSize().background(colors.background)
            .safeDrawingPadding().padding(horizontal = 16.dp),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Box(Modifier.weight(1f).fillMaxWidth(), contentAlignment = Alignment.TopCenter) {
            Column(
                modifier = Modifier.widthIn(max = 440.dp).fillMaxWidth()
                    .verticalScroll(rememberScrollState()).padding(vertical = 32.dp),
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                Icon(
                    painter = painterResource(R.drawable.ic_nfc),
                    contentDescription = stringResource(status.description),
                    modifier = Modifier.size(58.dp),
                    tint = status.tint
                )
                Spacer(Modifier.height(16.dp))
                Text(stringResource(R.string.scan_ticket), color = colors.onBackground,
                    style = MaterialTheme.typography.headlineSmall)
                Text(syncLabel, color = if (syncFailed) colors.error else colors.onSurfaceVariant,
                    style = MaterialTheme.typography.bodySmall)
                Spacer(Modifier.height(8.dp))
    
                Column(
                    Modifier.fillMaxWidth().background(colors.surface, RoundedCornerShape(20.dp))
                        .padding(16.dp)
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(18.dp)) {
                        Box(
                            Modifier.size(100.dp, 126.dp).clip(RoundedCornerShape(14.dp))
                                .background(colors.surfaceVariant),
                            contentAlignment = Alignment.Center
                        ) {
                            if (holder == null || photo == null) {
                                Icon(painterResource(R.drawable.ic_photo), null, Modifier.size(32.dp),
                                    tint = colors.onSurfaceVariant)
                            } else {
                                Image(photo, holder.name, Modifier.fillMaxSize(), contentScale = ContentScale.Fit)
                            }
                        }
                        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                            Text("Scanări azi", color = colors.onSurfaceVariant, style = MaterialTheme.typography.labelLarge)
                            Text(if (counting) "…" else scansToday?.toString() ?: "—", color = colors.primary,
                                style = MaterialTheme.typography.headlineMedium)
                            if (!counting && holder != null && scansToday == null) {
                                Text("Număr neconfirmat", color = colors.error, style = MaterialTheme.typography.bodySmall)
                            }
                            if (photoStatus.isNotEmpty()) {
                                Text(photoStatus, color = colors.onSurfaceVariant, style = MaterialTheme.typography.bodySmall)
                            }
                        }
                    }
                    Spacer(Modifier.height(16.dp))
                    TicketField(stringResource(R.string.holder_name), holder?.name.orEmpty())
                    TicketField(stringResource(R.string.pass_id), holder?.passId.orEmpty())
                    TicketField(stringResource(R.string.ticket_type), holder?.ticketType.orEmpty())
                }
                if (status != ScanStatus.Waiting) {
                    Spacer(Modifier.height(16.dp))
                    Text(stringResource(status.description), color = status.tint)
                }
            }
            SettingsButton(Modifier.align(Alignment.TopEnd).padding(top = 8.dp)) {
                onPauseScanner()
                dialog = ScannerDialog.Settings
            }
        }
        Button(onClick = onBrand) { Text("Brand scans") }
        ManualButton { onPauseScanner(); dialog = ScannerDialog.Manual }
        Button(
            onClick = if (status == ScanStatus.Waiting) onPauseScanner else onNextTicket,
            shape = RoundedCornerShape(16.dp),
            modifier = Modifier.widthIn(max = 440.dp).fillMaxWidth().padding(vertical = 16.dp)
                .heightIn(min = 54.dp)
        ) {
            Text(stringResource(when (status) {
                ScanStatus.Waiting -> R.string.pause_scanner
                ScanStatus.Paused -> R.string.start_scanner
                else -> R.string.next_ticket
            }), fontSize = 17.sp)
        }
    }
}

@Composable
private fun TicketField(label: String, value: String) {
    val colors = MaterialTheme.colorScheme
    val style = TextStyle(fontSize = 17.sp, lineHeight = 24.sp)
    Row(Modifier.fillMaxWidth().height(IntrinsicSize.Min), verticalAlignment = Alignment.CenterVertically) {
        Text(label, Modifier.width(72.dp).padding(vertical = 8.dp),
            style = style, color = colors.onSurfaceVariant)
        Spacer(Modifier.width(2.dp).fillMaxHeight().background(colors.outline))
        Text(
            value,
            modifier = Modifier.weight(1f).padding(start = 14.dp)
                .horizontalScroll(rememberScrollState()),
            style = style,
            color = colors.onBackground,
            minLines = 1,
            maxLines = 1
        )
    }
}

@Preview(widthDp = 320, heightDp = 480)
@Composable
private fun EmptyPreview() {
    ScannerMemelcTheme { TicketScreen(null, onNextTicket = {}) }
}

@Preview(widthDp = 320, heightDp = 480)
@Composable
private fun TicketPreview() {
    ScannerMemelcTheme { TicketScreen(sampleTicket, onNextTicket = {}, status = ScanStatus.Success) }
}




