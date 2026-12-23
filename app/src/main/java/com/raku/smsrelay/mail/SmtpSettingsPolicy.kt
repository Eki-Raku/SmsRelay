package com.raku.smsrelay.mail

import com.raku.smsrelay.data.SmtpRuntimeConfig
import com.raku.smsrelay.data.SmtpSettings

object SmtpSettingsPolicy {
    fun useSelfDelivery(saved: SmtpSettings): Boolean =
        (saved.senderEmail.isBlank() && saved.recipientEmail.isBlank()) ||
            SmtpConfig.normalizeQqEmail(saved.senderEmail)?.let {
                it == SmtpConfig.normalizeQqEmail(saved.recipientEmail)
            } == true

    fun senderForDelivery(selfDelivery: Boolean, sender: String, recipient: String): String =
        if (selfDelivery) recipient else sender

    fun canReuseCode(saved: SmtpSettings, sender: String): Boolean =
        saved.hasAuthorizationCode && SmtpConfig.normalizeQqEmail(sender)?.let {
            it == SmtpConfig.normalizeQqEmail(saved.senderEmail)
        } == true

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
