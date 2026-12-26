package org.fossify.messages

import android.provider.Telephony.Sms
import com.raku.smsrelay.receiver.SmsParser
import java.io.File
import java.io.StringReader
import org.fossify.messages.extensions.SmsInsertResult
import org.fossify.messages.extensions.smsInsertResult
import org.fossify.messages.helpers.visitBackupEntries
import org.fossify.messages.messaging.SmsReceiptOutcome
import org.fossify.messages.messaging.recordSmsPart
import org.fossify.messages.messaging.smsReceiptOutcome
import org.fossify.messages.models.Message
import org.fossify.messages.models.groupedWith
import org.fossify.messages.receivers.restrictedMmsDownload
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test
import org.kxml2.io.KXmlParser

class TelephonyRegressionTest {
    @Test
    fun sameNumericIdHasIndependentSmsMmsAndPlanIdentity() {
        val sms = message("100")
        val mms = sms.copy(isMMS = true)
        val plan = sms.copy(isScheduled = true)
        assertEquals(3, listOf(sms, mms, plan).map { it.identity }.toSet().size)
        assertFalse(Message.areItemsTheSame(sms, mms))
        assertFalse(Message.areItemsTheSame(sms, plan))
    }

    @Test
    fun groupDiffIncludesNeighborStateAndSender() {
        val first = message("100")
        assertTrue(first.groupedWith(first.copy(id = 8)))
        assertFalse(first.groupedWith(message("200")))
        assertFalse(first.groupedWith(first.copy(date = first.date + 61)))
        val rebound = first.copy().apply { groupedWithNext = true }
        assertTrue(Message.areItemsTheSame(first, rebound))
        assertFalse(Message.areContentsTheSame(first, rebound))
    }

    @Test
    fun mmsSecondsConvertToMillisBeforeComparingSmsProviderDates() {
        val mms = message("100").copy(isMMS = true, date = 1_750_000_000)
        assertEquals(1_750_000_000_000L, mms.millis())
        assertTrue(1_749_999_999_999L < mms.millis())
        assertTrue(1_750_000_000_001L > mms.millis())
    }

    @Test
    fun invalidSmsProviderIdsNeverBecomeMessages() {
        listOf(null, "", "0", "-1", "no-id").forEach { assertEquals(SmsInsertResult.Failed, smsInsertResult(it)) }
        assertEquals(SmsInsertResult.Saved(51), smsInsertResult("51"))
    }

    @Test
    fun oldAndNewSubscriptionExtrasUseFirstValidSubscriptionId() {
        assertEquals(38, SmsParser.resolveSubscriptionId(-1, -1, 38))
        assertEquals(103, SmsParser.resolveSubscriptionId(103, 84, 38))
        assertEquals(0, SmsParser.resolveSubscriptionId(-1, 0, 38))
        assertNull(SmsParser.resolveSubscriptionId(-1, -2))
    }

    @Test
    fun multipartDoesNotReportSuccessBeforeAllPartsAndFailureSticks() {
        val receivedTail = recordSmsPart("???", 2, true)!!
        assertEquals(SmsReceiptOutcome.WAITING, smsReceiptOutcome(receivedTail))
        assertEquals(receivedTail, recordSmsPart(receivedTail, 2, true))
        val withFailure = recordSmsPart(receivedTail, 1, false)!!
        val completed = recordSmsPart(withFailure, 0, true)!!
        assertEquals("SFS", completed)
        assertEquals(completed, recordSmsPart(completed, 1, true))
        assertEquals(SmsReceiptOutcome.FAILED, smsReceiptOutcome(completed))
        assertEquals(SmsReceiptOutcome.SENT, smsReceiptOutcome(recordSmsPart("S?S", 1, true)!!))
        assertNull(recordSmsPart(completed, 3, true))
    }

    @Test
    fun xmlSkipsNestedMmsContentAndContinuesToNextSms() {
        val xml = "<smses><sms id='one'/><mms><parts><sms id='nested'/></parts></mms><sms id='two'/></smses>"
        val parser = KXmlParser().apply { setInput(StringReader(xml)) }
        val entries = mutableListOf<String>()
        parser.visitBackupEntries { if (name == "sms") entries += getAttributeValue(null, "id") }
        assertEquals(listOf("one", "two"), entries)
        val truncated = KXmlParser().apply { setInput(StringReader("<smses><mms>")) }
        assertThrows(Exception::class.java) { truncated.visitBackupEntries {} }
    }

    @Test
    fun mmsCallbackOnlyOpensDownloadFilesInsidePrivateCache() {
        val dir = kotlin.io.path.createTempDirectory().toFile()
        try {
            val cache = File(dir, "cache").apply { mkdir() }
            val valid = File(cache, "download.179.dat").apply { writeText("synthetic") }
            val outside = File(dir, valid.name).apply { writeText("synthetic") }
            val unrelated = File(cache, "data.xml").apply { writeText("synthetic") }
            assertEquals(valid.canonicalFile, restrictedMmsDownload(cache, valid.path))
            assertNull(restrictedMmsDownload(cache, outside.path))
            assertNull(restrictedMmsDownload(cache, unrelated.path))
            assertNull(restrictedMmsDownload(cache, File(cache, "../" + outside.name).path))
            assertNull(restrictedMmsDownload(cache, valid.name))
            assertNull(restrictedMmsDownload(cache, File(cache, "download.43.dat").path))
        } finally {
            dir.deleteRecursively()
        }
    }

    @Test
    fun mmsDownloadRejectsSymlinkToExternalFile() {
        val dir = kotlin.io.path.createTempDirectory().toFile()
        try {
            val cache = File(dir, "cache").apply { mkdir() }
            val outside = File(dir, "download.42.dat").apply { writeText("synthetic") }
            val link = File(cache, outside.name).toPath()
            try {
                java.nio.file.Files.createSymbolicLink(link, outside.toPath())
            } catch (failure: java.nio.file.FileSystemException) {
                if (!System.getProperty("os.name").orEmpty().startsWith("Windows")) throw failure
                val reason = failure.reason.orEmpty()
                if (!reason.contains("privilege", ignoreCase = true) && !reason.contains("特权")) throw failure
                org.junit.Assume.assumeNoException("Windows denied symbolic-link creation", failure)
            }
            assertNull(restrictedMmsDownload(cache, link.toString()))
        } finally {
            dir.deleteRecursively()
        }
    }

    @Test
    fun orphanedOutboxRecoverySkipsActiveInFlightMessages() {
        val queued = message("sender").copy(id = 10L, type = Sms.MESSAGE_TYPE_QUEUED, isScheduled = true)
        val activeOutbox = message("sender").copy(id = 11L, type = Sms.MESSAGE_TYPE_OUTBOX, isScheduled = true)
        val orphanedOutbox = message("sender").copy(id = 12L, type = Sms.MESSAGE_TYPE_OUTBOX, isScheduled = true)
        val activeIds = setOf(11L)
        assertEquals(false, org.fossify.messages.messaging.shouldRecoverOrphanedOutbox(queued, activeIds))
        assertEquals(false, org.fossify.messages.messaging.shouldRecoverOrphanedOutbox(activeOutbox, activeIds))
        assertEquals(true, org.fossify.messages.messaging.shouldRecoverOrphanedOutbox(orphanedOutbox, activeIds))
    }

    @Test
    fun claimScheduledSendEnforcesExclusiveTokenAndCleansUpOnOutboxFailure() {
        val plan = message("sender").copy(id = 404L, date = 100, type = Sms.MESSAGE_TYPE_FAILED, isScheduled = true)
        val failingToken = Any()
        assertThrows(IllegalStateException::class.java) {
            org.fossify.messages.messaging.claimScheduledSend(
                messageId = 404L,
                expectedMillis = 100_000L,
                manual = true,
                token = failingToken,
                lookup = { plan },
                markOutbox = { error("db error") },
            )
        }
        assertEquals(false, org.fossify.messages.messaging.inFlightScheduledTokens.containsKey(404L))

        val ownerToken = Any()
        val rivalToken = Any()
        val claimed = org.fossify.messages.messaging.claimScheduledSend(
            messageId = 404L,
            expectedMillis = 100_000L,
            manual = true,
            token = ownerToken,
            lookup = { plan },
            markOutbox = { 1 },
        )
        assertEquals(plan, claimed)
        assertEquals(
            null,
            org.fossify.messages.messaging.claimScheduledSend(
                messageId = 404L,
                expectedMillis = 100_000L,
                manual = true,
                token = rivalToken,
                lookup = { plan },
                markOutbox = { 1 },
            ),
        )
        assertEquals(false, org.fossify.messages.messaging.inFlightScheduledTokens.remove(404L, rivalToken))
        assertEquals(true, org.fossify.messages.messaging.inFlightScheduledTokens.containsKey(404L))
        assertEquals(true, org.fossify.messages.messaging.inFlightScheduledTokens.remove(404L, ownerToken))
    }

    private fun message(sender: String) = Message(
        id = 7, body = "message", type = Sms.MESSAGE_TYPE_INBOX, status = 0,
        participants = arrayListOf(), date = 100, read = true, threadId = 5, isMMS = false,
        attachment = null, senderPhoneNumber = sender, senderName = sender,
        senderPhotoUri = "", subscriptionId = 4,
    )
}
