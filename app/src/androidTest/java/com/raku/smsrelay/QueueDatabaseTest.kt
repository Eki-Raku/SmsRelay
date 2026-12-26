package com.raku.smsrelay

import androidx.room.Room
import androidx.test.platform.app.InstrumentationRegistry
import com.raku.smsrelay.data.AppDatabase
import com.raku.smsrelay.data.ForwardMessageEntity
import com.raku.smsrelay.data.ForwardRetention
import com.raku.smsrelay.data.ForwardStatus
import com.raku.smsrelay.data.SmtpRuntimeConfig
import com.raku.smsrelay.data.SmtpSettings
import com.raku.smsrelay.mail.MailSendResult
import com.raku.smsrelay.mail.SmtpMailClient
import jakarta.mail.Address
import jakarta.mail.Message
import jakarta.mail.Transport
import java.io.File
import java.nio.file.Files
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.fossify.messages.receivers.restrictedMmsDownload
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Before
import org.junit.Test

class QueueDatabaseTest {
    private val context = InstrumentationRegistry.getInstrumentation().targetContext
    private lateinit var db: AppDatabase
    private val settings = SmtpSettings(true, "a@qq.com", "b@example.invalid", true)
    private val now = 1_800_000_000_000L
    private val original = ForwardMessageEntity(
        "0", "key", "Example", "Synthetic", now, 1, "SIM", configVersion = 1, createdAtEpochMs = now,
    )

    @Before
    fun open() {
        db = Room.inMemoryDatabaseBuilder(context, AppDatabase::class.java).build()
    }

    @After
    fun close() = db.close()

    @Test
    fun addressChangeRequiresOneExplicitRetryAndBlocksStaleWorkers() = runBlocking {
        val dao = db.forwardMessageDao()
        dao.insert(original)
        dao.maintain(now, settings)
        assertEquals(original, db.historyDao().getById("0"))
        val moved = settings.withRoute(true, settings.senderEmail, "c@example.invalid", true)
        dao.maintain(now, moved)
        assertEquals(ForwardStatus.PAUSED, db.historyDao().getById("0")?.status)
        assertEquals(0, dao.listQueued().size)
        assertEquals(0, dao.claim("0", 0))
        assertEquals(1, dao.resetForRetry("0", 0, moved.version, 1, now))
        assertEquals(0, dao.resetForRetry("0", 0, moved.version, 1, now))
        assertEquals(0, dao.claim("0", 0))
        assertEquals(1, dao.claim("0", 1))
        assertEquals(moved.version, db.historyDao().getById("0")?.configVersion)
        dao.finishAttempt("0", 1, ForwardStatus.UNKNOWN, "SMTP_UNKNOWN")
        assertEquals(0, dao.resetForRetry("0", 1, moved.version, 1, now))
    }

    @Test
    fun confirmedRetryUsesTheNewMailboxExactlyOnceWithoutNetwork() = runBlocking {
        val dao = db.forwardMessageDao()
        val moved = settings.withRoute(true, settings.senderEmail, "next@example.invalid", true)
        dao.insert(original.copy(status = ForwardStatus.FAILED))
        dao.maintain(now, moved)
        val recipients = mutableListOf<String>()
        val client = SmtpMailClient { session ->
            object : Transport(session, null) {
                override fun protocolConnect(host: String?, port: Int, user: String?, password: String?) = true

                override fun sendMessage(message: Message, addresses: Array<out Address>) {
                    recipients += addresses.single().toString()
                    check(message.content.toString().contains(original.body))
                }
            }
        }
        val config = SmtpRuntimeConfig(true, moved.senderEmail, moved.recipientEmail, "fake", moved.version)
        assertEquals(1, dao.resetForRetry(original.id, 0, moved.version, moved.retainFrom, now))
        repeat(2) {
            if (dao.claim(original.id, 1) == 1) {
                val row = requireNotNull(db.historyDao().getById(original.id))
                assertEquals(MailSendResult.Success, client.send(config, row) { row.configVersion == moved.version })
                dao.finishAttempt(original.id, 1, ForwardStatus.SENT, null, now)
            }
        }
        assertEquals(listOf(moved.recipientEmail), recipients)
        assertEquals("", db.historyDao().getById(original.id)?.body)
    }

    @Test
    fun interruptedSendExpiresOfflineWithoutResubmission() = runBlocking {
        val dao = db.forwardMessageDao()
        dao.insert(original.copy(status = ForwardStatus.SENDING))
        dao.maintain(now + ForwardRetention.PAYLOAD_MS + 1, settings)
        val row = requireNotNull(db.historyDao().getById("0"))
        assertEquals(ForwardStatus.UNKNOWN, row.status)
        assertEquals("", row.sender)
        assertEquals("", row.body)
        assertNull(row.simLabel)
        assertNull(row.subscriptionId)
        assertEquals(0, dao.listQueued().size)
        assertEquals(0, dao.resetForRetry("0", 0, 1, 1, 0))
    }

    @Test
    fun changingRouteThenDisablingClearsPausedPayload() = runBlocking {
        val dao = db.forwardMessageDao()
        dao.insert(original.copy(status = ForwardStatus.FAILED))
        val moved = settings.withRoute(true, settings.senderEmail, "c@example.invalid", true)
        dao.maintain(now, moved)
        val disabled = moved.withRoute(false, moved.senderEmail, moved.recipientEmail, true)
        dao.maintain(now, disabled)
        val row = requireNotNull(db.historyDao().getById("0"))
        assertEquals(ForwardStatus.INVALIDATED, row.status)
        assertEquals("", row.body)
    }

    @Test
    fun historyHasBoundedPagesAndIndependentSummary() = runBlocking {
        val dao = db.forwardMessageDao()
        val history = db.historyDao()
        assertEquals(0, history.summary().first().total)
        dao.insert(original.copy(status = ForwardStatus.SENT))
        for (i in 1..1000) {
            dao.insert(original.copy(
                id = i.toString(), dedupeKey = "test-$i", isTest = true,
                status = ForwardStatus.FAILED, createdAtEpochMs = now + i,
            ))
        }
        // A burst of tests must not prune the only genuine summary before it is queried.
        dao.maintain(now, settings)
        val summary = history.summary().first()
        assertEquals(1001, summary.total)
        assertEquals(ForwardStatus.SENT, summary.status)
        assertEquals(10, history.page(10, 0).first().size)
        assertEquals("1000", history.page(10, 0).first().first().id)
        assertEquals("990", history.page(10, 10).first().first().id)
        assertEquals("0", history.page(10, 1000).first().single().id)
    }

    @Test
    fun actualSymlinkCannotRedirectMmsDownload() {
        val root = Files.createTempDirectory(context.cacheDir.toPath(), "download-test").toFile()
        try {
            val cache = File(root, "cache").apply { mkdir() }
            val outside = File(root, "download.42.dat").apply { writeText("synthetic") }
            val link = Files.createSymbolicLink(File(cache, outside.name).toPath(), outside.toPath())
            assertNull(restrictedMmsDownload(cache, link.toString()))
        } finally {
            root.deleteRecursively()
        }
    }
}
