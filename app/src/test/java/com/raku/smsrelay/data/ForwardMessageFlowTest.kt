package com.raku.smsrelay.data

import com.raku.smsrelay.mail.MailSendResult
import com.raku.smsrelay.mail.SmtpMailClient
import com.raku.smsrelay.receiver.ForwardIngress
import com.raku.smsrelay.receiver.IngressDecision
import com.raku.smsrelay.receiver.ParsedSms
import jakarta.mail.Address
import jakarta.mail.Message
import jakarta.mail.Transport
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ForwardMessageFlowTest {
    private val messages = listOf(
        "【示例】验证码：123456，五分钟内有效。\n请勿泄露。",
        "【示例】动态口令：仅用于演示",
        listOf("您的驗證", "碼為 １２３４５６").joinToString(""),
        "【示例银行】本次登录码 624803，五分钟内有效。",
        "【示例銀行】登入代碼：５４３２１０。",
        "Your Example account code is 803417. It expires in 10 minutes.",
        "Your Example account code is: F8R3C7.",
        "218467 is your Example account code.",
        "Use 625019 to sign in to your Example account.",
        "【示例物流】取件编号 427183，请到前台领取。",
        "Your order number is 218467. Your postal code is 90210.",
        "A new device signed in to your account at 12:34.",
        "Your account code was updated on 2026-12-11.",
    )

    private val settings = SmtpSettings(true, "example@qq.com", "example@qq.com", true, version = 4)

    @Test
    fun everyNewMessageIsQueuedOnceWithoutChangingItsContents() = runBlocking {
        val dao = MemoryForwardDao()
        val enqueued = mutableListOf<String>()
        val ingress = ForwardIngress({ settings }, dao) { enqueued += it }

        messages.forEach { body ->
            val sms = ParsedSms("Example", body, 1000, 1, simLabel = "SIM 1")
            assertEquals(IngressDecision.SCHEDULE, ingress.accept(sms))
            val stored = dao.rows.getValue(enqueued.last())
            assertEquals(ForwardStatus.PENDING, stored.status)
            assertEquals(settings.version, stored.configVersion)
            assertEquals(sms.sender, stored.sender)
            assertEquals(body, stored.body)
            assertEquals(sms.subscriptionId, stored.subscriptionId)
            assertEquals(sms.simLabel, stored.simLabel)
            assertNull(stored.lastError)
            assertEquals(IngressDecision.DUPLICATE, ingress.accept(sms))
        }
        assertEquals(messages.size, enqueued.size)
        assertEquals(messages.size, dao.rows.size)
    }

    @Test
    fun queuedTextReachesTheMailBodyAndStaysOutOfTheSubject() = runBlocking {
        val dao = MemoryForwardDao()
        val submitted = mutableListOf<Message>()
        val client = SmtpMailClient { session ->
            object : Transport(session, null) {
                override fun protocolConnect(host: String?, port: Int, user: String?, password: String?) = true

                override fun sendMessage(message: Message, addresses: Array<out Address>) {
                    assertEquals(settings.recipientEmail, addresses.single().toString())
                    submitted += message
                }
            }
        }
        val config = SmtpRuntimeConfig(true, settings.senderEmail, settings.recipientEmail, "fake", settings.version)
        val ingress = ForwardIngress({ settings }, dao) { id ->
            val row = dao.rows.getValue(id)
            assertEquals(MailSendResult.Success, client.send(config, row) { row.configVersion == config.version })
        }
        messages.forEach { body ->
            assertEquals(IngressDecision.SCHEDULE, ingress.accept(ParsedSms("Example", body, 1000, 1)))
            assertTrue(submitted.last().content.toString().contains(body))
            assertTrue(submitted.last().subject.startsWith("[短信信使] 新短信"))
            assertTrue(!submitted.last().subject.contains(body))
        }
        assertEquals(messages.size, submitted.size)
    }

    @Test
    fun disabledForwardingDoesNotPersistOrScheduleSms() = runBlocking {
        val dao = MemoryForwardDao()
        val ingress = ForwardIngress({ settings.copy(enabled = false) }, dao) { error("Unexpected enqueue") }
        assertEquals(IngressDecision.DISABLED, ingress.accept(ParsedSms("Example", messages.first(), 1000, 1)))
        assertTrue(dao.rows.isEmpty())
    }

    @Test
    fun legacyHistoryIsNeverRequeuedOnDuplicateBroadcast() = runBlocking {
        val dao = MemoryForwardDao()
        val sms = ParsedSms("Example", messages.first(), 1000, 1)
        val key = DedupeKey.create(sms.sender, sms.pduTimestamp, sms.body, sms.subscriptionId)
        val history = ForwardMessageEntity("old", key, "", "", 1000, null, null, status = "FILTERED")
        dao.insert(history)
        val ingress = ForwardIngress({ settings }, dao) { error("Unexpected enqueue") }
        assertEquals(IngressDecision.DUPLICATE, ingress.accept(sms))
        assertEquals(listOf(history), dao.rows.values.toList())
    }

    @Test
    fun optOutDoesNotCopyRecognizedCodesOrSuppressOtherSms() = runBlocking {
        val dao = MemoryForwardDao()
        val enqueued = mutableListOf<String>()
        val ingress = ForwardIngress({ settings.copy(forwardCodes = false) }, dao) { enqueued += it }
        messages.take(9).forEach { body ->
            val sms = ParsedSms("Example", body, 1000, 1, simLabel = "SIM 1")
            assertEquals(body, IngressDecision.FILTERED, ingress.accept(sms))
            assertEquals(IngressDecision.DUPLICATE, ingress.accept(sms))
        }
        assertTrue(enqueued.isEmpty())
        assertTrue(dao.rows.values.all {
            it.body.isEmpty() && it.sender.isEmpty() && it.simLabel == null && it.subscriptionId == null
        })
        messages.drop(9).forEach {
            assertEquals(it, IngressDecision.SCHEDULE, ingress.accept(ParsedSms("Example", it, 1000, 1)))
        }
    }

    private class MemoryForwardDao : ForwardMessageDao {
        val rows = linkedMapOf<String, ForwardMessageEntity>()

        override suspend fun insert(message: ForwardMessageEntity): Long {
            if (rows.values.any { it.dedupeKey == message.dedupeKey }) return -1
            rows[message.id] = message
            return 1
        }

        override suspend fun claim(id: String, generation: Int): Int = error("Unused")
        override suspend fun finishAttempt(
            id: String, generation: Int, status: String, reason: String?, sentAt: Long?,
        ): Unit = error("Unused")

        override suspend fun clearLocalInsertFailure(key: String) = Unit
        override suspend fun reconcileRoutes(version: Long, retainFrom: Long) = error("Unexpected version change")
        override suspend fun listQueued(): List<QueuedForward> = error("Unused")
        override suspend fun expire(cutoff: Long) = error("Unused")
        override suspend fun prune(cutoff: Long) = error("Unused")
        override suspend fun resetForRetry(
            id: String, generation: Int, version: Long, retainFrom: Long, cutoff: Long,
        ): Int = error("Unused")
    }
}
