package com.raku.smsrelay.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Test

class DedupeKeyTest {
    @Test
    fun sameSecondDifferentSimAndTimelessPduReplayRemainDistinct() {
        fun key(subId: Int, time: Long, pdu: String? = null) = DedupeKey.create("sender", time, "hi", subId, pdu)
        assertNotEquals(key(17, 1000), key(49, 1000))
        assertEquals(key(17, 0, "pdu-a"), key(17, 0, "pdu-a"))
        assertNotEquals(key(17, 0, "pdu-a"), key(17, 0, "pdu-b"))
    }
}
