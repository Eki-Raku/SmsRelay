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

/** Handles updating databases and states when a sent SMS message is delivered. */
class SmsStatusDeliveredReceiver : SendStatusReceiver() {

    override fun updateAndroidDatabase(context: Context, intent: Intent, receiverResultCode: Int) {
        val messageUri = intent.data ?: return
        val messageId = messageUri.lastPathSegment?.toLongOrNull() ?: return
        val smsMessage = context.messagingUtils.getSmsMessageFromDeliveryReport(intent) ?: return

        var status: Int
        try {
            val format = intent.getStringExtra("format")
            status = smsMessage.status
            // Simple matching up CDMA status with GSM status.
            if ("3gpp2" == format) {
                val errorClass = status shr 24 and 0x03
                val statusCode = status shr 16 and 0x3f
                status = when (errorClass) {
                    0 -> {
                        if (statusCode == 0x02 /*STATUS_DELIVERED*/) {
                            Sms.STATUS_COMPLETE
                        } else {
                            Sms.STATUS_PENDING
                        }
                    }

                    2 -> {
                        // TODO: Need to check whether SC still trying to deliver the SMS to destination and will send the report again?
                        Sms.STATUS_PENDING
                    }

                    3 -> {
                        Sms.STATUS_FAILED
                    }

                    else -> {
                        Sms.STATUS_PENDING
                    }
                }
            }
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
