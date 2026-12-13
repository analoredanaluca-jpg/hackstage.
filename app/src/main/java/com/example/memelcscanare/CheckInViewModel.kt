package com.example.memelcscanare

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

class CheckInViewModel : ViewModel() {

    private val _uiState = MutableStateFlow(CheckInUiState())
    val uiState: StateFlow<CheckInUiState> = _uiState.asStateFlow()

    private var autoResetJob: Job? = null
    private val history = ArrayDeque<CheckInUiState>()

    // Keep only user-driven steps. Never restore an in-flight API request.
    private fun advance(next: (CheckInUiState) -> CheckInUiState) {
        while (true) {
            val current = _uiState.value
            val target = next(current)
            if (_uiState.compareAndSet(current, target)) {
                if (current.state != CheckInState.IDLE && current.state != target.state) {
                    history.addLast(current)
                }
                return
            }
        }
    }

    fun goBack() {
        val previous = history.removeLastOrNull()
        if (previous == null) {
            resetToIdle()
            return
        }
        _uiState.update { current ->
            previous.copy(
                apiBaseUrl = current.apiBaseUrl,
                apiHealthy = current.apiHealthy,
                apiHealthDetail = current.apiHealthDetail,
                serverVersion = current.serverVersion,
                cachedTickets = current.cachedTickets,
                precheckedTickets = current.precheckedTickets,
                isLoadingTickets = current.isLoadingTickets
            )
        }
    }

    fun updateApiBaseUrl(url: String) {
        _uiState.update {
            it.copy(
                apiBaseUrl = url,
                apiHealthy = null,
                apiHealthDetail = null,
                serverVersion = null,
                cachedTickets = emptyList(),
                precheckedTickets = emptyList()
            )
        }
    }

    fun checkApiHealth() {
        val baseUrl = _uiState.value.apiBaseUrl
        _uiState.update { it.copy(apiHealthDetail = "Pinging $baseUrl/health...") }
        viewModelScope.launch {
            val result = GateApiClient.checkHealth(baseUrl)
            _uiState.update {
                if (it.apiBaseUrl == baseUrl) {
                    it.copy(
                        apiHealthy = result.ok,
                        apiHealthDetail = result.detail,
                        serverVersion = result.versionCheck
                    )
                } else {
                    it
                }
            }
        }
    }

    fun resetToIdle() {
        history.clear()
        autoResetJob?.cancel()
        _uiState.update { current ->
            CheckInUiState(
                state = CheckInState.IDLE,
                apiBaseUrl = current.apiBaseUrl,
                apiHealthy = current.apiHealthy,
                apiHealthDetail = current.apiHealthDetail,
                serverVersion = current.serverVersion,
                cachedTickets = current.cachedTickets
            )
        }
    }

    fun startIdMrzScan() {
        autoResetJob?.cancel()
        _uiState.update {
            it.copy(
                state = CheckInState.ID_MRZ_SCAN,
                mrzData = null,
                ceiReadResult = null,
                validateResult = null,
                guardianOverride = false,
                bandWrite = BandWrite.Ready,
                errorMessage = null
            )
        }
    }

    fun startManualLookup() {
        autoResetJob?.cancel()
        _uiState.update {
            it.copy(
                state = CheckInState.MANUAL_LOOKUP,
                precheckedIdInput = "",
                isLoadingTickets = true,
                mrzData = null,
                ceiReadResult = null,
                validateResult = null,
                guardianOverride = false,
                bandWrite = BandWrite.Ready,
                errorMessage = null
            )
        }
        refreshPrecheckedTickets()
    }

    fun refreshPrecheckedTickets() {
        val baseUrl = _uiState.value.apiBaseUrl
        _uiState.update { it.copy(isLoadingTickets = true) }
        viewModelScope.launch {
            val result = GateApiClient.fetchTickets(baseUrl)
            _uiState.update { current ->
                result.fold(
                    onSuccess = { list ->
                        current.copy(
                            precheckedTickets = list.filter { it.status == "PRECHECKED" && it.wristbandUid == null },
                            cachedTickets = list,
                            isLoadingTickets = false
                        )
                    },
                    onFailure = {
                        current.copy(isLoadingTickets = false)
                    }
                )
            }
        }
    }

    fun updateManualInput(input: String) {
        _uiState.update { it.copy(precheckedIdInput = input, errorMessage = null) }
    }

    fun submitManualQuery(query: String = _uiState.value.precheckedIdInput) {
        val trimmed = query.trim()
        if (trimmed.isEmpty()) {
            _uiState.update { it.copy(errorMessage = "Enter or select a pass_id, ticket_code, or cei_ref.") }
            return
        }
        advance {
            it.copy(
                state = CheckInState.DB_CHECK,
                scannedQuery = trimmed,
                isLoading = true,
                errorMessage = null
            )
        }
        validateCurrentGuest(trimmed)
    }

    fun onMrzCaptured(mrzData: MrzData) {
        if (_uiState.value.state != CheckInState.ID_MRZ_SCAN) return
        advance {
            it.copy(
                state = CheckInState.ID_CHIP_READ,
                mrzData = mrzData,
                errorMessage = null
            )
        }
    }

    fun fillTestMrzAndProceed() {
        val testMrz = MrzData(
            documentNumber = "AB123456",
            birthDate = "030412",
            expiryDate = "300515"
        )
        if (_uiState.value.state == CheckInState.IDLE) {
            // Developer tools skipped the camera. Back should skip it too.
            advance { it.copy(state = CheckInState.ID_CHIP_READ, mrzData = testMrz) }
        } else {
            onMrzCaptured(testMrz)
        }
    }

    fun onCeiNfcSuccess(ceiResult: CeiReadResult) {
        if (_uiState.value.state != CheckInState.ID_CHIP_READ) return
        acceptIdentity(ceiResult)
    }

    fun proceedNonNfcId() {
        val current = _uiState.value
        val mrz = current.mrzData
        val docNumber = mrz?.documentNumber?.ifBlank { null }
            ?: current.documentCheck?.number?.ifBlank { null }
            ?: current.scannedQuery.ifBlank { null }

        if (docNumber.isNullOrBlank()) {
            _uiState.update { it.copy(errorMessage = "No document number available.") }
            return
        }

        acceptIdentity(
            CeiReadResult(
                summary = "Non-NFC ID · $docNumber",
                documentNumber = docNumber,
                fullName = current.documentCheck?.name.orEmpty().ifBlank { mrz?.fullName.orEmpty() },
                dateOfBirth = mrz?.birthDate?.let { formatMrzDobToIso(it) }
                    ?: current.documentCheck?.dob.orEmpty(),
                nationality = ""
            )
        )
    }

    fun startDocumentCheck() {
        advance { state ->
            if (state.state !in setOf(CheckInState.IDLE, CheckInState.ID_MRZ_SCAN, CheckInState.ID_CHIP_READ)) {
                return@advance state
            }
            state.copy(
                state = CheckInState.DOCUMENT_CHECK,
                documentCheck = DocumentCheck(
                    number = state.mrzData?.documentNumber.orEmpty(),
                    name = state.mrzData?.fullName.orEmpty(),
                    dob = formatMrzDobToIso(state.mrzData?.birthDate.orEmpty())
                ),
                errorMessage = null
            )
        }
    }

    fun updateDocumentCheck(value: DocumentCheck) {
        _uiState.update { state ->
            val old = state.documentCheck ?: return@update state
            if (state.state != CheckInState.DOCUMENT_CHECK) return@update state
            val changed = old.copy(confirmed = value.confirmed) != value
            state.copy(documentCheck = if (changed) value.copy(confirmed = false) else value)
        }
    }

    fun confirmDocument() {
        val state = _uiState.value
        val doc = state.documentCheck ?: return
        if (state.state != CheckInState.DOCUMENT_CHECK || !doc.isValid()) return
        acceptIdentity(CeiReadResult(
            summary = "Visual check · ${doc.kind.label} · ${doc.name.trim()}",
            documentNumber = doc.number.trim(),
            fullName = doc.name.trim(),
            dateOfBirth = doc.dob,
            nationality = ""
        ))
    }

    private fun acceptIdentity(ceiResult: CeiReadResult) {
        if (_uiState.value.regTicketCode.isNotBlank()) {
            advance { it.withRegistrationId(ceiResult) }
            return
        }
        val query = ceiResult.documentNumber.ifBlank { _uiState.value.scannedQuery }
        advance {
            it.copy(
                state = CheckInState.DB_CHECK,
                ceiReadResult = ceiResult,
                scannedQuery = query,
                isLoading = true,
                errorMessage = null
            )
        }
        validateCurrentGuest(query)
    }

    fun onCeiNfcError(error: String) {
        _uiState.update { it.copy(errorMessage = error) }
    }

    private var currentScanId = ""

    fun retryDbCheck() {
        val query = _uiState.value.scannedQuery
        if (query.isBlank()) return
        _uiState.update { it.copy(isLoading = true, errorMessage = null) }
        validateCurrentGuest(query, currentScanId)
    }

    fun cosignGuardian() {
        if (_uiState.value.validateResult?.needsGuardian != true) return
        advance {
            it.copy(
                state = CheckInState.PHOTO_REVIEW,
                guardianOverride = true,
                errorMessage = null
            )
        }
    }

    private fun validateCurrentGuest(query: String, scanId: String = java.util.UUID.randomUUID().toString()) {
        currentScanId = scanId
        val snapshot = _uiState.value
        val documentOnly = snapshot.ceiReadResult != null && snapshot.regTicketCode.isBlank()
        val baseUrl = snapshot.apiBaseUrl
        viewModelScope.launch(Dispatchers.IO) {
            val result = GateApiClient.validate(
                baseUrl = baseUrl,
                query = query,
                scanId = scanId,
                documentOnly = documentOnly
            )
            _uiState.update { current ->
                if (currentScanId != scanId || current.state != CheckInState.DB_CHECK || current.scannedQuery != query) return@update current
                if (current.needsTicketQr(result)) {
                    return@update current.copy(
                        state = CheckInState.TICKET_QR_SCAN,
                        isLoading = false,
                        validateResult = null,
                        errorMessage = null
                    )
                }
                if (result.allowed) {
                    val ticket = result.ticket
                    val updatedCei = current.ceiReadResult?.let { cei ->
                        if (ticket != null) {
                            cei.copy(
                                fullName = cei.fullName.ifBlank { ticket.fullName },
                                dateOfBirth = cei.dateOfBirth.ifBlank { ticket.dob }
                            )
                        } else cei
                    } ?: ticket?.let { t ->
                        CeiReadResult(
                            summary = "ID · ${t.passId}",
                            documentNumber = t.ceiRef.ifBlank { t.passId },
                            fullName = t.fullName,
                            dateOfBirth = t.dob,
                            nationality = ""
                        )
                    }
                    current.copy(
                        state = CheckInState.PHOTO_REVIEW,
                        validateResult = result,
                        ceiReadResult = updatedCei,
                        isLoading = false,
                        errorMessage = null
                    )
                } else {
                    // If network/HTTP error occurred, check local cached tickets as fallback
                    val cachedMatch = if (result.isHttpError && current.ceiReadResult == null &&
                        (result.httpStatus == null || result.httpStatus == 0 || result.httpStatus >= 500)) {
                        current.cachedTickets.firstOrNull {
                            it.passId.equals(query, ignoreCase = true) ||
                                it.ticketCode.equals(query, ignoreCase = true) ||
                                it.ceiRef.equals(query, ignoreCase = true)
                        }
                    } else {
                        null
                    }
                    if (cachedMatch != null) {
                        val fallbackAllowed = cachedMatch.status == "PRECHECKED" &&
                            cachedMatch.wristbandUid == null &&
                            cachedMatch.ageBand != "UNDER_15" &&
                            !(cachedMatch.ageBand == "MINOR_15_17" && cachedMatch.guardianVerified == 0)
                        val needsGuardian = cachedMatch.ageBand == "MINOR_15_17" && cachedMatch.guardianVerified == 0
                        val fallbackResult = ValidateResult(
                            allowed = fallbackAllowed,
                            needsGuardian = needsGuardian,
                            reason = if (fallbackAllowed) {
                                "Offline cache match (${cachedMatch.status})"
                            } else {
                                "Offline cache: ${cachedMatch.status}"
                            },
                            ticket = cachedMatch,
                            fromCache = true
                        )
                        if (fallbackAllowed) {
                            val updatedCei = current.ceiReadResult?.let { cei ->
                                cei.copy(
                                    fullName = cei.fullName.ifBlank { cachedMatch.fullName },
                                    dateOfBirth = cei.dateOfBirth.ifBlank { cachedMatch.dob }
                                )
                            } ?: CeiReadResult(
                                summary = "ID · ${cachedMatch.passId}",
                                documentNumber = cachedMatch.ceiRef.ifBlank { cachedMatch.passId },
                                fullName = cachedMatch.fullName,
                                dateOfBirth = cachedMatch.dob,
                                nationality = ""
                            )
                            current.copy(
                                state = CheckInState.PHOTO_REVIEW,
                                validateResult = fallbackResult,
                                ceiReadResult = updatedCei,
                                isLoading = false,
                                errorMessage = null
                            )
                        } else {
                            current.copy(
                                state = CheckInState.DB_CHECK,
                                validateResult = fallbackResult,
                                isLoading = false,
                                errorMessage = fallbackResult.reason
                            )
                        }
                    } else {
                        current.copy(
                            state = CheckInState.DB_CHECK,
                            validateResult = result,
                            isLoading = false,
                            errorMessage = result.reason
                        )
                    }
                }
            }
        }
    }

    suspend fun refreshFaceJob() {
        val state = _uiState.value
        val validation = state.validateResult ?: return
        val ticket = validation.ticket ?: return
        if (!state.canUseSavedFace() || validation.precheckRevision != null) return
        val fresh = GateApiClient.validate(state.apiBaseUrl, ticket.ceiRef, documentOnly = true)
        if (fresh.ticket?.passId != ticket.passId || !fresh.supportsQueue ||
            !(fresh.allowed || (fresh.needsGuardian && state.guardianOverride))) return
        _uiState.compareAndSet(state, state.copy(validateResult = validation.copy(
            faceJob = fresh.faceJob,
            precheckRevision = fresh.precheckRevision
        )))
    }

    fun confirmPhotoMatch(template: ByteArray? = null, reuse: Boolean = false) {
        history.clear()
        _uiState.update { it.afterPhotoMatch(template, reuse) }
    }

    fun onBandWriteUpdate(step: BandWrite) {
        if (_uiState.value.state != CheckInState.BRACELET_WRITE) return
        if (step is BandWrite.Verified) {
            _uiState.update {
                it.copy(
                    state = CheckInState.BOUND_CONFIRMATION,
                    bandWrite = step,
                    faceTemplate = null,
                    selectedRevision = null,
                    isLoading = false,
                    errorMessage = null
                )
            }
            autoResetJob?.cancel()
            autoResetJob = viewModelScope.launch {
                delay(6000)
                resetToIdle()
            }
        } else {
            _uiState.update { it.copy(bandWrite = step) }
        }
    }

    fun pauseBandWrite() {
        _uiState.update { current ->
            if (current.state != CheckInState.BRACELET_WRITE) return@update current
            current.copy(bandWrite = current.bandWrite.interrupted())
        }
    }

    fun retryBandWrite() {
        _uiState.update { current ->
            if (current.state != CheckInState.BRACELET_WRITE) return@update current
            current.copy(bandWrite = current.bandWrite.retry())
        }
    }

    fun startRegisterTicket() {
        advance { current ->
            if (current.state != CheckInState.IDLE &&
                !(current.state == CheckInState.DB_CHECK && !current.isLoading &&
                    current.validateResult?.canRegister == true)
            ) return@advance current
            current.copy(
                state = CheckInState.TICKET_QR_SCAN,
                regTicketCode = "",
                validateResult = null,
                errorMessage = null
            )
        }
    }

    fun onTicketQrScanned(raw: String) {
        val code = raw.trim()
        if (code.isBlank()) return
        advance { current ->
            if (current.state != CheckInState.TICKET_QR_SCAN) return@advance current
            val scanned = current.copy(regTicketCode = code)
            val id = current.ceiReadResult
            if (id == null) scanned.copy(state = CheckInState.ID_MRZ_SCAN)
            else scanned.withRegistrationId(id)
        }
    }

    private fun CheckInUiState.withRegistrationId(id: CeiReadResult) = copy(
        state = CheckInState.REGISTER_TICKET,
        ceiReadResult = id,
        regCeiRef = id.documentNumber,
        regFullName = id.fullName,
        regDob = formatMrzDobToIso(id.dateOfBirth),
        errorMessage = null
    )

    fun updateRegisterForm(
        ceiRef: String = _uiState.value.regCeiRef,
        fullName: String = _uiState.value.regFullName,
        dob: String = _uiState.value.regDob,
        tier: String = _uiState.value.regTier,
        guardianVerified: Boolean = _uiState.value.regGuardianVerified
    ) {
        _uiState.update {
            it.copy(
                regCeiRef = ceiRef,
                regFullName = fullName,
                regDob = dob,
                regTier = tier,
                regGuardianVerified = guardianVerified,
                errorMessage = null
            )
        }
    }

    fun submitRegisterTicket() {
        val current = _uiState.value
        if (current.state != CheckInState.REGISTER_TICKET || current.isLoading ||
            current.regTicketCode.isBlank() || current.ceiReadResult == null
        ) return
        if (current.regCeiRef.isBlank() || current.regFullName.isBlank() || current.regDob.isBlank()) {
            _uiState.update { it.copy(errorMessage = "CEI Ref, Full Name, and DOB are required.") }
            return
        }
        _uiState.update { it.copy(isLoading = true, errorMessage = null) }
        viewModelScope.launch {
            val result = GateApiClient.registerTicket(
                baseUrl = current.apiBaseUrl,
                ceiRef = current.regCeiRef,
                fullName = current.regFullName,
                dob = current.regDob,
                tier = current.regTier,
                guardianVerified = current.regGuardianVerified,
                ticketCode = current.regTicketCode
            )
            if (_uiState.value.state != CheckInState.REGISTER_TICKET ||
                _uiState.value.regTicketCode != current.regTicketCode
            ) return@launch
            if (result.ok) {
                history.clear()
                val query = result.ticket?.passId?.ifBlank { null } ?: current.regCeiRef
                _uiState.update { it.copy(state = CheckInState.DB_CHECK, scannedQuery = query) }
                validateCurrentGuest(query)
            } else {
                _uiState.update {
                    it.copy(
                        isLoading = false,
                        errorMessage = result.message
                    )
                }
            }
        }
    }
}

internal fun formatMrzDobToIso(raw: String): String {
    val digits = raw.filter { it.isDigit() }
    if (digits.length != 6) return raw
    val yy = digits.substring(0, 2).toIntOrNull() ?: return raw
    val mm = digits.substring(2, 4)
    val dd = digits.substring(4, 6)
    val century = if (yy <= 29) "20" else "19"
    return "$century${digits.substring(0, 2)}-$mm-$dd"
}
