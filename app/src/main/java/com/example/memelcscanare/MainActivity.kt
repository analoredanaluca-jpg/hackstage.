package com.example.memelcscanare

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.viewModels
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.wrapContentWidth
import androidx.compose.material3.Scaffold
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.core.content.ContextCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.lifecycle.repeatOnLifecycle
import androidx.navigationevent.NavigationEventInfo
import androidx.navigationevent.compose.NavigationBackHandler
import androidx.navigationevent.compose.rememberNavigationEventState
import com.example.scannermemelc.saveScannerServer
import com.example.scannermemelc.ui.theme.ScannerMemelcTheme
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.delay

internal enum class ChipAttempt {
    FIRST, RECONNECT, PAUSED;

    fun interrupted() = if (this == FIRST) RECONNECT else PAUSED
}

class MainActivity : ComponentActivity() {

    private val settings by lazy { getSharedPreferences("scanner", MODE_PRIVATE) }

    override fun onResume() {
        super.onResume()
        nfcController.resume()
        val server = settings.getString("server", null) ?: com.example.scannermemelc.DEFAULT_SERVER
        if (viewModel.uiState.value.apiBaseUrl != server) viewModel.updateApiBaseUrl(server)
    }

    override fun onPause() {
        val wasWritingBand = nfcController.writingBand
        nfcController.release()
        if (viewModel.uiState.value.state == CheckInState.BRACELET_WRITE && wasWritingBand) {
            viewModel.pauseBandWrite()
        }
        super.onPause()
    }

    private val viewModel: CheckInViewModel by viewModels()
    private lateinit var nfcController: FestivalNfcController

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val gateUrl = com.example.scannermemelc.BuildConfig.GATE_URL
        if (gateUrl.isNotBlank() && settings.getString("configuredGate", null) != gateUrl) {
            settings.edit().putString("server", gateUrl).putString("configuredGate", gateUrl).apply()
        }
        nfcController = FestivalNfcController(this)
        enableEdgeToEdge()

        setContent {
            ScannerMemelcTheme {
                val uiState by viewModel.uiState.collectAsState()
                fun leaveStep(reset: Boolean) {
                    if (nfcController.writingBand ||
                        (uiState.state == CheckInState.REGISTER_TICKET && uiState.isLoading)
                    ) {
                        android.widget.Toast.makeText(this, "Finishing the current operation…", android.widget.Toast.LENGTH_SHORT).show()
                        return
                    }
                    nfcController.standby()
                    if (reset) viewModel.resetToIdle() else viewModel.goBack()
                }
                NavigationBackHandler(
                    state = rememberNavigationEventState(NavigationEventInfo.None),
                    isBackEnabled = uiState.state != CheckInState.IDLE,
                    onBackCompleted = { leaveStep(false) }
                )
                fun granted(permission: String) =
                    ContextCompat.checkSelfPermission(this, permission) == PackageManager.PERMISSION_GRANTED

                fun openAppSettings() {
                    startActivity(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:$packageName")))
                }

                fun networkAllowed() = Build.VERSION.SDK_INT < 37 || granted(Manifest.permission.ACCESS_LOCAL_NETWORK)
                var hasCameraPermission by remember { mutableStateOf(granted(Manifest.permission.CAMERA)) }
                var hasLocalNetworkPermission by remember { mutableStateOf(networkAllowed()) }
                var cameraDenied by remember { mutableStateOf(false) }
                LifecycleResumeEffect(Unit) {
                    hasCameraPermission = granted(Manifest.permission.CAMERA)
                    hasLocalNetworkPermission = networkAllowed()
                    onPauseOrDispose { }
                }

                val permissionLauncher = rememberLauncherForActivityResult(
                    contract = ActivityResultContracts.RequestPermission()
                ) { granted ->
                    hasCameraPermission = granted
                    cameraDenied = !granted
                }

                val localNetworkPermissionLauncher = rememberLauncherForActivityResult(
                    contract = ActivityResultContracts.RequestPermission()
                ) { granted ->
                    hasLocalNetworkPermission = granted
                }

                LaunchedEffect(Unit) {
                    if (Build.VERSION.SDK_INT >= 37 && !hasLocalNetworkPermission) {
                        localNetworkPermissionLauncher.launch(Manifest.permission.ACCESS_LOCAL_NETWORK)
                    }
                }

                LaunchedEffect(uiState.apiBaseUrl, hasLocalNetworkPermission) {
                    if (hasLocalNetworkPermission) {
                        val server = uiState.apiBaseUrl.trim().trimEnd('/')
                        lifecycle.repeatOnLifecycle(Lifecycle.State.STARTED) {
                            processFaceQueue(applicationContext, server)
                        }
                    }
                }
                LaunchedEffect(uiState.state, uiState.validateResult?.ticket?.passId, uiState.apiBaseUrl) {
                    if (uiState.state == CheckInState.PHOTO_REVIEW && uiState.validateResult?.supportsQueue == true) {
                        lifecycle.repeatOnLifecycle(Lifecycle.State.STARTED) {
                            while (true) {
                                delay(3500)
                                viewModel.refreshFaceJob()
                            }
                        }
                    }
                }
                var ceiStatus by remember(uiState.state, uiState.mrzData) {
                    mutableStateOf("Starting NFC reader…")
                }
                var nfcRetryTrigger by remember { mutableStateOf(0) }
                var attempt by remember(uiState.state, uiState.mrzData) {
                    mutableStateOf(ChipAttempt.FIRST)
                }
                val focused = androidx.compose.ui.platform.LocalWindowInfo.current.isWindowFocused
                val verification = uiState.bandWrite as? BandWrite.Verify
                LaunchedEffect(
                    focused, attempt, uiState.errorMessage, verification?.band, uiState.bandWrite.paused,
                    uiState.state, uiState.mrzData, uiState.validateResult,
                    uiState.guardianOverride, uiState.apiBaseUrl, uiState.scannedQuery,
                    nfcRetryTrigger
                ) {
                    fun startReader() {
                        when (uiState.state) {
                            CheckInState.ID_CHIP_READ -> {
                                val mrz = uiState.mrzData
                                if (mrz != null) {
                                    nfcController.enableCeiReaderMode(
                                        server = uiState.apiBaseUrl,
                                        mrzData = mrz,
                                        onStatus = { status -> ceiStatus = status },
                                        onSuccess = { ceiResult -> viewModel.onCeiNfcSuccess(ceiResult) },
                                        onInterrupted = {
                                            attempt = attempt.interrupted()
                                            ceiStatus = if (attempt == ChipAttempt.RECONNECT) {
                                                "NFC interrupted. Reconnecting with the same MRZ…"
                                            } else {
                                                "NFC interrupted again. Lift the card, tap Retry NFC and place it back. Your MRZ is still available."
                                            }
                                        },
                                        onError = { err ->
                                            ceiStatus = err
                                            attempt = ChipAttempt.PAUSED
                                        }
                                    )
                                } else {
                                    nfcController.standby()
                                }
                            }

                            CheckInState.BRACELET_WRITE -> {
                                val ticket = uiState.validateResult?.ticket
                                val passId = ticket?.passId?.ifBlank { uiState.scannedQuery }
                                    ?: uiState.scannedQuery
                                nfcController.enableWristbandWriterMode(
                                    faceTemplate = uiState.faceTemplate,
                                    precheckRevision = uiState.selectedRevision,
                                    baseUrl = uiState.apiBaseUrl,
                                    passId = passId,
                                    guardianOverride = uiState.guardianOverride,
                                    verification = verification,
                                    onUpdate = viewModel::onBandWriteUpdate
                                )
                            }

                            else -> {
                                nfcController.standby()
                            }
                        }
                    }

                    if (!focused || attempt == ChipAttempt.PAUSED ||
                        (uiState.state == CheckInState.BRACELET_WRITE && uiState.bandWrite.paused) ||
                        (uiState.state != CheckInState.ID_CHIP_READ &&
                            uiState.state != CheckInState.BRACELET_WRITE)
                    ) return@LaunchedEffect

                    lifecycle.repeatOnLifecycle(Lifecycle.State.RESUMED) {
                        if (attempt == ChipAttempt.RECONNECT) {
                            // Close the old RF session before asking Android for a fresh Tag.
                            delay(450L)
                        } else if (uiState.state == CheckInState.ID_CHIP_READ && Build.MANUFACTURER.equals("samsung", true)) {
                            // Samsung rejects reader requests while the camera closes asynchronously.
                            ceiStatus = "Starting NFC reader… Keep the card away for a moment."
                            delay(1200L)
                        }
                        try {
                            startReader()
                            awaitCancellation()
                        } finally {
                            if (nfcController.writingBand) viewModel.pauseBandWrite()
                            nfcController.standby()
                        }
                    }
                }

                Scaffold(modifier = Modifier.fillMaxSize()) { innerPadding ->
                    CheckInScreen(
                        ceiStatus = ceiStatus,
                        uiState = uiState,
                        hasCameraPermission = hasCameraPermission,
                        hasLocalNetworkPermission = hasLocalNetworkPermission,
                        onRequestCameraPermission = {
                            if (cameraDenied && !shouldShowRequestPermissionRationale(Manifest.permission.CAMERA)) {
                                openAppSettings()
                            } else {
                                permissionLauncher.launch(Manifest.permission.CAMERA)
                            }
                        },
                        onRequestLocalNetworkPermission = {
                            if (Build.VERSION.SDK_INT >= 37) {
                                val permission = Manifest.permission.ACCESS_LOCAL_NETWORK
                                // The initial prompt already ran when check-in opened.
                                if (shouldShowRequestPermissionRationale(permission)) {
                                    localNetworkPermissionLauncher.launch(permission)
                                } else {
                                    openAppSettings()
                                }
                            }
                        },
                        onApiBaseUrlChange = { server ->
                            saveScannerServer(server)
                            if (server != uiState.apiBaseUrl) viewModel.updateApiBaseUrl(server)
                        },
                        onOpenCache = {
                            startActivity(com.example.scannermemelc.MainActivity.cacheIntent(this))
                        },
                        onRepair = {
                            if (uiState.bandWrite !is BandWrite.Verify) viewModel.resetToIdle()
                            startActivity(Intent(this, BandRepairActivity::class.java))
                        },
                        onOpenScanner = {
                            startActivity(Intent(this, com.example.scannermemelc.MainActivity::class.java))
                        },
                        onCheckHealth = viewModel::checkApiHealth,
                        onBack = { leaveStep(false) },
                        onResetToIdle = { leaveStep(true) },
                        onStartIdMrzScan = viewModel::startIdMrzScan,
                        onStartManualLookup = viewModel::startManualLookup,
                        onStartRegisterTicket = viewModel::startRegisterTicket,
                        onTicketQrScanned = viewModel::onTicketQrScanned,
                        onPhotoMatch = viewModel::confirmPhotoMatch,
                        onRegisterFormChange = viewModel::updateRegisterForm,
                        onSubmitRegisterTicket = viewModel::submitRegisterTicket,
                        onManualInputChange = viewModel::updateManualInput,
                        onSelectManualTicket = { ticket ->
                            viewModel.submitManualQuery(ticket.passId)
                        },
                        onSubmitManualQuery = { viewModel.submitManualQuery() },
                        onMrzCaptured = viewModel::onMrzCaptured,
                        onFillTestMrz = viewModel::fillTestMrzAndProceed,
                        onStartDocumentCheck = viewModel::startDocumentCheck,
                        onDocumentChange = viewModel::updateDocumentCheck,
                        onConfirmDocument = viewModel::confirmDocument,
                        onRetryDbCheck = viewModel::retryDbCheck,
                        onCosignGuardian = viewModel::cosignGuardian,
                        onRetryNfc = {
                            viewModel.retryBandWrite()
                            attempt = ChipAttempt.FIRST
                            nfcRetryTrigger++
                            ceiStatus = "Restarting NFC with the same MRZ…"
                        },
                        onProceedNonNfc = viewModel::proceedNonNfcId,
                        modifier = Modifier.padding(innerPadding).fillMaxSize().wrapContentWidth()
                    )
                }
            }
        }
    }
}
