package org.fossify.messages.helpers

import android.provider.Telephony.Mms
import com.google.android.mms.pdu_alt.PduHeaders
import kotlinx.serialization.ExperimentalSerializationApi
import kotlinx.serialization.json.DecodeSequenceMode
import kotlinx.serialization.json.decodeToSequence
import org.fossify.messages.models.MessagesBackup
import org.fossify.messages.models.MmsAddress
import org.fossify.messages.models.MmsBackup
import org.fossify.messages.models.MmsPart
import org.fossify.messages.models.SmsBackup
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test
import org.kxml2.io.KXmlParser
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream
import java.sql.DriverManager
import kotlin.math.min

class MessagesBackupTest {
    @Test
    fun cacheComparisonUsesSourceAndOnlyCountsVisibleProviderMissingRows() {
        DriverManager.getConnection("jdbc:sqlite::memory:").use { db ->
            db.createStatement().use { sql ->
                sql.execute(
                    "CREATE TABLE messages (id INTEGER, is_mms INTEGER, is_scheduled INTEGER, thread_id INTEGER)",
                )
                sql.execute("CREATE TABLE recycle_bin_messages (id INTEGER, source INTEGER)")
                sql.execute("INSERT INTO messages VALUES (1,0,0,1),(2,0,0,2),(5,0,0,3),(2,1,0,4),(7,0,1,3),(8,0,0,0)")
                sql.execute("INSERT INTO recycle_bin_messages VALUES (2,1)")
                sql.execute("CREATE TABLE sms (_id INTEGER, thread_id INTEGER)")
                sql.execute("INSERT INTO sms VALUES (2,2),(1,1),(4,4)")
                sql.execute("CREATE TABLE threads (_id INTEGER)")
                sql.execute("INSERT INTO threads VALUES (1)")
                checkVisibleRows(db, sql)
            }
        }
    }

    @Test
    fun destinationWriteStreamsEachAttachmentAndRestoresTheSameBytes() {
        val first = ByteArray(50_003) { (it * 37).toByte() }
        val second = ByteArray(40_001) { (it * 19).toByte() }
        val output = ByteArrayOutputStream()
        var bytesRead = 0
        var largestWrite = 0
        val destination = object : OutputStream() {
            override fun write(value: Int) = output.write(value)
            override fun write(bytes: ByteArray, offset: Int, length: Int) {
                largestWrite = maxOf(largestWrite, length)
                output.write(bytes, offset, length)
            }
        }
        val result = writeBackupDocument({ destination }, { stream ->
            val json = MessagesBackupJson(stream)
            json.writeSms(sms(body = "line 1\n\"line 2\""))
            listOf(first, second).forEachIndexed { index, bytes ->
                json.writeMms(mms(peers = setOf("+15550000001", "+15550000003"))) { part ->
                    part(MmsPart(contentType = "text/vcard", sequenceOrder = 0)) {
                        object : InputStream() {
                            private var offset = 0

                            override fun read(): Int = error("Expected buffered attachment reads")

                            override fun read(target: ByteArray, start: Int, length: Int): Int {
                                if (offset == bytes.size) return -1
                                assertTrue(output.size() > bytesRead)
                                val count = min(bytes.size - offset, length)
                                bytes.copyInto(target, start, offset, offset + count)
                                offset += count
                                bytesRead += count
                                return count
                            }
                        }
                    }
                    part(MmsPart(contentType = "text/plain", sequenceOrder = 1, text = "inline $index"), null)
                }
            }
            json.finish()
            BackupExportResult(json.count, 0)
        }, { error("Complete backup should not be discarded") })

        val entries = decode(output)
        assertEquals(3L, result.exported)
        assertEquals("line 1\n\"line 2\"", (entries.first() as SmsBackup).body)
        assertTrue(largestWrite < 16_384)
        entries.drop(1).zip(listOf(first, second)).forEachIndexed { index, (entry, expected) ->
            val restored = entry as MmsBackup
            assertEquals(setOf("+15550000001", "+15550000003"), restored.peers)
            assertArrayEquals(expected, restored.parts.first().openBackupData().use { it.readBytes() })
            assertEquals("inline $index", restored.parts.last().inlineBackupText())
        }
    }

    @Test
    fun attachmentReadAndDestinationCloseFailuresDiscardIncompleteBackups() {
        val output = ByteArrayOutputStream()
        val failure = IOException("attachment interrupted")
        var discarded = 0
        var closed = false
        val readError = assertThrows(IOException::class.java) {
            writeBackupDocument({ output }, { stream ->
                MessagesBackupJson(stream).writeMms(mms()) { part ->
                    part(MmsPart(contentType = "image/jpeg", sequenceOrder = 0)) {
                        object : InputStream() {
                            private var first = true
                            override fun read(): Int = error("Expected buffered attachment reads")
                            override fun read(bytes: ByteArray, offset: Int, length: Int): Int {
                                if (!first) throw failure
                                first = false
                                bytes[offset] = 7
                                return 1
                            }
                            override fun close() { closed = true }
                        }
                    }
                }
                BackupExportResult(1, 0)
            }, { discarded++; output.reset() })
        }
        assertEquals(failure, readError)
        assertTrue(closed)
        assertEquals(0, output.size())
        assertEquals(1, discarded)

        assertThrows(IOException::class.java) {
            writeBackupDocument({ object : ByteArrayOutputStream() {
                override fun close() = throw IOException("disk full")
            } }, { BackupExportResult(1, 0) }, { discarded++ })
        }
        assertEquals(2, discarded)
        assertEquals(2L, writeBackupDocument({ output }, { BackupExportResult(0, 2) }, { discarded++ }).omittedCached)
        assertEquals(3, discarded)

        val cleanup = IOException("provider refused to remove the document")
        val bothFailed = assertThrows(BackupDocumentCleanupException::class.java) {
            writeBackupDocument({ output }, { throw failure }, { throw cleanup })
        }
        assertEquals(cleanup, bothFailed.cause)
        assertEquals(listOf(failure), bothFailed.suppressed.toList())
    }

    @Test
    fun sameTimeAndAddressPreserveBodySimAndMultiplicityEvenIfProviderDropsSim() {
        val entries = listOf(sms(subscription = 4), sms(subscription = 9), sms("SAME BODY", 4), sms(null, -1))
        for (stripsSim in listOf(false, true)) {
            DriverManager.getConnection("jdbc:sqlite::memory:").use { db ->
                db.createStatement().use {
                    it.execute(
                        "CREATE TABLE sms (_id INTEGER PRIMARY KEY, date INTEGER, address TEXT, type INTEGER, " +
                        "body TEXT COLLATE NOCASE, sub_id INTEGER)",
                    )
                }
                assertEquals(4, restore(db, entries, stripsSim))
                assertEquals(0, restore(db, entries, stripsSim))
            }
        }
    }

    @Test
    fun nullPartMetadataAndSameMimeKeepDistinctOrIdenticalOccurrences() {
        val first = MmsPart(contentType = "image/jpeg", sequenceOrder = 0, data = "AQI=\n")
        val second = first.copy(data = "Bwg=")
        val keys = listOf(first, second, first).map { it.backupPartKey() }
        assertEquals(listOf(1, 2), missingBackupParts(keys, listOf(keys[0])))
        assertEquals(emptyList<Int>(), missingBackupParts(keys, keys.reversed()))
        assertNull(missingBackupParts(keys, listOf(second.copy(sequenceOrder = 3).backupPartKey())))
        assertThrows(Exception::class.java) { first.copy(data = "AQI=invalid").backupPartKey() }
        assertThrows(Exception::class.java) { first.copy(data = "").backupPartKey() }
    }

    @Test
    fun peersFromRolesOrFromOriginalFullIndexSeparateGroupsAndDirectChats() {
        val sender = MmsAddress("+15550000001/TYPE=PLMN", PduHeaders.FROM, 106)
        val own = MmsAddress("+15550000002", PduHeaders.TO, 106)
        val peer = MmsAddress("+15550000003", PduHeaders.CC, 106)
        val other = MmsAddress("+15550000004", PduHeaders.BCC, 106)
        val senderNumber = "+15550000001"
        val group = listOf(sender, own, peer)
        val expected = setOf(senderNumber, peer.address)
        assertNull(resolveMmsPeers(Mms.MESSAGE_BOX_INBOX, group, null))
        assertNull(resolveMmsPeers(Mms.MESSAGE_BOX_INBOX, group, "+15550000099"))
        assertEquals(expected, resolveMmsPeers(Mms.MESSAGE_BOX_INBOX, group, own.address))
        assertEquals(setOf(senderNumber), resolveMmsPeers(Mms.MESSAGE_BOX_INBOX, listOf(sender, own), own.address))
        assertEquals(
            setOf(senderNumber, other.address),
            resolveMmsPeers(Mms.MESSAGE_BOX_INBOX, listOf(sender, own, other), own.address),
        )
        assertEquals(
            expected,
            indexedMmsPeers(Mms.MESSAGE_BOX_INBOX, group, expected.toList(), String::equals),
        )
        assertNull(indexedMmsPeers(Mms.MESSAGE_BOX_INBOX, group, listOf(senderNumber), String::equals))
        val outgoing = listOf(sender.copy(address = "insert-address-token"), own, peer, other)
        assertEquals(setOf(peer.address, other.address), resolveMmsPeers(Mms.MESSAGE_BOX_SENT, outgoing, own.address))
    }

    @Test
    fun oldJsonAndXmlKeepOptionalFieldsAndNewMmsParts() {
        val oldJson = """[{"backupType":"SMS","address":"100","body":"text",""" +
            """"date":42,"date_sent":7,"locked":0,"read":1,"status":-1,"type":1}]"""
        val old = decode(ByteArrayOutputStream().apply { write(oldJson.toByteArray()) }).single() as SmsBackup
        assertEquals(-1L, old.subscriptionId)
        assertEquals(7L, old.dateSent)
        assertNull(old.serviceCenter)
        val legacyMms = """
            [{"backupType":"mms","d_rpt":0,"date":42,"date_sent":0,"locked":0,"m_type":132,
              "msg_box":1,"read":0,"rr":0,"seen":0,"text_only":0,"sub_id":11,
              "addresses":[{"address":"100","type":137,"charset":106}],
              "parts":[{"ct":"image/jpeg","seq":0,"data":"AQI=\n"}]}]
        """.trimIndent()
        val oldMms = decode(ByteArrayOutputStream().apply { write(legacyMms.toByteArray()) }).single() as MmsBackup
        assertNull(oldMms.peers)
        assertEquals(11L, oldMms.subscriptionId)
        assertArrayEquals(byteArrayOf(1, 2), oldMms.parts.single().openBackupData().use { it.readBytes() })

        val xml = """<smses><sms address="100" body="null" date="42" type="1" sub_id="7"/>
            <mms date="1750000000000" msg_box="2" m_type="128"><parts>
            <part seq="1" ct="image/jpeg" cid="null" cl="null" data="AQID"/>
            </parts><addrs><addr address="101" type="151" charset="106"/></addrs></mms>
            <sms address="102" body="after" date="45" date_sent="47" type="2"/></smses>"""
        val input = ("\uFEFF" + xml).byteInputStream().buffered()
        assertTrue(input.hasXmlBackupPrefix())
        val parser = KXmlParser().apply { setInput(xml.reader()) }
        val entries = mutableListOf<MessagesBackup>()
        parser.visitBackupEntries { entries += if (name == "sms") readBackupSms() else readBackupMms() }
        assertEquals(7L, (entries.first() as SmsBackup).subscriptionId)
        assertEquals("null", (entries.first() as SmsBackup).body)
        assertEquals(47L, (entries.last() as SmsBackup).dateSent)
        val restored = entries[1] as MmsBackup
        assertEquals(1_750_000_000L, restored.date)
        assertEquals("101", restored.addresses.single().address)
        assertNull(restored.parts.single().contentLocation)
        assertArrayEquals(byteArrayOf(1, 2, 3), restored.parts.single().openBackupData().use { it.readBytes() })
    }

    @OptIn(ExperimentalSerializationApi::class)
    private fun decode(output: ByteArrayOutputStream): List<MessagesBackup> =
        output.toByteArray().inputStream().use {
            backupJson.decodeToSequence<MessagesBackup>(it, DecodeSequenceMode.ARRAY_WRAPPED).toList()
        }

    private fun sms(body: String? = "same body", subscription: Long = -1) = SmsBackup(
        subscriptionId = subscription, address = "+15550000001", body = body, date = 1_750_000_000_000,
        dateSent = 1_750_000_000_000, locked = 0, read = 1, status = -1, type = 1,
    )

    private fun mms(peers: Set<String>? = null) = MmsBackup(
        deliveryReport = 0, date = 1_750_000_000, dateSent = 1_750_000_000, locked = 0, messageType = 132,
        messageBox = Mms.MESSAGE_BOX_INBOX, read = 1, readReport = 0, seen = 1, textOnly = 0,
        addresses = emptyList(), parts = emptyList(), peers = peers,
    )

    private fun exportSmsRows(sql: java.sql.Statement, comparison: CachedBackupMessages, json: MessagesBackupJson) {
        sql.executeQuery("SELECT _id FROM sms ORDER BY _id").use { provider ->
            while (provider.next()) {
                val id = provider.getLong(1)
                comparison.seeProviderMessage(id)
                json.writeSms(sms(body = "message $id"))
            }
        }
    }

    private fun checkVisibleRows(db: java.sql.Connection, sql: java.sql.Statement) {
        db.prepareStatement(CACHED_BACKUP_MESSAGES).use { cacheQuery ->
            cacheQuery.setInt(1, 0)
            cacheQuery.executeQuery().use { cached ->
                val comparison = CachedBackupMessages { if (cached.next()) cached.getLong(1) else null }
                val output = ByteArrayOutputStream()
                val json = MessagesBackupJson(output)
                exportSmsRows(sql, comparison, json)
                json.finish()
                assertEquals(1L, comparison.finish())
                assertEquals(
                    listOf("message 1", "message 2", "message 4"), decode(output).map { (it as SmsBackup).body },
                )
            }
            cacheQuery.setInt(1, 1)
            cacheQuery.executeQuery().use { assertFalse(it.next()) }
        }
    }

    private fun restore(db: java.sql.Connection, entries: List<SmsBackup>, stripsSim: Boolean): Int {
        val claimed = BackupRows()
        var inserted = 0
        for (entry in entries) {
            val (sql, args) = entry.smsBackupIdentity()
            val select = "SELECT _id, sub_id FROM sms WHERE $sql ORDER BY _id"
            val found = db.prepareStatement(select).use { query ->
                args.forEachIndexed { i, value -> query.setString(i + 1, value) }
                query.executeQuery().use { rows ->
                    claimed.claimMatching(entry.subscriptionId, sequence {
                        while (rows.next()) yield(BackupRow(rows.getLong(1), rows.getLong(2)))
                    })
                }
            }
            if (found != null) continue
            db.prepareStatement("INSERT INTO sms VALUES (?,?,?,?,?,?)").use { write ->
                write.setLong(1, (++inserted).toLong())
                write.setLong(2, entry.date)
                write.setString(3, entry.address)
                write.setInt(4, entry.type)
                write.setString(5, entry.body)
                write.setLong(6, if (stripsSim) -1 else entry.subscriptionId)
                write.executeUpdate()
            }
            claimed.created(inserted.toLong())
        }
        return inserted
    }
}
