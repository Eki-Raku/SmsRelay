package org.fossify.messages.models

import androidx.room.ColumnInfo
import androidx.room.Entity

@Entity(tableName = "recycle_bin_messages", primaryKeys = ["id", "source"])
data class RecycleBinMessage(
    val id: Long,
    @ColumnInfo(name = "deleted_ts") val deletedTS: Long,
    val source: Int,
)
