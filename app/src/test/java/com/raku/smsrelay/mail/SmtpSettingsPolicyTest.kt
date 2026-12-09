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
    fun blankAuthorizationCodeMeansPreserveExistingValue() {
        assertNull(SmtpSettingsPolicy.authorizationCodeUpdate("   "))
        assertEquals("authorization-code", SmtpSettingsPolicy.authorizationCodeUpdate(" authorization-code "))
    }

    @Test
    fun configurationRequiresEnabledValidSenderRecipientAndAuthorizationCode() {
        assertEquals(
            "转发开关已关闭",
            SmtpSettingsPolicy.configurationError(config(enabled = false)),
        )
        assertEquals(
            "QQ 邮箱格式不正确",
            SmtpSettingsPolicy.configurationError(config(senderEmail = "not-qq@example.com")),
        )
        assertEquals(
            "收件邮箱格式不正确",
            SmtpSettingsPolicy.configurationError(config(recipientEmail = "not-an-email")),
        )
        assertEquals(
            "尚未配置 SMTP 授权码",
            SmtpSettingsPolicy.configurationError(config(authorizationCode = "")),
        )
        assertNull(SmtpSettingsPolicy.configurationError(config()))
    }

    @Test
    fun testEmailRequiresSavingPendingChanges() {
        val saved = SmtpSettings(true, "sender@qq.com", "recipient@example.com", true, true, true)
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
        val blank = SmtpSettings(false, "", "", false, true, true)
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
