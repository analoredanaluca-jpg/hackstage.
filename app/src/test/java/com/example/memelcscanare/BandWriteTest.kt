package com.example.memelcscanare

import com.example.memelcscanare.BandWrite.Verify
import org.junit.Assert.*
import org.junit.Test
import java.io.IOException

class BandWriteTest {
    private val ticket = byteArrayOf(1, 2, 3, 4)
    private val binding = BindResult(true, "PASS-1", "04AB", "private", "Linked")
    private val band = PendingBand(binding, ticket)

    @Test fun firstFormatNeedsRediscoveryEvenIfAndroidReportsSuccess() {
        var writes = 0
        val step = band.writeOnce({ writes++ }, null) as Verify
        assertEquals(Verify.Reason.FirstFormat, step.reason)
        val verified = step.band.verify("04AB") { ticket.copyOf() } as BandWrite.Verified
        assertEquals(1, writes)
        assertEquals(ticket.size, verified.result.bytesWritten)
        assertEquals("", verified.result.nfcPayload)
        assertEquals("PASS-1", verified.result.passId)
    }

    @Test fun formatThrowsAfterWritingAndSameBandConfirmsWithoutAnotherWrite() {
        var memory: ByteArray? = null
        var writes = 0
        val step = band.writeOnce({
            writes++
            memory = ticket.copyOf()
            throw IOException("Lost final response")
        }, null) as Verify
        val wrong = step.band.verify("04AC") { error("Do not read another card") } as Verify
        assertEquals(Verify.Reason.WrongBand, wrong.reason)
        assertTrue(wrong.band.verify("04ab") { memory } is BandWrite.Verified)
        assertEquals(1, writes)
    }

    @Test fun liveReadCanConfirmAnAmbiguousWrite() {
        val step = band.writeOnce({ throw IOException() }, { ticket.copyOf() })
        assertTrue(step is BandWrite.Verified)
        assertTrue(band.writeOnce({}, { ticket.copyOf() }) is BandWrite.Verified)
    }

    @Test fun lostContactAndDifferentContentsCannotConfirm() {
        val step = band.writeOnce({}, { throw IOException() }) as Verify
        assertEquals(Verify.Reason.Interrupted, step.reason)
        assertEquals(Verify.Reason.Unreadable, (step.band.verify("04AB") { null } as Verify).reason)
        assertEquals(Verify.Reason.Unreadable, (step.band.verify("04AB") { throw IOException() } as Verify).reason)
        assertEquals(Verify.Reason.Mismatch, (step.band.verify("04AB") { byteArrayOf(1, 2) } as Verify).reason)
        assertTrue(band.writeOnce({}, { byteArrayOf(1, 2, 3, 5) }) is Verify)
    }

    @Test fun interruptionNeverRestartsAnUncertainBinding() {
        val interrupted = BandWrite.Writing(band).interrupted() as Verify
        assertSame(band, interrupted.band)
        assertSame(interrupted, interrupted.retry())
        assertSame(interrupted, interrupted.interrupted())
        val disabled = Verify(band, Verify.Reason.Interrupted, readerOff = true)
        val resumed = disabled.retry() as Verify
        assertFalse(resumed.paused)
        assertSame(band, resumed.band)
        val unknown = BandWrite.Linking.interrupted()
        assertTrue(unknown.paused)
        assertSame(unknown, unknown.retry())
        assertSame(BandWrite.Ready, BandWrite.Stopped("Read-only").retry())
    }

    @Test fun emptyOrUnconfirmedBindingCannotBeVerified() {
        assertTrue(runCatching { PendingBand(binding.copy(ok = false), ticket) }.isFailure)
        assertTrue(runCatching { PendingBand(binding.copy(wristbandUid = ""), ticket) }.isFailure)
        assertTrue(runCatching { PendingBand(binding, byteArrayOf()) }.isFailure)
    }
}
