package ro.hackstage.band

import java.io.ByteArrayOutputStream
import java.io.DataOutputStream
import java.nio.ByteBuffer
import java.security.MessageDigest
import java.util.zip.CRC32

/** Signed ticket prefix, mutable sponsor bits and typed extensions. No stored UID. */
internal class RawBand private constructor(
    private val signed: ByteArray,
    val passId: String,
    val tier: String,
    val face: ByteArray?,
    val visits: Long,
    val extras: List<Extra>
) {
    class Extra(val type: Int, val bytes: ByteArray)

    val digest: String get() = MessageDigest.getInstance("SHA-256").digest(signed)
        .take(16).joinToString("") { "%02x".format(it) }

    fun encode(uid: String, mask: Long = visits, fields: List<Extra> = extras): ByteArray {
        require(mask >= 0)
        val output = ByteArrayOutputStream()
        val writer = DataOutputStream(output)
        writer.write(signed)
        writer.writeLong(mask)
        for (field in fields) {
            require(field.type in 1..255 && field.bytes.size in 1..65535)
            writer.writeByte(field.type)
            writer.writeShort(field.bytes.size)
            writer.write(field.bytes)
        }
        writer.writeInt(checksum(uid, output.toByteArray(), output.size()))
        return output.toByteArray()
    }

    // Replace a damaged signed section only if the original checksum then validates
    // the complete band, including every byte of its user-managed tail.
    fun recover(uid: String, damaged: ByteArray): RawBand? {
        val identityEnd = 6 + passId.toByteArray().size
        if (damaged.size < identityEnd || !damaged.copyOf(identityEnd).contentEquals(signed.copyOf(identityEnd))) {
            return null
        }
        // An interrupted initial write may end before the first mutable field.
        if (damaged.size <= signed.size && damaged.contentEquals(signed.copyOf(damaged.size))) return this
        if (damaged.size < signed.size + 12) return null
        val restored = signed + damaged.copyOfRange(signed.size, damaged.size)
        return runCatching { decode(uid, restored) }.getOrNull()
    }

    companion object {
        const val FACE_BYTES = 348
        const val URI = 1
        const val MEDICAL = 2
        const val POINTS = 3
        const val OTHER = 4

        fun hasMagic(data: ByteArray) = data.size >= 2 && data[0] == 72.toByte() && data[1] == 83.toByte()

        // Detect accidental damage and copies. Gate independently compares the signed
        // prefix digest with the server or its offline snapshot before accepting a band.
        private fun checksum(uid: String, data: ByteArray, length: Int): Int {
            require(uid.isNotBlank())
            return CRC32().apply {
                update(uid.uppercase().toByteArray())
                update(data, 0, length)
            }.value.toInt()
        }

        fun decode(uid: String, bytes: ByteArray): RawBand {
            require(hasMagic(bytes) && bytes.size >= 3 && bytes[2] == 2.toByte()) { "Unknown RAW version" }
            require(bytes.size >= 28) { "Truncated RAW ticket" }
            val input = ByteBuffer.wrap(bytes)
            val end = bytes.size - 4
            require(input.getInt(end) == checksum(uid, bytes, end)) { "Damaged RAW data or wrong band" }
            input.limit(end)
            input.position(3)
            fun byte() = input.get().toInt() and 255
            fun take(n: Int): ByteArray {
                require(n in 1..input.remaining()) { "Invalid field length" }
                return ByteArray(n).also { input.get(it) }
            }
            val flags = byte()
            require(flags <= 3)
            val idLength = byte()
            val tierLength = byte()
            val pass = take(idLength).decodeToString(throwOnInvalidSequence = true)
            val tier = take(tierLength).decodeToString(throwOnInvalidSequence = true)
            require(pass.isNotBlank() && tier.isNotBlank())
            val face = if (flags and 2 != 0) take(FACE_BYTES) else null
            require(input.remaining() >= 16)
            input.position(input.position() + 8) // truncated HMAC-SHA256
            val signed = bytes.copyOf(input.position())
            val visits = input.long
            require(visits >= 0)
            val extras = mutableListOf<Extra>()
            while (input.hasRemaining()) {
                require(input.remaining() >= 3)
                val type = byte()
                require(type > 0)
                extras.add(Extra(type, take(input.short.toInt() and 65535)))
            }
            return RawBand(signed, pass, tier, face, visits, extras)
        }
    }
}
