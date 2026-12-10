package org.fossify.messages.messaging

import android.app.AlarmManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.provider.Telephony.Sms
import org.fossify.messages.extensions.conversationsDB
import org.fossify.messages.extensions.getAddresses
import org.fossify.messages.extensions.messagesDB
import org.fossify.messages.helpers.refreshConversations
import org.fossify.messages.helpers.refreshMessages
import androidx.core.app.AlarmManagerCompat
import org.fossify.messages.helpers.SCHEDULED_MESSAGE_ID
import org.fossify.messages.helpers.THREAD_ID
import org.fossify.messages.models.Message
import org.fossify.messages.receivers.ScheduledMessageReceiver

/**
 * All things related to scheduled messages are here.
 */

fun Context.getScheduleSendPendingIntent(message: Message): PendingIntent {
    val intent = Intent(this, ScheduledMessageReceiver::class.java)
    intent.putExtra(THREAD_ID, message.threadId)
    intent.putExtra(SCHEDULED_MESSAGE_ID, message.id)
    intent.putExtra("scheduled_at", message.millis())

    val flags = PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
    return PendingIntent.getBroadcast(this, message.id.toInt(), intent, flags)
}

fun Context.scheduleMessage(message: Message) {
    val pendingIntent = getScheduleSendPendingIntent(message)
    val triggerAtMillis = message.millis()

    val alarmManager = getSystemService(Context.ALARM_SERVICE) as AlarmManager
    AlarmManagerCompat.setExactAndAllowWhileIdle(alarmManager, AlarmManager.RTC_WAKEUP, triggerAtMillis, pendingIntent)
}

fun Context.cancelScheduleSendPendingIntent(messageId: Long) {
    val intent = Intent(this, ScheduledMessageReceiver::class.java)
    val flags = PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
    PendingIntent.getBroadcast(this, messageId.toInt(), intent, flags).cancel()
}


internal val scheduleMutationLock = Any()
internal val inFlightScheduledTokens = java.util.concurrent.ConcurrentHashMap<Long, Any>()

internal fun shouldRecoverOrphanedOutbox(
    message: Message,
    activeIds: Set<Long> = inFlightScheduledTokens.keys,
): Boolean = message.type == Sms.MESSAGE_TYPE_OUTBOX && message.id !in activeIds

internal fun claimScheduledSend(
    messageId: Long,
    expectedMillis: Long,
    manual: Boolean,
    token: Any,
    lookup: () -> Message?,
    markOutbox: (Message) -> Int,
): Message? = synchronized(scheduleMutationLock) {
    val plan = lookup() ?: return null
    if (plan.id != messageId || plan.millis() != expectedMillis) return null
    if (plan.type != Sms.MESSAGE_TYPE_QUEUED && !(manual && plan.type == Sms.MESSAGE_TYPE_FAILED)) return null
    if (inFlightScheduledTokens.putIfAbsent(plan.id, token) != null) return null
    val claimed = try {
        markOutbox(plan) == 1
    } catch (error: Throwable) {
        inFlightScheduledTokens.remove(plan.id, token)
        throw error
    }
    if (!claimed) {
        inFlightScheduledTokens.remove(plan.id, token)
        return null
    }
    plan
}

fun Context.submitScheduledMessage(message: Message, manual: Boolean): Boolean {
    val token = Any()
    val current = claimScheduledSend(
        messageId = message.id,
        expectedMillis = message.millis(),
        manual = manual,
        token = token,
        lookup = { messagesDB.getScheduledMessageWithId(message.threadId, message.id) },
        markOutbox = { plan ->
            messagesDB.changeScheduledType(plan.id, plan.threadId, plan.type, Sms.MESSAGE_TYPE_OUTBOX)
        },
    ) ?: return false
    try {
        try {
            sendMessageCompat(
                current.body, current.participants.getAddresses(), current.subscriptionId,
                current.attachment?.attachments.orEmpty(),
            )
        } catch (error: Exception) {
            messagesDB.changeScheduledType(current.id, current.threadId, Sms.MESSAGE_TYPE_OUTBOX, Sms.MESSAGE_TYPE_FAILED)
            refreshMessages()
            refreshConversations()
            throw error
        }
        messagesDB.deleteScheduled(current.id)
        cancelScheduleSendPendingIntent(current.id)
        if (conversationsDB.getConversationWithThreadId(current.threadId)?.isScheduled == true &&
            messagesDB.getScheduledThreadMessages(current.threadId).isEmpty()) {
            conversationsDB.deleteThreadId(current.threadId)
        }
        refreshMessages()
        refreshConversations()
        return true
    } finally {
        inFlightScheduledTokens.remove(current.id, token)
    }
}
