package com.raku.smsrelay.data

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Transaction
import kotlinx.coroutines.flow.Flow

data class QueuedForward(val id: String, val generation: Int)

@Dao
interface ForwardMessageDao {
    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun insert(message: ForwardMessageEntity): Long

    @Query("""
        SELECT * FROM forward_messages
        WHERE status IN ('FAILED', 'UNKNOWN') OR id IN
            (SELECT id FROM forward_messages ORDER BY receivedAtEpochMs DESC LIMIT :limit)
        ORDER BY (status IN ('FAILED', 'UNKNOWN')) DESC, receivedAtEpochMs DESC
    """)
    fun observeRecent(limit: Int): Flow<List<ForwardMessageEntity>>

    @Query("SELECT * FROM forward_messages WHERE id = :id LIMIT 1")
    suspend fun getById(id: String): ForwardMessageEntity?

    @Query("SELECT * FROM forward_messages WHERE id = :id LIMIT 1")
    fun observeById(id: String): Flow<ForwardMessageEntity?>

    @Query("DELETE FROM forward_messages WHERE dedupeKey = :key AND status = 'LOCAL_INSERT_FAILED'")
    suspend fun clearLocalInsertFailure(key: String)

    @Query("SELECT id, generation FROM forward_messages WHERE status IN ('PENDING', 'RETRY', 'SENDING')")
    suspend fun listQueued(): List<QueuedForward>

    @Query("""
        UPDATE forward_messages SET status = 'SENDING', attempts = attempts + 1, lastError = NULL
        WHERE id = :id AND generation = :generation AND status IN ('PENDING', 'RETRY')
    """)
    suspend fun claim(id: String, generation: Int): Int

    @Query("""
        UPDATE forward_messages SET status = :status, lastError = :reason,
            body = CASE WHEN :status IN ('RETRY', 'FAILED') THEN body ELSE '' END,
            sentAtEpochMs = :sentAt
        WHERE id = :id AND generation = :generation AND status = 'SENDING'
    """)
    suspend fun finishAttempt(id: String, generation: Int, status: String, reason: String?, sentAt: Long? = null)

    @Query("""
        UPDATE forward_messages SET status = 'INVALIDATED', body = '', lastError = NULL
        WHERE configVersion < :version AND status IN ('PENDING', 'RETRY', 'FAILED')
    """)
    suspend fun invalidateOlder(version: Long)

    @Query("""
        UPDATE forward_messages SET status = 'EXPIRED', body = '', sender = '', simLabel = NULL, subscriptionId = NULL
        WHERE createdAtEpochMs < :cutoff AND status IN ('PENDING', 'RETRY', 'FAILED')
    """)
    suspend fun expire(cutoff: Long)

    @Query("""
        DELETE FROM forward_messages WHERE status NOT IN ('PENDING', 'RETRY', 'SENDING')
          AND (createdAtEpochMs < :cutoff OR (
              status NOT IN ('FAILED', 'UNKNOWN') AND id NOT IN
                  (SELECT id FROM forward_messages ORDER BY createdAtEpochMs DESC LIMIT 250)
          ))
    """)
    suspend fun prune(cutoff: Long)

    @Transaction
    suspend fun maintain(now: Long, version: Long) {
        invalidateOlder(version)
        expire(now - ForwardRetention.PAYLOAD_MS)
        prune(now - ForwardRetention.HISTORY_MS)
    }

    @Query("""
        UPDATE forward_messages SET status = 'PENDING', lastError = NULL,
            generation = generation + 1, attempts = 0
        WHERE id = :id AND status = 'FAILED' AND configVersion = :version
          AND createdAtEpochMs >= :cutoff AND body != ''
    """)
    suspend fun resetForRetry(id: String, version: Long, cutoff: Long): Int
}

object ForwardRetention {
    const val PAYLOAD_MS = 7L * 24 * 60 * 60 * 1000
    const val HISTORY_MS = 30L * 24 * 60 * 60 * 1000
}
