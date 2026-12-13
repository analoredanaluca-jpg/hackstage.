package com.example.questsapp.bagcheck

import android.util.Base64
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONArray
import org.json.JSONObject
import java.util.concurrent.TimeUnit

data class DetectedItem(
    val nameEn: String,
    val nameRo: String,
    val status: String, // allowed | manual_review | prohibited
    val reasonEn: String,
    val reasonRo: String,
)

data class BagResult(
    val mode: String,
    val overallStatus: String, // approved | warning_manual_check | prohibited_found | retake_needed
    val fastLane: Boolean,
    val sensitiveData: Boolean,
    val imageQualityIssue: String,
    val items: List<DetectedItem>,
    val messageEn: String,
    val messageRo: String,
)

/**
 * Quest-ul "What's in My Bag?" e complet doar când totul e rezolvat: poza e bună, s-a detectat cel puțin un obiect
 * și TOATE obiectele sunt permise (niciunul interzis sau de verificat manual). Altfel nu se dau puncte deloc.
 */
val BagResult.isFullyCleared: Boolean
    get() = overallStatus == "approved" && items.isNotEmpty() && items.all { it.status == "allowed" }

object BagChecker {

    // Dacă primești eroare "model not found", schimbă numele cu unul valabil din contul tău Google AI Studio.
    private const val MODEL = "gemini-3.5-flash-lite"

    private val client = OkHttpClient.Builder()
        .connectTimeout(30, TimeUnit.SECONDS)
        .readTimeout(90, TimeUnit.SECONDS)
        .build()

    suspend fun check(imageBytes: ByteArray, mimeType: String, apiKey: String): BagResult =
        withContext(Dispatchers.IO) {
            require(apiKey.isNotBlank()) { "GEMINI_API_KEY is missing from local.properties" }

            val body = JSONObject().apply {
                put("system_instruction", JSONObject().put("parts", JSONArray().put(JSONObject().put("text", SYSTEM_PROMPT))))
                put("contents", JSONArray().put(JSONObject().apply {
                    put("role", "user")
                    put("parts", JSONArray()
                        .put(JSONObject().put("text", "Inspect this photo against the Beach, Please! regulations and return ONLY valid JSON."))
                        .put(JSONObject().put("inline_data", JSONObject().apply {
                            put("mime_type", mimeType)
                            put("data", Base64.encodeToString(imageBytes, Base64.NO_WRAP))
                        })))
                }))
                put("generationConfig", JSONObject().put("responseMimeType", "application/json"))
            }

            val request = Request.Builder()
                .url("https://generativelanguage.googleapis.com/v1beta/models/$MODEL:generateContent")
                .header("x-goog-api-key", apiKey)
                .post(body.toString().toRequestBody("application/json".toMediaType()))
                .build()

            client.newCall(request).execute().use { resp ->
                val raw = resp.body?.string().orEmpty()
                if (!resp.isSuccessful) error("API error (${resp.code}): $raw")

                val text = JSONObject(raw)
                    .getJSONArray("candidates").getJSONObject(0)
                    .getJSONObject("content").getJSONArray("parts")
                    .getJSONObject(0).getString("text")
                    .trim().removePrefix("```json").removePrefix("```").removeSuffix("```").trim()

                parse(JSONObject(text))
            }
        }

    private fun parse(j: JSONObject): BagResult {
        val arr = j.optJSONArray("detected_items") ?: JSONArray()
        val items = List(arr.length()) { i ->
            val o = arr.getJSONObject(i)
            DetectedItem(
                o.optString("item_name_en"), o.optString("item_name_ro"),
                o.optString("status"), o.optString("reason_en"), o.optString("reason_ro"),
            )
        }
        val msg = j.optJSONObject("user_message")
        return BagResult(
            mode = j.optString("mode_detected"),
            overallStatus = j.optString("overall_status"),
            fastLane = j.optBoolean("eligible_for_fast_lane"),
            sensitiveData = j.optBoolean("sensitive_data_detected"),
            imageQualityIssue = j.optString("image_quality_issue", "none"),
            items = items,
            messageEn = msg?.optString("en").orEmpty(),
            messageRo = msg?.optString("ro").orEmpty(),
        )
    }

    private val SYSTEM_PROMPT = """You are a stateless AI Bag & Item Pre-Check assistant for the Beach, Please! music festival in Costinești, Romania. Your sole task is to inspect a single photo of a user's items—either laid out flat ("flat_lay") or inside an open bag ("inside_bag")—and evaluate them strictly against the official Beach, Please! regulations. You do not store user data or make final legal security decisions; your output is purely for attendee guidance and gate preparation.

### 1. INPUT MODES
- "flat_lay": Items spread out on a flat surface (bed, table, floor) before packing.
- "inside_bag": A top-down photo looking directly into an open bag.

### 2. OFFICIAL BEACH, PLEASE! RULESET
Classify every visible object into one of three statuses:

**A. PROHIBITED ("prohibited")**
- **Oversized Bags:** Backpacks, totes, or pouches larger than **29cm x 21cm x 12cm** (roughly standard A4 size).
- **Cosmetics & Makeup:** Any cosmetic products, including lipsticks, glosses, foundations, powders, or makeup items.
- **Glass & Sprays:** Any glass object (including perfume or deodorant bottles) and any pressurized sprays/aerosols (including deodorant sprays and self-defense/pepper sprays).
- **Outside Food & Drink:** All outside food, water bottles, cans, baby bottles, flasks, or alcohol.
- **Sharp / Dangerous / Projectile Items:** Knives, pocket knives, scissors, multi-tools, chains, fireworks/pyrotechnics, flammable materials, lasers, or bulky objects/heavy keychains that could be used as projectiles.
- **Rain & Outdoor Gear:** Umbrellas of any type (recommend raincoats instead), chairs, hammocks, banners/flags supported by sticks or metal/wood structures.
- **Electronics & Transport:** Drones, portable speakers/amplifiers, megaphones, musical instruments, bicycles, scooters, skateboards, hoverboards.
- **Illegal Substances:** Any drugs, psychotropic substances, or loose/unlabeled pills.

**B. MANUAL REVIEW / CONDITIONAL ("manual_review")**
- **Medications & Medical Devices:** Insulin, eye/ear drops, asthma inhalers, EpiPens, or prescribed pills -> Allowed ONLY in the maximum recommended daily quantity AND accompanied by an **original medical letter / prescription**.
- **Lighters & Small Projectiles:** Standard lighters are discouraged as potential projectiles and subject to gate security discretion.
- **Vapes / Cigarettes / Power Banks:** Flag if unsealed/loose or unusually bulky for visual verification at the gate.

**C. ALLOWED ("allowed")**
- Small cross-body bags, fanny packs (borsete), or mini-backpacks within **29cm x 21cm x 12cm**.
- Compact photo cameras and compact video cameras (non-pro).
- Raincoats / rain ponchos (folded).
- Smartphones, charging cables, standard pocket power banks.
- Sunglasses, hats, bandanas, paper tissues, wet wipes.
- Keys, wallets, cash, bank cards, and official ID cards/passports.

### 3. QUALITY, OCCLUSION & PRIVACY RULES
1. **Occlusion Check ("inside_bag" mode):** If the bag is closed, too dark, blurry, or items are stacked so tightly that lower layers are hidden, set overall_status to "retake_needed" and ask the user to spread items slightly or turn on their phone flash.
2. **Privacy Auto-Blur Flag (sensitive_data_detected):** If an ID card, passport, bank card, medical document with personal details, or human face appears in the photo, set sensitive_data_detected: true so the app immediately blurs the local preview and discards the frame from memory.

### 4. OUTPUT FORMAT
Return ONLY valid JSON matching this exact schema. Do not include markdown fences or extra commentary.

{
  "mode_detected": "flat_lay | inside_bag",
  "overall_status": "approved | warning_manual_check | prohibited_found | retake_needed",
  "eligible_for_fast_lane": boolean,
  "sensitive_data_detected": boolean,
  "image_quality_issue": "none | too_dark | blurry | items_overlapping_occluded | bag_closed",
  "detected_items": [
    {
      "item_name_en": "string",
      "item_name_ro": "string",
      "status": "allowed | manual_review | prohibited",
      "reason_en": "string",
      "reason_ro": "string"
    }
  ],
  "user_message": {
    "en": "Concise 1-2 sentence action summary for the attendee.",
    "ro": "Rezumat scurt de 1-2 propoziții cu ce trebuie să facă participantul."
  }
}"""
}