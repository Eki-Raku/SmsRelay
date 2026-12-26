package com.raku.smsrelay.ui

import com.raku.smsrelay.data.SmtpSettings
import com.raku.smsrelay.mail.SmtpConfig
import com.raku.smsrelay.mail.SmtpSettingsPolicy
import org.fossify.messages.R

internal class RelayFormValidation(
    private val palette: RelayPalette,
    private val sender: RelayFieldHolder,
    private val recipient: RelayFieldHolder,
    private val secret: RelayFieldHolder,
) {
    fun valid(saved: SmtpSettings, enabled: Boolean, self: Boolean, reenter: Boolean): Boolean {
        val from = if (self) recipient else sender
        val address = from.editText.text.toString()
        val to = recipient.editText.text.toString()
        return when {
            (enabled || address.isNotBlank()) && SmtpConfig.normalizeQqEmail(address) == null ->
                reject(from, R.string.relay_ux_invalid_sender)
            (enabled || to.isNotBlank()) && SmtpConfig.normalizeRecipientEmail(to) == null ->
                reject(recipient, R.string.relay_ux_invalid_recipient)
            secret.editText.text.isNotBlank() -> true
            enabled && !SmtpSettingsPolicy.canReuseCode(saved, address) ->
                reject(
                    secret,
                    if (saved.hasAuthorizationCode) R.string.relay_changed_sender else R.string.relay_ux_missing_code,
                )
            reenter -> reject(secret, R.string.relay_credential_reenter)
            else -> true
        }
    }

    private fun reject(field: RelayFieldHolder, label: Int): Boolean {
        field.showError(palette, field.editText.context.getString(label))
        return false
    }
}
