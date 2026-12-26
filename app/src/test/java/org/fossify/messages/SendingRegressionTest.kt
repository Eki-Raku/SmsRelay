package org.fossify.messages

import android.provider.Telephony.Mms
import android.provider.Telephony.Sms
import androidx.sqlite.db.SupportSQLiteDatabase
import com.google.android.mms.pdu_alt.PduHeaders
import java.lang.reflect.Proxy
import java.sql.DriverManager
import org.fossify.messages.databases.MessagesDatabase
import org.fossify.messages.extensions.consistentThreadRecipients
import org.fossify.messages.extensions.sameThreadRecipients
import org.fossify.messages.helpers.resolveMmsPeers
import org.fossify.messages.messaging.GroupRecipientOutcome
import org.fossify.messages.messaging.SmsGroupRecipient
import org.fossify.messages.messaging.claimScheduledSend
import org.fossify.messages.messaging.dispatchSmsGroupRecipients
import org.fossify.messages.messaging.groupSmsStatus
import org.fossify.messages.messaging.inFlightScheduledTokens
import org.fossify.messages.messaging.outcome
import org.fossify.messages.messaging.retryable
import org.fossify.messages.messaging.usableSmsSubscription
import org.fossify.messages.messaging.withDeliveryPart
import org.fossify.messages.messaging.withSentPart
import org.fossify.messages.models.Message
import org.fossify.messages.models.MmsAddress
import org.fossify.messages.receivers.NotificationReply
import org.fossify.messages.receivers.matchesSnapshot
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test

class SendingRegressionTest {
    @Test
    fun originalAlarmClaimsMovedPositiveAndNegativePlansOnlyOnce() {
        for (id in listOf(42L, -42L)) {
            val legacy = plan(id, thread = 5L, date = 100)
            var stored = legacy.copy(threadId = 60L, date = 101)
            var updates = 0
            val owner = Any()
            fun claim(timestamp: Long?, token: Any = owner) = claimScheduledSend(
                id, timestamp, false, token, lookup = { stored }, markOutbox = { row ->
                    assertEquals(60L, row.threadId)
                    stored = row.copy(type = Sms.MESSAGE_TYPE_OUTBOX)
                    ++updates
                },
            )
            try {
                assertNull(claim(legacy.millis()))
                assertEquals(60L, claim(stored.millis())?.threadId)
                assertNull(claim(stored.millis(), Any()))
                inFlightScheduledTokens.remove(id, owner)
                assertNull(claim(stored.millis(), Any()))
                assertEquals(1, updates)
            } finally {
                inFlightScheduledTokens.remove(id, owner)
            }
        }
    }

    @Test
    fun earlyLegacyAlarmCannotClaimAndMovedLegacyAlarmCanClaimWithoutTimestamp() {
        val token = Any()
        val future = plan(-91, thread = -800, date = (System.currentTimeMillis() / 1000).toInt() + 180)
        assertNull(claimScheduledSend(future.id, null, false, token, { future }, { error("Early alarm claimed") }))
        val due = future.copy(date = 102)
        try {
            assertEquals(due, claimScheduledSend(due.id, null, false, token, { due }, { 1 }))
        } finally {
            inFlightScheduledTokens.remove(due.id, token)
        }
    }

    @Test
    fun incompleteOrConflictingMmsHistoryDoesNotCollapseGroupToSender() {
        val envelope = listOf(
            MmsAddress("15550101", PduHeaders.FROM, 0),
            MmsAddress("15550999", PduHeaders.TO, 0),
            MmsAddress("15550102", PduHeaders.TO, 0),
            MmsAddress("15550103", PduHeaders.CC, 0),
        )
        val peers = setOf("15550101", "15550102", "15550103")
        assertEquals(peers, resolveMmsPeers(Mms.MESSAGE_BOX_INBOX, envelope, "15550999"))
        assertNull(resolveMmsPeers(Mms.MESSAGE_BOX_INBOX, envelope, null))
        assertNull(resolveMmsPeers(Mms.MESSAGE_BOX_INBOX, envelope, "15550998"))
        assertEquals(peers, consistentThreadRecipients(listOf(peers, peers.reversed().toSet()), true, String::equals))
        assertNull(consistentThreadRecipients(listOf(peers, setOf("15550101")), true, String::equals))
        assertNull(consistentThreadRecipients(listOf(setOf("15550101")), true, String::equals))
        assertNull(consistentThreadRecipients(listOf(peers, null), false, String::equals))
        assertFalse(
            sameThreadRecipients(listOf("15550101", "15550101"), listOf("15550101", "15550102"), String::equals),
        )
        val outgoing = listOf(MmsAddress("15550999", PduHeaders.FROM, 0)) + envelope.drop(1)
        assertEquals(setOf("15550102", "15550103"), resolveMmsPeers(Mms.MESSAGE_BOX_SENT, outgoing, null))
    }

    @Test
    fun replySnapshotRejectsLegacySenderOnlyAndChangesToMembersOrSim() {
        val reply = NotificationReply(setOf("15550101", "15550102", "15550103"), subscriptionId = 12)
        assertTrue(reply.matchesSnapshot(listOf("15550103", "15550101", "15550102"), 12, String::equals))
        assertFalse(reply.matchesSnapshot(null, -1, String::equals))
        assertFalse(reply.matchesSnapshot(listOf("15550101"), 12, String::equals))
        assertFalse(reply.matchesSnapshot(listOf("15550101", "15550102", "15550999"), 12, String::equals))
        assertFalse(reply.matchesSnapshot(reply.addresses, 38, String::equals))
    }

    @Test
    fun removedAndUnknownSimDoesNotFallThroughToDefaultOrAnArbitrarySlot() {
        assertEquals(12, usableSmsSubscription(listOf(12, 38), 12, defaultId = 38))
        assertNull(usableSmsSubscription(listOf(12, 38), 84, defaultId = 38, allowSingleReplacement = true))
        assertNull(usableSmsSubscription(listOf(12), 84))
        assertEquals(12, usableSmsSubscription(listOf(12), 84, allowSingleReplacement = true))
        assertNull(usableSmsSubscription(null, 12, defaultId = 12))
        assertNull(usableSmsSubscription(emptyList(), 12))
        assertNull(usableSmsSubscription(listOf(12, 38), null, defaultId = 84))
        assertEquals(38, usableSmsSubscription(listOf(12, 38), null, defaultId = 38))
    }

    @Test
    fun preSubmitFailureDoesNotStopLaterRecipientsAndRecoveryOnlyRetriesDefiniteFailures() {
        val initial = (1..5).associate { id -> "$id" to SmsGroupRecipient(51L, "$id", -90L) }.toMutableMap()
        val submitted = mutableListOf<String>()
        dispatchSmsGroupRecipients(initial.values.toList(), { initial[it.address] = it }) { row, persist ->
            if (row.address == "1") error("Provider rejected child insert")
            val pending = row.copy(token = "first", childId = row.address.toLong() + 100, parts = "??", delivery = "??")
            persist(pending)
            submitted.add(row.address)
            if (row.address == "5") error("Transport response missing after handoff")
        }
        assertEquals(listOf("2", "3", "4", "5"), submitted)
        initial["2"] = initial.getValue("2").withSentPart("first", 0, true).withSentPart("first", 1, true)
        initial["3"] = initial.getValue("3").withSentPart("first", 0, false).withSentPart("first", 1, true)
        initial["4"] = initial.getValue("4").withSentPart("first", 0, false).withSentPart("first", 1, false)

        val recovered = initial.values.map { it.copy() }
        assertEquals(Sms.MESSAGE_TYPE_FAILED, groupSmsStatus(recovered).type)
        assertEquals(
            listOf(GroupRecipientOutcome.FAILED, GroupRecipientOutcome.SENT, GroupRecipientOutcome.PARTIAL,
                GroupRecipientOutcome.FAILED, GroupRecipientOutcome.WAITING),
            recovered.map { it.outcome },
        )
        val retried = mutableListOf<String>()
        dispatchSmsGroupRecipients(recovered, { initial[it.address] = it }) { row, persist ->
            retried.add(row.address)
            persist(row.copy(token = "second", parts = "??"))
        }
        assertEquals(listOf("1", "4"), retried)
        val secondAttempt = initial.getValue("4")
        assertEquals(secondAttempt, secondAttempt.withSentPart("first", 0, false))
        assertFalse(secondAttempt.retryable)
        assertEquals(secondAttempt, secondAttempt.withDeliveryPart("first", 0, Sms.STATUS_COMPLETE))
        dispatchSmsGroupRecipients(initial.values.toList(), { initial[it.address] = it }) { _, _ ->
            fail("Pending or partially submitted recipient must not be sent again")
        }
    }

    @Test
    fun groupSentAndDeliveredRequireAllRecipientPartsAndDuplicateCallbacksAreIgnored() {
        val first = SmsGroupRecipient(51L, "1", null, token = "a", parts = "??", delivery = "??")
        val second = SmsGroupRecipient(51L, "2", null, token = "b", parts = "S", delivery = "S")
        val tail = first.withDeliveryPart("a", 1, Sms.STATUS_COMPLETE).withSentPart("a", 1, true)
        assertEquals(Sms.MESSAGE_TYPE_OUTBOX, groupSmsStatus(listOf(tail, second)).type)
        assertEquals(Sms.STATUS_PENDING, groupSmsStatus(listOf(tail, second)).status)
        assertEquals(tail, tail.withSentPart("a", 1, false))
        val sent = tail.withSentPart("a", 0, true)
        assertEquals(Sms.MESSAGE_TYPE_SENT, groupSmsStatus(listOf(sent, second)).type)
        assertEquals(Sms.STATUS_PENDING, groupSmsStatus(listOf(sent, second)).status)
        assertEquals(
            Sms.STATUS_FAILED,
            groupSmsStatus(listOf(sent.withDeliveryPart("a", 0, Sms.STATUS_FAILED), second)).status,
        )
        assertEquals(sent, sent.withDeliveryPart("a", 0, 1)) // forwarded with delivery unconfirmed
        val delivered = sent.withDeliveryPart("a", 0, Sms.STATUS_COMPLETE)
        assertEquals(Sms.STATUS_COMPLETE, groupSmsStatus(listOf(delivered, second)).status)
    }

    @Test
    fun groupMigrationPreservesLegacyPlansAndReceiptRows() {
        DriverManager.getConnection("jdbc:sqlite::memory:").use { connection ->
            connection.createStatement().use { sql ->
                sql.execute("CREATE TABLE messages(id INTEGER PRIMARY KEY, body TEXT, is_scheduled INTEGER)")
                sql.execute("INSERT INTO messages VALUES (42,'legacy',1),(-42,'newer',1)")
                sql.execute("CREATE TABLE sms_send_receipts(messageId INTEGER PRIMARY KEY, parts TEXT)")
                sql.execute("INSERT INTO sms_send_receipts VALUES (42,'S?')")
                val db = Proxy.newProxyInstance(
                    SupportSQLiteDatabase::class.java.classLoader, arrayOf(SupportSQLiteDatabase::class.java)
                ) { _, method, args ->
                    check(method.name == "execSQL")
                    sql.execute(args.single() as String)
                    null
                } as SupportSQLiteDatabase
                MessagesDatabase.MIGRATION_12_13.migrate(db)
                sql.execute(
                    "INSERT INTO sms_group_recipients VALUES " +
                    "(90,'1',-42,91,'one','S','?',0),(90,'2',-42,NULL,NULL,'','',1)",
                )
                sql.executeQuery("SELECT count(*) FROM messages WHERE is_scheduled = 1").use {
                    assertTrue(it.next())
                    assertEquals(2, it.getInt(1))
                }
                sql.executeQuery("SELECT parts FROM sms_send_receipts WHERE messageId = 42").use {
                    assertTrue(it.next())
                    assertEquals("S?", it.getString(1))
                }
                sql.executeQuery("SELECT count(*) FROM sms_group_recipients WHERE scheduledId = -42").use {
                    assertTrue(it.next())
                    assertEquals(2, it.getInt(1))
                }
            }
        }
    }

    private fun plan(id: Long, thread: Long, date: Int) = Message(
        id, "scheduled", Sms.MESSAGE_TYPE_QUEUED, Sms.STATUS_NONE, arrayListOf(),
        date, true, thread, false, null, "", "", "", 12, true,
    )
}
