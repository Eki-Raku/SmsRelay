package org.fossify.messages.helpers

import android.provider.Telephony.Sms
import org.fossify.messages.models.MmsPart
import org.fossify.messages.models.SmsBackup
import java.io.IOException
import java.io.InputStream
import java.security.MessageDigest
import java.util.Base64

internal fun SmsBackup.smsBackupIdentity(): Pair<String, Array<String>> {
    val args = mutableListOf(date.toString(), address, type.toString())
    val bodyClause = if (body == null) {
        "${Sms.BODY} IS NULL"
    } else {
        args += body
        "${Sms.BODY} COLLATE BINARY = ?"
    }
    return "${Sms.DATE} = ? AND ${Sms.ADDRESS} = ? AND ${Sms.TYPE} = ? AND $bodyClause" to args.toTypedArray()
}

internal data class BackupRow(val id: Long, val subscription: Long)

internal fun Long.validBackupSubscription() = takeIf { it in 0 until Int.MAX_VALUE.toLong() }

/** A provider row can satisfy at most one backup entry in a restore. */
internal class BackupRows {
    private val claimed = mutableSetOf<Long>()

    fun claimMatching(
        subscription: Long,
        rows: Sequence<BackupRow>,
        sameMessage: (Long) -> Boolean = { true },
    ): Long? {
        val wanted = subscription.validBackupSubscription()
        var fallback: Long? = null
        for ((id, subscriptionId) in rows) {
            if (id in claimed) continue
            val stored = subscriptionId.validBackupSubscription()
            if (wanted == stored && sameMessage(id)) {
                claimed += id
                return id
            }
            val missingLine = (wanted == null) != (stored == null)
            if (fallback == null && missingLine && sameMessage(id)) {
                fallback = id
            }
        }
        fallback?.let { claimed += it }
        return fallback
    }

    fun created(id: Long) {
        claimed += id
    }
}

internal data class BackupPartKey(
    val mime: String,
    val location: String?,
    val contentId: String?,
    val sequence: Int,
    val payload: String,
)

internal fun MmsPart.backupPartKey(storedData: (() -> InputStream)? = null): BackupPartKey {
    val payload = if (storesInlineText()) {
        text ?: (storedData?.invoke() ?: openBackupData()).bufferedReader(Charsets.UTF_8).use { it.readText() }
    } else {
        (storedData?.invoke() ?: openBackupData()).use { input ->
            val digest = MessageDigest.getInstance("SHA-256")
            val buffer = ByteArray(DEFAULT_BUFFER_SIZE)
            var count = input.read(buffer)
            if (count <= 0) throw IOException("Empty MMS attachment")
            while (count >= 0) {
                digest.update(buffer, 0, count)
                count = input.read(buffer)
            }
            Base64.getEncoder().encodeToString(digest.digest())
        }
    }
    return BackupPartKey(contentType.lowercase(), contentLocation, contentId, sequenceOrder, payload)
}

internal fun MmsPart.inlineBackupText() =
    text ?: openBackupData().bufferedReader(Charsets.UTF_8).use { it.readText() }

internal fun MmsPart.openBackupData(): InputStream {
    val value = requireNotNull(data?.takeIf { it.isNotEmpty() }) { "Missing MMS attachment" }
    if (dataEncoding == null && contentType.startsWith("text/", ignoreCase = true)) {
        return value.byteInputStream(Charsets.UTF_8)
    }
    require(dataEncoding == null || dataEncoding == "base64") { "Unknown MMS attachment encoding" }
    // Older backups wrap Base64 lines. Only whitespace may be ignored.
    val padding = value.indexOf('=')
    if (padding >= 0) {
        val end = value.substring(padding).filterNot { it in " \r\n\t" }
        require(end == "=" || end == "==") { "Invalid MMS attachment padding" }
    }
    val encoded = object : InputStream() {
        private var offset = 0

        override fun read(): Int {
            while (offset < value.length) {
                val char = value[offset++]
                if (char in " \r\n\t") continue
                require(char.code < 128) { "Invalid MMS attachment encoding" }
                return char.code
            }
            return -1
        }
    }
    return Base64.getDecoder().wrap(encoded)
}

/** Subtract existing parts by occurrence, even if all their optional metadata is null. */
internal fun missingBackupParts(expected: List<BackupPartKey>, existing: List<BackupPartKey>): List<Int>? {
    val counts = existing.groupingBy { it }.eachCount().toMutableMap()
    val missing = expected.indices.filter { index ->
        val key = expected[index]
        when (val count = counts[key]) {
            null -> true
            1 -> {
                counts.remove(key)
                false
            }
            else -> {
                counts[key] = count - 1
                false
            }
        }
    }
    return missing.takeIf { counts.isEmpty() }
}
