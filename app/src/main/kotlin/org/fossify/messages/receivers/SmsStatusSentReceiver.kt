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

/** Handles updating databases and states when a SMS message is sent. */
class SmsStatusSentReceiver : SendStatusReceiver() {

    override fun updateAndroidDatabase(context: Context, intent: Intent, receiverResultCode: Int) {
        val uri = intent.data ?: return
        val messageId = uri.lastPathSegment?.toLongOrNull() ?: return
        val succeeded = receiverResultCode == Activity.RESULT_OK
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
            if (!succeeded) {
                context.messagingUtils.maybeShowErrorToast(
                    resultCode = receiverResultCode,
                    errorCode = intent.getIntExtra(EXTRA_ERROR_CODE, NO_ERROR_CODE),
                    noDefault = intent.getBooleanExtra(EXTRA_NO_DEFAULT, false),
                )
                showSendingFailedNotification(context, messageId)
            }
        }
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
