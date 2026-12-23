package org.fossify.messages.models

import androidx.room.ColumnInfo
import org.fossify.commons.models.SimpleContact

data class ConversationMessageSummary(
    val id: Long,
    @ColumnInfo(name = "thread_id") val threadId: Long,
    @ColumnInfo(name = "is_mms") val isMms: Boolean,
    val date: Int,
    val read: Boolean,
    val body: String,
    @ColumnInfo(name = "sender_phone_number") val senderPhoneNumber: String,
    val participants: ArrayList<SimpleContact>?,
)
