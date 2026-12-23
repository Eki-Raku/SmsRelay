package org.fossify.messages.messaging

import android.content.Context
import android.telephony.SmsMessage
import android.telephony.SmsManager
import org.fossify.messages.R
import org.fossify.messages.extensions.messagesDB
import org.fossify.messages.extensions.getMessageRecipientAddress
import org.fossify.messages.messaging.MessagingUtils.Companion.ADDRESS_SEPARATOR
import android.util.Patterns
import com.klinker.android.send_message.Settings
import org.fossify.commons.helpers.ensureBackgroundThread
import org.fossify.messages.extensions.config
import org.fossify.messages.extensions.getThreadId
import org.fossify.messages.extensions.messagingUtils
import org.fossify.messages.extensions.shortcutHelper
import org.fossify.messages.models.Attachment
import org.fossify.messages.models.MessageIdentity

@Deprecated("TODO: Move/rewrite messaging config code into the app.")
fun Context.getSendMessageSettings(): Settings {
    val settings = Settings()
    settings.useSystemSending = true
    settings.deliveryReports = config.enableDeliveryReports
    settings.sendLongAsMms = config.sendLongMessageMMS
    settings.sendLongAsMmsAfter = 1
    settings.group = config.sendGroupMessageMMS
    return settings
}

fun Context.isLongMmsMessage(text: String, settings: Settings = getSendMessageSettings()): Boolean {
    val data = SmsMessage.calculateLength(text, false)
    val numPages = data.first()
    return numPages > settings.sendLongAsMmsAfter && settings.sendLongAsMms
}

/** Sends the message using the in-app SmsManager API wrappers if it's an SMS or using android-smsmms for MMS. */
fun Context.sendMessageCompat(
    text: String,
    addresses: List<String>,
    subId: Int?,
    attachments: List<Attachment>,
    resend: MessageIdentity? = null,
    scheduledId: Long? = null,
    scheduledAsMms: Boolean? = null,
) {
    require(addresses.isNotEmpty() && addresses.none { it.isBlank() })
    val settings = getSendMessageSettings()
    val requested = subId?.takeIf { it >= 0 && it != Int.MAX_VALUE }
    val activeId = usableSmsSubscription(
        activeSmsSubscriptionIds(), requested,
        defaultId = if (scheduledId == null) SmsManager.getDefaultSmsSubscriptionId() else null,
    ) ?: throw IllegalStateException(getString(R.string.relay_choose_sim))
    settings.subscriptionId = activeId

    val messagingUtils = messagingUtils
    val scheduledGroup = scheduledId?.let { messagesDB.getSmsGroupForSchedule(it) }
    if (scheduledGroup != null) {
        check(messagingUtils.retryGroupSms(text, scheduledGroup, activeId, settings.deliveryReports)) {
            getString(R.string.relay_group_history_unavailable)
        }
        return
    }
    val resendSms = resend?.takeUnless { it.isMms || it.isScheduled }?.id
    if (resendSms != null && messagingUtils.retryGroupSms(text, resendSms, activeId, settings.deliveryReports)) return
    if (resend != null && !resend.isMms) {
        require(addresses.size == 1 && ADDRESS_SEPARATOR !in getMessageRecipientAddress(resend.id)) {
            getString(R.string.relay_group_history_unavailable)
        }
    }

    val isMms = scheduledAsMms ?: (attachments.isNotEmpty() || isLongMmsMessage(text, settings)
            || addresses.size > 1 && settings.group)
    if (isMms) {
        // we send all MMS attachments separately to reduces the chances of hitting provider MMS limit.
        if (attachments.isNotEmpty()) {
            val lastIndex = attachments.lastIndex
            if (attachments.size > 1) {
                for (i in 0 until lastIndex) {
                    val attachment = attachments[i]
                    messagingUtils.sendMmsMessage("", addresses, attachment, settings, null)
                }
            }

            val lastAttachment = attachments[lastIndex]
            messagingUtils.sendMmsMessage(text, addresses, lastAttachment, settings, resend?.takeIf { it.isMms }?.id)
        } else {
            messagingUtils.sendMmsMessage(text, addresses, null, settings, resend?.takeIf { it.isMms }?.id)
        }
    } else {
        messagingUtils.sendSmsMessage(
            text = text,
            addresses = addresses.toSet(),
            subId = settings.subscriptionId,
            requireDeliveryReport = settings.deliveryReports,
            messageId = resend?.takeUnless { it.isMms }?.id,
            scheduledId = scheduledId,
        )
    }
    ensureBackgroundThread {
        val threadId = getThreadId(addresses.toSet())
        shortcutHelper.reportSendMessageUsage(threadId)
    }
}

/**
 * Check if a given "address" is a short code.
 * There's not much info available on these special numbers, even the wikipedia page (https://en.wikipedia.org/wiki/Short_code)
 * contains outdated information regarding max number of digits. The exact parameters for short codes can vary by country and by carrier.
 */
fun isShortCodeWithLetters(address: String): Boolean {
    if (Patterns.EMAIL_ADDRESS.matcher(address).matches()) {
        // emails are not short codes: https://github.com/FossifyOrg/Messages/issues/115
        return false
    }

    return address.any { it.isLetter() }
}
