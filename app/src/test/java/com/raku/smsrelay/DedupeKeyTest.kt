package com.raku.smsrelay

import com.raku.smsrelay.data.DedupeKey
import java.security.MessageDigest
import kotlin.random.Random
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Test

class DedupeKeyTest {
    @Test
    fun generatedKeysMatchTheEncodingAlreadyStoredInTheOutbox() {
        val random = Random(7142)
        val fragments = listOf("0", "a", "中", "é", "🙂", "\r", "\n", "\u001F", "\u0000")
        fun text(maxLength: Int) = buildString {
            repeat(random.nextInt(maxLength + 1)) { append(fragments.random(random)) }
        }

        repeat(512) {
            val sender = text(32)
            val body = text(240)
            val timestamp = random.nextLong()
            val subscriptionId = if (random.nextBoolean()) random.nextInt() else null
            val canonical = listOf(sender, timestamp.toString(), body, subscriptionId?.toString().orEmpty())
                .joinToString("\u001F")
            val legacy = MessageDigest.getInstance("SHA-256")
                .digest(canonical.toByteArray(Charsets.UTF_8))
                .joinToString("") { byte -> "%02x".format(byte) }

            assertEquals(legacy, DedupeKey.create(sender, timestamp, body, subscriptionId))
        }
    }

    @Test
    fun sameMessageProducesSameKey() {
        val first = DedupeKey.create("95561", 1234L, "hello", 1)
        val second = DedupeKey.create("95561", 1234L, "hello", 1)

        assertEquals(first, second)
        assertEquals(64, first.length)
    }

    @Test
    fun changedMessageProducesDifferentKey() {
        val first = DedupeKey.create("95561", 1234L, "hello", 1)
        val second = DedupeKey.create("95561", 1234L, "world", 1)

        assertNotEquals(first, second)
    }
}
