package com.example.memelcscanare

import net.sf.scuba.smartcards.CardService
import net.sf.scuba.smartcards.CardServiceException
import net.sf.scuba.smartcards.CommandAPDU
import net.sf.scuba.smartcards.ResponseAPDU
import org.jmrtd.PassportService
import org.jmrtd.lds.PACEInfo
import org.jmrtd.lds.SecurityInfo
import org.junit.Assert.assertEquals
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Test
import java.io.IOException

class CeiReaderTest {
    // Exercise JMRTD's real file selection and error wrapping without a physical ID.
    private class Chip(private vararg val responses: Int) : CardService() {
        var commands = 0
        var firstCommand: CommandAPDU? = null
        val nonceCommands = mutableListOf<Int>()
        val passport = PassportService(
            this, PassportService.NORMAL_MAX_TRANCEIVE_LENGTH,
            PassportService.DEFAULT_MAX_BLOCKSIZE, false, false
        ).apply { open() }

        override fun open() = Unit
        override fun close() = Unit
        override fun isOpen() = true
        override fun getATR() = byteArrayOf()
        override fun isConnectionLost(e: Exception) = e.cause is IOException
        override fun transmit(command: CommandAPDU): ResponseAPDU {
            if (commands == 0) firstCommand = command
            if (command.isPaceNonceRequest()) nonceCommands.add(commands + 1)
            val sw = responses.getOrNull(commands++)
                ?: throw CardServiceException("Lost contact", IOException())
            return ResponseAPDU(byteArrayOf((sw shr 8).toByte(), sw.toByte()))
        }
    }

    @Test fun lostFirstExchangeStopsImmediately() {
        val chip = Chip()
        assertThrows(CardServiceException::class.java) { chip.passport.readPaceInfo() }
        assertEquals(1, chip.commands)
    }

    @Test fun lostCardAccessExchangeDoesNotTriggerBac() {
        val chip = Chip(0x9000)
        assertThrows(CardServiceException::class.java) { chip.passport.readPaceInfo() }
        assertEquals(2, chip.commands)
    }

    @Test fun missingCardAccessAllowsLegacyBac() {
        val chip = Chip(0x9000, 0x6a82)
        assertNull(chip.passport.readPaceInfo())
        assertEquals(2, chip.commands)
    }

    @Test fun failedAccessIsNotTreatedAsMissingFile() {
        val chip = Chip(0x9000, 0x6982)
        assertThrows(CardServiceException::class.java) { chip.passport.readPaceInfo() }
        assertEquals(2, chip.commands)
    }

    @Test fun paceUsesMrzAndStopsOnIoFailure() {
        val pace = PACEInfo(SecurityInfo.ID_PACE_ECDH_GM_AES_CBC_CMAC_256, 2, 13)
        val mrz = MrzData("AB123456", "900101", "300101")
        val chip = Chip()
        assertThrows(CardServiceException::class.java) { chip.passport.authenticate(mrz, pace) }
        assertEquals(1, chip.commands)
        val command = requireNotNull(chip.firstCommand)
        assertEquals(0x22, command.ins)
        // MSE:Set AT includes password reference (83) and domain parameter (84).
        assertEquals(listOf(0x83, 1, PassportService.MRZ_PACE_KEY_REFERENCE.toInt(), 0x84, 1, 13),
            command.data.takeLast(6).map { it.toInt() and 0xff })
    }

    @Test fun onlyActualNonceRequestGetsLongTimeout() {
        val chip = Chip(0x9000)
        val pace = PACEInfo(SecurityInfo.ID_PACE_ECDH_GM_AES_CBC_CMAC_256, 2, 13)
        // A successful MSE followed by a transport failure during the real nonce command.
        val error = assertThrows(CardServiceException::class.java) {
            chip.passport.authenticate(MrzData("AB123456", "900101", "300101"), pace)
        }
        assertEquals(listOf(2), chip.nonceCommands)
        assertEquals(2, chip.commands)
        assertEquals(true, error.isNfcInterruption())
        assertFalse(CommandAPDU(0x10, 0x86, 0, 0, byteArrayOf(0x7c, 2, 0x01, 0)).isPaceNonceRequest())
    }

    @Test fun reconnectOnceAndPauseUntilUserRetries() {
        assertEquals(ChipAttempt.RECONNECT, ChipAttempt.FIRST.interrupted())
        assertEquals(ChipAttempt.PAUSED, ChipAttempt.RECONNECT.interrupted())
        assertEquals(ChipAttempt.PAUSED, ChipAttempt.PAUSED.interrupted())
    }

    @Test fun noAutomaticRetryForCredentialRejectionOrBadFile() {
        val chip = Chip(0x9000, 0x6300)
        val pace = PACEInfo(SecurityInfo.ID_PACE_ECDH_GM_AES_CBC_CMAC_256, 2, 13)
        val error = assertThrows(CardServiceException::class.java) {
            chip.passport.authenticate(MrzData("AB123456", "900101", "300101"), pace)
        }
        assertFalse(error.isNfcInterruption())
        assertFalse(IOException("Malformed data").isNfcInterruption())
    }

    @Test fun portraitReportsProgressAndKeepsAllBytes() {
        val source = ByteArray(27193) { it.toByte() }
        val updates = mutableListOf<Int>()
        val result = source.inputStream().readPortraitFile(source.size) { updates.add(it) }
        assertArrayEquals(source, result)
        assertEquals(100, updates.last())
        assertEquals(updates.sorted(), updates)
        assertFalse(updates.first() == 100)
    }

    @Test fun invalidPortraitLengthsAreRejected() {
        assertThrows(IllegalArgumentException::class.java) {
            byteArrayOf().inputStream().readPortraitFile(Int.MAX_VALUE) {}
        }
        assertThrows(IOException::class.java) {
            byteArrayOf(1).inputStream().readPortraitFile(100) {}
        }
    }
}
