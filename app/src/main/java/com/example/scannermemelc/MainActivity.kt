package com.example.scannermemelc

import android.content.Context
import android.content.Intent
import android.graphics.BitmapFactory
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
import android.os.SystemClock
import android.os.VibrationAttributes
import android.os.VibrationEffect
import android.os.Vibrator
import android.os.VibratorManager
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.Login
import androidx.compose.material.icons.automirrored.filled.Logout
import androidx.compose.material.icons.filled.Badge
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Nfc
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.Person
import androidx.compose.material.icons.filled.Sync
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.Surface
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import ro.hackstage.band.Booth
import androidx.compose.runtime.Composable
import androidx.compose.runtime.key
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.painter.BitmapPainter
import androidx.compose.ui.graphics.painter.Painter
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import androidx.lifecycle.lifecycleScope
import com.example.memelcscanare.ArcFace
import com.example.memelcscanare.BandRepairActivity
import com.example.memelcscanare.FaceCheck
import com.example.memelcscanare.NfcStandby
import com.example.memelcscanare.loadPhotos
import com.example.scannermemelc.ui.theme.GateButton
import com.example.scannermemelc.ui.theme.ScanGreen
import com.example.scannermemelc.ui.theme.ScannerMemelcTheme
import java.util.Locale
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull

private val sampleTicket = TicketHolder("Mihail Eminovici", "PASS-0001", "Standard (demo)")

data class TicketHolder(val name: String, val passId: String, val ticketType: String)

enum class ScanStatus(val description: Int) {
    Paused(R.string.nfc_paused),
    Waiting(R.string.nfc_waiting),
    Success(R.string.nfc_success),
    Loading(R.string.loading),
    Active(R.string.active),
    Guardian(R.string.guardian),
    Denied(R.string.denied),
    Unknown(R.string.unknown),
    ServerError(R.string.server_error),
    Offline(R.string.offline),
    InvalidResponse(R.string.invalid_response),
    DamagedBand(R.string.damaged_band),
    Failure(R.string.nfc_failure),
    Disabled(R.string.nfc_disabled),
    Unavailable(R.string.nfc_missing);

    val tint: Color
        @Composable get() = when (this) {
            Paused, Waiting, Disabled, Unavailable -> MaterialTheme.colorScheme.onSurfaceVariant
            Active -> ScanGreen
            Success, Loading -> MaterialTheme.colorScheme.primary
            else -> MaterialTheme.colorScheme.error
        }
}

private const val readerFlags = NfcAdapter.FLAG_READER_NFC_A or
    NfcAdapter.FLAG_READER_NFC_B or NfcAdapter.FLAG_READER_NFC_F or
    NfcAdapter.FLAG_READER_NFC_V or NfcAdapter.FLAG_READER_NFC_BARCODE

private enum class ScannerPage { Scan, Tools, Cache }

class MainActivity : ComponentActivity() {
    companion object {
        private const val CACHE_ONLY = "cacheOnly"

        fun cacheIntent(context: Context) =
            Intent(context, MainActivity::class.java).putExtra(CACHE_ONLY, true)
    }

    private val cacheOnly by lazy { intent.getBooleanExtra(CACHE_ONLY, false) }
    private var refreshing by mutableStateOf(false)

    private val networkPermission = registerForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        if (granted) startSync()
    }
    private val faceCheckLauncher = registerForActivityResult(ActivityResultContracts.StartActivityForResult()) { result ->
        val data = result.data
        if (result.resultCode == RESULT_OK && data != null && data.hasExtra("similar")) {
            faceVerified = data.getBooleanExtra("similar", false)
            faceScore = if (data.hasExtra("similarity")) data.getDoubleExtra("similarity", 0.0) else null
        }
    }
    private val adapter by lazy { getSystemService(NfcManager::class.java)?.defaultAdapter }
    private val status = mutableStateOf(ScanStatus.Waiting)
    private var photo by mutableStateOf<Painter?>(null)
    private var photoStatus by mutableStateOf("")
    private var faceCheck by mutableStateOf<FaceCheck?>(null)
    private var faceVerified by mutableStateOf<Boolean?>(null)
    private var faceScore by mutableStateOf<Double?>(null)
    private var verifyingFace by mutableStateOf(false)
    private var counting by mutableStateOf(false)
    private var counts by mutableStateOf<ResultCard?>(null)
    private var confirmed by mutableStateOf<ScanDirection?>(null)
    private val ticket = mutableStateOf<TicketHolder?>(null)
    private var currentLookup: Job? = null
    private var syncJob: Job? = null
    private var syncFailed by mutableStateOf(false)
    private var online by mutableStateOf<Boolean?>(null)
    private var serverVersion by mutableStateOf<ServerVersionCheck?>(null)
    private val refreshRequests = Channel<Unit>(Channel.CONFLATED)
    private val retryScan = Channel<Unit>(Channel.CONFLATED)
    private var cachedCount by mutableStateOf<Int?>(null)
    private val routes = ScannerRoutes()
    private val api get() = FestivalApi(
        scannerServer, scannerCache,
        onQueued = { ScanUploadWorker.schedule(applicationContext) },
        route = { routes.client }
    )
    private var rejected by mutableStateOf(0)
    private var pending by mutableStateOf(0)
    private var lastSync by mutableStateOf(0L)
    private var queued by mutableStateOf(false)
    private val checkNow = Channel<Unit>(Channel.CONFLATED)
    private var clearing by mutableStateOf(false)
    private var clearFailed by mutableStateOf(false)

    private fun refresh() {
        serverVersion = null
        val source = api
        lifecycleScope.launch {
            withContext(Dispatchers.IO) { source.retryRejected() }
            checkNow.trySend(Unit)
            refreshRequests.trySend(Unit)
        }
    }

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
        refreshing = false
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
    private val networks = object : ConnectivityManager.NetworkCallback() {
        override fun onLost(network: Network) {
            routes.remove(network)
            checkNow.trySend(Unit)
        }

        override fun onAvailable(network: Network) {
            routes.add(network)
            checkNow.trySend(Unit)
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
        val request = NetworkRequest.Builder().addTransportType(NetworkCapabilities.TRANSPORT_WIFI)
            .addTransportType(NetworkCapabilities.TRANSPORT_ETHERNET).build()
        connectivity?.registerNetworkCallback(request, networks)
    }

    override fun onStop() {
        started = false
        connectivity?.unregisterNetworkCallback(networks)
        routes.clear()
        syncJob?.cancel()
        super.onStop()
    }

    private fun startSync() {
        if (!started || clearing) return
        syncJob?.cancel()
        val source = api
        rejected = 0
        pending = 0
        lastSync = 0L
        cachedCount = null
        syncFailed = false
        refreshing = false
        online = null
        serverVersion = null
        syncJob = lifecycleScope.launch {
            // Recover receipts from older builds or a process interrupted during scheduling.
            if (withContext(Dispatchers.IO) { source.pendingCount > 0 }) {
                ScanUploadWorker.schedule(applicationContext)
            }
            var replay: Job? = null
            launch {
                while (isActive) {
                    val startedAt = SystemClock.elapsedRealtime()
                    pending = withContext(Dispatchers.IO) { source.pendingCount }
                    rejected = withContext(Dispatchers.IO) { source.rejectedCount }
                    val ok = withContext(Dispatchers.IO) { routes.probe(source) }
                    if (ok && (serverVersion == null || online != true)) {
                        serverVersion = withContext(Dispatchers.IO) { source.probeVersion(routes.client).version }
                    }
                    if (ok && pending > 0 && replay?.isActive != true) {
                        replay = launch {
                            source.flushPending()
                            pending = withContext(Dispatchers.IO) { source.pendingCount }
                        }
                    }
                    if (ok && online == false) {
                        retryScan.trySend(Unit)
                        refreshRequests.trySend(Unit)
                    }
                    online = ok
                    withTimeoutOrNull((5_000L - (SystemClock.elapsedRealtime() - startedAt)).coerceAtLeast(1000L)) {
                        checkNow.receive()
                    }
                }
            }

            cachedCount = withContext(Dispatchers.IO) { source.ticketCount }
            lastSync = withContext(Dispatchers.IO) { source.lastSync }
            if (cachePaused) return@launch
            // Give the first scan priority on reconnect. An existing download never gates a lookup.
            while (isActive) {
                delay(500L)
                refreshRequests.tryReceive()
                currentLookup?.join()
                refreshing = true
                val ok = withContext(Dispatchers.IO) { source.sync() }
                refreshing = false
                cachedCount = withContext(Dispatchers.IO) { source.ticketCount }
                if (ok) lastSync = withContext(Dispatchers.IO) { source.lastSync }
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
    private var brandTimedOut by mutableStateOf(false)
    private var writing by mutableStateOf(false)
    private var scannedVisits by mutableStateOf<Long?>(null)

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
        faceCheck = null
        faceVerified = null
        faceScore = null
        photo = null
        photoStatus = ""
        queued = false
        counts = null
        confirmed = null
        counting = false
        scannedVisits = null
        status.value = idleStatus
    }

    private fun lookup(input: Lookup) {
        resetTicket()
        retryScan.tryReceive()
        status.value = ScanStatus.Loading
        val source = api
        currentLookup = lifecycleScope.launch {
            val match = source.scan(input) { waitMs ->
                withTimeoutOrNull(waitMs) { retryScan.receive() }
            }
            val cachedPhoto = match.thumbnail?.let { bytes ->
                withContext(Dispatchers.Default) { BitmapFactory.decodeByteArray(bytes, 0, bytes.size) }
            }
            ticket.value = match.holder
            scannedVisits = if (match.holder != null) input.raw?.visits else null
            faceCheck = input.faceCheck(source.server, match)?.takeIf { ArcFace.available(applicationContext) }
            status.value = match.status
            counts = match
            if (cachedPhoto != null) {
                photo = BitmapPainter(cachedPhoto.asImageBitmap())
                photoStatus = ""
            }
            timer.postDelayed(clearTicket, 30_000L)
            val holder = match.holder ?: return@launch
            if (online == false) {
                if (cachedPhoto == null) photoStatus = "Fără fotografie"
                return@launch
            }
            if (match.scanIn == null && match.status == ScanStatus.Active) launch {
                val snapshot = withContext(Dispatchers.IO) { source.countsFor(holder.passId) }
                if (confirmed == null && snapshot != null) counts = snapshot
            }
            if (cachedPhoto != null) return@launch
            photoStatus = getString(R.string.loading_photo)
            val photos = loadPhotos(applicationContext, source.server, holder.passId, client = routes.client)
            photo = photos.ticket?.let { BitmapPainter(it.asImageBitmap()) }
            photoStatus = when {
                photo != null -> ""
                photos.failed -> photos.message
                else -> getString(R.string.no_photo)
            }
        }
    }

    private fun confirmScan(holder: TicketHolder, direction: ScanDirection) {
        if (ticket.value !== holder || status.value != ScanStatus.Active || confirmed != null) return
        confirmed = direction
        counting = true
        timer.removeCallbacks(clearTicket)
        val source = api
        lifecycleScope.launch {
            val result = source.confirm(holder.passId, direction, offline = online == false)
            val remaining = withContext(Dispatchers.IO) { source.pendingCount }
            if (ticket.value !== holder || confirmed != direction) return@launch
            pending = remaining
            counts = result
            queued = result.queued
            counting = false
            timer.postDelayed(clearTicket, 10_000L)
        }
    }

    private val quiet by lazy { NfcStandby(this) }
    private var firstOpen = false
    private val pauseAfterWait = Runnable {
        pauseScanning()
        if (brandOpen) {
            brandTimedOut = true
            brandResult = "Timed out. Tap Resume to continue."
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
        val returningFromFaceCheck = verifyingFace
        verifyingFace = false
        if (returningFromFaceCheck && ticket.value != null) {
            timer.postDelayed(clearTicket, 30_000L)
        } else {
            status.value = idleStatus
        }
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
        brandTimedOut = false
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
                                        stamp(tag, bit, api)
                                    } catch (e: Exception) {
                                        "Failed: ${e.message ?: "Tap again"}"
                                    }
                                }
                                if (reader === owner) {
                                    brandResult = Booth.labelFor(bit) + " · " + result
                                    vibrateOnScan()
                                    pauseScanning()
                                    delay(1_200L)
                                    if (brandOpen && brandBit == bit && !writing) {
                                        armReader(bit)
                                    }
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
        if (verifyingFace) {
            pauseScanning()
        } else {
            resetTicket()
        }
        quiet.leave()
        scanTone?.release()
        scanTone = null
        super.onPause()
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        firstOpen = !cacheOnly && savedInstanceState == null
        if (!cacheOnly && Build.VERSION.SDK_INT >= 37 && savedInstanceState == null &&
            checkSelfPermission(android.Manifest.permission.ACCESS_LOCAL_NETWORK) !=
                android.content.pm.PackageManager.PERMISSION_GRANTED
        ) {
            networkPermission.launch(android.Manifest.permission.ACCESS_LOCAL_NETWORK)
        }
        enableEdgeToEdge()
        setContent {
            ScannerMemelcTheme {
                val scan = status.value
                var page by rememberSaveable {
                    mutableStateOf(if (cacheOnly) ScannerPage.Cache else ScannerPage.Scan)
                }
                var server by remember { mutableStateOf(scannerServer) }
                val openRepair = {
                    resetTicket()
                    startActivity(Intent(this@MainActivity, BandRepairActivity::class.java))
                }
                if (page == ScannerPage.Tools) {
                    DeveloperTools(
                        server = server,
                        version = serverVersion,
                        onSave = {
                            saveScannerServer(it)
                            server = it
                            startSync()
                        },
                        onCache = { page = ScannerPage.Cache },
                        onRepair = openRepair,
                        onBack = { page = ScannerPage.Scan }
                    )
                    return@ScannerMemelcTheme
                }
                val syncLabel = when (online) {
                    true -> "Online · "
                    false -> "Offline · "
                    null -> ""
                } + when {
                    cachePaused -> stringResource(R.string.cache_paused)
                    online == false && cachedCount != null -> stringResource(R.string.sync_ok, cachedCount!!)
                    syncFailed -> stringResource(R.string.sync_failure, cachedCount ?: 0)
                    cachedCount == null -> stringResource(R.string.sync_loading)
                    else -> stringResource(R.string.sync_ok, cachedCount ?: 0)
                }
                val syncTime = lastSync.takeIf { cachedCount != null && it > 0 }
                if (page == ScannerPage.Cache) {
                    CacheScreen(
                        paused = cachePaused, clearing = clearing, clearFailed = clearFailed,
                        refreshing = refreshing, onCacheAction = ::changeCache, onRefresh = ::refresh,
                        onBack = { if (cacheOnly) finish() else page = ScannerPage.Tools }
                    ) {
                        SyncDetails(syncLabel, syncTime, pending, rejected, serverVersion)
                    }
                    return@ScannerMemelcTheme
                }
                if (brandOpen) {
                    var input by remember { mutableStateOf("") }
                    var advanced by remember { mutableStateOf(false) }
                    val close = { if (!writing) { pauseScanning(); brandOpen = false; brandBit = null; brandTimedOut = false } }
                    fun selectBooth(bit: Int) {
                        if (writing || brandBit != null) return
                        brandBit = bit
                        brandTimedOut = false
                        brandResult = "Tap a wristband to validate and stamp this booth."
                        armReader(bit)
                    }
                    androidx.compose.material3.AlertDialog(
                        onDismissRequest = close,
                        title = { Text(brandBit?.let(Booth::labelFor) ?: "Booth stamps") },
                        text = {
                            Column(Modifier.verticalScroll(rememberScrollState()),
                                verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                if (brandResult.isNotBlank()) Text(brandResult)
                                if (brandBit == null) {
                                    Text("Select a booth, then tap guests’ bands to stamp them.")
                                    Booth.entries.forEach { booth ->
                                        Button(onClick = { selectBooth(booth.bit) }, modifier = Modifier.fillMaxWidth()) {
                                            Text(booth.label)
                                        }
                                    }
                                    androidx.compose.material3.TextButton(onClick = { advanced = !advanced }) {
                                        Text(if (advanced) "Hide manual entry" else "Other sponsor bit")
                                    }
                                    if (advanced) {
                                        androidx.compose.material3.OutlinedTextField(
                                            value = input,
                                            onValueChange = { input = it.filter(Char::isDigit).take(2) },
                                            label = { Text("Sponsor bit (0–62)") }
                                        )
                                        val custom = input.toIntOrNull()?.takeIf { it in 0..62 }
                                        Button(enabled = custom != null, onClick = { custom?.let(::selectBooth) }) {
                                            Text(custom?.let(Booth::labelFor) ?: "Enable writing")
                                        }
                                    }
                                } else {
                                    if (brandTimedOut) {
                                        Button(
                                            enabled = !writing,
                                            onClick = { brandBit?.let { armReader(it); brandResult = "Tap a wristband to validate and stamp this booth." } },
                                            modifier = Modifier.fillMaxWidth()
                                        ) {
                                            Text("Resume scanning")
                                        }
                                    }
                                    OutlinedButton(
                                        enabled = !writing,
                                        onClick = { pauseScanning(); brandBit = null; brandTimedOut = false; brandResult = "" },
                                        modifier = Modifier.fillMaxWidth()
                                    ) {
                                        Text("Change booth")
                                    }
                                }
                            }
                        },
                        confirmButton = {},
                        dismissButton = { Button(enabled = !writing, onClick = close) { Text("Close") } }
                    )
                }
                TicketScreen(
                    onVerify = faceCheck?.let { check ->
                        {
                            if (faceCheck === check && !counting) {
                                verifyingFace = true
                                pauseScanning()
                                timer.removeCallbacks(clearTicket)
                                faceCheckLauncher.launch(check.intent(this@MainActivity))
                            }
                        }
                    },
                    faceVerified = faceVerified,
                    faceScore = faceScore,
                    onBrand = { resetTicket(); brandResult = ""; brandTimedOut = false; brandOpen = true },
                    holder = ticket.value,
                    visits = scannedVisits,
                    photo = photo,
                    photoStatus = photoStatus,
                    scanIn = counts?.scanIn,
                    scanOut = counts?.scanOut,
                    confirmed = confirmed,
                    onConfirm = ::confirmScan,
                    counting = counting,
                    queued = queued,
                    rejected = rejected,
                    pending = pending,
                    lastSync = syncTime,
                    onRefresh = ::refresh,
                    syncLabel = syncLabel,
                    syncSummary = when {
                        cachePaused -> (online?.let { if (it) "Online · " else "Offline · " } ?: "") +
                            stringResource(R.string.cache_off)
                        online == false -> "Offline · " + stringResource(R.string.offline_count, cachedCount ?: 0)
                        syncFailed -> stringResource(R.string.sync_error)
                        cachedCount != null -> (if (online == true) "Online · " else "") + stringResource(R.string.offline_count, cachedCount ?: 0)
                        else -> stringResource(R.string.sync_progress)
                    },
                    syncFailed = syncFailed && (online != false || cachedCount == null),
                    serverVersion = serverVersion,
                    onTools = { resetTicket(); page = ScannerPage.Tools },
                    onBack = { finish() },
                    onRepair = openRepair,
                    onQuery = { lookup(Lookup(query = it)) },
                    status = scan,
                    onPauseScanner = ::resetTicket,
                    onNextTicket = {
                        if (scan == ScanStatus.Disabled && adapter?.isEnabled == false) {
                            try {
                                startActivity(Intent(android.provider.Settings.ACTION_NFC_SETTINGS))
                            } catch (_: android.content.ActivityNotFoundException) {
                                startActivity(Intent(android.provider.Settings.ACTION_SETTINGS))
                            }
                        } else {
                            armReader()
                        }
                    }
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
    onVerify: (() -> Unit)? = null,
    faceVerified: Boolean? = null,
    faceScore: Double? = null,
    syncLabel: String = "",
    syncSummary: String = syncLabel,
    rejected: Int = 0,
    pending: Int = 0,
    queued: Boolean = false,
    lastSync: Long? = null,
    onRefresh: () -> Unit = {},
    syncFailed: Boolean = false,
    serverVersion: ServerVersionCheck? = null,
    onTools: () -> Unit = {},
    onBack: () -> Unit = {},
    onRepair: () -> Unit = {},
    onQuery: (String) -> Unit = {},
    photo: Painter? = null,
    onBrand: () -> Unit = {},
    visits: Long? = null,
    photoStatus: String = "",
    scanIn: Int? = null,
    scanOut: Int? = null,
    confirmed: ScanDirection? = null,
    onConfirm: (TicketHolder, ScanDirection) -> Unit = { _, _ -> },
    counting: Boolean = false,
    status: ScanStatus = ScanStatus.Waiting
) {
    var manual by remember { mutableStateOf(false) }
    if (manual) {
        ScannerControls(ScannerDialog.Manual, onDismiss = { manual = false }, onSubmit = onQuery)
    }
    val colors = MaterialTheme.colorScheme
    var syncOpen by remember { mutableStateOf(false) }
    if (syncOpen) {
        androidx.compose.material3.AlertDialog(
            onDismissRequest = { syncOpen = false },
            title = { Text(stringResource(R.string.sync_title)) },
            text = {
                Column(Modifier.verticalScroll(rememberScrollState())) {
                    SyncDetails(syncLabel, lastSync, pending, rejected, serverVersion)
                }
            },
            confirmButton = {
                Button(onClick = { syncOpen = false; onRefresh() }) { Text(stringResource(R.string.sync_now)) }
            },
            dismissButton = {
                androidx.compose.material3.TextButton(onClick = { syncOpen = false }) { Text(stringResource(R.string.close)) }
            }
        )
    }
    BoxWithConstraints(
        Modifier.fillMaxSize().background(colors.background).safeDrawingPadding().padding(horizontal = 12.dp),
        contentAlignment = Alignment.Center
    ) {
        val short = maxHeight < 400.dp
        val compact = maxHeight < 540.dp
        val active = holder != null && status == ScanStatus.Active
        val scroll = key(holder?.passId, status) { rememberScrollState() }
        val manualOnly = status == ScanStatus.Unavailable
        val openManual = { onPauseScanner(); manual = true }
        Column(
            Modifier.widthIn(max = 620.dp).fillMaxSize().verticalScroll(scroll)
                .padding(vertical = if (short) 2.dp else 8.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(if (compact) 2.dp else 10.dp)
        ) {
            if (!short || holder == null) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    IconButton(onClick = onBack, enabled = !counting) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, "Back to check-in")
                    }
                    TextButton(
                        onClick = {
                            if (status == ScanStatus.Waiting) onPauseScanner()
                            syncOpen = true
                        },
                        modifier = Modifier.weight(1f),
                        contentPadding = PaddingValues(horizontal = 4.dp)
                    ) {
                        Icon(Icons.Default.Sync, stringResource(R.string.sync_title), Modifier.size(18.dp))
                        Spacer(Modifier.size(6.dp))
                        val mismatch = serverVersion?.isCompatible == false
                        val summary = when {
                            rejected > 0 -> stringResource(R.string.sync_rejected, rejected)
                            pending > 0 -> stringResource(R.string.sync_pending, pending)
                            else -> syncSummary
                        }
                        Text(summary,
                            color = if (syncFailed || rejected > 0 || mismatch) colors.error else colors.primary,
                            maxLines = 2, overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis)
                    }
                    ToolsButton(onClick = onTools, enabled = !counting)
                }
            }
            Spacer(Modifier.weight(1f))
            if (holder == null) {
                Column(
                    Modifier.fillMaxWidth().padding(vertical = if (short) 4.dp else 16.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    if (!short) {
                        val symbol = when (status) {
                            ScanStatus.Waiting -> Icons.Default.Nfc
                            ScanStatus.Paused -> Icons.Default.Pause
                            ScanStatus.Disabled, ScanStatus.Unavailable -> Icons.Default.Nfc
                            ScanStatus.Loading -> Icons.Default.Sync
                            else -> Icons.Default.Warning
                        }
                        Icon(symbol, null,
                            Modifier.size(if (compact) 72.dp else 100.dp)
                                .background(colors.primaryContainer, CircleShape)
                                .padding(if (compact) 16.dp else 24.dp), tint = colors.onPrimaryContainer)
                    }
                    Text(stringResource(status.description),
                        style = if (compact) MaterialTheme.typography.titleMedium else MaterialTheme.typography.headlineSmall,
                        color = if (status == ScanStatus.Waiting) colors.onBackground else status.tint,
                        textAlign = TextAlign.Center)
                    val hint = when (status) {
                        ScanStatus.Waiting -> R.string.scan_hint
                        ScanStatus.Paused -> R.string.pause_hint
                        ScanStatus.Unavailable -> R.string.manual_hint
                        else -> null
                    }
                    if (hint != null) Text(stringResource(hint), textAlign = TextAlign.Center, color = colors.onSurfaceVariant)
                    if (status == ScanStatus.Loading) LinearProgressIndicator(Modifier.fillMaxWidth(0.65f))
                    if (status == ScanStatus.DamagedBand) {
                        OutlinedButton(onClick = onRepair) { Text("Repair wristband") }
                    }
                    if (serverVersion?.isCompatible == false) {
                        Text(serverVersion.summary, style = MaterialTheme.typography.labelMedium, color = colors.error)
                    }
                }
            } else {
                val space = if (compact) 8.dp else 18.dp
                Surface(
                    modifier = Modifier.fillMaxWidth(),
                    shape = MaterialTheme.shapes.large,
                    border = BorderStroke(1.dp, colors.outlineVariant)
                ) {
                    Column(Modifier.padding(space), verticalArrangement = Arrangement.spacedBy(space)) {
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            Icon(when {
                                active -> Icons.Default.CheckCircle
                                status == ScanStatus.Success -> Icons.Default.Badge
                                else -> Icons.Default.Warning
                            }, null, tint = status.tint)
                            Text(stringResource(status.description), color = status.tint,
                                style = if (compact) MaterialTheme.typography.labelLarge else MaterialTheme.typography.titleLarge)
                        }
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                            Box(Modifier.width(if (compact) 60.dp else 112.dp).aspectRatio(0.8f)
                                .clip(RoundedCornerShape(12.dp)).background(colors.surfaceVariant),
                                contentAlignment = Alignment.Center) {
                                if (photo != null) Image(photo, holder.name, Modifier.fillMaxSize(), contentScale = ContentScale.Fit)
                                else Icon(Icons.Default.Person, null, Modifier.size(if (compact) 36.dp else 64.dp),
                                    tint = colors.onSurfaceVariant)
                            }
                            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                Text(holder.name, style = if (compact) MaterialTheme.typography.titleMedium else MaterialTheme.typography.titleLarge)
                                Text(holder.passId + " · " + holder.ticketType, style = MaterialTheme.typography.bodyMedium)
                                if (active) Text(stringResource(R.string.counts_today, scanIn?.toString() ?: "—", scanOut?.toString() ?: "—"),
                                    style = MaterialTheme.typography.labelMedium)
                                if (visits != null && !short) {
                                    val stamped = formatBooths(visits)
                                    Text(
                                        if (stamped.isNotEmpty()) "Booths: $stamped" else "Booths: none",
                                        style = MaterialTheme.typography.bodySmall,
                                        color = if (stamped.isNotEmpty()) ScanGreen else colors.onSurfaceVariant,
                                        maxLines = 2
                                    )
                                }
                                if (!compact && photoStatus.isNotEmpty()) Text(photoStatus,
                                    style = MaterialTheme.typography.bodySmall, color = colors.onSurfaceVariant)
                            }
                        }
                    }
                }
            }
            if (faceVerified != null) {
                val scoreText = faceScore?.let { " (${String.format(Locale.US, "%.2f", it)})" }.orEmpty()
                Text(stringResource(if (faceVerified) R.string.face_matched else R.string.face_unconfirmed) + scoreText,
                    style = MaterialTheme.typography.labelLarge,
                    color = if (faceVerified) ScanGreen else colors.error)
            }
            if (!short && onVerify != null) {
                if (faceVerified == null && !compact) Text(stringResource(R.string.face_notice),
                    style = MaterialTheme.typography.bodySmall, color = colors.onSurfaceVariant)
                OutlinedButton(onClick = onVerify, enabled = !counting,
                    modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp)) {
                    Text(stringResource(if (faceVerified == null) R.string.face_check else R.string.face_again))
                }
            } else if (active && onVerify == null && !compact) {
                Text(stringResource(R.string.face_missing), style = MaterialTheme.typography.bodySmall,
                    color = colors.onSurfaceVariant)
            }
            Spacer(Modifier.weight(1f))
            if (holder == null) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedButton(onClick = onBrand, modifier = Modifier.weight(1f).heightIn(min = 52.dp),
                        shape = RoundedCornerShape(16.dp), contentPadding = PaddingValues(horizontal = 8.dp)) {
                        Text(stringResource(R.string.brand_scans))
                    }
                    if (!manualOnly) Box(Modifier.weight(1f)) { ManualButton(openManual) }
                }
            }
            if (active) {
                if (confirmed == null) {
                    if (!compact) Text(stringResource(R.string.scan_instruction),
                        style = MaterialTheme.typography.titleMedium, textAlign = TextAlign.Center)
                    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        for (direction in listOf(ScanDirection.IN, ScanDirection.OUT)) {
                            val entry = direction == ScanDirection.IN
                            Button(
                                onClick = { onConfirm(holder, direction) },
                                modifier = Modifier.weight(1f).heightIn(min = if (compact) 52.dp else 68.dp),
                                contentPadding = PaddingValues(8.dp),
                                shape = RoundedCornerShape(16.dp),
                                colors = if (entry) ButtonDefaults.buttonColors() else
                                    ButtonDefaults.buttonColors(containerColor = colors.secondary, contentColor = colors.onSecondary)
                            ) {
                                Icon(if (entry) Icons.AutoMirrored.Filled.Login else Icons.AutoMirrored.Filled.Logout, null)
                                Spacer(Modifier.size(8.dp))
                                Text(stringResource(if (entry) R.string.scan_in else R.string.scan_out),
                                    style = MaterialTheme.typography.titleMedium)
                            }
                        }
                    }
                } else {
                    val action = stringResource(if (confirmed == ScanDirection.IN) R.string.scan_in else R.string.scan_out)
                    val message = stringResource(when {
                        counting -> R.string.saving
                        queued -> R.string.queued
                        scanIn != null -> R.string.confirmed
                        else -> R.string.unconfirmed
                    })
                    Text("$action · $message", style = MaterialTheme.typography.titleMedium,
                        color = if (!counting && !queued && scanIn == null) colors.error else colors.primary)
                }
            }
            Row(verticalAlignment = Alignment.CenterVertically) {
                if (short && onVerify != null) {
                    TextButton(onClick = onVerify, enabled = !counting, modifier = Modifier.weight(1f)) {
                        Text(stringResource(R.string.face_check))
                    }
                }
                if (active && confirmed == null) {
                    TextButton(onClick = onNextTicket, modifier = Modifier.weight(1f)) {
                        Text(stringResource(R.string.skip_guest))
                    }
                } else if (status == ScanStatus.Waiting) {
                    TextButton(onClick = onPauseScanner, modifier = Modifier.weight(1f)) {
                        Text(stringResource(R.string.pause_scanner))
                    }
                } else {
                    GateButton(
                        onClick = if (manualOnly) openManual else onNextTicket,
                        enabled = !counting, modifier = Modifier.weight(1f)
                    ) {
                        Text(stringResource(when (status) {
                            ScanStatus.Paused -> R.string.start_scanner
                            ScanStatus.Disabled -> R.string.nfc_settings
                            ScanStatus.Unavailable -> R.string.manual
                            else -> R.string.next_ticket
                        }))
                    }
                }
            }
        }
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
    ScannerMemelcTheme { TicketScreen(sampleTicket, onNextTicket = {}, status = ScanStatus.Active) }
}




