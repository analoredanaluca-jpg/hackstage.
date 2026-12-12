package com.example.memelcscanare

import android.app.Activity
import android.nfc.NfcAdapter
import android.os.Build
import android.util.Log

/** Owns foreground NFC suppression between explicit read/write sessions. */
internal class NfcStandby(private val activity: Activity) {
    private val adapter = NfcAdapter.getDefaultAdapter(activity)
    private var pollingDisabled = false
    private var ignoring = false

    fun enter() {
        val nfc = adapter ?: return
        if (ignoring || pollingDisabled) return
        if (Build.VERSION.SDK_INT >= 35) {
            try {
                nfc.setDiscoveryTechnology(activity, NfcAdapter.FLAG_READER_DISABLE, NfcAdapter.FLAG_LISTEN_KEEP)
                pollingDisabled = true
                return
            } catch (_: RuntimeException) {
                // Some vendor controllers don't implement discovery configuration.
            }
        }
        // Consume tags without reading NDEF, launching another app or playing the OS sound.
        val flags = NfcAdapter.FLAG_READER_NFC_A or NfcAdapter.FLAG_READER_NFC_B or
            NfcAdapter.FLAG_READER_NFC_F or NfcAdapter.FLAG_READER_NFC_V or
            NfcAdapter.FLAG_READER_NFC_BARCODE or NfcAdapter.FLAG_READER_SKIP_NDEF_CHECK or
            NfcAdapter.FLAG_READER_NO_PLATFORM_SOUNDS
        try {
            nfc.enableReaderMode(activity, {}, flags, null)
            ignoring = true
        } catch (_: RuntimeException) {
            Log.w("GateNfc", "Could not suppress NFC discovery")
        }
    }

    fun leave() {
        try {
            if (Build.VERSION.SDK_INT >= 35 && pollingDisabled) adapter?.resetDiscoveryTechnology(activity)
            if (ignoring) adapter?.disableReaderMode(activity)
        } catch (_: RuntimeException) {
            Log.w("GateNfc", "Could not restore discovery settings")
        } finally {
            pollingDisabled = false
            ignoring = false
        }
    }
}
