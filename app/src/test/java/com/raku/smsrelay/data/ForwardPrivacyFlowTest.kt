package com.raku.smsrelay.data

import androidx.work.ListenableWorker.Result
import com.raku.smsrelay.mail.MailSendResult
import com.raku.smsrelay.mail.SmtpMailClient
import com.raku.smsrelay.receiver.ForwardIngress
import com.raku.smsrelay.receiver.IngressDecision
import com.raku.smsrelay.receiver.ParsedSms
import com.raku.smsrelay.worker.forwardWithPrivacyCheck
import jakarta.mail.Address
import jakarta.mail.Message
import jakarta.mail.Transport
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ForwardPrivacyFlowTest {
    private val credentials = listOf(
        "【示例银行】本次登录码 624803，五分钟内有效。",
        "【示例銀行】登入代碼：５４３２１０。",
        "Your Example account code is 803417. It expires in 10 minutes.",
        "Your Example account code is: F8R3C7.",
        "218467 is your Example account code.",
        "Use 625019 to sign in to your Example account.",
    )
    private val ordinaryMessages = listOf(
        "【示例物流】取件编号 427183，请到前台领取。",
        "Your order number is 218467. Your postal code is 90210.",
        "A new device signed in to your account at 12:34.",
        "Your account code was updated on 2026-12-11.",
    )

    @Test
    fun ingressRedactsCredentialsAndOnlySchedulesOrdinaryMessages() = runBlocking {
        val dao = MemoryForwardDao()
        val enqueued = mutableListOf<String>()
        val settings = SmtpSettings(true, "example@qq.com", "archive@example.test", true)
        val ingress = ForwardIngress({ settings }, dao) { enqueued += it }

        credentials.forEach { body ->
            val sms = ParsedSms("Example", body, 1000, 1, simLabel = "SIM 1")
            assertEquals(body, IngressDecision.FILTERED, ingress.accept(sms))
            val stored = dao.rows.values.last()
            assertEquals(ForwardStatus.FILTERED, stored.status)
            assertEquals("SENSITIVE", stored.lastError)
            assertEquals("", stored.body)
            assertEquals("", stored.sender)
            assertNull(stored.subscriptionId)
            assertNull(stored.simLabel)
            assertEquals(IngressDecision.DUPLICATE, ingress.accept(sms))
        }
        assertTrue(enqueued.isEmpty())

        ordinaryMessages.forEach { body ->
            assertEquals(body, IngressDecision.SCHEDULE, ingress.accept(ParsedSms("Example", body, 1000, 1)))
            assertEquals(body, dao.rows.getValue(enqueued.last()).body)
            assertEquals(ForwardStatus.PENDING, dao.rows.getValue(enqueued.last()).status)
        }
        assertEquals(ordinaryMessages.size, enqueued.size)
    }

    @Test
    fun workerFiltersPreviouslyQueuedCredentialsBeforeOpeningMailTransport() = runBlocking {
        val dao = MemoryForwardDao()
        val submitted = mutableListOf<String>()
        var transportsOpened = 0
        val client = SmtpMailClient { session ->
            transportsOpened++
            object : Transport(session, null) {
                override fun protocolConnect(host: String?, port: Int, user: String?, password: String?) = true

                override fun sendMessage(message: Message, addresses: Array<out Address>) {
                    submitted.add(message.content.toString())
                }
            }
        }
        val config = SmtpRuntimeConfig(true, "example@qq.com", "archive@example.test", "fake-credential")

        suspend fun deliverQueued(body: String, isTest: Boolean = false): ForwardMessageEntity {
            val id = "queued-${dao.rows.size}"
            val row = ForwardMessageEntity(id, id, "Example", body, 1000, 1, "SIM 1", isTest = isTest)
            dao.insert(row)
            assertEquals(Result.success(), forwardWithPrivacyCheck(dao, row) {
                assertEquals(MailSendResult.Success, client.send(config, row) { true })
                Result.success()
            })
            return dao.rows.getValue(id)
        }

        credentials.forEach { body ->
            val filtered = deliverQueued(body)
            assertEquals(body, ForwardStatus.FILTERED, filtered.status)
            assertEquals("SENSITIVE", filtered.lastError)
            assertEquals("", filtered.body)
        }
        assertEquals(0, transportsOpened)
        assertTrue(submitted.isEmpty())

        ordinaryMessages.forEach { body ->
            deliverQueued(body)
            assertTrue(submitted.last().contains(body))
        }
        deliverQueued("Test message: verification code sample", isTest = true)
        assertEquals(ordinaryMessages.size + 1, submitted.size)
    }

    private class MemoryForwardDao : ForwardMessageDao {
        val rows = linkedMapOf<String, ForwardMessageEntity>()

        override suspend fun insert(message: ForwardMessageEntity): Long {
            if (rows.values.any { it.dedupeKey == message.dedupeKey }) return -1
            rows[message.id] = message
            return 1
        }

        override suspend fun getById(id: String) = rows[id]

        override suspend fun claim(id: String, generation: Int): Int {
            val row = rows.getValue(id)
            check(row.generation == generation && row.status == ForwardStatus.PENDING)
            rows[id] = row.copy(status = ForwardStatus.SENDING)
            return 1
        }

        override suspend fun finishAttempt(id: String, generation: Int, status: String, reason: String?, sentAt: Long?) {
            val row = rows.getValue(id)
            check(row.generation == generation && row.status == ForwardStatus.SENDING)
            rows[id] = row.copy(status = status, lastError = reason, body = "")
        }

        override suspend fun clearLocalInsertFailure(key: String) = Unit
        override suspend fun invalidateOlder(version: Long) = error("Unexpected version change")
        override fun observeRecent(limit: Int): Flow<List<ForwardMessageEntity>> = error("Unused")
        override fun observeById(id: String): Flow<ForwardMessageEntity?> = error("Unused")
        override suspend fun listQueued(): List<QueuedForward> = error("Unused")
        override suspend fun expire(cutoff: Long) = error("Unused")
        override suspend fun prune(cutoff: Long) = error("Unused")
        override suspend fun resetForRetry(id: String, version: Long, cutoff: Long): Int = error("Unused")
    }
}
