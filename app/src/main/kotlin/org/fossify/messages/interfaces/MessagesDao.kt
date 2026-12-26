@file:Suppress("MaxLineLength")
package org.fossify.messages.interfaces

import androidx.room.ColumnInfo
import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Transaction
import org.fossify.messages.helpers.MAX_MESSAGE_LENGTH
import org.fossify.messages.messaging.SmsGroupRecipient
import org.fossify.messages.messaging.SmsSendReceipt
import org.fossify.messages.models.ConversationMessageSummary
import org.fossify.messages.models.Message
import org.fossify.messages.models.RecycleBinMessage

internal const val RECYCLE_BIN_IDENTITY = "messages.id = recycle_bin_messages.id" +
    " AND messages.is_mms = recycle_bin_messages.source AND messages.is_scheduled = 0"
private const val JOIN_RECYCLE_BIN =
    " FROM messages LEFT JOIN recycle_bin_messages ON " + RECYCLE_BIN_IDENTITY

internal const val RECYCLED_THREAD_ENTRIES =
    "SELECT recycle_bin_messages.*" + JOIN_RECYCLE_BIN +
        " WHERE recycle_bin_messages.id IS NOT NULL AND messages.thread_id = :threadId"
internal const val LATEST_CACHED_CONVERSATION_MESSAGES =
    "SELECT id, thread_id, is_mms, date, read, sender_phone_number," +
    " SUBSTR(body, 1, " + MAX_MESSAGE_LENGTH + ") AS body," +
    " CASE WHEN TRIM(sender_phone_number) = '' THEN participants END AS participants" +
    " FROM messages WHERE messages.rowid IN (" +
    " SELECT (SELECT messages.rowid" + JOIN_RECYCLE_BIN +
    " WHERE messages.thread_id = candidate.thread_id AND messages.is_scheduled = 0" +
    " AND recycle_bin_messages.id IS NULL" +
    " ORDER BY messages.date DESC, messages.is_mms DESC, messages.id DESC LIMIT 1)" +
    " FROM (SELECT DISTINCT thread_id FROM messages WHERE thread_id IN (:threadIds)) AS candidate)"
internal const val CACHED_HISTORY_PAGE =
    "SELECT messages.*" + JOIN_RECYCLE_BIN +
    " WHERE messages.thread_id = :threadId AND messages.is_scheduled = 0" +
    " AND (recycle_bin_messages.id IS NOT NULL) = :recycled" +
    " AND (messages.date < :date OR (messages.date = :date AND" +
    " (messages.is_mms < :isMms OR (messages.is_mms = :isMms AND messages.id < :id))))" +
    " ORDER BY messages.date DESC, messages.is_mms DESC, messages.id DESC LIMIT :limit"
internal const val SEARCH_VISIBLE_MESSAGES =
    "SELECT messages.*" + JOIN_RECYCLE_BIN + " WHERE recycle_bin_messages.id IS NULL AND body LIKE :text ESCAPE '!'"
internal const val CLEAR_CACHED_RECYCLED_SNIPPET =
    "UPDATE conversations SET snippet = '' WHERE thread_id IN (" +
        "SELECT messages.thread_id FROM messages JOIN recycle_bin_messages ON " + RECYCLE_BIN_IDENTITY +
        " WHERE messages.id = :id AND messages.is_mms = :isMms)"
internal const val DELETE_PROVIDER_MESSAGE =
    "DELETE FROM messages WHERE id = :id AND is_mms = :isMms AND is_scheduled = 0"
internal const val DELETE_RECYCLE_MARKER =
    "DELETE FROM recycle_bin_messages WHERE id = :id AND source = :isMms"

@Dao
interface MessagesDao {
    @Insert(onConflict = OnConflictStrategy.ABORT)
    fun insertSmsGroupRecipients(recipients: List<SmsGroupRecipient>)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    fun putSmsGroupRecipient(recipient: SmsGroupRecipient)

    @Query("SELECT * FROM sms_group_recipients WHERE groupId = :groupId ORDER BY address")
    fun getSmsGroupRecipients(groupId: Long): List<SmsGroupRecipient>

    @Query("SELECT * FROM sms_group_recipients WHERE childId = :childId")
    fun getSmsGroupRecipientByChild(childId: Long): SmsGroupRecipient?

    @Query("SELECT DISTINCT groupId FROM sms_group_recipients WHERE scheduledId = :scheduledId")
    fun getSmsGroupForSchedule(scheduledId: Long): Long?

    @Query("SELECT DISTINCT groupId FROM sms_group_recipients WHERE needsProjection = 1")
    fun getUnprojectedSmsGroupIds(): List<Long>

    @Query("UPDATE sms_group_recipients SET needsProjection = 0 WHERE groupId = :groupId")
    fun clearSmsGroupProjection(groupId: Long)

    @Query("UPDATE messages SET type = :type, status = :status WHERE id = :id AND sender_phone_number = :address AND is_mms = 0 AND is_scheduled = 0")
    fun updateSmsGroupProjection(id: Long, address: String, type: Int, status: Int)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    fun putSmsSendReceipt(receipt: SmsSendReceipt)

    @Query("SELECT * FROM sms_send_receipts WHERE messageId = :messageId")
    fun getSmsSendReceipt(messageId: Long): SmsSendReceipt?

    @Query("DELETE FROM sms_send_receipts WHERE createdAt < :cutoff")
    fun pruneSmsSendReceipts(cutoff: Long)

    @Query("UPDATE messages SET type = :newType WHERE id = :id AND thread_id = :threadId AND is_scheduled = 1 AND type = :expectedType")
    fun changeScheduledType(id: Long, threadId: Long, expectedType: Int, newType: Int): Int

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    fun insertOrUpdate(message: Message)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    fun insertRecycleBinEntry(recycleBinMessage: RecycleBinMessage)

    @Insert(onConflict = OnConflictStrategy.IGNORE)
    fun insertOrIgnore(message: Message): Long

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    fun insertMessages(vararg message: Message)

    @Query("SELECT * FROM messages")
    fun getAll(): List<Message>

    @Query("SELECT recycle_bin_messages.* FROM recycle_bin_messages JOIN messages ON " + RECYCLE_BIN_IDENTITY)
    fun getAllRecycleBinEntriesWithMessages(): List<RecycleBinMessage>

    @Query(RECYCLED_THREAD_ENTRIES)
    fun getRecycleBinEntriesForThread(threadId: Long): List<RecycleBinMessage>

    @Query("SELECT * FROM recycle_bin_messages WHERE source IN (0, 1)")
    fun getRecycleBinEntries(): List<RecycleBinMessage>

    @Query("SELECT DISTINCT messages.thread_id FROM recycle_bin_messages JOIN messages ON " + RECYCLE_BIN_IDENTITY)
    fun getThreadIdsWithRecycledMessages(): List<Long>

    @Query("SELECT DISTINCT thread_id FROM messages WHERE is_scheduled = 0")
    fun getCachedThreadIds(): List<Long>

    @Query(LATEST_CACHED_CONVERSATION_MESSAGES)
    fun getLatestCachedConversationMessages(threadIds: List<Long>): List<ConversationMessageSummary>

    @Query("SELECT messages.thread_id AS thread_id, COUNT(*) AS count" + JOIN_RECYCLE_BIN +
        " WHERE messages.thread_id IN (:threadIds) AND messages.is_scheduled = 0" +
        " AND messages.type = 1 AND messages.read = 0 AND recycle_bin_messages.id IS NULL GROUP BY messages.thread_id")
    fun getCachedUnreadCounts(threadIds: List<Long>): List<ConversationUnreadCount>

    @Query("SELECT messages.* FROM messages LEFT OUTER JOIN recycle_bin_messages ON messages.id = recycle_bin_messages.id AND messages.is_mms = recycle_bin_messages.source AND messages.is_scheduled = 0 WHERE recycle_bin_messages.id IS NULL AND is_scheduled = 1")
    fun getAllScheduledMessages(): List<Message>

    @Query("SELECT recycle_bin_messages.* FROM recycle_bin_messages JOIN messages ON " + RECYCLE_BIN_IDENTITY +
        " WHERE recycle_bin_messages.deleted_ts < :timestamp")
    fun getOldRecycleBinEntriesWithMessages(timestamp: Long): List<RecycleBinMessage>

    @Query("SELECT * FROM messages WHERE thread_id = :threadId")
    fun getThreadMessages(threadId: Long): List<Message>

    @Query("SELECT messages.*" + JOIN_RECYCLE_BIN + " WHERE recycle_bin_messages.id IS NULL AND messages.thread_id = :threadId")
    fun getNonRecycledThreadMessages(threadId: Long): List<Message>

    @Query("SELECT messages.*" + JOIN_RECYCLE_BIN + " WHERE recycle_bin_messages.id IS NOT NULL AND messages.thread_id = :threadId")
    fun getThreadMessagesFromRecycleBin(threadId: Long): List<Message>

    @Query(CACHED_HISTORY_PAGE)
    fun getCachedHistoryPage(
        threadId: Long, recycled: Boolean, date: Long, isMms: Int, id: Long, limit: Int,
    ): List<Message>

    @Query("SELECT messages.* FROM messages LEFT OUTER JOIN recycle_bin_messages ON messages.id = recycle_bin_messages.id AND messages.is_mms = recycle_bin_messages.source AND messages.is_scheduled = 0 WHERE recycle_bin_messages.id IS NULL AND thread_id = :threadId AND is_scheduled = 1")
    fun getScheduledThreadMessages(threadId: Long): List<Message>

    @Query("SELECT * FROM messages WHERE thread_id = :threadId AND id = :messageId AND is_scheduled = 1")
    fun getScheduledMessageWithId(threadId: Long, messageId: Long): Message?

    @Query("SELECT * FROM messages WHERE id = :id AND is_scheduled = 1")
    fun getScheduledMessagesById(id: Long): List<Message>

    @Query("UPDATE messages SET thread_id = :newThreadId WHERE id = :id AND thread_id = :oldThreadId AND is_scheduled = 1")
    fun moveScheduledMessage(id: Long, oldThreadId: Long, newThreadId: Long)

    @Query("UPDATE messages SET type = :newType WHERE id = :id AND is_mms = :isMms AND date = :date AND is_scheduled = 1 AND type = :expectedType")
    fun changeScheduledTypeByIdentity(id: Long, isMms: Boolean, date: Int, expectedType: Int, newType: Int): Int

    @Query("SELECT COUNT(*) FROM recycle_bin_messages WHERE source IN (0, 1)")
    fun getArchivedCount(): Int

    @Query(SEARCH_VISIBLE_MESSAGES + " AND (is_scheduled = 1 OR is_mms = 0 AND :sms OR is_mms = 1 AND :mms)" +
        " ORDER BY date DESC LIMIT :limit")
    fun getMessagesWithText(text: String, sms: Boolean, mms: Boolean, limit: Int): List<Message>

    @Query("UPDATE messages SET read = 1 WHERE id = :id AND is_mms = :isMms AND is_scheduled = 0")
    fun markRead(id: Long, isMms: Boolean)

    @Query("UPDATE messages SET read = 1 WHERE id = :id AND thread_id = :threadId AND is_scheduled = 1")
    fun markScheduledRead(id: Long, threadId: Long)

    @Query("UPDATE messages SET read = 1 WHERE thread_id = :threadId")
    fun markThreadRead(threadId: Long)

    @Query("UPDATE messages SET type = :type WHERE id = :id AND is_mms = 0 AND is_scheduled = 0")
    fun updateType(id: Long, type: Int): Int

    @Query("UPDATE messages SET status = :status WHERE id = :id AND is_mms = 0 AND is_scheduled = 0")
    fun updateStatus(id: Long, status: Int): Int

    @Transaction
    fun delete(id: Long, isMms: Boolean) {
        clearCachedSnippetForRecycledMessage(id, isMms)
        deleteFromMessages(id, isMms)
        deleteFromRecycleBin(id, isMms)
    }

    @Query(CLEAR_CACHED_RECYCLED_SNIPPET)
    fun clearCachedSnippetForRecycledMessage(id: Long, isMms: Boolean)

    @Transaction
    fun moveToRecycleBin(message: Message, timestamp: Long) {
        require(!message.isScheduled)
        insertOrUpdate(message)
        insertRecycleBinEntry(RecycleBinMessage(message.id, timestamp, if (message.isMMS) 1 else 0))
    }

    @Query(DELETE_PROVIDER_MESSAGE)
    fun deleteFromMessages(id: Long, isMms: Boolean)

    @Query("DELETE FROM messages WHERE id = :id AND is_scheduled = 1")
    fun deleteScheduled(id: Long)

    @Query(DELETE_RECYCLE_MARKER)
    fun deleteFromRecycleBin(id: Long, isMms: Boolean)

    @Transaction
    fun deleteThreadMessages(threadId: Long) {
        deleteThreadMessagesFromRecycleBin(threadId)
        deleteAllThreadMessages(threadId)
    }

    @Query("DELETE FROM messages WHERE thread_id = :threadId")
    fun deleteAllThreadMessages(threadId: Long)

    @Query("DELETE FROM recycle_bin_messages WHERE EXISTS (SELECT 1 FROM messages WHERE thread_id = :threadId AND messages.id = recycle_bin_messages.id AND messages.is_mms = recycle_bin_messages.source AND messages.is_scheduled = 0)")
    fun deleteThreadMessagesFromRecycleBin(threadId: Long)

    @Query("DELETE FROM messages")
    fun deleteAll()
}

data class ConversationUnreadCount(@ColumnInfo(name = "thread_id") val threadId: Long, val count: Int)
