package com.example.memelcscanare

import org.junit.Assert.*
import org.junit.Test

class BandBindingTest {
    @Test fun requireSignedBindingForThisCardAndPass() {
        val binding = BandBinding("04AB", "PASS-1", "PASS-1|M|GA|04AB|abcdef123456")
        assertTrue(binding.matches("04ab"))
        assertFalse(binding.matches("04CD"))
        assertFalse(binding.copy(passId = "PASS-2").matches("04AB"))
        assertFalse(binding.copy(uid = "04CD").matches("04CD"))
        assertFalse(binding.copy(payload = "PASS-1|M|GA|04AB").matches("04AB"))
        assertFalse(binding.copy(payload = "PASS-1|M|GA|04AB|bad").matches("04AB"))
    }
}
