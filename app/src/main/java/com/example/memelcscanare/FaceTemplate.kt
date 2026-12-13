package com.example.memelcscanare

import android.nfc.NdefRecord
import android.util.Base64
import kotlin.math.abs
import kotlin.math.roundToInt

internal const val FACE_MODEL = "buffalo_l-r50-int5-v1"
internal const val SEALED_SIZE = 348 // 12-byte nonce, 320-byte vector, 16-byte GCM tag

// Cosine similarity is scale invariant. Use the full symmetric signed range per vector.
internal fun packFace(features: FloatArray): ByteArray {
    require(features.size == 512 && features.all { it.isFinite() })
    val peak = features.maxOf { abs(it) }
    require(peak > 0f)
    val result = ByteArray(320)
    features.forEachIndexed { index, value ->
        val bits = ((value / peak * 15).roundToInt() and 31)
        val offset = index * 5
        val byte = offset / 8
        val shift = offset % 8
        result[byte] = (result[byte].toInt() or (bits shl shift)).toByte()
        if (shift > 3) result[byte + 1] = (bits ushr (8 - shift)).toByte()
    }
    return result
}

internal fun ByteArray.b64(): String = Base64.encodeToString(this, Base64.NO_WRAP)

internal fun faceRecord(sealed: ByteArray): NdefRecord {
    require(sealed.size == SEALED_SIZE)
    return NdefRecord.createExternal("hackstage", "face1", sealed)
}

internal fun isFaceRecord(record: NdefRecord) =
    record.tnf == NdefRecord.TNF_EXTERNAL_TYPE && record.type.contentEquals("hackstage:face1".toByteArray())
