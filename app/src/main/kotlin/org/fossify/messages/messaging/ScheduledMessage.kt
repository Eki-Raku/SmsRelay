package org.fossify.messages.messaging

import android.app.AlarmManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.provider.Telephony.Sms
import androidx.core.app.AlarmManagerCompat
import androidx.core.net.toUri
import org.fossify.messages.R
import org.fossify.messages.extensions.conversationsDB
import org.fossify.messages.extensions.getAddresses
import org.fossify.messages.extensions.messagesDB
import org.fossify.messages.extensions.resolveThreadRecipients
import org.fossify.messages.extensions.sameThreadRecipients
import org.fossify.messages.helpers.mmsAddressMatcher
import org.fossify.messages.helpers.refreshConversations
import org.fossify.messages.helpers.refreshMessages
import org.fossify.messages.helpers.SCHEDULED_MESSAGE_ID
import org.fossify.messages.models.Message
import org.fossify.messages.receivers.ScheduledMessageReceiver

/**
 * All things related to scheduled messages are here.
 */

internal const val SCHEDULED_AT = "scheduled_at"

private fun scheduleAlarmUri(messageId: Long) = "smsrelay:scheduled/${messageId}".toUri()

fun Context.getScheduleSendPendingIntent(message: Message): PendingIntent {
    val intent = Intent(this, ScheduledMessageReceiver::class.java)
    intent.data = scheduleAlarmUri(message.id)
    intent.putExtra(SCHEDULED_MESSAGE_ID, message.id)
    intent.putExtra(SCHEDULED_AT, message.millis())

    val flags = PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
    return PendingIntent.getBroadcast(this, 0, intent, flags)
}

fun Context.scheduleMessage(message: Message) {
    val pendingIntent = getScheduleSendPendingIntent(message)
    val triggerAtMillis = message.millis()

    val alarmManager = getSystemService(Context.ALARM_SERVICE) as AlarmManager
    AlarmManagerCompat.setExactAndAllowWhileIdle(alarmManager, AlarmManager.RTC_WAKEUP, triggerAtMillis, pendingIntent)
}

fun Context.cancelScheduleSendPendingIntent(messageId: Long) {
    val intent = Intent(this, ScheduledMessageReceiver::class.java)
    val flags = PendingIntent.FLAG_NO_CREATE or PendingIntent.FLAG_IMMUTABLE
    // Installed versions used the truncated ID as the request code and carried no URI.
    PendingIntent.getBroadcast(this, messageId.toInt(), intent, flags)?.cancel()
    intent.data = scheduleAlarmUri(messageId)
    PendingIntent.getBroadcast(this, 0, intent, flags)?.cancel()
}


internal val scheduleMutationLock = Any()
internal val inFlightScheduledTokens = java.util.concurrent.ConcurrentHashMap<Long, Any>()

internal fun shouldRecoverOrphanedOutbox(
    message: Message,
    activeIds: Set<Long> = inFlightScheduledTokens.keys,
): Boolean = message.type == Sms.MESSAGE_TYPE_OUTBOX && message.id !in activeIds

internal fun claimScheduledSend(
    messageId: Long,
    expectedMillis: Long?,
    manual: Boolean,
    token: Any,
    lookup: () -> Message?,
    markOutbox: (Message) -> Int,
): Message? = synchronized(scheduleMutationLock) {
    val plan = lookup() ?: return null
    if (plan.id != messageId || expectedMillis != null && plan.millis() != expectedMillis) return null
    if (!manual && plan.millis() > System.currentTimeMillis()) return null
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

fun Context.submitScheduledMessage(message: Message, manual: Boolean, confirmedSim: Int? = null): Boolean =
    submitScheduledMessage(message.id, message.millis(), manual, confirmedSim)

internal fun Context.submitScheduledMessage(
    messageId: Long, expectedMillis: Long?, manual: Boolean, confirmedSim: Int? = null,
): Boolean {
    val token = Any()
    val current = claimScheduledSend(
        messageId = messageId,
        expectedMillis = expectedMillis,
        manual = manual,
        token = token,
        lookup = { messagesDB.getScheduledMessagesById(messageId).singleOrNull() },
        markOutbox = { plan ->
            messagesDB.changeScheduledTypeByIdentity(plan.id, plan.isMMS, plan.date, plan.type, Sms.MESSAGE_TYPE_OUTBOX)
        },
    ) ?: return false
    try {
        try {
            val addresses = current.participants.getAddresses()
            val subscriptionId = confirmedSim ?: current.subscriptionId
            if (current.threadId > 0L && conversationsDB.getConversationWithThreadId(current.threadId)?.isScheduled != true &&
                messagesDB.getSmsGroupForSchedule(current.id) == null
            ) {
                val currentRecipients = resolveThreadRecipients(current.threadId)
                check(currentRecipients != null && (currentRecipients.isEmpty() ||
                    sameThreadRecipients(currentRecipients, addresses, mmsAddressMatcher(subscriptionId)))) {
                    getString(R.string.relay_confirm_recipients)
                }
            }
            sendMessageCompat(
                current.body, addresses, subscriptionId,
                current.attachment?.attachments.orEmpty(), scheduledId = current.id, scheduledAsMms = current.isMMS,
            )
        } catch (error: Exception) {
            messagesDB.changeScheduledTypeByIdentity(current.id, current.isMMS, current.date, Sms.MESSAGE_TYPE_OUTBOX, Sms.MESSAGE_TYPE_FAILED)
            refreshMessages()
            refreshConversations()
            throw error
        }
        synchronized(scheduleMutationLock) {
            val currentThread = messagesDB.getScheduledMessagesById(current.id).singleOrNull()?.threadId
            messagesDB.deleteScheduled(current.id)
            cancelScheduleSendPendingIntent(current.id)
            if (currentThread != null && conversationsDB.getConversationWithThreadId(currentThread)?.isScheduled == true &&
                messagesDB.getScheduledThreadMessages(currentThread).isEmpty()) {
                conversationsDB.deleteThreadId(currentThread)
            }
        }
        refreshMessages()
        refreshConversations()
        return true
    } finally {
        inFlightScheduledTokens.remove(current.id, token)
    }
}
