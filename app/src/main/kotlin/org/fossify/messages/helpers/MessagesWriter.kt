package org.fossify.messages.helpers

import android.content.ContentValues
import android.content.Context
import android.database.Cursor
import android.net.Uri
import android.provider.Telephony.Mms
import android.provider.Telephony.Sms
import org.fossify.commons.extensions.getLongValue
import org.fossify.commons.helpers.isUpsideDownCakePlus
import org.fossify.messages.extensions.getThreadId
import org.fossify.messages.extensions.updateLastConversationMessage
import org.fossify.messages.models.MmsAddress
import org.fossify.messages.models.MmsBackup
import org.fossify.messages.models.MmsPart
import org.fossify.messages.models.SmsBackup
import java.io.IOException

internal class MessagesWriter(private val context: Context) {
    private val resolver = context.contentResolver
    private val modifiedThreadIds = mutableSetOf<Long>()
    private val smsRows = BackupRows()
    private val mmsRows = BackupRows()

    fun writeSmsMessage(backup: SmsBackup): Boolean {
        val (clause, args) = backup.smsBackupIdentity()
        val existing = context.queryBackupRows(
            Sms.CONTENT_URI,
            arrayOf(Sms._ID, Sms.SUBSCRIPTION_ID),
            clause,
            args,
            "${Sms._ID} ASC",
        ).use { smsRows.claimMatching(backup.subscriptionId, it.backupRows(Sms._ID, Sms.SUBSCRIPTION_ID)) }
        if (existing != null) return false

        val threadId = context.getThreadId(backup.address)
        check(threadId > 0) { "Cannot recover SMS conversation" }
        val values = backup.toContentValues().apply { put(Sms.THREAD_ID, threadId) }
        val inserted = insert(Sms.CONTENT_URI, values, Sms.SUBSCRIPTION_ID, backup.subscriptionId)
        runCatching { smsRows.created(inserted.requireMessageId()) }
            .onFailure { removeAfterFailure(inserted, it) }
            .getOrThrow()
        modifiedThreadIds += threadId
        return true
    }

    fun writeMmsMessage(backup: MmsBackup): Boolean {
        val lineId = backup.subscriptionId.validBackupSubscription()?.toInt()
        val sameAddress = context.mmsAddressMatcher(lineId)
        val threadId = recoveredThread(backup, lineId, sameAddress)

        val requiredAddresses = backup.addresses.distinctBy { it.type to it.address }
        val (existing, missing) = matchMms(backup, threadId, requiredAddresses, sameAddress)
        val insertedParts = mutableListOf<Uri>()
        var insertedMms: Uri? = null
        runCatching {
            val messageId = existing ?: insert(
                Mms.CONTENT_URI,
                backup.toContentValues().apply { put(Mms.THREAD_ID, threadId) },
                Mms.SUBSCRIPTION_ID,
                backup.subscriptionId,
            ).also { insertedMms = it }.requireMessageId()
            val parts = missing ?: backup.parts.indices
            for (index in parts) writeMmsPart(backup.parts[index], messageId, insertedParts::add)
            insertedMms?.let { finishMms(it, messageId, threadId, requiredAddresses) }
        }.onFailure { error ->
            // Deleting the new PDU cascades to its addresses and parts. For an
            // existing PDU, roll back only the parts this attempt inserted.
            insertedMms?.let { removeAfterFailure(it, error) }
                ?: insertedParts.asReversed().forEach { removeAfterFailure(it, error) }
        }.getOrThrow()
        val written = insertedMms != null || insertedParts.isNotEmpty()
        if (written) modifiedThreadIds += threadId
        return written
    }

    private fun recoveredThread(
        backup: MmsBackup, lineId: Int?, sameAddress: (String, String) -> Boolean,
    ): Long {
        val peers = backup.peers?.let {
            indexedMmsPeers(backup.messageBox, backup.addresses, it.toList(), sameAddress)
        } ?: context.resolveMmsPeers(backup.messageBox, backup.addresses, lineId ?: -1)
        check(!peers.isNullOrEmpty()) { "Cannot recover MMS conversation participants" }
        val threadId = context.getThreadId(peers)
        check(threadId > 0) { "Cannot recover MMS conversation" }
        return threadId
    }

    private fun finishMms(messageUri: Uri, messageId: Long, threadId: Long, requiredAddresses: List<MmsAddress>) {
        for (address in requiredAddresses) {
            val values = address.toContentValues().apply { put(Mms.Addr.MSG_ID, messageId) }
            checkNotNull(resolver.insert(mmsAddressUri(messageId), values))
        }
        val actualThread = context.queryBackupRows(messageUri, arrayOf(Mms.THREAD_ID)).use {
            if (it.moveToFirst()) it.getLong(0) else 0L
        }
        check(actualThread == threadId) { "System message store changed the recovered MMS conversation" }
        mmsRows.created(messageId)
    }

    private fun matchMms(
        backup: MmsBackup,
        threadId: Long,
        requiredAddresses: List<MmsAddress>,
        sameAddress: (String, String) -> Boolean,
    ): Pair<Long?, List<Int>?> {
        val partKeys = backup.parts.map { it.backupPartKey() }
        val missingById = mutableMapOf<Long, List<Int>>()
        fun sameRole(first: MmsAddress, second: MmsAddress) =
            first.type == second.type && sameAddress(first.address, second.address)
        val existing = findMms(backup, threadId) { candidate ->
            val parts: List<BackupPartKey> = try {
                loadPartKeys(candidate)
            } catch (_: IOException) {
                return@findMms false
            }
            val missingParts = missingBackupParts(partKeys, parts) ?: return@findMms false
            val currentAddresses = context.readBackupMmsAddresses(candidate)
            if (requiredAddresses.any { entry -> currentAddresses.none { sameRole(it, entry) } } ||
                currentAddresses.any { entry -> requiredAddresses.none { sameRole(it, entry) } }) {
                return@findMms false
            }
            // Without a transaction ID, a subset may be a separate same-time MMS.
            if (backup.transactionId.isNullOrBlank() && missingParts.isNotEmpty()) return@findMms false
            missingById[candidate] = missingParts
            true
        }
        return existing to missingById[existing]
    }

    private fun loadPartKeys(candidate: Long): List<BackupPartKey> =
        context.readBackupMmsParts(candidate).use { cursor ->
            buildList {
                while (cursor.moveToNext()) {
                    val part = cursor.readBackupPart()
                    val partId = cursor.getLongValue(Mms.Part._ID)
                    add(part.backupPartKey { context.openBackupPart(partId) })
                }
            }
        }

    private fun findMms(backup: MmsBackup, threadId: Long, sameMessage: (Long) -> Boolean): Long? {
        val args = mutableListOf(
            backup.date.toString(), backup.dateSent.toString(), threadId.toString(), backup.messageBox.toString(),
            backup.messageType.toString(),
        )
        val clauses = mutableListOf(
            "${Mms.DATE} = ?", "${Mms.DATE_SENT} = ?", "${Mms.THREAD_ID} = ?",
            "${Mms.MESSAGE_BOX} = ?", "${Mms.MESSAGE_TYPE} = ?",
        )
        for ((column, value) in listOf(Mms.TRANSACTION_ID to backup.transactionId, Mms.SUBJECT to backup.subject)) {
            if (value == null) {
                clauses += "$column IS NULL"
            } else {
                clauses += "$column = ?"
                args += value
            }
        }
        return context.queryBackupRows(
            Mms.CONTENT_URI,
            arrayOf(Mms._ID, Mms.SUBSCRIPTION_ID),
            clauses.joinToString(" AND "),
            args.toTypedArray(),
            "${Mms._ID} ASC",
        ).use {
            mmsRows.claimMatching(backup.subscriptionId, it.backupRows(Mms._ID, Mms.SUBSCRIPTION_ID), sameMessage)
        }
    }

    private fun writeMmsPart(part: MmsPart, messageId: Long, inserted: (Uri) -> Unit) {
        val inlineText = part.storesInlineText()
        val values = part.toContentValues().apply {
            put(Mms.Part.MSG_ID, messageId)
            if (inlineText) put(Mms.Part.TEXT, part.inlineBackupText())
        }
        val partUri = checkNotNull(resolver.insert(mmsPartUri(messageId), values))
        inserted(partUri)
        if (!inlineText) {
            part.openBackupData().use { source ->
                checkNotNull(resolver.openOutputStream(partUri)).use { source.copyTo(it) }
            }
        }
    }

    private fun insert(uri: Uri, values: ContentValues, column: String, sourceSubscription: Long): Uri {
        val subscriptionId = sourceSubscription.validBackupSubscription() ?: -1
        values.put(column, subscriptionId)
        fun retryWithoutLine(error: RuntimeException): Uri? {
            // Android 14+ can reject the original subscription. Never resubmit on ambiguous failures.
            if (!isUpsideDownCakePlus() || subscriptionId < 0) throw error
            values.put(column, -1L)
            return resolver.insert(uri, values)
        }
        val inserted = try {
            resolver.insert(uri, values)
        } catch (error: SecurityException) {
            retryWithoutLine(error)
        } catch (error: IllegalArgumentException) {
            retryWithoutLine(error)
        }
        return checkNotNull(inserted) { "System message store rejected the backup entry" }
    }

    private fun removeAfterFailure(uri: Uri, error: Throwable) {
        runCatching { resolver.delete(uri, null, null) }.onFailure(error::addSuppressed)
    }

    /** The provider sets affected conversation timestamps to the insertion time. */
    fun fixConversationDates() {
        if (modifiedThreadIds.isNotEmpty()) context.updateLastConversationMessage(modifiedThreadIds)
    }
}

private fun Cursor.backupRows(idColumn: String, subscriptionColumn: String): Sequence<BackupRow> = sequence {
    while (moveToNext()) yield(BackupRow(getLongValue(idColumn), backupSubscription(subscriptionColumn)))
}

private fun Uri.requireMessageId(): Long = checkNotNull(lastPathSegment?.toLongOrNull()?.takeIf { it > 0 })
