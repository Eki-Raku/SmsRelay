package com.raku.smsrelay.data

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Transaction

data class QueuedForward(val id: String, val generation: Int)

@Dao
interface ForwardMessageDao {
    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun insert(message: ForwardMessageEntity): Long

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
            body = CASE WHEN :status IN ('RETRY', 'FAILED', 'PAUSED') THEN body ELSE '' END,
            sender = CASE WHEN :status = 'FILTERED' THEN '' ELSE sender END,
            simLabel = CASE WHEN :status = 'FILTERED' THEN NULL ELSE simLabel END,
            subscriptionId = CASE WHEN :status = 'FILTERED' THEN NULL ELSE subscriptionId END,
            sentAtEpochMs = :sentAt
        WHERE id = :id AND generation = :generation AND status = 'SENDING'
    """)
    suspend fun finishAttempt(id: String, generation: Int, status: String, reason: String?, sentAt: Long? = null)

    @Query("""
        UPDATE forward_messages SET
            status = CASE WHEN configVersion < :retainFrom THEN 'INVALIDATED' ELSE 'PAUSED' END,
            body = CASE WHEN configVersion < :retainFrom THEN '' ELSE body END,
            lastError = NULL
        WHERE configVersion < :version AND (status IN ('PENDING', 'RETRY', 'FAILED')
            OR (status = 'PAUSED' AND configVersion < :retainFrom))
    """)
    suspend fun reconcileRoutes(version: Long, retainFrom: Long)

    @Query("""
        UPDATE forward_messages SET
            status = CASE WHEN status = 'SENDING' THEN 'UNKNOWN' ELSE 'EXPIRED' END,
            lastError = CASE WHEN status = 'SENDING' THEN 'SMTP_UNKNOWN' END,
            body = '', sender = '', simLabel = NULL, subscriptionId = NULL
        WHERE createdAtEpochMs < :cutoff AND status IN ('PENDING', 'RETRY', 'FAILED', 'PAUSED', 'SENDING')
    """)
    suspend fun expire(cutoff: Long)

    @Query("""
        DELETE FROM forward_messages WHERE status NOT IN ('PENDING', 'RETRY', 'SENDING')
          AND (createdAtEpochMs < :cutoff OR (
              status NOT IN ('FAILED', 'UNKNOWN', 'PAUSED') AND id NOT IN
                  (SELECT id FROM forward_messages ORDER BY createdAtEpochMs DESC, id DESC LIMIT 250)
              AND id NOT IN (SELECT id FROM forward_messages WHERE isTest = 0
                             ORDER BY createdAtEpochMs DESC, id DESC LIMIT 1)
          ))
    """)
    suspend fun prune(cutoff: Long)

    @Transaction
    suspend fun maintain(now: Long, settings: SmtpSettings) {
        reconcileRoutes(settings.version, settings.retainFrom)
        expire(now - ForwardRetention.PAYLOAD_MS)
        prune(now - ForwardRetention.HISTORY_MS)
    }

    @Query("""
        UPDATE forward_messages SET status = 'PENDING', lastError = NULL,
            generation = generation + 1, attempts = 0, configVersion = :version
        WHERE id = :id AND generation = :generation AND status IN ('FAILED', 'PAUSED')
          AND configVersion BETWEEN :retainFrom AND :version
          AND createdAtEpochMs >= :cutoff AND body != ''
    """)
    suspend fun resetForRetry(id: String, generation: Int, version: Long, retainFrom: Long, cutoff: Long): Int
}

object ForwardRetention {
    const val PAYLOAD_MS = 7L * 24 * 60 * 60 * 1000
    const val HISTORY_MS = 30L * 24 * 60 * 60 * 1000
}
