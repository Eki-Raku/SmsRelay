package com.raku.smsrelay.sms

/** Best-effort opt-out. Do not treat arbitrary order numbers or dates as credentials. */
internal object SensitiveSms {
    private val context = Regex(
        """验证码|驗證碼|校验码|校驗碼|动态码|動態碼|确认码|確認碼|安全码|安全碼|一次性密[码碼]|口令|""" +
            """登录码|登入代碼|登錄碼|登入碼|\b(?:otp|passcode|password|""" +
            """(?:verification|security|login|sign[- ]in|authentication)\s+code|""" +
            """one[- ]time(?:\s+(?:code|password|pin))?)\b""",
        RegexOption.IGNORE_CASE,
    )
    private val code = Regex(
        """\b(?:(?:your|the|account)\s+code\s+(?:is[: ]*)?|^\s*(?:code|pin)\s*[:=]\s*)[a-z0-9]*\d[a-z0-9]*\b|""" +
            """\b\d{4,8}\s+(?:is your .{0,40}code|to sign in)\b""",
        RegexOption.IGNORE_CASE,
    )

    fun matches(body: String) = context.containsMatchIn(body) || code.containsMatchIn(body)
}
