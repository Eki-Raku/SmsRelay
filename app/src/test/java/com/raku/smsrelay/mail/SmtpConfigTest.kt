package com.raku.smsrelay.mail

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class SmtpConfigTest {
    @Test
    fun normalizesQqEmail() {
        assertEquals("example@qq.com", SmtpConfig.normalizeQqEmail("  Example@QQ.COM "))
    }

    @Test
    fun rejectsNonQqAndMalformedAddresses() {
        assertNull(SmtpConfig.normalizeQqEmail("example@gmail.com"))
        assertNull(SmtpConfig.normalizeQqEmail("@qq.com"))
        assertNull(SmtpConfig.normalizeQqEmail("a@@qq.com"))
        assertNull(SmtpConfig.normalizeQqEmail("a b@qq.com"))
        assertNull(SmtpConfig.normalizeQqEmail("a@qq.com\r\nBcc: attacker@example.com"))
    }

    @Test
    fun recipientMustBeOneCompleteMailbox() {
        val invalid = listOf(
            "audit@.", "a@.org", "a@host.", "a@host..org", "a@-host.org", "a@x-.org",
            "a@x.123", "a@a_1.com", "a@local", "a..b@example.com", ".b@x.org", "a.@x.org",
            "a@@x.org", "x@a.org,b@b.org", "a@x.org\r\nBcc: c@y.org", "a\u0000@x.org",
            "a".repeat(65) + "@x.org", "a@" + "x".repeat(64) + ".org",
        )
        invalid.forEach { assertNull(it, SmtpConfig.normalizeRecipientEmail(it)) }
        assertEquals("a.b+1@mx-2.example.org", SmtpConfig.normalizeRecipientEmail(" A.B+1@MX-2.example.org "))
    }

    @Test
    fun usesFixedQqStartTlsEndpoint() {
        assertEquals("smtp.qq.com", SmtpConfig.HOST)
        assertEquals(587, SmtpConfig.PORT)
        assertTrue(SmtpConfig.START_TLS_REQUIRED)
    }
}
