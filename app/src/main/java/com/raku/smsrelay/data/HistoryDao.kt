package com.raku.smsrelay.data

import androidx.room.Dao
import androidx.room.Query
import kotlinx.coroutines.flow.Flow

data class HistorySummary(val total: Int, val createdAtEpochMs: Long?, val status: String?)

data class HistoryRow(
    val id: String,
    val generation: Int,
    val sender: String,
    val status: String,
    val isTest: Boolean,
    val createdAtEpochMs: Long,
    val lastError: String?,
    val hasBody: Boolean,
)

internal val HistoryRow.shouldShowSender get() = sender.isNotBlank() && !isTest
internal val HistoryRow.canRetry get() = hasBody && (status == ForwardStatus.FAILED || status == ForwardStatus.PAUSED)

@Dao
interface HistoryDao {
    @Query("SELECT * FROM forward_messages WHERE id = :id LIMIT 1")
    suspend fun getById(id: String): ForwardMessageEntity?
    @Query("SELECT * FROM forward_messages WHERE id = :id LIMIT 1")
    fun observeById(id: String): Flow<ForwardMessageEntity?>
    @Query("""
        SELECT totals.total, latest.createdAtEpochMs, latest.status
        FROM (SELECT COUNT(*) AS total FROM forward_messages) totals
        LEFT JOIN (SELECT createdAtEpochMs, status FROM forward_messages WHERE isTest = 0
                   ORDER BY createdAtEpochMs DESC, id DESC LIMIT 1) latest ON 1
    """)
    fun summary(): Flow<HistorySummary>

    @Query("""
        SELECT id, generation, sender, status, isTest, createdAtEpochMs, lastError, body != '' AS hasBody
        FROM forward_messages
        ORDER BY (status IN ('FAILED','UNKNOWN','PAUSED')) DESC, createdAtEpochMs DESC, id DESC
        LIMIT :limit OFFSET :offset
    """)
    fun page(limit: Int, offset: Int): Flow<List<HistoryRow>>
}
