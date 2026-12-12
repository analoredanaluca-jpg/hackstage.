package com.example.memelcscanare

import android.app.Activity
import android.nfc.NdefMessage
import android.nfc.NdefRecord
import android.nfc.NfcAdapter
import android.nfc.Tag
import android.nfc.tech.IsoDep
import android.nfc.tech.Ndef
import android.nfc.tech.NdefFormatable
import android.os.Handler
import android.os.Looper
import android.util.Log
import net.sf.scuba.smartcards.CardService
import org.jmrtd.BACKey
import org.jmrtd.PACEKeySpec
import org.jmrtd.PassportService
import org.jmrtd.lds.CardAccessFile
import org.jmrtd.lds.PACEInfo
import org.jmrtd.lds.icao.DG1File
import org.jmrtd.lds.icao.DG2File
import java.io.DataInputStream

class FestivalNfcController(private val activity: Activity) {

    private val nfcAdapter: NfcAdapter? = NfcAdapter.getDefaultAdapter(activity)
    private val mainHandler = Handler(Looper.getMainLooper())

    fun isNfcAvailable(): Boolean = nfcAdapter != null && nfcAdapter.isEnabled

    private var readerSession = 0

    fun disableReaderMode() {
        readerSession++
        runCatching {
            nfcAdapter?.disableReaderMode(activity)
        }
    }

    fun enableCeiReaderMode(
        mrzData: MrzData,
        onStatus: (String) -> Unit,
        onSuccess: (CeiReadResult) -> Unit,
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
            NfcAdapter.FLAG_READER_SKIP_NDEF_CHECK

        val session = readerSession
        try {
            adapter.enableReaderMode(activity, { tag ->
                mainHandler.post {
                    if (session == readerSession) onStatus("Tag detected. Keep the card still while reading…")
                }
                readCeiTag(
                    tag, mrzData,
                    onSuccess = { if (session == readerSession) onSuccess(it) },
                    onError = { if (session == readerSession) onError(it) }
                )
            }, flags, null)
            Log.d("FestivalNfc", "CEI reader mode requested")
            onStatus("Waiting for card. If already touching the phone, lift it and tap again.")
        } catch (e: RuntimeException) {
            Log.e("FestivalNfc", "Cannot start CEI reader", e)
            onError("Could not start NFC reader. Check NFC settings and retry.")
        }
    }

    private fun readCeiTag(
        tag: Tag,
        mrzData: MrzData,
        onSuccess: (CeiReadResult) -> Unit,
        onError: (String) -> Unit
    ) {
        Log.d("FestivalNfc", "CEI tag discovered: techList=${tag.techList.joinToString()}")
        val isoDep = IsoDep.get(tag)
        if (isoDep == null) {
            postError(onError, "Tag does not support IsoDep (not a valid CEI / eID card).")
            return
        }

        try {
            isoDep.timeout = 10000
            isoDep.connect()

            val cardService = CardService.getInstance(isoDep)
            cardService.open()

            val passportService = PassportService(
                cardService,
                PassportService.NORMAL_MAX_TRANCEIVE_LENGTH,
                PassportService.DEFAULT_MAX_BLOCKSIZE,
                false,
                false
            )
            passportService.open()

            val bacKey = BACKey(
                mrzData.documentNumber.trim(),
                mrzData.birthDate.trim(),
                mrzData.expiryDate.trim()
            )

            // Try PACE first if EF.CardAccess is present (modern CEI / eID), then fall back to BAC.
            var paceSucceeded = false
            try {
                val cardAccessIn = passportService.getInputStream(PassportService.EF_CARD_ACCESS)
                val cardAccessFile = CardAccessFile(cardAccessIn)
                val paceInfo = cardAccessFile.securityInfos
                    .filterIsInstance<PACEInfo>()
                    .firstOrNull()
                if (paceInfo != null) {
                    val paceKey = PACEKeySpec.createMRZKey(bacKey)
                    passportService.doPACE(
                        paceKey,
                        paceInfo.objectIdentifier,
                        PACEInfo.toParameterSpec(paceInfo.parameterId),
                        null
                    )
                    paceSucceeded = true
                }
            } catch (e: Exception) {
                Log.w("FestivalNfc", "PACE unavailable or failed: ${e.javaClass.simpleName}. Trying BAC.")
            }

            passportService.sendSelectApplet(paceSucceeded)
            if (!paceSucceeded) {
                passportService.doBAC(bacKey)
            }

            val dg1In = passportService.getInputStream(PassportService.EF_DG1)
            val dg1File = DG1File(dg1In)
            val mrzInfo = dg1File.mrzInfo

            val fullName = "${mrzInfo.primaryIdentifier} ${mrzInfo.secondaryIdentifier}"
                .replace("<", " ")
                .trim()
            val summary = "$fullName | Doc: ${mrzInfo.documentNumber} | DOB: ${mrzInfo.dateOfBirth} | Nat: ${mrzInfo.nationality}"

            val portrait = try {
                passportService.getInputStream(PassportService.EF_DG2).use { stream ->
                    val face = DG2File(stream).faceInfos.asSequence()
                        .flatMap { it.faceImageInfos.asSequence() }
                        .firstOrNull { it.imageLength in 1..MAX_PORTRAIT_BYTES }
                    face?.let {
                        val bytes = ByteArray(it.imageLength)
                        DataInputStream(it.imageInputStream).use { input -> input.readFully(bytes) }
                        bytes
                    }
                }
            } catch (e: Exception) {
                Log.w("FestivalNfc", "Portrait unavailable: ${e.javaClass.simpleName}")
                null
            }
            val result = CeiReadResult(
                summary = summary,
                documentNumber = mrzInfo.documentNumber,
                fullName = fullName,
                dateOfBirth = mrzInfo.dateOfBirth,
                nationality = mrzInfo.nationality,
                portrait = portrait
            )

            mainHandler.post { onSuccess(result) }
        } catch (e: Exception) {
            Log.e("FestivalNfc", "CEI / JMRTD read failed", e)
            val detail = e.localizedMessage ?: e.javaClass.simpleName
            postError(
                onError,
                "Card detected, but reading failed ($detail). Check the MRZ and tap again."
            )
        } finally {
            runCatching { isoDep.close() }
        }
    }

    fun enableWristbandWriterMode(
        baseUrl: String,
        passId: String,
        ageCode: String,
        tier: String,
        guardianOverride: Boolean,
        onBoundAndWritten: (BindResult) -> Unit,
        onError: (String) -> Unit
    ) {
        val adapter = nfcAdapter
        if (adapter == null || !adapter.isEnabled) {
            onError("NFC is unavailable or disabled on this device.")
            return
        }

        disableReaderMode()

        val flags = NfcAdapter.FLAG_READER_NFC_A or NfcAdapter.FLAG_READER_NFC_B

        adapter.enableReaderMode(activity, { tag ->
            bindAndWriteWristbandTag(
                tag = tag,
                baseUrl = baseUrl,
                passId = passId,
                ageCode = ageCode,
                tier = tier,
                guardianOverride = guardianOverride,
                onBoundAndWritten = onBoundAndWritten,
                onError = onError
            )
        }, flags, null)
    }

    private fun bindAndWriteWristbandTag(
        tag: Tag,
        baseUrl: String,
        passId: String,
        ageCode: String,
        tier: String,
        guardianOverride: Boolean,
        onBoundAndWritten: (BindResult) -> Unit,
        onError: (String) -> Unit
    ) {
        val uidHex = tag.id.joinToString("") { "%02X".format(it) }
        val ndef = Ndef.get(tag)
        val formatable = if (ndef == null) NdefFormatable.get(tag) else null

        if (ndef == null && formatable == null) {
            postError(onError, "Tag ($uidHex) does not support NDEF (expected NTAG215).")
            return
        }

        try {
            if (ndef != null) {
                ndef.connect()
                if (!ndef.isWritable) {
                    postError(onError, "Wristband tag ($uidHex) is read-only.")
                    return
                }
            } else if (formatable != null) {
                formatable.connect()
            }

            // Call POST /api/bind while tag is connected so we get the signed nfc_payload
            val bindResult = GateApiClient.bindWristbandBlocking(
                baseUrl = baseUrl,
                passId = passId,
                wristbandUid = uidHex,
                guardianOverride = guardianOverride
            )

            if (!bindResult.ok) {
                postError(onError, "Bind rejected for $uidHex: ${bindResult.message}")
                return
            }

            val payloadToWrite = bindResult.nfcPayload.ifBlank {
                "$passId|$ageCode|$tier|$uidHex"
            }
            val ndefRecord = NdefRecord.createTextRecord("en", payloadToWrite)
            val ndefMessage = NdefMessage(arrayOf(ndefRecord))

            if (ndef != null) {
                if (ndef.maxSize < ndefMessage.toByteArray().size) {
                    postError(onError, "Wristband tag ($uidHex) capacity too small.")
                    return
                }
                ndef.writeNdefMessage(ndefMessage)
            } else {
                formatable?.format(ndefMessage)
            }

            val finalResult = bindResult.copy(nfcPayload = payloadToWrite)
            mainHandler.post { onBoundAndWritten(finalResult) }
        } catch (e: Exception) {
            postError(
                onError,
                "Failed writing NDEF to $uidHex: ${e.localizedMessage ?: "Keep wristband steady against NFC antenna"}"
            )
        } finally {
            runCatching { ndef?.close() }
            runCatching { formatable?.close() }
        }
    }

    private fun postError(onError: (String) -> Unit, message: String) {
        mainHandler.post { onError(message) }
    }
}
