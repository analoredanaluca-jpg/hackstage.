package com.example.memelcscanare

// A server binding is not proof that the ticket reached the wristband.
sealed interface BandWrite {
    data object Ready : BandWrite
    data object Linking : BandWrite
    class Writing(val band: PendingBand) : BandWrite
    class Verify(val band: PendingBand, val reason: Reason, val readerOff: Boolean = false) : BandWrite {
        enum class Reason { FirstFormat, Interrupted, WrongBand, Unreadable, Mismatch }
    }
    class Stopped(val message: String, val canRetry: Boolean = true) : BandWrite
    class Verified(val result: BindResult) : BandWrite

    val busy get() = this is Linking || this is Writing
    val paused get() = this is Stopped || (this is Verify && readerOff)

    fun interrupted(): BandWrite = when (this) {
        is Writing -> Verify(band, Verify.Reason.Interrupted)
        is Verify, is Stopped, is Verified -> this
        else -> Stopped("Check-in was interrupted. Inspect the same band before continuing.", false)
    }

    fun retry(): BandWrite = when {
        this is Verify && readerOff -> Verify(band, reason)
        this is Stopped && canRetry -> Ready
        else -> this
    }
}

// Retain only the expected ticket in memory for the current guest. A verification
// tap has no writer or API client, even if a different blank band is presented.
class PendingBand internal constructor(result: BindResult, private val expected: ByteArray) {
    private val receipt = result.copy(nfcPayload = "", bytesWritten = expected.size)
    val uid get() = receipt.wristbandUid

    init {
        require(receipt.ok && uid.isNotBlank() && expected.isNotEmpty())
    }

    internal fun writeOnce(write: () -> Unit, read: (() -> ByteArray?)?): BandWrite {
        val matched = writeAndCheck(write, read, expected)
        if (matched) return BandWrite.Verified(receipt)
        val reason = if (read == null) BandWrite.Verify.Reason.FirstFormat else BandWrite.Verify.Reason.Interrupted
        return BandWrite.Verify(this, reason)
    }

    internal fun verify(tagUid: String, read: () -> ByteArray?): BandWrite {
        if (!uid.equals(tagUid, ignoreCase = true)) {
            return BandWrite.Verify(this, BandWrite.Verify.Reason.WrongBand)
        }
        val actual = try { read() } catch (_: Exception) { null }
        return when {
            actual == null -> BandWrite.Verify(this, BandWrite.Verify.Reason.Unreadable)
            actual.contentEquals(expected) -> BandWrite.Verified(receipt)
            else -> BandWrite.Verify(this, BandWrite.Verify.Reason.Mismatch)
        }
    }
}

// Android may report a transport error after the tag accepted the write.
// Never repeat the write. Only a fresh read of the complete message can confirm it.
internal fun writeAndCheck(write: () -> Unit, read: (() -> ByteArray?)?, expected: ByteArray): Boolean {
    try {
        write()
    } catch (_: Exception) {
        // The outcome is still unknown. Try a live read on this connection if possible.
    }
    if (read == null) return false
    return try { expected.contentEquals(read()) } catch (_: Exception) { false }
}
