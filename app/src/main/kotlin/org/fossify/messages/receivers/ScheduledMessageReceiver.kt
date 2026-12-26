package org.fossify.messages.receivers

import org.fossify.messages.messaging.reportMessageFailure
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import org.fossify.commons.helpers.ensureBackgroundThread
import org.fossify.messages.helpers.SCHEDULED_MESSAGE_ID
import org.fossify.messages.messaging.SCHEDULED_AT
import org.fossify.messages.messaging.submitScheduledMessage

class ScheduledMessageReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val pending = goAsync()
        ensureBackgroundThread {
            try {
                context.reportMessageFailure {
                    if (!intent.hasExtra(SCHEDULED_MESSAGE_ID)) return@ensureBackgroundThread
                    val messageId = intent.getLongExtra(SCHEDULED_MESSAGE_ID, 0L)
                    val plannedAt = intent.getLongExtra(SCHEDULED_AT, 0L).takeIf { it > 0L }
                    if (intent.data != null && plannedAt == null) return@ensureBackgroundThread
                    context.submitScheduledMessage(messageId, plannedAt, manual = false)
                }
            } finally {
                pending.finish()
            }
        }
    }
}
