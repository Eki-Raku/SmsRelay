package org.fossify.messages.models

import android.provider.Telephony
import androidx.room.ColumnInfo
import androidx.room.Entity
import androidx.room.Index
import androidx.room.Ignore
import org.fossify.commons.models.SimpleContact

@Entity(
    tableName = "messages",
    primaryKeys = ["id", "is_mms", "is_scheduled"],
    indices = [Index(value = ["thread_id", "date"])]
)
data class Message(
    val id: Long,
    @ColumnInfo(name = "body") val body: String,
    @ColumnInfo(name = "type") val type: Int,
    @ColumnInfo(name = "status") val status: Int,
    @ColumnInfo(name = "participants") val participants: ArrayList<SimpleContact>,
    @ColumnInfo(name = "date") val date: Int,
    @ColumnInfo(name = "read") val read: Boolean,
    @ColumnInfo(name = "thread_id") val threadId: Long,
    @ColumnInfo(name = "is_mms") val isMMS: Boolean,
    @ColumnInfo(name = "attachment") val attachment: MessageAttachment?,
    @ColumnInfo(name = "sender_phone_number") val senderPhoneNumber: String,
    @ColumnInfo(name = "sender_name") var senderName: String,
    @ColumnInfo(name = "sender_photo_uri") val senderPhotoUri: String,
    @ColumnInfo(name = "subscription_id") var subscriptionId: Int,
    @ColumnInfo(name = "is_scheduled") var isScheduled: Boolean = false
) : ThreadItem() {

    fun isReceivedMessage() = type == Telephony.Sms.MESSAGE_TYPE_INBOX

    fun millis() = date * 1000L

    fun getSender(): SimpleContact? =
        participants.firstOrNull { it.doesHavePhoneNumber(senderPhoneNumber) }
            ?: participants.firstOrNull { it.name == senderName }
            ?: participants.firstOrNull()

    val identity: MessageIdentity
        get() = MessageIdentity(id, isMMS, isScheduled)

    @Ignore var groupedWithPrevious = false
    @Ignore var groupedWithNext = false

    companion object {
        fun areItemsTheSame(old: Message, new: Message): Boolean = old.identity == new.identity

        fun areContentsTheSame(old: Message, new: Message): Boolean {
            return old.groupedWithPrevious == new.groupedWithPrevious &&
                old.groupedWithNext == new.groupedWithNext &&
                old.type == new.type &&
                old.status == new.status &&
                old.subscriptionId == new.subscriptionId &&
                old.body == new.body &&
                old.threadId == new.threadId &&
                old.date == new.date &&
                old.isMMS == new.isMMS &&
                old.attachment == new.attachment &&
                old.senderPhoneNumber == new.senderPhoneNumber &&
                old.senderName == new.senderName &&
                old.senderPhotoUri == new.senderPhotoUri &&
                old.isScheduled == new.isScheduled
        }
    }
}

private const val TIMESTAMP_TOLERANCE_SECONDS = 60

data class MessageIdentity(val id: Long, val isMms: Boolean, val isScheduled: Boolean = false)


internal fun Message.groupedWith(other: Message?): Boolean = other != null &&
    !isScheduled && !other.isScheduled &&
    isReceivedMessage() == other.isReceivedMessage() &&
    (!isReceivedMessage() || senderPhoneNumber.equals(other.senderPhoneNumber, ignoreCase = true)) &&
    kotlin.math.abs(date.toLong() - other.date) <= TIMESTAMP_TOLERANCE_SECONDS
