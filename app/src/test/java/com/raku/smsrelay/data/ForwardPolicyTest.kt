package com.raku.smsrelay.data

import com.raku.smsrelay.mail.MailSendResult
import org.junit.Assert.assertEquals
import org.junit.Test

class ForwardPolicyTest {
    private val initial = SmtpSettings(true, "a@qq.com", "b@example.org", true)
    private val message = ForwardMessageEntity("id", "key", "test", "验证码示例", 0, null, null, configVersion = 1)
    private val updated = initial.withRoute(true, initial.senderEmail, "c@example.org", true)
    private fun status(result: MailSendResult, config: SmtpSettings) =
        ForwardPolicy.outcome(result, message, config).status

    @Test
    fun credentialRotationPreservesRevisionAndAddressChangeRequiresManualRetry() {
        val rotated = initial.withRoute(true, initial.senderEmail, initial.recipientEmail, true)
        assertEquals(initial.version, rotated.version)
        assertEquals(ForwardStatus.RETRY, status(MailSendResult.Retryable("network"), rotated))
        assertEquals(ForwardStatus.FAILED, status(MailSendResult.PermanentFailure("auth"), rotated))
        assertEquals(ForwardStatus.PAUSED, status(MailSendResult.Invalidated, updated))
        assertEquals(ForwardStatus.PAUSED, status(MailSendResult.Retryable("network"), updated))
    }

    @Test
    fun submittedOrUnknownNeverBecomeRetryableAfterAddressChange() {
        assertEquals(ForwardStatus.SENT, status(MailSendResult.Success, updated))
        assertEquals(ForwardStatus.UNKNOWN, status(MailSendResult.Unknown("timeout"), updated))
    }

    @Test
    fun optOutAlsoStopsQueuedCodesAndDisablingIsIrreversible() {
        assertEquals(ForwardStatus.FILTERED, status(MailSendResult.Invalidated, initial.copy(forwardCodes = false)))
        val disabled = updated.withRoute(false, updated.senderEmail, updated.recipientEmail, true)
        val enabled = disabled.withRoute(true, initial.senderEmail, initial.recipientEmail, true)
        assertEquals(ForwardStatus.INVALIDATED, status(MailSendResult.Invalidated, enabled))
        assertEquals(ForwardStatus.UNKNOWN, status(MailSendResult.Unknown("timeout"), disabled))
    }

    @Test
    fun manualRetryOnlyForRetainedFailedOrPausedPayloads() {
        val row = HistoryRow("example", 0, "sender", ForwardStatus.FAILED, false, 0, null, true)
        assertEquals(true, row.canRetry)
        assertEquals(true, row.copy(status = ForwardStatus.PAUSED).canRetry)
        assertEquals(false, row.copy(hasBody = false).canRetry)
        listOf(
            ForwardStatus.FILTERED, ForwardStatus.INVALIDATED, ForwardStatus.UNKNOWN, ForwardStatus.SENDING,
            ForwardStatus.RETRY, ForwardStatus.PENDING, ForwardStatus.SENT, ForwardStatus.EXPIRED,
        ).forEach { assertEquals(it, false, row.copy(status = it).canRetry) }
    }

    @Test
    fun eighthTemporaryFailureEndsAutomaticRetries() {
        val result = MailSendResult.Retryable("network")
        assertEquals(ForwardStatus.FAILED, ForwardPolicy.outcome(result, message.copy(attempts = 7), initial).status)
    }
}
