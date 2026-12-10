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

fun Context.submitScheduledMessage(message: Message, manual: Boolean): Boolean {
    val current = synchronized(scheduleMutationLock) {
        val plan = messagesDB.getScheduledMessageWithId(message.threadId, message.id) ?: return false
        if (plan.millis() != message.millis()) return false
        if (plan.type != Sms.MESSAGE_TYPE_QUEUED && !(manual && plan.type == Sms.MESSAGE_TYPE_FAILED)) return false
        if (messagesDB.changeScheduledType(plan.id, plan.threadId, plan.type, Sms.MESSAGE_TYPE_OUTBOX) != 1) return false
        plan
    }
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
}
