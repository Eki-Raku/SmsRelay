package com.raku.smsrelay.sms

data class SmsPresentation(val displaySender: String, val sourceAddress: String)

object SensitiveSms {
    private val credentialContext = Regex(
        """驗證碼|验证码|校驗碼|校验码|動態碼|动态码|確認碼|确认码|安全碼|安全码|登[录錄入]代?[码碼]|一次性密碼|一次性密码|口令|""" +
            """\b(?:otp|passcode|password|verification\s+code|security\s+code|log[- ]?in\s+code|sign[- ]?in\s+code|""" +
            """authentication\s+code|one[- ]time\s+(?:code|password|pin))\b""",
        RegexOption.IGNORE_CASE,
    )
    private const val NUMBER_CODE = """\b\p{Nd}{4,8}\b"""
    private const val ACCOUNT_CODE = """\b(?=[a-z0-9]{4,8}\b)[a-z0-9]*[0-9][a-z0-9]*\b"""
    private val codeShownAsCredential = Regex(
        """\b(?:(?:your|the)\s+code\s+(?:is\s+)?|^\s*(?:code|pin)\s*[:=]\s*)$NUMBER_CODE|""" +
            """\baccount\s+code\b\s*(?:is\b\s*)?[:=：]?\s*(?:$NUMBER_CODE|$ACCOUNT_CODE)|""" +
            """(?:$NUMBER_CODE|$ACCOUNT_CODE)\s+is\s+(?:your|the)\b[^.\r\n]{0,40}\baccount\s+code\b|""" +
            """\buse\s+$NUMBER_CODE\s+to\s+(?:log|sign)[- ]?in\b""",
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
