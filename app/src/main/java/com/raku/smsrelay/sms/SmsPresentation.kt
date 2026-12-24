package com.raku.smsrelay.sms

data class SmsPresentation(val displaySender: String, val sourceAddress: String)

object SmsPresentationFactory {
    private val chineseSignaturePattern = Regex("【([^】\\r\\n]{1,24})】")
    private val asciiSignaturePattern = Regex("\\[([^\\[\\]\\r\\n]{1,24})\\]")
    private val whitespacePattern = Regex("\\s+")

    fun from(sender: String, body: String): SmsPresentation {
        val normalizedSender = sender.replace(whitespacePattern, " ").trim().ifBlank { "未知来源" }
        val signature = sequenceOf(chineseSignaturePattern, asciiSignaturePattern)
            .mapNotNull { pattern -> pattern.find(body)?.groups?.get(1)?.value?.trim() }
            .firstOrNull { value -> value.isNotBlank() && value.any { !it.isDigit() } }
        return SmsPresentation(signature ?: normalizedSender, normalizedSender)
    }
}
