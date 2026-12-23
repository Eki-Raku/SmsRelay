package org.fossify.messages.helpers

import android.annotation.SuppressLint
import android.content.Context
import android.database.Cursor
import android.net.Uri
import android.provider.Telephony.Mms
import android.provider.Telephony.MmsSms
import android.provider.Telephony.Sms
import android.provider.Telephony.Threads
import androidx.core.net.toUri
import androidx.sqlite.db.SimpleSQLiteQuery
import org.fossify.commons.extensions.getIntValue
import org.fossify.commons.extensions.getLongValue
import org.fossify.commons.extensions.getStringValueOrNull
import org.fossify.messages.extensions.getMessagesDB
import org.fossify.messages.models.MmsBackup
import org.fossify.messages.models.MmsPart
import org.fossify.messages.models.SmsBackup
import java.io.IOException
import java.io.OutputStream

internal class MessagesReader(private val context: Context) {

    fun export(output: OutputStream, includeSms: Boolean, includeMms: Boolean): BackupExportResult {
        val json = MessagesBackupJson(output)
        var omitted = 0L
        if (includeSms) {
            omitted += visitMessages(Sms.CONTENT_URI, SMS_COLUMNS, isMms = false) { cursor ->
                json.writeSms(readSms(cursor))
            }
        }
        if (includeMms) {
            omitted += visitMessages(Mms.CONTENT_URI, MMS_COLUMNS, isMms = true) { cursor ->
                val messageId = cursor.getLongValue(Mms._ID)
                json.writeMms(readMms(cursor, messageId)) { writePart ->
                    context.readBackupMmsParts(messageId).use { parts ->
                        while (parts.moveToNext()) {
                            val part = parts.readBackupPart()
                            val partId = parts.getLongValue(Mms.Part._ID)
                            writePart(part, if (part.storesInlineText() && part.text != null) null else {
                                { context.openBackupPart(partId) }
                            })
                        }
                    }
                }
            }
        }
        json.finish()
        return BackupExportResult(json.count, omitted)
    }

    private fun visitMessages(
        uri: Uri,
        columns: Array<String>,
        isMms: Boolean,
        write: (Cursor) -> Unit,
    ): Long = context.getMessagesDB().query(SimpleSQLiteQuery(CACHED_BACKUP_MESSAGES, arrayOf(if (isMms) 1 else 0)))
        .use { cached ->
            val missing = CachedBackupMessages { if (cached.moveToNext()) cached.getLong(0) else null }
            context.queryBackupRows(uri, columns, order = "_id ASC").use { rows ->
                val idColumn = rows.getColumnIndexOrThrow("_id")
                while (rows.moveToNext()) {
                    missing.seeProviderMessage(rows.getLong(idColumn))
                    write(rows)
                }
            }
            missing.finish()
        }

    private fun readSms(cursor: Cursor) = SmsBackup(
        subscriptionId = cursor.backupSubscription(Sms.SUBSCRIPTION_ID),
        address = cursor.getStringValueOrNull(Sms.ADDRESS).orEmpty(),
        body = cursor.getStringValueOrNull(Sms.BODY),
        date = cursor.getLongValue(Sms.DATE),
        dateSent = cursor.getLongValue(Sms.DATE_SENT),
        locked = cursor.getIntValue(Sms.LOCKED),
        protocol = cursor.getStringValueOrNull(Sms.PROTOCOL),
        read = cursor.getIntValue(Sms.READ),
        status = cursor.getIntValue(Sms.STATUS),
        type = cursor.getIntValue(Sms.TYPE),
        serviceCenter = cursor.getStringValueOrNull(Sms.SERVICE_CENTER),
    )

    private fun readMms(cursor: Cursor, messageId: Long): MmsBackup {
        val addresses = context.readBackupMmsAddresses(messageId)
        val box = cursor.getIntValue(Mms.MESSAGE_BOX)
        val subscription = cursor.backupSubscription(Mms.SUBSCRIPTION_ID)
        val lineId = subscription.validBackupSubscription()?.toInt()
        val resolved = context.resolveMmsPeers(box, addresses, lineId ?: -1)
        val sameAddress = context.mmsAddressMatcher(lineId)
        val indexed = if (resolved == null || box == Mms.MESSAGE_BOX_INBOX && resolved.size == 1) {
            context.readIndexedMmsPeers(cursor.getLongValue(Mms.THREAD_ID))?.let {
                indexedMmsPeers(box, addresses, it, sameAddress)
            }
        } else {
            null
        }
        val peers = indexed?.takeIf { group ->
            resolved == null || resolved.all { peer -> group.any { sameAddress(it, peer) } }
        } ?: resolved
        return MmsBackup(
            creator = cursor.getStringValueOrNull(Mms.CREATOR),
            contentType = cursor.getStringValueOrNull(Mms.CONTENT_TYPE),
            deliveryReport = cursor.getIntValue(Mms.DELIVERY_REPORT),
            date = cursor.getLongValue(Mms.DATE),
            dateSent = cursor.getLongValue(Mms.DATE_SENT),
            locked = cursor.getIntValue(Mms.LOCKED),
            messageType = cursor.getIntValue(Mms.MESSAGE_TYPE),
            messageBox = box,
            read = cursor.getIntValue(Mms.READ),
            readReport = cursor.getIntValue(Mms.READ_REPORT),
            seen = cursor.getIntValue(Mms.SEEN),
            textOnly = cursor.getIntValue(Mms.TEXT_ONLY),
            status = cursor.getStringValueOrNull(Mms.STATUS),
            subject = cursor.getStringValueOrNull(Mms.SUBJECT),
            subjectCharSet = cursor.getStringValueOrNull(Mms.SUBJECT_CHARSET),
            subscriptionId = subscription,
            transactionId = cursor.getStringValueOrNull(Mms.TRANSACTION_ID),
            addresses = addresses,
            parts = emptyList(),
            peers = peers,
        )
    }

    // Recipient IDs must all resolve before the original index can be used for recovery.
    private fun Context.readIndexedMmsPeers(threadId: Long): List<String>? = runCatching {
        val recipientIds = queryBackupRows(
            "${Threads.CONTENT_URI}?simple=true".toUri(),
            arrayOf(Threads.RECIPIENT_IDS),
            "${Threads._ID} = ?",
            arrayOf(threadId.toString()),
        ).use { threads ->
            if (!threads.moveToFirst()) return null
            threads.getString(0)?.trim()?.split(Regex("\\s+")) ?: return null
        }
        val canonicalUri = Uri.withAppendedPath(MmsSms.CONTENT_URI, "canonical-addresses")
        recipientIds.map { id ->
            if (id.toLongOrNull()?.let { it > 0 } != true) return null
            queryBackupRows(canonicalUri, arrayOf(Mms.Addr.ADDRESS), "_id = ?", arrayOf(id)).use {
                if (it.moveToFirst()) it.getString(0) ?: return null else return null
            }
        }
    }.getOrNull()

    private companion object {
        val SMS_COLUMNS = arrayOf(
            Sms._ID, Sms.SUBSCRIPTION_ID, Sms.ADDRESS, Sms.BODY, Sms.DATE, Sms.DATE_SENT, Sms.LOCKED,
            Sms.PROTOCOL, Sms.READ, Sms.STATUS, Sms.TYPE, Sms.SERVICE_CENTER,
        )
        val MMS_COLUMNS = arrayOf(
            Mms._ID, Mms.THREAD_ID, Mms.CREATOR, Mms.CONTENT_TYPE, Mms.DELIVERY_REPORT, Mms.DATE, Mms.DATE_SENT,
            Mms.LOCKED, Mms.MESSAGE_TYPE, Mms.MESSAGE_BOX, Mms.READ, Mms.READ_REPORT, Mms.SEEN, Mms.TEXT_ONLY,
            Mms.STATUS, Mms.SUBJECT, Mms.SUBJECT_CHARSET, Mms.SUBSCRIPTION_ID, Mms.TRANSACTION_ID,
        )
    }
}

internal const val CACHED_BACKUP_MESSAGES = """
    SELECT m.id FROM messages AS m
    WHERE m.is_mms = ? AND m.is_scheduled = 0 AND m.thread_id > 0
        AND NOT EXISTS (SELECT 1 FROM recycle_bin_messages AS r WHERE r.id = m.id AND r.source = m.is_mms)
    ORDER BY m.id ASC
"""

internal data class BackupExportResult(val exported: Long, val omittedCached: Long)

/** Aligns provider IDs with the visible local cache, with one cached row of look-ahead. */
internal class CachedBackupMessages(private val nextCachedId: () -> Long?) {
    private var cachedId = nextCachedId()
    private var count = 0L

    fun seeProviderMessage(providerId: Long) {
        while (cachedId?.let { it < providerId } == true) {
            count++
            cachedId = nextCachedId()
        }
        if (cachedId == providerId) cachedId = nextCachedId()
    }

    fun finish(): Long {
        while (cachedId != null) {
            count++
            cachedId = nextCachedId()
        }
        return count
    }
}

internal fun Cursor.backupSubscription(column: String): Long {
    val index = getColumnIndexOrThrow(column)
    return if (isNull(index)) -1 else getLong(index)
}

@SuppressLint("NewApi")
internal fun Cursor.readBackupPart() = MmsPart(
    contentDisposition = getStringValueOrNull(Mms.Part.CONTENT_DISPOSITION),
    charset = getStringValueOrNull(Mms.Part.CHARSET),
    contentId = getStringValueOrNull(Mms.Part.CONTENT_ID),
    contentLocation = getStringValueOrNull(Mms.Part.CONTENT_LOCATION),
    contentType = checkNotNull(getStringValueOrNull(Mms.Part.CONTENT_TYPE)),
    ctStart = getStringValueOrNull(Mms.Part.CT_START),
    ctType = getStringValueOrNull(Mms.Part.CT_TYPE),
    filename = getStringValueOrNull(Mms.Part.FILENAME),
    name = getStringValueOrNull(Mms.Part.NAME),
    sequenceOrder = getIntValue(Mms.Part.SEQ),
    text = getStringValueOrNull(Mms.Part.TEXT),
)

@SuppressLint("NewApi")
internal fun Context.readBackupMmsParts(messageId: Long) = queryBackupRows(
    mmsPartUri(messageId), arrayOf(
        Mms.Part._ID, Mms.Part.CONTENT_DISPOSITION, Mms.Part.CHARSET, Mms.Part.CONTENT_ID,
        Mms.Part.CONTENT_LOCATION, Mms.Part.CONTENT_TYPE, Mms.Part.CT_START, Mms.Part.CT_TYPE,
        Mms.Part.FILENAME, Mms.Part.NAME, Mms.Part.SEQ, Mms.Part.TEXT,
    ),
    order = "${Mms.Part.SEQ} ASC, ${Mms.Part._ID} ASC",
)

internal fun Context.openBackupPart(partId: Long) =
    contentResolver.openInputStream("content://mms/part/$partId".toUri())
        ?: throw IOException("Cannot read MMS attachment")
