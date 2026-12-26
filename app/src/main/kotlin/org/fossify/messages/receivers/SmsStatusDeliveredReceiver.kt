package org.fossify.messages.receivers

import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.provider.Telephony.Sms
import org.fossify.messages.messaging.SmsSendReceipts
import org.fossify.messages.messaging.SmsGroupSends
import org.fossify.messages.messaging.withDeliveryPart
import org.fossify.messages.extensions.messagesDB
import org.fossify.messages.extensions.messagingUtils
import org.fossify.messages.helpers.refreshMessages

private const val CDMA_ERROR_SHIFT = 24
private const val CDMA_ERROR_MASK = 0x03
private const val CDMA_STATUS_SHIFT = 16
private const val CDMA_STATUS_MASK = 0x3f
private const val CDMA_DELIVERED = 0x02
private const val CDMA_PERMANENT_FAILURE = 3

/** Handles updating databases and states when a sent SMS message is delivered. */
class SmsStatusDeliveredReceiver : SendStatusReceiver() {

    override fun updateAndroidDatabase(context: Context, intent: Intent, receiverResultCode: Int) {
        val messageUri = intent.data ?: return
        val messageId = messageUri.lastPathSegment?.toLongOrNull() ?: return
        val smsMessage = context.messagingUtils.getSmsMessageFromDeliveryReport(intent) ?: return

        val status = try {
            deliveryStatus(intent.getStringExtra("format"), smsMessage.status)
        } catch (e: NullPointerException) {
            // Sometimes, SmsMessage.mWrappedSmsMessage is null causing NPE when we access
            // the methods on it although the SmsMessage itself is not null.
            return
        }

        val token = intent.getStringExtra(EXTRA_SEND_TOKEN)
        synchronized(SmsGroupSends.lock) {
            val dao = context.messagesDB
            val recipient = dao.getSmsGroupRecipientByChild(messageId)
            if (recipient != null) {
                val updated = recipient.withDeliveryPart(token, intent.getIntExtra(EXTRA_SEND_PART, -1), status)
                if (updated != recipient) {
                    dao.putSmsGroupRecipient(updated)
                    SmsGroupSends.project(context, recipient.groupId)
                }
                return
            }
            if (!SmsSendReceipts.isCurrent(context, messageId, token)) return
            updateSmsStatusAndDateSent(context, messageUri, status, System.currentTimeMillis())
            if (status != Sms.STATUS_NONE) dao.updateStatus(messageId, status)
        }
    }

    private fun deliveryStatus(format: String?, status: Int): Int {
        if (format != "3gpp2") return status
        val errorClass = status shr CDMA_ERROR_SHIFT and CDMA_ERROR_MASK
        val code = status shr CDMA_STATUS_SHIFT and CDMA_STATUS_MASK
        return when {
            errorClass == 0 && code == CDMA_DELIVERED -> Sms.STATUS_COMPLETE
            errorClass == CDMA_PERMANENT_FAILURE -> Sms.STATUS_FAILED
            else -> Sms.STATUS_PENDING
        }
    }

    private fun updateSmsStatusAndDateSent(context: Context, messageUri: Uri, status: Int, timeSentInMillis: Long) {
        val resolver = context.contentResolver
        val values = ContentValues().apply {
            if (status != Sms.Sent.STATUS_NONE) {
                put(Sms.Sent.STATUS, status)
            }
            put(Sms.Sent.DATE_SENT, timeSentInMillis)
        }

        resolver.update(messageUri, values, null, null)
    }

    override fun updateAppDatabase(context: Context, intent: Intent, receiverResultCode: Int) {
        refreshMessages()
    }
}
