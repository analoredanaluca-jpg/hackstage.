package com.example.scannermemelc

import java.io.DataInputStream
import java.io.DataOutputStream
import java.io.File
import java.io.IOException
import java.security.MessageDigest

enum class ScanDirection { IN, OUT }

internal data class PendingScan(
    val id: String,
    val passId: String,
    val scannedAt: Long,
    val direction: ScanDirection
)

/** Separate confirmed actions from legacy automatic receipts, which have no direction. */
internal class ScanQueue(cache: File, server: String) {
    private val key = MessageDigest.getInstance("SHA-256").digest(server.toByteArray())
        .joinToString("") { "%02x".format(it) }
    private val directory = File(cache.parentFile, "${cache.name}.pending/actions/$key")
    private fun file(id: String) = File(directory, "$id.scan")
    private fun files() = directory.listFiles { f -> f.extension == "scan" }.orEmpty()

    fun size() = files().size
    fun rejectedCount() = directory.listFiles { f -> f.extension == "rejected" }?.size ?: 0

    fun reject(scan: PendingScan) {
        file(scan.id).renameTo(File(directory, "${scan.id}.rejected"))
    }

    fun retryRejected() {
        directory.listFiles { f -> f.extension == "rejected" }?.forEach {
            it.renameTo(file(it.nameWithoutExtension))
        }
    }

    fun save(scan: PendingScan): Boolean = try {
        directory.mkdirs()
        val tmp = File.createTempFile("receipt", ".tmp", directory)
        try {
            tmp.outputStream().use { stream ->
                val data = DataOutputStream(stream)
                data.writeLong(scan.scannedAt)
                data.writeUTF(scan.passId)
                data.writeUTF(scan.direction.name)
                stream.fd.sync()
            }
            tmp.renameTo(file(scan.id))
        } finally {
            tmp.delete()
        }
    } catch (_: IOException) {
        false
    }

    fun contains(scan: PendingScan) = file(scan.id).exists()
    fun remove(scan: PendingScan) = file(scan.id).delete()

    fun pending(): Sequence<PendingScan> = files().asSequence().mapNotNull { entry ->
        try {
            DataInputStream(entry.inputStream()).use {
                val time = it.readLong()
                val passId = it.readUTF()
                val direction = it.readUTF()
                PendingScan(entry.nameWithoutExtension, passId, time,
                    ScanDirection.entries.firstOrNull { value -> value.name == direction } ?: return@mapNotNull null)
            }
        } catch (_: IOException) {
            // Another sender may already have acknowledged this file.
            null
        }
    }
}
