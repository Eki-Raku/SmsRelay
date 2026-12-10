package org.fossify.messages.receivers

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import org.fossify.commons.extensions.showErrorToast
import org.fossify.commons.helpers.ensureBackgroundThread
import org.fossify.messages.extensions.messagesDB
import org.fossify.messages.helpers.SCHEDULED_MESSAGE_ID
import org.fossify.messages.helpers.THREAD_ID
import org.fossify.messages.messaging.submitScheduledMessage

class ScheduledMessageReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val pending = goAsync()
        ensureBackgroundThread {
            try {
                val threadId = intent.getLongExtra(THREAD_ID, 0L)
                val messageId = intent.getLongExtra(SCHEDULED_MESSAGE_ID, 0L)
                if (threadId == 0L || messageId == 0L) return@ensureBackgroundThread
                val message = context.messagesDB.getScheduledMessageWithId(threadId, messageId)
                    ?: return@ensureBackgroundThread
                val plannedAt = intent.getLongExtra("scheduled_at", message.millis())
                if (plannedAt == message.millis() && System.currentTimeMillis() >= plannedAt) {
                    context.submitScheduledMessage(message, manual = false)
                }
            } catch (error: Exception) {
                context.showErrorToast(error)
            } finally {
                pending.finish()
            }
        }
    }
}
