package org.fossify.messages.messaging

import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.provider.Telephony.Sms
import android.telephony.SmsMessage
import android.widget.Toast
import com.klinker.android.send_message.Message
import com.klinker.android.send_message.Settings
import com.klinker.android.send_message.Transaction
import org.fossify.commons.extensions.toast
import org.fossify.messages.extensions.getThreadId
import org.fossify.messages.extensions.getMessageRecipientAddress
import org.fossify.messages.extensions.isPlainTextMimeType
import org.fossify.messages.extensions.smsSender
import org.fossify.messages.extensions.messagesDB
import org.fossify.messages.helpers.refreshConversations
import org.fossify.messages.helpers.refreshMessages
import org.fossify.messages.R
import org.fossify.messages.messaging.SmsException.Companion.ERROR_PERSISTING_MESSAGE
import org.fossify.messages.models.Attachment
import org.fossify.messages.receivers.MmsSentReceiver

class MessagingUtils(val context: Context) {

    /**
     * Insert an SMS to the given URI with thread_id specified.
     */
    private fun insertSmsMessage(
        subId: Int,
        dest: String,
        text: String,
        timestamp: Long,
        threadId: Long,
        status: Int = Sms.STATUS_NONE,
        type: Int = Sms.MESSAGE_TYPE_OUTBOX,
        messageId: Long? = null
    ): Uri {
        val response: Uri?
        val values = ContentValues().apply {
            put(Sms.ADDRESS, dest)
            put(Sms.DATE, timestamp)
            put(Sms.READ, 1)
            put(Sms.SEEN, 1)
            put(Sms.BODY, text)

            // insert subscription id only if it is a valid one.
            if (subId != Settings.DEFAULT_SUBSCRIPTION_ID) {
                put(Sms.SUBSCRIPTION_ID, subId)
            }

            put(Sms.STATUS, status)
            if (type != Sms.MESSAGE_TYPE_ALL) {
                put(Sms.TYPE, type)
            }
            if (threadId != -1L) {
                put(Sms.THREAD_ID, threadId)
            }
        }

        try {
            if (messageId != null) {
                val selection = "${Sms._ID} = ?"
                val selectionArgs = arrayOf(messageId.toString())
                val count = context.contentResolver.update(
                    Sms.CONTENT_URI, values, selection, selectionArgs
                )
                response = if (count > 0) {
                    Uri.parse("${Sms.CONTENT_URI}/${messageId}")
                } else {
                    null
                }
            } else {
                response = context.contentResolver.insert(Sms.CONTENT_URI, values)
            }
        } catch (e: Exception) {
            throw SmsException(ERROR_PERSISTING_MESSAGE, e)
        }
        return response?.takeIf { (it.lastPathSegment?.toLongOrNull() ?: 0L) > 0L }
            ?: throw SmsException(ERROR_PERSISTING_MESSAGE)
    }

    /** Send one SMS or dispatch a persisted group of independent SMS messages. */
    fun sendSmsMessage(
        text: String,
        addresses: Set<String>,
        subId: Int,
        requireDeliveryReport: Boolean,
        messageId: Long? = null,
        scheduledId: Long? = null,
    ) {
        if (addresses.size > 1) {
            require(messageId == null) { context.getString(R.string.relay_group_history_unavailable) }
            startGroupSms(text, addresses, subId, requireDeliveryReport, scheduledId)
            return
        }

        val address = addresses.single()
        val messageUri = insertSmsMessage(
            subId = subId, dest = address, text = text, timestamp = System.currentTimeMillis(),
            threadId = context.getThreadId(address), messageId = messageId,
        )
        try {
            context.smsSender.sendMessage(
                subId = subId, destination = address, body = text, serviceCenter = null,
                requireDeliveryReport = requireDeliveryReport, messageUri = messageUri
            )
        } catch (e: Exception) {
            updateSmsMessageSendingStatus(messageUri, Sms.MESSAGE_TYPE_FAILED)
            throw e
        }
    }

    private fun startGroupSms(
        text: String, addresses: Set<String>, subId: Int, delivery: Boolean, scheduledId: Long?,
    ) = synchronized(SmsGroupSends.lock) {
        val dao = context.messagesDB
        val threadId = context.getThreadId(addresses)
        check(threadId > 0L) { context.getString(R.string.relay_confirm_recipients) }
        val groupUri = insertSmsMessage(subId, addresses.sorted().joinToString(ADDRESS_SEPARATOR), text,
            System.currentTimeMillis(), threadId)
        val groupId = checkNotNull(groupUri.lastPathSegment?.toLongOrNull())
        val recipients = addresses.map { SmsGroupRecipient(groupId, it, scheduledId) }
        runCatching { dao.insertSmsGroupRecipients(recipients) }.onFailure { error ->
            runCatching { context.contentResolver.delete(groupUri, null, null) }.onFailure(error::addSuppressed)
        }.getOrThrow()
        dispatchGroupSms(text, subId, delivery, recipients)
    }

    internal fun groupRecipientsForRetry(messageId: Long): List<SmsGroupRecipient> {
        val dao = context.messagesDB
        val recipients = dao.getSmsGroupRecipientByChild(messageId)?.let(::listOf)
            ?: dao.getSmsGroupRecipients(messageId)
        val expectedAddress = recipients.map { it.address }.sorted().joinToString(ADDRESS_SEPARATOR)
        return recipients.takeIf {
            it.isNotEmpty() && context.getMessageRecipientAddress(messageId) == expectedAddress
        }.orEmpty()
    }

    internal fun retryGroupSms(
        text: String, messageId: Long, subId: Int, requireDeliveryReport: Boolean,
    ): Boolean = synchronized(SmsGroupSends.lock) {
        val recipients = groupRecipientsForRetry(messageId)
        if (recipients.isEmpty()) return false
        dispatchGroupSms(text, subId, requireDeliveryReport, recipients)
        true
    }

    private fun dispatchGroupSms(
        text: String, subId: Int, requireDeliveryReport: Boolean, recipients: List<SmsGroupRecipient>,
    ) {
        val dao = context.messagesDB
        try {
            dispatchSmsGroupRecipients(
                recipients,
                { dao.putSmsGroupRecipient(it.copy(needsProjection = true)) },
            ) { recipient, persist ->
                context.requireActiveSmsSubscription(subId)
                val threadId = context.getThreadId(recipient.address)
                check(threadId > 0L)
                val uri = insertSmsMessage(
                    subId, recipient.address, text, System.currentTimeMillis(), threadId,
                    messageId = recipient.childId?.takeIf { childId ->
                        context.getMessageRecipientAddress(childId) == recipient.address
                    },
                )
                val childId = checkNotNull(uri.lastPathSegment?.toLongOrNull())
                val prepared = recipient.copy(childId = childId, token = null, parts = "", delivery = "")
                persist(prepared)
                context.smsSender.sendMessage(
                    subId, recipient.address, text, null, requireDeliveryReport, uri, allDeliveryParts = true,
                    beforeSubmit = { token, count ->
                        persist(prepared.copy(
                            token = token, parts = "?".repeat(count),
                            delivery = if (requireDeliveryReport) "?".repeat(count) else "",
                        ))
                    },
                )
            }
        } catch (_: Exception) {
            // The batch already exists. Its persisted recipient state is the retry entry point.
            android.util.Log.w("SmsRelay", "Could not persist group SMS progress")
        }
        runCatching { SmsGroupSends.project(context, recipients.first().groupId) }
        refreshMessages()
        refreshConversations()
    }

    fun updateSmsMessageSendingStatus(messageUri: Uri, type: Int) {
        val values = ContentValues().apply { put(Sms.TYPE, type) }
        context.contentResolver.update(messageUri, values, null, null)
    }

    fun getSmsMessageFromDeliveryReport(intent: Intent): SmsMessage? {
        val pdu = intent.getByteArrayExtra("pdu")
        val format = intent.getStringExtra("format")
        return SmsMessage.createFromPdu(pdu, format)
    }

    @Deprecated("TODO: Move/rewrite MMS code into the app.")
    fun sendMmsMessage(
        text: String,
        addresses: List<String>,
        attachment: Attachment?,
        settings: Settings,
        messageId: Long? = null
    ) {
        val transaction = Transaction(context, settings)
        val message = Message(text, addresses.toTypedArray())

        if (attachment != null) {
            val stream = context.contentResolver.openInputStream(attachment.getUri())
            val bytes = checkNotNull(stream).use { it.readBytes() }
            val mimeType = if (attachment.mimetype.isPlainTextMimeType()) "application/txt" else attachment.mimetype
            val name = attachment.filename
            message.addMedia(bytes, mimeType, name, name)
        }

        val mmsSentIntent = Intent(context, MmsSentReceiver::class.java)
        if (messageId != null) mmsSentIntent.putExtra(MmsSentReceiver.EXTRA_ORIGINAL_RESENT_MESSAGE_ID, messageId)
        transaction.setExplicitBroadcastForSentMms(mmsSentIntent)
        transaction.sendNewMessage(message)
    }

    fun maybeShowErrorToast(resultCode: Int, errorCode: Int, noDefault: Boolean = false) {
        context.getSmsSendingError(resultCode, errorCode, noDefault)?.let { msg ->
            context.toast(msg = msg, length = Toast.LENGTH_LONG)
        }
    }

    companion object {
        const val ADDRESS_SEPARATOR = "|"
    }
}
