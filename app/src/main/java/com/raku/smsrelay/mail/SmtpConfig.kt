package com.raku.smsrelay.mail

import java.util.Locale

object SmtpConfig {
    const val HOST = "smtp.qq.com"
    const val PORT = 587
    const val START_TLS_REQUIRED = true
    const val CONNECTION_TIMEOUT_MS = 10_000
    const val READ_TIMEOUT_MS = 15_000
    const val WRITE_TIMEOUT_MS = 15_000
    const val MESSAGE_ID_DOMAIN = "smsrelay.local"

    fun normalizeQqEmail(value: String): String? {
        val normalized = normalizeRecipientEmail(value) ?: return null
        return normalized.takeIf { it.endsWith("@qq.com") }
    }

    private const val MAX_ADDRESS_LENGTH = 254
    private const val MAX_LOCAL_LENGTH = 64
    private val localPart = Regex("""[a-z0-9!#$%&'*+/=?^_{}|~\x60-]+(?:\.[a-z0-9!#$%&'*+/=?^_{}|~\x60-]+)*""")
    private val domainLabel = Regex("[a-z0-9](?:[a-z0-9-]{0,61}[a-z0-9])?")

    // One unquoted SMTP mailbox. Neither display names nor address lists are supported.
    fun normalizeRecipientEmail(value: String): String? {
        val address = value.trim().lowercase(Locale.ROOT)
        val local = address.substringBefore('@')
        val labels = address.substringAfter('@', "").split('.')
        return address.takeIf {
            address.length <= MAX_ADDRESS_LENGTH && local.length <= MAX_LOCAL_LENGTH &&
                localPart.matches(local) && labels.size > 1 && labels.all(domainLabel::matches) &&
                labels.last().any(Char::isLetter)
        }
    }
}
