package com.raku.smsrelay.data

import com.raku.smsrelay.mail.MailSendResult
import com.raku.smsrelay.sms.SensitiveSms

internal fun SmtpSettings.filters(message: ForwardMessageEntity) =
    !forwardCodes && !message.isTest && SensitiveSms.matches(message.body)

internal data class AttemptOutcome(val status: String, val reason: String? = null)

internal object ForwardPolicy {
    private const val MAX_ATTEMPTS = 8

    // Once SMTP may have accepted the message, no settings change can make it safe to retry.
    fun outcome(result: MailSendResult, message: ForwardMessageEntity, current: SmtpSettings): AttemptOutcome {
        return when {
            result == MailSendResult.Success -> AttemptOutcome(ForwardStatus.SENT)
            result is MailSendResult.Unknown -> AttemptOutcome(ForwardStatus.UNKNOWN, result.reason)
            !current.enabled || message.configVersion < current.retainFrom -> AttemptOutcome(ForwardStatus.INVALIDATED)
            current.filters(message) -> AttemptOutcome(ForwardStatus.FILTERED)
            current.version != message.configVersion -> AttemptOutcome(ForwardStatus.PAUSED)
            result is MailSendResult.PermanentFailure -> AttemptOutcome(ForwardStatus.FAILED, result.reason)
            result is MailSendResult.Retryable -> {
                val exhausted = message.attempts + 1 >= MAX_ATTEMPTS
                AttemptOutcome(if (exhausted) ForwardStatus.FAILED else ForwardStatus.RETRY, result.reason)
            }
            else -> AttemptOutcome(ForwardStatus.INVALIDATED)
        }
    }
}
