package org.fossify.messages.receivers

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import androidx.core.app.RemoteInput
import org.fossify.commons.extensions.showErrorToast
import org.fossify.commons.helpers.ensureBackgroundThread
import org.fossify.messages.extensions.config
import org.fossify.messages.extensions.conversationsDB
import org.fossify.messages.extensions.markThreadMessagesRead
import android.app.NotificationManager
import org.fossify.messages.extensions.removeDiacriticsIfNeeded
import org.fossify.messages.helpers.REPLY
import org.fossify.messages.helpers.THREAD_ID
import org.fossify.messages.helpers.THREAD_NUMBER
import org.fossify.messages.helpers.refreshConversations
import org.fossify.messages.helpers.refreshMessages
import org.fossify.messages.messaging.sendMessageCompat

class DirectReplyReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val address = intent.getStringExtra(THREAD_NUMBER) ?: return
        val threadId = intent.getLongExtra(THREAD_ID, 0L)
        val body = RemoteInput.getResultsFromIntent(intent)?.getCharSequence(REPLY)?.toString() ?: return
        val pending = goAsync()
        ensureBackgroundThread {
            try {
                val subscriptionId = context.config.getUseSIMIdAtNumber(address).takeIf { it >= 0 }
                    ?: intent.getIntExtra(SendStatusReceiver.EXTRA_SUB_ID, -1).takeIf { it >= 0 }
                context.sendMessageCompat(context.removeDiacriticsIfNeeded(body), listOf(address), subscriptionId, emptyList())
                context.markThreadMessagesRead(threadId)
                context.conversationsDB.markRead(threadId)
                context.getSystemService(NotificationManager::class.java).cancel(threadId.hashCode())
                refreshMessages()
                refreshConversations()
            } catch (error: Exception) {
                context.showErrorToast(error)
            } finally {
                pending.finish()
            }
        }
    }
}
