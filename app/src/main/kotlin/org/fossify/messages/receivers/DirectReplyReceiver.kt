package org.fossify.messages.receivers

import android.app.NotificationManager
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.provider.Telephony.Mms
import androidx.core.app.RemoteInput
import org.fossify.commons.helpers.ensureBackgroundThread
import org.fossify.messages.extensions.config
import org.fossify.messages.extensions.conversationsDB
import org.fossify.messages.extensions.markThreadMessagesRead
import org.fossify.messages.extensions.notificationHelper
import org.fossify.messages.extensions.removeDiacriticsIfNeeded
import org.fossify.messages.extensions.resolveProviderMmsRecipients
import org.fossify.messages.extensions.resolveThreadRecipients
import org.fossify.messages.extensions.sameThreadRecipients
import org.fossify.messages.helpers.IS_MMS
import org.fossify.messages.helpers.MESSAGE_ID
import org.fossify.messages.helpers.REPLY
import org.fossify.messages.helpers.THREAD_ID
import org.fossify.messages.helpers.THREAD_NUMBER
import org.fossify.messages.helpers.refreshConversations
import org.fossify.messages.helpers.refreshMessages
import org.fossify.messages.helpers.mmsAddressMatcher
import org.fossify.messages.helpers.usableMmsAddress
import org.fossify.messages.messaging.activeSmsSubscriptionIds
import org.fossify.messages.messaging.isShortCodeWithLetters
import org.fossify.messages.messaging.savedSmsSubscription
import org.fossify.messages.messaging.sendMessageCompat
import org.fossify.messages.messaging.usableSmsSubscription

internal data class NotificationReply(val addresses: Set<String>, val subscriptionId: Int)

internal fun NotificationReply.matchesSnapshot(
    expectedAddresses: Collection<String>?,
    expectedSim: Int,
    sameAddress: (String, String) -> Boolean,
): Boolean = expectedAddresses != null && expectedSim == subscriptionId &&
    sameThreadRecipients(addresses, expectedAddresses, sameAddress)

internal fun Context.resolveNotificationReply(
    threadId: Long, messageId: Long, isMms: Boolean, sender: String, incomingSim: Int,
): NotificationReply? {
    if (threadId <= 0 || messageId <= 0 || sender.isBlank()) return null
    val addresses = resolveThreadRecipients(threadId)?.takeIf(Set<String>::isNotEmpty) ?: return null
    val sameAddress = mmsAddressMatcher(incomingSim)
    if (!matchesSender(addresses, sender, messageId, isMms, incomingSim, sameAddress)) return null
    if (addresses.size > 1 && !config.isGroupMessageMmsPreferenceResolved) return null
    return notificationReplyForLine(addresses, incomingSim)
}

private fun Context.matchesSender(
    addresses: Set<String>,
    sender: String,
    messageId: Long,
    isMms: Boolean,
    incomingSim: Int,
    sameAddress: (String, String) -> Boolean,
): Boolean {
    val senderAddress = sender.usableMmsAddress() ?: return false
    if (addresses.none { sameAddress(it, senderAddress) } || addresses.any(::isShortCodeWithLetters)) return false
    if (!isMms) return true
    val envelope = resolveProviderMmsRecipients(messageId, Mms.MESSAGE_BOX_INBOX, incomingSim) ?: return false
    return sameThreadRecipients(addresses, envelope, sameAddress)
}

private fun Context.notificationReplyForLine(addresses: Set<String>, incomingSim: Int): NotificationReply? {
    val preferences = savedSmsSubscription(addresses)
    if (preferences.size > 1) return null
    val requested = preferences.singleOrNull() ?: incomingSim.takeIf { it >= 0 && it != Int.MAX_VALUE }
    val subscriptionId = usableSmsSubscription(activeSmsSubscriptionIds(), requested) ?: return null
    return NotificationReply(addresses, subscriptionId)
}

class DirectReplyReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val threadId = intent.getLongExtra(THREAD_ID, 0L)
        val body = RemoteInput.getResultsFromIntent(intent)?.getCharSequence(REPLY)?.toString() ?: return
        if (body.isBlank() || threadId <= 0L) return
        val pending = goAsync()
        ensureBackgroundThread {
            var submitted = false
            try {
                val expected = intent.getStringArrayListExtra(EXTRA_PEERS)
                val reply = intent.getStringExtra(THREAD_NUMBER)?.let { address ->
                    context.resolveNotificationReply(
                        threadId, intent.getLongExtra(MESSAGE_ID, 0L), intent.getBooleanExtra(IS_MMS, false),
                        address, intent.getIntExtra(SendStatusReceiver.EXTRA_SUB_ID, -1),
                    )
                }
                if (reply == null || !reply.matchesSnapshot(
                        expected, intent.getIntExtra(EXTRA_REPLY_SIM, -1),
                        context.mmsAddressMatcher(reply.subscriptionId)
                    )) {
                    return@ensureBackgroundThread
                }
                context.sendMessageCompat(
                    context.removeDiacriticsIfNeeded(body), reply.addresses.toList(), reply.subscriptionId, emptyList()
                )
                submitted = true
                context.markThreadMessagesRead(threadId)
                context.conversationsDB.markRead(threadId)
                context.getSystemService(NotificationManager::class.java).cancel(threadId.hashCode())
                refreshMessages()
                refreshConversations()
            } catch (_: Exception) {
                // Preserve an unsubmitted reply as a conversation draft.
            } finally {
                try {
                    if (!submitted) context.notificationHelper.showReplyConfirmation(threadId, body)
                } finally {
                    pending.finish()
                }
            }
        }
    }

    companion object {
        internal const val EXTRA_PEERS = "reply-peers"
        internal const val EXTRA_REPLY_SIM = "reply-sim"
    }
}
