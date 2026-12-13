package com.example.questsapp.bracelet

import android.content.Intent
import android.nfc.NdefMessage
import android.nfc.NfcAdapter
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.questsapp.rewards.ui.ActionButton
import com.example.questsapp.ui.BG
import com.example.questsapp.ui.GREEN
import ro.hackstage.band.RawBand
import ro.hackstage.band.readRaw
import ro.hackstage.band.publishedField

// Only render validated medical-first messages. Never follow URLs or display arbitrary tag text.
@Suppress("DEPRECATION")
internal fun medicalTapText(intent: Intent): String? = runCatching {
    if (intent.action != NfcAdapter.ACTION_NDEF_DISCOVERED || intent.type != "text/plain") return null
    val uid = intent.getByteArrayExtra(NfcAdapter.EXTRA_ID)?.joinToString("") { "%02X".format(it) }
        ?: return null
    val message = intent.getParcelableArrayExtra(NfcAdapter.EXTRA_NDEF_MESSAGES)
        ?.singleOrNull() as? NdefMessage ?: return null
    val records = message.records
    if (publishedField(records.first())?.type != RawBand.MEDICAL) return null
    val raw = readRaw(uid, records)
    if (raw != null && raw.extras.none { it.type == RawBand.MEDICAL }) return null
    records.first().payload.decodeToString(3).substringAfter('\n')
}.getOrNull()

class MedicalTapActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val text = medicalTapText(intent) ?: return finish()
        setContent {
            Column(
                Modifier.fillMaxSize().background(BG).safeDrawingPadding()
                    .verticalScroll(rememberScrollState()).padding(24.dp),
                verticalArrangement = Arrangement.spacedBy(20.dp)
            ) {
                Text("Medical information", fontSize = 28.sp, fontWeight = FontWeight.Bold, color = GREEN)
                Text("Provided by the wristband owner · Unverified", color = Color.LightGray)
                Text(text, fontSize = 20.sp, lineHeight = 32.sp, color = Color.White)
                ActionButton("CLOSE", enabled = true, onClick = { finish() })
            }
        }
    }
}
