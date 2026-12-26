package org.fossify.messages.messaging

import android.content.ContentValues
import android.content.Context
import android.net.Uri
import android.provider.Telephony.Sms
import androidx.room.Entity
import androidx.room.Index
import org.fossify.messages.databases.MessagesDatabase
import org.fossify.messages.extensions.messagesDB

@Entity(
    tableName = "sms_group_recipients",
    primaryKeys = ["groupId", "address"],
    indices = [Index(value = ["childId"], unique = true), Index(value = ["scheduledId"])],
)
data class SmsGroupRecipient(
    val groupId: Long,
    val address: String,
    val scheduledId: Long?,
    val childId: Long? = null,
    val token: String? = null,
    val parts: String? = "",
    val delivery: String = "",
    val needsProjection: Boolean = true,
)

internal enum class GroupRecipientOutcome { READY, WAITING, SENT, FAILED, PARTIAL }

internal val SmsGroupRecipient.outcome: GroupRecipientOutcome
    get() = when {
        parts == null -> GroupRecipientOutcome.FAILED
        parts.isEmpty() -> GroupRecipientOutcome.READY
        '?' in parts -> GroupRecipientOutcome.WAITING
        parts.all { it == 'S' } -> GroupRecipientOutcome.SENT
        parts.all { it == 'F' } -> GroupRecipientOutcome.FAILED
        else -> GroupRecipientOutcome.PARTIAL
    }

internal val SmsGroupRecipient.retryable: Boolean
    get() = outcome == GroupRecipientOutcome.READY || outcome == GroupRecipientOutcome.FAILED

private const val LAST_FAILURE_STATUS = 0x7f

private fun SmsGroupRecipient.fullyDelivered() =
    outcome == GroupRecipientOutcome.SENT && delivery.isNotEmpty() && delivery.all { it == 'S' }

internal data class GroupSmsStatus(val type: Int, val status: Int)

internal fun groupSmsStatus(recipients: List<SmsGroupRecipient>): GroupSmsStatus {
    require(recipients.isNotEmpty())
    val type = when {
        recipients.all { it.outcome == GroupRecipientOutcome.SENT } -> Sms.MESSAGE_TYPE_SENT
        recipients.any { it.retryable || it.outcome == GroupRecipientOutcome.PARTIAL } -> Sms.MESSAGE_TYPE_FAILED
        else -> Sms.MESSAGE_TYPE_OUTBOX
    }
    val status = when {
        recipients.any { 'F' in it.delivery } -> Sms.STATUS_FAILED
        recipients.all { it.fullyDelivered() } -> Sms.STATUS_COMPLETE
        recipients.any { it.delivery.isNotEmpty() } -> Sms.STATUS_PENDING
        else -> Sms.STATUS_NONE
    }
    return GroupSmsStatus(type, status)
}

internal fun SmsGroupRecipient.withSentPart(token: String?, part: Int, success: Boolean): SmsGroupRecipient {
    if (this.token == null || this.token != token || parts?.getOrNull(part) != '?') return this
    return copy(parts = recordSmsPart(parts, part, success), needsProjection = true)
}

internal fun SmsGroupRecipient.withDeliveryPart(token: String?, part: Int, status: Int): SmsGroupRecipient {
    if (this.token == null || this.token != token || delivery.getOrNull(part) != '?') return this
    val result = when {
        status == Sms.STATUS_COMPLETE -> "S"
        status in Sms.STATUS_FAILED..LAST_FAILURE_STATUS -> "F"
        else -> return this
    }
    return copy(delivery = delivery.replaceRange(part, part + 1, result), needsProjection = true)
}

internal fun dispatchSmsGroupRecipients(
    recipients: List<SmsGroupRecipient>,
    save: (SmsGroupRecipient) -> Unit,
    submit: (SmsGroupRecipient, persist: (SmsGroupRecipient) -> Unit) -> Unit,
) {
    for (recipient in recipients.filter { it.retryable }) {
        var current = recipient
        runCatching {
            submit(recipient) { update ->
                save(update)
                current = update
            }
        }.onFailure { error ->
            if (error !is Exception || error is java.util.concurrent.CancellationException) throw error
            // A pending attempt may already be with the radio. Only definitive pre-submit
            // failures allow another attempt without a carrier receipt.
            val cause = (error as? SmsException)?.exception ?: error
            if (current.outcome != GroupRecipientOutcome.WAITING ||
                cause is SecurityException || cause is IllegalArgumentException) {
                save(current.copy(token = null, parts = null, delivery = ""))
            }
        }
    }
}

internal object SmsGroupSends {
    // The journal and callback receivers share a lock so provider projections cannot overtake each other.
    val lock = Any()

    fun project(context: Context, groupId: Long) {
        val dao = context.messagesDB
        val recipients = dao.getSmsGroupRecipients(groupId)
        if (recipients.isEmpty()) return
        recipients.forEach { recipient ->
            val childId = recipient.childId ?: return@forEach
            val outcome = recipient.outcome
            if (outcome != GroupRecipientOutcome.READY) {
                updateProvider(context, childId, recipient.address, groupSmsStatus(listOf(recipient)))
            }
        }
        val groupAddress = recipients.map { it.address }.sorted().joinToString(MessagingUtils.ADDRESS_SEPARATOR)
        updateProvider(context, groupId, groupAddress, groupSmsStatus(recipients))
        dao.clearSmsGroupProjection(groupId)
    }

    private fun updateProvider(context: Context, id: Long, address: String, result: GroupSmsStatus) {
        val values = ContentValues().apply {
            put(Sms.TYPE, result.type)
            put(Sms.STATUS, result.status)
        }
        val uri = Uri.withAppendedPath(Sms.CONTENT_URI, id.toString())
        context.contentResolver.update(
            uri, values, "${Sms.ADDRESS} = ? AND (${Sms.TYPE} != ? OR ${Sms.STATUS} != ?)",
            arrayOf(address, result.type.toString(), result.status.toString()),
        )
        context.messagesDB.updateSmsGroupProjection(id, address, result.type, result.status)
    }

    fun recover(context: Context) = synchronized(lock) {
        // Reproject persisted receipts after a process interruption. A pending carrier attempt
        // is deliberately never sent again without a definite failure for all its parts.
        runCatching {
            val dao = MessagesDatabase.getInstance(context).MessagesDao()
            dao.getUnprojectedSmsGroupIds().forEach { runCatching { project(context, it) } }
        }
    }
}
