package com.raku.smsrelay.mail

import com.raku.smsrelay.data.SmtpRuntimeConfig
import com.raku.smsrelay.data.SmtpSettings

object SmtpSettingsPolicy {
    fun authorizationCodeUpdate(value: String): String? = value.trim().ifBlank { null }

    fun hasUnsavedTestSettings(
        saved: SmtpSettings,
        enabled: Boolean,
        senderEmail: String,
        recipientEmail: String,
        authorizationCode: String,
    ): Boolean = saved.enabled != enabled ||
        (SmtpConfig.normalizeQqEmail(senderEmail) ?: senderEmail.trim()) != saved.senderEmail ||
        (SmtpConfig.normalizeRecipientEmail(recipientEmail) ?: recipientEmail.trim()) != saved.recipientEmail ||
        authorizationCode.isNotBlank()

    fun configurationError(config: SmtpRuntimeConfig): String? = when {
        !config.enabled -> "DISABLED"
        SmtpConfig.normalizeQqEmail(config.senderEmail) == null -> "INVALID_SENDER"
        SmtpConfig.normalizeRecipientEmail(config.recipientEmail) == null -> "INVALID_RECIPIENT"
        config.authorizationCode.isBlank() -> "MISSING_CREDENTIAL"
        else -> null
    }
}
