package org.fossify.messages.helpers

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.encodeToJsonElement
import kotlinx.serialization.json.jsonObject
import org.fossify.messages.models.MmsBackup
import org.fossify.messages.models.MmsPart
import org.fossify.messages.models.SmsBackup
import java.io.FilterOutputStream
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream
import java.util.Base64

internal val backupJson = Json {
    encodeDefaults = true
    ignoreUnknownKeys = true
}

internal class MessagesBackupJson(private val output: OutputStream) {
    var count = 0L
        private set

    init {
        output.write('['.code)
    }

    fun writeSms(sms: SmsBackup) {
        nextMessage()
        write(backupJson.encodeToString(sms))
    }

    fun writeMms(mms: MmsBackup, writeParts: (writePart: (MmsPart, (() -> InputStream)?) -> Unit) -> Unit) {
        nextMessage()
        val fields = backupJson.encodeToJsonElement(mms).jsonObject.filterKeys {
            it != "parts" && (it != "peers" || mms.peers != null)
        }
        write(JsonObject(fields).toString().dropLast(1))
        write(",\"parts\":[")
        var first = true
        writeParts { part, openData ->
            if (!first) output.write(','.code)
            first = false
            writePart(part, openData)
        }
        write("]}")
    }

    private fun writePart(part: MmsPart, openData: (() -> InputStream)?) {
        val fields = backupJson.encodeToJsonElement(part).jsonObject - setOf("data", "dataEncoding")
        write(JsonObject(fields).toString().dropLast(1))
        if (openData == null) {
            write(",\"data\":null}")
        } else {
            if (part.contentType.startsWith("text/", ignoreCase = true)) write(",\"dataEncoding\":\"base64\"")
            write(",\"data\":\"")
            // Closing the encoder emits the final Base64 block. Keep the JSON stream open.
            val dataOutput = object : FilterOutputStream(output) {
                override fun write(bytes: ByteArray, offset: Int, length: Int) = out.write(bytes, offset, length)
                override fun close() = Unit
            }
            openData().use { source ->
                Base64.getEncoder().wrap(dataOutput).use { encoded ->
                    if (source.copyTo(encoded) == 0L) throw IOException("Empty MMS attachment")
                }
            }
            write("\"}")
        }
    }

    fun finish() {
        output.write(']'.code)
    }

    private fun nextMessage() {
        if (count++ > 0) output.write(','.code)
    }

    private fun write(value: String) {
        output.write(value.toByteArray(Charsets.UTF_8))
    }
}

internal fun writeBackupDocument(
    open: () -> OutputStream,
    write: (OutputStream) -> BackupExportResult,
    discard: () -> Unit,
): BackupExportResult {
    val result = try {
        open().use(write)
    } catch (error: Exception) {
        try {
            discard()
        } catch (cleanup: Exception) {
            throw BackupDocumentCleanupException(cleanup).apply { addSuppressed(error) }
        }
        throw error
    }
    if (result.exported == 0L) {
        try {
            discard()
        } catch (cleanup: Exception) {
            throw BackupDocumentCleanupException(cleanup)
        }
    }
    return result
}

internal class BackupDocumentCleanupException(cause: Exception) : IOException(cause)
