package com.raku.smsrelay.data

import com.raku.smsrelay.receiver.ForwardIngressPolicy
import com.raku.smsrelay.receiver.IngressDecision
import com.raku.smsrelay.sms.SensitiveSms
import org.junit.Assert.*
import org.junit.Test

class ForwardPrivacyTest {
    @Test
    fun onlyBootRecoveryRequiresBothBackgroundSwitches() {
        for (background in listOf(false, true)) {
            for (boot in listOf(false, true)) {
                val settings = SmtpSettings(false, "", "", false, boot, background)
                assertEquals(background, settings.shouldStartResident(fromBoot = false))
                assertEquals(background && boot, settings.shouldStartResident(fromBoot = true))
            }
        }
    }

    @Test
    fun detectsCredentialsAcrossLanguagesAndJoinedParts() {
        listOf("您的驗證碼為 623048", "动态码：123456", "Your login code is 438601",
            "Your one-time password: 999111", listOf("驗證", "碼為 623048").joinToString("")
        ).forEach { assertTrue(it, SensitiveSms.isSensitive(it)) }
        listOf("Your postal code is 90210", "Postal code: 90210", "Product code: 1234", "Address verification appointment", "The package is delayed")
            .forEach { assertFalse(it, SensitiveSms.isSensitive(it)) }
        assertEquals(IngressDecision.FILTERED, ForwardIngressPolicy.decide(true, true, filtered = true))
    }

    @Test
    fun sameSecondDifferentSimAndTimelessPduReplayRemainDistinct() {
        fun key(subId: Int, time: Long, pdu: String? = null) = DedupeKey.create("sender", time, "hi", subId, pdu)
        assertNotEquals(key(17, 1000), key(49, 1000))
        assertEquals(key(17, 0, "pdu-a"), key(17, 0, "pdu-a"))
        assertNotEquals(key(17, 0, "pdu-a"), key(17, 0, "pdu-b"))
    }
}
