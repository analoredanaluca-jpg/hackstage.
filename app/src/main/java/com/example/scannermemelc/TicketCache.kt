package com.example.scannermemelc

import android.os.Build
import java.nio.file.Files
import java.nio.file.StandardCopyOption
import org.json.JSONArray
import org.json.JSONException
import org.json.JSONObject
import java.io.DataInputStream
import java.io.DataOutputStream
import java.io.File
import java.io.IOException
import java.util.zip.ZipEntry
import java.util.zip.ZipFile
import java.util.zip.ZipOutputStream

/** No retained ticket list. Read only the compressed bucket for the scanned key. */
internal class TicketCache(private val file: File, private val server: String) {
    private data class Header(val count: Int, val buckets: Int, val raw: Boolean)

    private fun ZipFile.header(): Header? {
        val entry = getEntry("v2") ?: getEntry("v1") ?: return null
        return DataInputStream(getInputStream(entry)).use {
            if (it.readUTF() != server) null else Header(it.readInt(), it.readInt(), entry.name == "v2").also { h ->
                if (h.buckets <= 0 || h.count < 0) throw IOException("Invalid cache header")
            }
        }
    }

    private fun <T> read(action: (ZipFile, Header) -> T?): T? = try {
        ZipFile(file).use { zip -> zip.header()?.let { action(zip, it) } }
    } catch (_: IOException) {
        null // Missing or damaged files fall through to the live API.
    }

    fun count(): Int? = read { _, header -> header.count }

    fun find(input: Lookup): ResultCard? = read { zip, header ->
        fun match(key: String): ResultCard? {
            val entry = zip.getEntry(bucket(key, header.buckets)) ?: return null
            return DataInputStream(zip.getInputStream(entry).buffered()).use { data ->
                val size = data.readInt()
                var found: ResultCard? = null
                for (i in 0 until size) {
                    val candidate = data.readUTF()
                    val status = data.readUTF()
                    val name = data.readUTF()
                    val id = data.readUTF()
                    val tier = data.readUTF()
                    val digest = if (header.raw) data.readUTF().ifEmpty { null } else null
                    if (candidate == key) {
                        if (input.raw != null && (input.raw.passId != id || digest != input.raw.digest)) return@use null
                        val decision = ScanStatus.entries.firstOrNull { it.name == status } ?: return@use null
                        val thumb = zip.getEntry("thumb/$id")?.let { thumbEntry ->
                            zip.getInputStream(thumbEntry).use { it.readBytes() }
                        }?.takeIf { it.isNotEmpty() }
                        found = ResultCard(decision, TicketHolder(name, id, tier), bandDigest = digest, thumbnail = thumb)
                        break
                    }
                }
                found
            }
        }
        input.query?.let { match("T" + it.trim().uppercase()) }
            ?: input.uid?.let { match("B" + it.uppercase()) }
    }

    private fun bucket(key: String, count: Int) = ((key.hashCode() and Int.MAX_VALUE) % count).toString()

    // Download and compression happen outside the publication lock. An open reader
    // can finish with the old file even while a replacement is being published.
    fun refresh(download: (String) -> String): Boolean {
        val revision = synchronized(lock) { ++generation }
        val previous = read { zip, _ ->
            zip.getEntry("cursor")?.let { zip.getInputStream(it).bufferedReader().use { r -> r.readText() } }
        }?.takeIf { cursorPattern.matches(it) }
        val response = download(previous ?: "0")
        // Older gateways ignore the query parameter and return a full array.
        if (response.trimStart().startsWith("[")) return write(revision, JSONArray(response), null)

        val batch = JSONObject(response)
        val cursor = batch.getString("cursor")
        if (!cursorPattern.matches(cursor)) throw JSONException("Invalid cursor")
        val changes = batch.getJSONArray("tickets")
        val deleted = batch.getJSONArray("deleted")
        if (batch.getBoolean("full")) return write(revision, changes, cursor)
        if (previous == null || cursor.substringBefore('-') != previous.substringBefore('-')) return false
        if (cursor == previous && changes.length() == 0 && deleted.length() == 0) {
            return synchronized(lock) { revision == generation && file.setLastModified(System.currentTimeMillis()) }
        }
        val baseline = read { zip, header ->
            val entry = zip.getEntry("rows") ?: return@read null
            val rows = zip.getInputStream(entry).bufferedReader().use { JSONArray(it.readText()) }
            rows.takeIf { it.length() == header.count }
        } ?: return false
        val merged = LinkedHashMap<String, JSONObject>()
        fun applyRows(rows: JSONArray) {
            for (i in 0 until rows.length()) {
                val row = rows.getJSONObject(i)
                merged[row.getString("pass_id")] = row
            }
        }
        applyRows(baseline)
        for (i in 0 until deleted.length()) merged.remove(deleted.getString(i))
        applyRows(changes)
        return write(revision, JSONArray(merged.values), cursor)
    }

    private fun write(revision: Long, rows: JSONArray, cursor: String?): Boolean {
        val bucketCount = 1 + rows.length() / 64
        val groups = Array(bucketCount) { HashMap<String, ResultCard>() }
        val thumbnails = LinkedHashMap<String, ByteArray>()
        fun add(key: String, card: ResultCard) {
            val old = groups[bucket(key, bucketCount).toInt()].put(key, card)
            if (old != null && old != card) throw JSONException("Ambiguous ticket key")
        }
        for (i in 0 until rows.length()) {
            val row = rows.getJSONObject(i)
            val holder = row.toHolder()
            row.optionalKey("thumbnail")?.let(::decodeBase64)?.takeIf { it.isNotEmpty() }?.let {
                thumbnails[holder.passId] = it
            }
            val status = row.getString("status")
            val age = row.getString("age_band")
            val uid = row.optionalKey("wristband_uid")
            val decision = when {
                uid != null && status == "CHECKED_IN" && row.optString("band_state") == "ACTIVE" -> ScanStatus.Active
                status != "PRECHECKED" || uid != null -> ScanStatus.Denied
                age == "ADULT_18_PLUS" -> ScanStatus.Success
                age != "MINOR_15_17" -> ScanStatus.Denied
                row.optInt("guardian_verified") == 1 || row.optBoolean("guardian_verified") -> ScanStatus.Success
                else -> ScanStatus.Guardian
            }
            val card = ResultCard(decision, holder)
            for (key in listOfNotNull(holder.passId, row.optionalKey("ticket_code"), row.optionalKey("cei_ref"))) {
                add("T" + key.trim().uppercase(), card)
            }
            if (uid != null) {
                val active = status == "CHECKED_IN" && row.optString("band_state") == "ACTIVE"
                add("B" + uid.uppercase(), ResultCard(if (active) ScanStatus.Active else ScanStatus.Denied, holder,
                    bandDigest = row.optionalKey("band_digest")))
            }
        }
        val temp = File.createTempFile("tickets-", ".tmp", file.parentFile)
        try {
            ZipOutputStream(temp.outputStream().buffered()).use { zip ->
                val data = DataOutputStream(zip)
                zip.putNextEntry(ZipEntry("v2"))
                data.writeUTF(server)
                data.writeInt(rows.length())
                data.writeInt(bucketCount)
                zip.closeEntry()
                if (cursor != null) {
                    zip.putNextEntry(ZipEntry("cursor"))
                    zip.write(cursor.toByteArray())
                    zip.closeEntry()
                    zip.putNextEntry(ZipEntry("rows"))
                    zip.write(rows.toString().toByteArray())
                    zip.closeEntry()
                }
                for ((passId, bytes) in thumbnails) {
                    zip.putNextEntry(ZipEntry("thumb/$passId"))
                    zip.write(bytes)
                    zip.closeEntry()
                }
                groups.forEachIndexed { index, entries ->
                    if (entries.isEmpty()) return@forEachIndexed
                    zip.putNextEntry(ZipEntry(index.toString()))
                    data.writeInt(entries.size)
                    for ((key, card) in entries) {
                        val holder = requireNotNull(card.holder)
                        data.writeUTF(key)
                        data.writeUTF(card.status.name)
                        data.writeUTF(holder.name)
                        data.writeUTF(holder.passId)
                        data.writeUTF(holder.ticketType)
                        data.writeUTF(card.bandDigest.orEmpty())
                    }
                    zip.closeEntry()
                }
            }
            return synchronized(lock) { revision == generation && publish(temp) }
        } finally {
            temp.delete()
        }
    }

    // File.renameTo cannot replace an existing snapshot on Windows. The JVM
    // test stub reports SDK_INT == 0. Android 24–25 use POSIX rename.
    @android.annotation.SuppressLint("NewApi")
    private fun publish(temp: File): Boolean {
        if (Build.VERSION.SDK_INT in 1..25) return temp.renameTo(file)
        Files.move(temp.toPath(), file.toPath(), StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING)
        return true
    }

    fun clear(): Boolean = synchronized(lock) {
        generation++
        !file.exists() || file.delete()
    }

    companion object {
        private val cursorPattern = Regex("[a-f0-9]{32}-[0-9]{1,19}")
        private val lock = Any()
        private var generation = 0L
    }
}

private fun JSONObject.optionalKey(key: String) =
    if (isNull(key)) null else getString(key).trim().takeIf { it.isNotEmpty() }

internal fun JSONObject.toHolder(): TicketHolder {
    fun required(key: String): String {
        if (isNull(key) || getString(key).isBlank()) throw JSONException("Missing $key")
        return getString(key)
    }
    return TicketHolder(required("full_name"), required("pass_id"), required("tier"))
}

private val base64Values = IntArray(128) { -1 }.apply {
    for (i in 0..25) this['A'.code + i] = i
    for (i in 0..25) this['a'.code + i] = 26 + i
    for (i in 0..9) this['0'.code + i] = 52 + i
    this['+'.code] = 62
    this['/'.code] = 63
}

private fun decodeBase64(input: String): ByteArray? {
    val clean = input.filterNot(Char::isWhitespace)
    if (clean.isEmpty() || clean.length % 4 != 0) return null
    val padding = when {
        clean.endsWith("==") -> 2
        clean.endsWith("=") -> 1
        else -> 0
    }
    val out = ByteArray((clean.length / 4) * 3 - padding)
    var outIndex = 0
    for (i in clean.indices step 4) {
        val c0 = clean[i].code.takeIf { it < 128 }?.let { base64Values[it] } ?: return null
        val c1 = clean[i + 1].code.takeIf { it < 128 }?.let { base64Values[it] } ?: return null
        if (c0 < 0 || c1 < 0) return null
        val c2Char = clean[i + 2]
        val c3Char = clean[i + 3]
        val c2 = if (c2Char == '=') 0 else c2Char.code.takeIf { it < 128 }?.let { base64Values[it] } ?: return null
        val c3 = if (c3Char == '=') 0 else c3Char.code.takeIf { it < 128 }?.let { base64Values[it] } ?: return null
        if ((c2Char != '=' && c2 < 0) || (c3Char != '=' && c3 < 0)) return null
        val bits = (c0 shl 18) or (c1 shl 12) or (c2 shl 6) or c3
        out[outIndex++] = (bits shr 16).toByte()
        if (c2Char != '=') out[outIndex++] = (bits shr 8).toByte()
        if (c3Char != '=') out[outIndex++] = bits.toByte()
    }
    return out
}
