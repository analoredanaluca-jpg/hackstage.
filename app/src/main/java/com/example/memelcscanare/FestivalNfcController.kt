package com.example.memelcscanare

import android.nfc.NfcAdapter
import android.nfc.Tag
import android.nfc.tech.IsoDep
import android.nfc.tech.Ndef
import android.nfc.tech.NdefFormatable
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.util.Log
import androidx.activity.ComponentActivity
import androidx.lifecycle.lifecycleScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import net.sf.scuba.smartcards.CardServiceException
import net.sf.scuba.smartcards.CommandAPDU
import net.sf.scuba.smartcards.IsoDepCardService
import net.sf.scuba.smartcards.ResponseAPDU
import org.jmrtd.BACKey
import org.jmrtd.PACEKeySpec
import org.jmrtd.PassportService
import org.jmrtd.lds.CardAccessFile
import org.jmrtd.lds.PACEInfo
import org.jmrtd.lds.icao.DG1File
import org.jmrtd.lds.icao.DG2File
import java.io.DataInputStream
import java.io.IOException
import java.io.InputStream
import java.util.concurrent.atomic.AtomicReference

class FestivalNfcController(private val activity: ComponentActivity) {

    private val nfcAdapter: NfcAdapter? = NfcAdapter.getDefaultAdapter(activity)
    private val mainHandler = Handler(Looper.getMainLooper())

    fun isNfcAvailable(): Boolean = nfcAdapter != null && nfcAdapter.isEnabled

    @Volatile private var readerSession = 0
    @Volatile var writingBand = false
        private set
    private val activeCard = AtomicReference<IsoDep?>()

    private val quiet = NfcStandby(activity)
    private var foreground = false
    private var registered = false

    fun resume() {
        foreground = true
        standby()
    }

    fun standby() {
        disableReaderMode()
        if (foreground) quiet.enter()
    }

    fun release() {
        foreground = false
        disableReaderMode()
    }

    private fun disableReaderMode() {
        quiet.leave()
        readerSession++
        activeCard.getAndSet(null)?.let { card ->
            activity.lifecycleScope.launch(Dispatchers.IO) { runCatching { card.close() } }
        }
        if (registered) {
            registered = false
            runCatching { nfcAdapter?.disableReaderMode(activity) }
        }
    }

    fun enableCeiReaderMode(
        server: String,
        mrzData: MrzData,
        onStatus: (String) -> Unit,
        onSuccess: (CeiReadResult) -> Unit,
        onInterrupted: () -> Unit,
        onError: (String) -> Unit
    ) {
        val adapter = nfcAdapter
        if (adapter == null || !adapter.isEnabled) {
            onError("NFC is unavailable or disabled on this device.")
            return
        }

        disableReaderMode()

        val flags = NfcAdapter.FLAG_READER_NFC_A or
            NfcAdapter.FLAG_READER_NFC_B or
            NfcAdapter.FLAG_READER_SKIP_NDEF_CHECK or
            NfcAdapter.FLAG_READER_NO_PLATFORM_SOUNDS

        val options = Bundle().apply {
            putInt(NfcAdapter.EXTRA_READER_PRESENCE_CHECK_DELAY, 1000)
        }
        val session = readerSession
        val stored = activity.lifecycleScope.async(Dispatchers.IO) {
            GateApiClient.hasPortrait(server, documentKey(mrzData.documentNumber))
        }
        try {
            adapter.enableReaderMode(activity, { tag ->
                if (session != readerSession) return@enableReaderMode
                val card = IsoDep.get(tag)
                if (card == null) {
                    mainHandler.post { if (session == readerSession) onError("Tap an electronic ID or passport.") }
                    return@enableReaderMode
                }
                if (!activeCard.compareAndSet(null, card)) return@enableReaderMode
                activity.lifecycleScope.launch(Dispatchers.IO) {
                    try {
                        fun status(message: String) {
                            mainHandler.post { if (session == readerSession) onStatus(message) }
                        }
                        status("Card detected. Hold it flat and still against the phone.")
                        // Let the card settle in the RF field before sending the first command.
                        delay(150)
                        if (session != readerSession) return@launch
                        readCeiTag(
                            card, mrzData, ::status,
                            hasPortrait = { number, name, dob ->
                                portraitOnFile(mrzData.documentNumber, number, stored.await()) {
                                    GateApiClient.hasPortrait(server, it, name, formatMrzDobToIso(dob))
                                }
                            },
                            onSuccess = { if (session == readerSession) onSuccess(it) },
                            onInterrupted = { if (session == readerSession) onInterrupted() },
                            onError = { if (session == readerSession) onError(it) }
                        )
                    } finally {
                        if (activeCard.compareAndSet(card, null)) runCatching { card.close() }
                    }
                }
            }, flags, options)
            registered = true
            Log.d("FestivalNfc", "CEI reader mode requested")
            onStatus("Waiting for card. If already touching the phone, lift it and tap again.")
        } catch (e: RuntimeException) {
            Log.e("FestivalNfc", "Cannot start CEI reader", e)
            onError("Could not start NFC reader. Check NFC settings and retry.")
        }
    }

    private suspend fun readCeiTag(
        isoDep: IsoDep,
        mrzData: MrzData,
        onStatus: (String) -> Unit,
        hasPortrait: suspend (String, String, String) -> Boolean,
        onSuccess: (CeiReadResult) -> Unit,
        onInterrupted: () -> Unit,
        onError: (String) -> Unit
    ) {
        val start = SystemClock.elapsedRealtime()
        var stage = "connecting"
        fun progress(step: String) {
            stage = step
            Log.d("FestivalNfc", "CEI $stage at ${SystemClock.elapsedRealtime() - start} ms")
            onStatus("Keep the card still – $stage…")
        }

        try {
            // JMRTD and SCUBA both notify listeners for a single APDU. Apply the
            // timeout at the transport instead, around the actual nonce exchange.
            val service = object : IsoDepCardService(isoDep) {
                override fun transmit(command: CommandAPDU): ResponseAPDU {
                    if (!command.isPaceNonceRequest()) return super.transmit(command)
                    val waiting = Runnable {
                        if (activeCard.get() === isoDep) {
                            onStatus("Waiting for the chip. Keep the card still for up to a minute.")
                        }
                    }
                    isoDep.timeout = PACE_NONCE_TIMEOUT_MS
                    mainHandler.postDelayed(waiting, 3000L)
                    try {
                        val response = super.transmit(command)
                        isoDep.timeout = NORMAL_TIMEOUT_MS
                        Log.d("FestivalNfc", "PACE response at ${SystemClock.elapsedRealtime() - start} ms")
                        return response
                    } finally {
                        mainHandler.removeCallbacks(waiting)
                    }
                }
            }
            val passportService = PassportService(
                service,
                PassportService.NORMAL_MAX_TRANCEIVE_LENGTH,
                PassportService.DEFAULT_MAX_BLOCKSIZE,
                false,
                false
            )
            passportService.open()
            isoDep.timeout = 1800

            progress("reading chip capabilities")
            val pace = passportService.readPaceInfo()
            isoDep.timeout = NORMAL_TIMEOUT_MS
            progress("authenticating")
            passportService.authenticate(mrzData, pace)

            progress("reading identity")
            val mrzInfo = passportService.getInputStream(
                PassportService.EF_DG1, PassportService.DEFAULT_MAX_BLOCKSIZE
            ).use { DG1File(it).mrzInfo }

            val fullName = "${mrzInfo.primaryIdentifier} ${mrzInfo.secondaryIdentifier}"
                .replace("<", " ")
                .trim()
            val summary = "$fullName | Doc: ${mrzInfo.documentNumber} | DOB: ${mrzInfo.dateOfBirth} | Nat: ${mrzInfo.nationality}"

            val document = documentKey(mrzInfo.documentNumber)
            val skipPortrait = hasPortrait(document, fullName, mrzInfo.dateOfBirth)
            val portrait = if (skipPortrait) null else try {
                progress("reading portrait")
                passportService.getInputStream(PassportService.EF_DG2, PassportService.DEFAULT_MAX_BLOCKSIZE).use { stream ->
                    val data = stream.readPortraitFile(stream.length) { percent ->
                        onStatus("Identity read. Keep still for the portrait ($percent%).")
                    }
                    val face = DG2File(data.inputStream()).faceInfos.asSequence()
                        .flatMap { it.faceImageInfos.asSequence() }
                        .firstOrNull { it.imageLength in 1..MAX_PORTRAIT_BYTES }
                    face?.let {
                        val bytes = ByteArray(it.imageLength)
                        DataInputStream(it.imageInputStream).use { input -> input.readFully(bytes) }
                        bytes
                    }
                }
            } catch (e: Exception) {
                if (e.isNfcInterruption()) throw e
                Log.w("FestivalNfc", "Portrait unavailable: ${e.javaClass.simpleName}")
                null
            }
            val result = CeiReadResult(
                summary = summary,
                documentNumber = document,
                fullName = fullName,
                dateOfBirth = mrzInfo.dateOfBirth,
                nationality = mrzInfo.nationality,
                portrait = portrait,
                chipRead = true
            )

            Log.d("FestivalNfc", "CEI completed in ${SystemClock.elapsedRealtime() - start} ms, portrait=${portrait != null}")
            mainHandler.post { onSuccess(result) }
        } catch (e: Exception) {
            val root = generateSequence<Throwable>(e) { it.cause }.last()
            val sw = e.cardStatus()
            Log.w("FestivalNfc", "CEI failed while $stage after ${SystemClock.elapsedRealtime() - start} ms: " +
                "${root.javaClass.simpleName}, sw=${sw?.toString(16)}")
            if (e.isNfcInterruption()) {
                mainHandler.post { onInterrupted() }
                return
            }
            val message = when {
                stage == "authenticating" ->
                    "Chip authentication failed. Rescan the printed MRZ and check the document number and dates."
                else -> "Could not finish $stage. Lift the card and tap again, or check manually."
            }
            postError(onError, message)
        }
    }

    fun enableWristbandWriterMode(
        faceTemplate: ByteArray?,
        precheckRevision: String?,
        baseUrl: String,
        passId: String,
        guardianOverride: Boolean,
        verification: BandWrite.Verify?,
        onUpdate: (BandWrite) -> Unit
    ) {
        fun unavailable() {
            onUpdate(if (verification == null) {
                BandWrite.Stopped("Enable NFC on this phone, then try again.")
            } else {
                BandWrite.Verify(verification.band, verification.reason, readerOff = true)
            })
        }

        val adapter = nfcAdapter
        if (adapter == null || !adapter.isEnabled) {
            unavailable()
            return
        }

        disableReaderMode()
        val session = readerSession
        val claimed = java.util.concurrent.atomic.AtomicBoolean()
        val flags = NfcAdapter.FLAG_READER_NFC_A or NfcAdapter.FLAG_READER_NFC_B or
            NfcAdapter.FLAG_READER_NO_PLATFORM_SOUNDS
        fun publish(step: BandWrite) {
            mainHandler.post { if (session == readerSession) onUpdate(step) }
        }
        try {
            adapter.enableReaderMode(activity, { tag ->
                if (session != readerSession || !claimed.compareAndSet(false, true)) return@enableReaderMode
                if (verification != null) {
                    val result = verification.band.verify(tag.bandUid()) {
                        val ndef = Ndef.get(tag) ?: return@verify null
                        try {
                            ndef.connect()
                            ndef.ndefMessage?.toByteArray()
                        } finally {
                            runCatching { ndef.close() }
                        }
                    }
                    publish(result)
                    // A wrong or unreadable band must leave the read-only reader armed.
                    if (result is BandWrite.Verify) claimed.set(false)
                    return@enableReaderMode
                }

                writingBand = true
                try {
                    val result = bindAndWriteWristbandTag(
                        tag, baseUrl, passId, guardianOverride, session, faceTemplate, precheckRevision, ::publish
                    )
                    publish(result)
                } finally {
                    mainHandler.post { writingBand = false }
                }
            }, flags, null)
            registered = true
        } catch (_: RuntimeException) {
            unavailable()
        }
    }

    private fun bindAndWriteWristbandTag(
        tag: Tag,
        baseUrl: String,
        passId: String,
        guardianOverride: Boolean,
        session: Int,
        faceTemplate: ByteArray?,
        precheckRevision: String?,
        publish: (BandWrite) -> Unit
    ): BandWrite {
        val uid = tag.bandUid()
        val ndef = Ndef.get(tag)
        val formatter = if (ndef == null) NdefFormatable.get(tag) else null
        if (uid.isBlank() || IsoDep.get(tag) != null || (ndef == null && formatter == null)) {
            return BandWrite.Stopped("Use a blank NTAG215 wristband. Remove any ID or payment card.")
        }

        var requested = false
        try {
            if (ndef != null) {
                ndef.connect()
                if (!ndef.isWritable) return BandWrite.Stopped("This band is read-only. Use a writable band.")
                if (ndef.ndefMessage?.records?.any { it.tnf != android.nfc.NdefRecord.TNF_EMPTY } == true) {
                    return BandWrite.Stopped("This band already contains data. Inspect it or use a blank band.")
                }
            } else {
                if (faceTemplate != null || precheckRevision != null) {
                    return BandWrite.Stopped("Face enrollment needs a formatted NTAG215 or larger.")
                }
                requireNotNull(formatter).connect()
            }
            if (session != readerSession) return BandWrite.Ready
            publish(BandWrite.Linking)
            requested = true
            val binding = GateApiClient.bindWristbandBlocking(
                faceTemplate = faceTemplate,
                precheckRevision = precheckRevision,
                capacity = ndef?.maxSize ?: 48, // Conservative limit before first format.
                baseUrl = baseUrl,
                passId = passId,
                wristbandUid = uid,
                guardianOverride = guardianOverride
            )
            if (!binding.ok) {
                return if (binding.rejected) BandWrite.Stopped(binding.message)
                else BandWrite.Stopped("The server didn’t confirm the link. Inspect this band or check the dashboard before trying again.", false)
            }
            val raw = binding.rawBand(uid, passId)
            if ((raw.face != null) != (faceTemplate != null || precheckRevision != null)) {
                return BandWrite.Stopped("The server linked this band but the face record could not be confirmed.", false)
            }
            val message = ro.hackstage.band.rawMessage(raw.encode(uid))
            if (ndef != null && ndef.maxSize < message.byteArrayLength) {
                return BandWrite.Stopped("The ticket is linked but this band is too small. Ask the desk for help.", false)
            }

            val band = PendingBand(binding, message.toByteArray())
            if (session != readerSession) return BandWrite.Verify(band, BandWrite.Verify.Reason.Interrupted)
            publish(BandWrite.Writing(band))
            return if (ndef != null) {
                band.writeOnce({ ndef.writeNdefMessage(message) }, { ndef.ndefMessage?.toByteArray() })
            } else {
                // Ndef becomes available only when Android discovers the formatted tag again.
                band.writeOnce({ requireNotNull(formatter).format(message) }, read = null)
            }
        } catch (_: Exception) {
            return if (requested) {
                BandWrite.Stopped("The server may have linked this band. Check the same band before continuing.", false)
            } else {
                BandWrite.Stopped("Could not read the band. Lift it, then hold it against the phone again.")
            }
        } finally {
            runCatching { ndef?.close() }
            runCatching { formatter?.close() }
        }
    }

    private fun postError(onError: (String) -> Unit, message: String) {
        mainHandler.post { onError(message) }
    }
}

private const val NORMAL_TIMEOUT_MS = 2500
private const val PACE_NONCE_TIMEOUT_MS = 60_000

// The first GENERAL AUTHENTICATE contains an empty Dynamic Authentication Data object.
internal fun CommandAPDU.isPaceNonceRequest(): Boolean =
    ins == 0x86 && nc == 2 && data.contentEquals(byteArrayOf(0x7c, 0x00))

internal fun Throwable.isNfcInterruption(): Boolean {
    if (cardStatus() != null) return false
    val root = generateSequence(this) { it.cause }.last()
    return root is android.nfc.TagLostException || root is SecurityException ||
        (root is IOException && generateSequence(this) { it.cause }.any { it is CardServiceException })
}

internal fun documentKey(number: String) = number.trim().trimEnd('<').uppercase()

internal fun portraitOnFile(
    printed: String,
    chip: String,
    prefetched: Boolean?,
    lookup: (String) -> Boolean?
): Boolean {
    val number = documentKey(chip)
    if (number.isEmpty()) return true
    if (number == documentKey(printed) && prefetched == true) return true
    // A number-only miss can still have a prechecked portrait awaiting its first ID link.
    // Keep the ID read text-only if the server still cannot confirm a missing portrait.
    return lookup(number) != false
}

// DG2 contains the photo plus its biometric headers. Bound the allocation before
// reading the chip's declared length, and report actual bytes received.
internal fun InputStream.readPortraitFile(length: Int, progress: (Int) -> Unit): ByteArray {
    require(length in 1..(MAX_PORTRAIT_BYTES + 65536))
    val data = ByteArray(length)
    val input = DataInputStream(this)
    var offset = 0
    val chunk = (length / 20).coerceIn(1, 2048)
    while (offset < length) {
        val count = minOf(chunk, length - offset)
        input.readFully(data, offset, count)
        offset += count
        progress(offset * 100 / length)
    }
    return data
}

internal fun PassportService.authenticate(mrzData: MrzData, pace: PACEInfo?) {
    val bacKey = BACKey(mrzData.documentNumber, mrzData.birthDate, mrzData.expiryDate)
    if (pace == null) {
        sendSelectApplet(false)
        doBAC(bacKey)
        return
    }
    val key = PACEKeySpec.createMRZKey(bacKey)
    doPACE(key, pace.objectIdentifier, PACEInfo.toParameterSpec(pace.parameterId), pace.parameterId)
    sendSelectApplet(true)
}

private fun Throwable.cardStatus(): Int? = generateSequence(this) { it.cause }
    .filterIsInstance<CardServiceException>()
    .firstOrNull { it.sw != CardServiceException.SW_NONE }?.sw?.and(0xffff)

// Only an explicit card response can indicate that the optional file is absent.
// A transport failure must end this session before any further APDUs are sent.
internal fun PassportService.readPaceInfo(): PACEInfo? {
    try {
        sendSelectMF()
    } catch (e: CardServiceException) {
        // Some documents already start at the master file and reject explicit selection.
        if (e.cardStatus() !in setOf(0x6a82, 0x6a86, 0x6d00)) throw e
    }
    val infos = try {
        getInputStream(PassportService.EF_CARD_ACCESS, PassportService.DEFAULT_MAX_BLOCKSIZE)
            .use { CardAccessFile(it).securityInfos.filterIsInstance<PACEInfo>() }
    } catch (e: Exception) {
        if (e.cardStatus() == 0x6a82) return null
        throw e
    }
    if (infos.isEmpty()) return null
    return infos.firstOrNull { info ->
        info.parameterId != null && runCatching { PACEInfo.toParameterSpec(info.parameterId) }.isSuccess
    } ?: throw CardServiceException("Unsupported PACE parameters")
}
