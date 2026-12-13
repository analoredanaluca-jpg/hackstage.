package com.example.memelcscanare

enum class CheckInState {
    IDLE,
    ID_MRZ_SCAN,
    ID_CHIP_READ,
    DOCUMENT_CHECK,
    MANUAL_LOOKUP,
    DB_CHECK,
    TICKET_QR_SCAN,
    REGISTER_TICKET,
    PHOTO_REVIEW,
    BRACELET_WRITE,
    BOUND_CONFIRMATION
}

enum class DocumentKind(val label: String) {
    ID("ID card"), PASSPORT("Passport"), PERMIT("Residence permit"), OTHER("Other ID")
}

data class DocumentCheck(
    val kind: DocumentKind = DocumentKind.ID,
    val number: String = "",
    val name: String = "",
    val dob: String = "",
    val confirmed: Boolean = false
) {
    fun isValid() = confirmed && number.isNotBlank() && name.isNotBlank() && hasValidDob()

    fun hasValidDob(): Boolean {
        if (!dob.matches(Regex("[0-9]{4}-[0-9]{2}-[0-9]{2}"))) return false
        val parser = java.text.SimpleDateFormat("yyyy-MM-dd", java.util.Locale.US)
        parser.isLenient = false
        val date = parser.parse(dob, java.text.ParsePosition(0)) ?: return false
        return !date.after(java.util.Date())
    }
}

data class MrzData(
    val documentNumber: String,
    val birthDate: String, // YYMMDD
    val expiryDate: String, // YYMMDD
    val fullName: String = ""
)

data class CeiReadResult(
    val summary: String,
    val documentNumber: String,
    val fullName: String,
    val dateOfBirth: String,
    val nationality: String,
    val portrait: ByteArray? = null,
    val chipRead: Boolean = false
)

data class TicketInfo(
    val passId: String,
    val ticketCode: String,
    val ceiRef: String,
    val fullName: String,
    val dob: String,
    val ageBand: String,
    val tier: String,
    val status: String,
    val guardianVerified: Int,
    val wristbandUid: String? = null,
    val photoUrl: String? = null,
    val scansToday: Int? = null
) {
    val ageCode: String
        get() = if (ageBand == "ADULT_18_PLUS") "A" else "M"
}

data class ValidateResult(
    val allowed: Boolean,
    val needsGuardian: Boolean,
    val reason: String,
    val ticket: TicketInfo? = null,
    val isHttpError: Boolean = false,
    val httpStatus: Int? = null,
    val fromCache: Boolean = false,
    val supportsFace: Boolean = false,
    val precheckRevision: String? = null,
    val supportsPrecheck: Boolean = false,
    val supportsQueue: Boolean = false,
    val faceJob: String? = null
) {
    val canRegister: Boolean
        get() = !allowed && !needsGuardian && ticket == null &&
            (httpStatus == 404 || (!isHttpError && listOf("not found", "no match", "not prechecked", "unknown ticket")
                .any { reason.contains(it, ignoreCase = true) }))
}

data class BindResult(
    val ok: Boolean,
    val passId: String,
    val wristbandUid: String,
    val nfcPayload: String,
    val message: String,
    val bandDigest: String = "",
    val bytesWritten: Int = 0,
    val rejected: Boolean = false
)

data class RegisterTicketResult(
    val ok: Boolean,
    val message: String,
    val ticket: TicketInfo? = null
)

data class CheckInUiState(
    val faceTemplate: ByteArray? = null,
    val selectedRevision: String? = null,
    val state: CheckInState = CheckInState.IDLE,
    val apiBaseUrl: String = com.example.scannermemelc.DEFAULT_SERVER,
    val apiHealthy: Boolean? = null,
    val apiHealthDetail: String? = null,
    val serverVersion: com.example.scannermemelc.ServerVersionCheck? = null,
    val precheckedIdInput: String = "",
    val precheckedTickets: List<TicketInfo> = emptyList(),
    val cachedTickets: List<TicketInfo> = emptyList(),
    val isLoadingTickets: Boolean = false,
    val scannedQuery: String = "",
    val documentCheck: DocumentCheck? = null,
    val mrzData: MrzData? = null,
    val ceiReadResult: CeiReadResult? = null,
    val validateResult: ValidateResult? = null,
    val guardianOverride: Boolean = false,
    val bandWrite: BandWrite = BandWrite.Ready,
    val isLoading: Boolean = false,
    val errorMessage: String? = null,
    val regCeiRef: String = "",
    val regFullName: String = "",
    val regDob: String = "",
    val regTier: String = "GA",
    val regGuardianVerified: Boolean = true,
    val regTicketCode: String = ""
)

internal fun CheckInUiState.afterPhotoMatch(template: ByteArray? = null, reuse: Boolean = false): CheckInUiState {
    if (state != CheckInState.PHOTO_REVIEW) return this
    return copy(
        state = CheckInState.BRACELET_WRITE,
        bandWrite = BandWrite.Ready,
        errorMessage = null,
        selectedRevision = validateResult?.precheckRevision?.takeIf { reuse && canUseSavedFace() },
        faceTemplate = template?.takeIf { !reuse && it.size == 320 && canEnrollFace() },
        ceiReadResult = ceiReadResult?.copy(portrait = null)
    )
}

// Only a confirmed document miss starts registration. A denial or outage is not a miss.
internal fun CheckInUiState.needsTicketQr(result: ValidateResult): Boolean =
    state == CheckInState.DB_CHECK && ceiReadResult != null && regTicketCode.isBlank() &&
        !result.fromCache && !result.needsGuardian && !result.allowed &&
        (result.canRegister || (result.ticket?.status == "REGISTERED" &&
            result.ticket.wristbandUid == null && !result.isHttpError))
