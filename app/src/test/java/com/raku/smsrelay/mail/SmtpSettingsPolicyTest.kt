package com.raku.smsrelay.mail

import com.raku.smsrelay.data.SmtpRuntimeConfig
import com.raku.smsrelay.data.SmtpSettings
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class SmtpSettingsPolicyTest {
    @Test
    fun selfDeliveryUsesTheReceivingMailboxAndDoesNotMigrateExistingAccountsSilently() {
        val old = SmtpSettings(true, "old@qq.com", "new@qq.com", true)
        assertFalse(SmtpSettingsPolicy.useSelfDelivery(old))
        assertTrue(SmtpSettingsPolicy.useSelfDelivery(SmtpSettings(false, "", "", false)))
        val sender = SmtpSettingsPolicy.senderForDelivery(true, old.senderEmail, old.recipientEmail)
        assertEquals("new@qq.com", sender)
        assertTrue(SmtpSettingsPolicy.hasUnsavedTestSettings(old, true, sender, old.recipientEmail, ""))
        assertTrue(SmtpSettingsPolicy.useSelfDelivery(old.copy(senderEmail = sender)))
        assertEquals("old@qq.com", SmtpSettingsPolicy.senderForDelivery(false, old.senderEmail, old.recipientEmail))
        assertNull(SmtpSettingsPolicy.configurationError(config(senderEmail = sender, recipientEmail = sender)))
    }

    @Test
    fun storedAuthorizationCodeBelongsOnlyToItsQqSender() {
        val saved = SmtpSettings(true, "old@qq.com", "new@qq.com", true)
        assertTrue(SmtpSettingsPolicy.canReuseCode(saved, " OLD@QQ.COM "))
        assertFalse(SmtpSettingsPolicy.canReuseCode(saved, "new@qq.com"))
        assertFalse(SmtpSettingsPolicy.canReuseCode(saved, ""))
        assertFalse(SmtpSettingsPolicy.canReuseCode(saved.copy(hasAuthorizationCode = false), saved.senderEmail))
    }

    @Test
    fun blankAuthorizationCodeMeansPreserveExistingValue() {
        assertNull(SmtpSettingsPolicy.authorizationCodeUpdate("   "))
        assertEquals("authorization-code", SmtpSettingsPolicy.authorizationCodeUpdate(" authorization-code "))
    }

    @Test
    fun configurationRequiresEnabledValidSenderRecipientAndAuthorizationCode() {
        assertEquals(
            "DISABLED",
            SmtpSettingsPolicy.configurationError(config(enabled = false)),
        )
        assertEquals(
            "INVALID_SENDER",
            SmtpSettingsPolicy.configurationError(config(senderEmail = "not-qq@example.com")),
        )
        assertEquals(
            "INVALID_RECIPIENT",
            SmtpSettingsPolicy.configurationError(config(recipientEmail = "not-an-email")),
        )
        assertEquals(
            "MISSING_CREDENTIAL",
            SmtpSettingsPolicy.configurationError(config(authorizationCode = "")),
        )
        assertNull(SmtpSettingsPolicy.configurationError(config()))
    }

    @Test
    fun testEmailRequiresSavingPendingChanges() {
        val saved = SmtpSettings(true, "sender@qq.com", "recipient@example.com", true)
        fun unsaved(
            enabled: Boolean = saved.enabled,
            sender: String = saved.senderEmail,
            recipient: String = saved.recipientEmail,
            code: String = "",
        ) = SmtpSettingsPolicy.hasUnsavedTestSettings(saved, enabled, sender, recipient, code)

        assertFalse(unsaved())
        assertFalse(unsaved(sender = " Sender@QQ.com ", recipient = " Recipient@example.com ", code = " "))
        assertTrue(unsaved(recipient = "new@example.com"))
        assertTrue(unsaved(sender = "other@qq.com"))
        assertTrue(unsaved(code = "new-authorization-code"))
        assertTrue(unsaved(enabled = false))
        assertTrue(unsaved(recipient = "invalid"))
    }

    @Test
    fun invalidNonemptyInputOnBlankFormStillCountsAsAnUnsavedEdit() {
        val blank = SmtpSettings(false, "", "", false)
        fun edited(sender: String = "", recipient: String = "") =
            SmtpSettingsPolicy.hasUnsavedTestSettings(blank, false, sender, recipient, "")
        assertTrue(edited(sender = "not-valid"))
        assertTrue(edited(recipient = "not-valid"))
        assertFalse(edited(sender = " ", recipient = " "))
    }

    private fun config(
        enabled: Boolean = true,
        senderEmail: String = "sender@qq.com",
        recipientEmail: String = "recipient@example.com",
        authorizationCode: String = "authorization-code",
    ) = SmtpRuntimeConfig(
        enabled = enabled,
        senderEmail = senderEmail,
        recipientEmail = recipientEmail,
        authorizationCode = authorizationCode,
    )
}
