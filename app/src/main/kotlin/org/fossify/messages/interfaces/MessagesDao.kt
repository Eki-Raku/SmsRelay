@file:Suppress("MaxLineLength")
package org.fossify.messages.interfaces

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Transaction
import org.fossify.messages.messaging.SmsSendReceipt
import org.fossify.messages.models.Message
import org.fossify.messages.models.RecycleBinMessage

@Dao
interface MessagesDao {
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

    @Query("SELECT messages.* FROM messages LEFT OUTER JOIN recycle_bin_messages ON messages.id = recycle_bin_messages.id AND messages.is_mms = recycle_bin_messages.source AND messages.is_scheduled = 0 WHERE recycle_bin_messages.id IS NOT NULL")
    fun getAllRecycleBinMessages(): List<Message>

    @Query("SELECT messages.* FROM messages LEFT OUTER JOIN recycle_bin_messages ON messages.id = recycle_bin_messages.id AND messages.is_mms = recycle_bin_messages.source AND messages.is_scheduled = 0 WHERE recycle_bin_messages.id IS NULL AND is_scheduled = 1")
    fun getAllScheduledMessages(): List<Message>

    @Query("SELECT messages.* FROM messages LEFT OUTER JOIN recycle_bin_messages ON messages.id = recycle_bin_messages.id AND messages.is_mms = recycle_bin_messages.source AND messages.is_scheduled = 0 WHERE recycle_bin_messages.id IS NOT NULL AND recycle_bin_messages.deleted_ts < :timestamp")
    fun getOldRecycleBinMessages(timestamp: Long): List<Message>

    @Query("SELECT * FROM messages WHERE thread_id = :threadId")
    fun getThreadMessages(threadId: Long): List<Message>

    @Query("SELECT messages.* FROM messages LEFT OUTER JOIN recycle_bin_messages ON messages.id = recycle_bin_messages.id AND messages.is_mms = recycle_bin_messages.source AND messages.is_scheduled = 0 WHERE recycle_bin_messages.id IS NULL AND thread_id = :threadId")
    fun getNonRecycledThreadMessages(threadId: Long): List<Message>

    @Query("SELECT messages.* FROM messages LEFT OUTER JOIN recycle_bin_messages ON messages.id = recycle_bin_messages.id AND messages.is_mms = recycle_bin_messages.source AND messages.is_scheduled = 0 WHERE recycle_bin_messages.id IS NOT NULL AND thread_id = :threadId")
    fun getThreadMessagesFromRecycleBin(threadId: Long): List<Message>

    @Query("SELECT messages.* FROM messages LEFT OUTER JOIN recycle_bin_messages ON messages.id = recycle_bin_messages.id AND messages.is_mms = recycle_bin_messages.source AND messages.is_scheduled = 0 WHERE recycle_bin_messages.id IS NULL AND thread_id = :threadId AND is_scheduled = 1")
    fun getScheduledThreadMessages(threadId: Long): List<Message>

    @Query("SELECT * FROM messages WHERE thread_id = :threadId AND id = :messageId AND is_scheduled = 1")
    fun getScheduledMessageWithId(threadId: Long, messageId: Long): Message?

    @Query("SELECT COUNT(*) FROM recycle_bin_messages WHERE source IN (0, 1)")
    fun getArchivedCount(): Int

    @Query("SELECT * FROM messages WHERE body LIKE :text")
    fun getMessagesWithText(text: String): List<Message>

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
        deleteFromMessages(id, isMms)
        deleteFromRecycleBin(id, isMms)
    }

    @Query("DELETE FROM messages WHERE id = :id AND is_mms = :isMms AND is_scheduled = 0")
    fun deleteFromMessages(id: Long, isMms: Boolean)

    @Query("DELETE FROM messages WHERE id = :id AND is_scheduled = 1")
    fun deleteScheduled(id: Long)

    @Query("DELETE FROM recycle_bin_messages WHERE id = :id AND source = :isMms")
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
