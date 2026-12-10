package com.raku.smsrelay.sms

data class SmsPresentation(val displaySender: String, val sourceAddress: String)

object SensitiveSms {
    private val credentialContext = Regex(
        """驗證碼|验证码|校驗碼|校验码|動態碼|动态码|確認碼|确认码|安全碼|安全码|一次性密碼|一次性密码|口令|\b(?:otp|passcode|password|verification\s+code|security\s+code|login\s+code|sign[- ]in\s+code|authentication\s+code|one[- ]time(?:\s+(?:code|password|pin))?)\b""",
        RegexOption.IGNORE_CASE,
    )
    private val codeShownAsCredential = Regex(
        """\b(?:(?:your|the)\s+code\s+(?:is\s+)?|^\s*(?:code|pin)\s*[:=]\s*)\d{4,8}\b""",
        RegexOption.IGNORE_CASE,
    )

    fun isSensitive(body: String): Boolean =
        credentialContext.containsMatchIn(body) || codeShownAsCredential.containsMatchIn(body)
}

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
