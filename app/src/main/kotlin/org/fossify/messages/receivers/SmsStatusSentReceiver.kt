package org.fossify.messages.receivers

import android.app.Activity
import android.content.Context
import android.content.Intent
import android.os.Handler
import android.os.Looper
import android.provider.Telephony.Sms
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.ProcessLifecycleOwner
import org.fossify.commons.extensions.getMyContactsCursor
import org.fossify.commons.helpers.ensureBackgroundThread
import org.fossify.messages.extensions.getMessageRecipientAddress
import org.fossify.messages.extensions.getNameFromAddress
import org.fossify.messages.extensions.getThreadId
import org.fossify.messages.extensions.messagesDB
import org.fossify.messages.extensions.messagingUtils
import org.fossify.messages.extensions.notificationHelper
import org.fossify.messages.helpers.refreshConversations
import org.fossify.messages.helpers.refreshMessages
import org.fossify.messages.messaging.SmsSendReceipts
import org.fossify.messages.messaging.SmsReceiptOutcome
import org.fossify.messages.messaging.SmsGroupSends
import org.fossify.messages.messaging.GroupRecipientOutcome
import org.fossify.messages.messaging.outcome
import org.fossify.messages.messaging.withSentPart

/** Handles updating databases and states when a SMS message is sent. */
class SmsStatusSentReceiver : SendStatusReceiver() {

    override fun updateAndroidDatabase(context: Context, intent: Intent, receiverResultCode: Int) {
        val uri = intent.data ?: return
        val messageId = uri.lastPathSegment?.toLongOrNull() ?: return
        val succeeded = receiverResultCode == Activity.RESULT_OK
        synchronized(SmsGroupSends.lock) {
            val dao = context.messagesDB
            val recipient = dao.getSmsGroupRecipientByChild(messageId)
            if (recipient != null) {
                val updated = recipient.withSentPart(
                    intent.getStringExtra(EXTRA_SEND_TOKEN), intent.getIntExtra(EXTRA_SEND_PART, -1), succeeded
                )
                if (updated != recipient) {
                    dao.putSmsGroupRecipient(updated)
                    SmsGroupSends.project(context, recipient.groupId)
                    if (updated.outcome == GroupRecipientOutcome.FAILED ||
                        updated.outcome == GroupRecipientOutcome.PARTIAL) {
                        reportError(context, intent, receiverResultCode, messageId)
                    }
                }
                return
            }
            SmsSendReceipts.record(
                context, messageId, intent.getStringExtra(EXTRA_SEND_TOKEN),
                intent.getIntExtra(EXTRA_SEND_PART, -1), succeeded,
            ) { outcome ->
                val type = when (outcome) {
                    SmsReceiptOutcome.WAITING -> return@record
                    SmsReceiptOutcome.SENT -> Sms.MESSAGE_TYPE_SENT
                    SmsReceiptOutcome.FAILED -> Sms.MESSAGE_TYPE_FAILED
                }
                context.messagingUtils.updateSmsMessageSendingStatus(uri, type)
                context.messagesDB.updateType(messageId, type)
                if (!succeeded) reportError(context, intent, receiverResultCode, messageId)
            }
        }
    }

    private fun reportError(context: Context, intent: Intent, receiverResultCode: Int, messageId: Long) {
        context.messagingUtils.maybeShowErrorToast(
            resultCode = receiverResultCode,
            errorCode = intent.getIntExtra(EXTRA_ERROR_CODE, NO_ERROR_CODE),
            noDefault = intent.getBooleanExtra(EXTRA_NO_DEFAULT, false),
        )
        showSendingFailedNotification(context, messageId)
    }

    override fun updateAppDatabase(context: Context, intent: Intent, receiverResultCode: Int) {
        refreshMessages()
        refreshConversations()
    }

    private fun showSendingFailedNotification(context: Context, messageId: Long) {
        Handler(Looper.getMainLooper()).post {
            if (ProcessLifecycleOwner.get().lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED)) {
                return@post
            }
            val privateCursor = context.getMyContactsCursor(favoritesOnly = false, withPhoneNumbersOnly = true)
            ensureBackgroundThread {
                val address = context.getMessageRecipientAddress(messageId)
                val threadId = context.getThreadId(address)
                val recipientName = context.getNameFromAddress(address, privateCursor)
                context.notificationHelper.showSendingFailedNotification(recipientName, threadId)
            }
        }
    }
}
