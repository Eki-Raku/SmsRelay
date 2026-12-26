package org.fossify.messages.interfaces

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import org.fossify.messages.models.Conversation
import org.fossify.messages.models.ConversationWithSnippetOverride

private const val VISIBLE_SNIPPET =
    "(SELECT messages.body FROM messages LEFT JOIN recycle_bin_messages ON " + RECYCLE_BIN_IDENTITY +
        " WHERE messages.thread_id = conversations.thread_id AND recycle_bin_messages.id IS NULL" +
        " ORDER BY messages.date DESC, messages.is_scheduled DESC, messages.is_mms DESC, messages.id DESC LIMIT 1)"
private const val RECYCLED_SNIPPET =
    "(SELECT messages.body FROM messages JOIN recycle_bin_messages ON " + RECYCLE_BIN_IDENTITY +
        " WHERE messages.thread_id = conversations.thread_id" +
        " ORDER BY messages.date DESC, messages.is_mms DESC, messages.id DESC LIMIT 1)"
private const val CONVERSATION_SNIPPET =
    "COALESCE(" + VISIBLE_SNIPPET +
        ", CASE WHEN EXISTS (SELECT 1 FROM messages JOIN recycle_bin_messages ON " + RECYCLE_BIN_IDENTITY +
        " WHERE messages.thread_id = conversations.thread_id) THEN '' END)"
internal const val NON_ARCHIVED_CONVERSATIONS =
    "SELECT " + CONVERSATION_SNIPPET + " AS new_snippet, * FROM conversations WHERE archived = 0"
internal const val ARCHIVED_CONVERSATIONS =
    "SELECT " + CONVERSATION_SNIPPET + " AS new_snippet, * FROM conversations WHERE archived = 1"
internal const val RECYCLED_CONVERSATIONS =
    "SELECT " + RECYCLED_SNIPPET + " AS new_snippet, * FROM conversations WHERE new_snippet IS NOT NULL"

@Dao
interface ConversationsDao {
    @Insert(onConflict = OnConflictStrategy.REPLACE)
    fun insertOrUpdate(conversation: Conversation): Long

    @Query(NON_ARCHIVED_CONVERSATIONS)
    fun getNonArchivedWithLatestSnippet(): List<ConversationWithSnippetOverride>

    fun getNonArchived(): List<Conversation> {
        return getNonArchivedWithLatestSnippet().map { it.toConversation() }
    }

    @Query(ARCHIVED_CONVERSATIONS)
    fun getAllArchivedWithLatestSnippet(): List<ConversationWithSnippetOverride>

    fun getAllArchived(): List<Conversation> {
        return getAllArchivedWithLatestSnippet().map { it.toConversation() }
    }

    @Query(RECYCLED_CONVERSATIONS)
    fun getAllWithMessagesInRecycleBinWithLatestSnippet(): List<ConversationWithSnippetOverride>

    fun getAllWithMessagesInRecycleBin(): List<Conversation> {
        return getAllWithMessagesInRecycleBinWithLatestSnippet().map { it.toConversation() }
    }

    @Query("SELECT * FROM conversations WHERE thread_id = :threadId")
    fun getConversationWithThreadId(threadId: Long): Conversation?

    @Query("SELECT * FROM conversations WHERE read = 0")
    fun getUnreadConversations(): List<Conversation>

    @Query("SELECT * FROM conversations WHERE title LIKE :text ESCAPE '!' ORDER BY date DESC LIMIT :limit")
    fun getConversationsWithText(text: String, limit: Int): List<Conversation>

    @Query("SELECT * FROM conversations WHERE thread_id IN (:ids)")
    fun getConversationsById(ids: List<Long>): List<Conversation>

    @Query("UPDATE conversations SET read = 1 WHERE thread_id = :threadId")
    fun markRead(threadId: Long)

    @Query("UPDATE conversations SET read = 0 WHERE thread_id = :threadId")
    fun markUnread(threadId: Long)

    @Query("UPDATE conversations SET archived = 1 WHERE thread_id = :threadId")
    fun moveToArchive(threadId: Long)

    @Query("UPDATE conversations SET archived = 0 WHERE thread_id = :threadId")
    fun unarchive(threadId: Long)

    @Query("DELETE FROM conversations WHERE thread_id = :threadId")
    fun deleteThreadId(threadId: Long)
}
