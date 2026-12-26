package org.fossify.messages

import java.sql.DriverManager
import org.fossify.messages.extensions.HistoryCutoff
import org.fossify.messages.extensions.HistorySource
import org.fossify.messages.extensions.ProviderHistoryCursor
import org.fossify.messages.extensions.ProviderHistoryKey
import org.fossify.messages.extensions.ProviderHistoryRow
import org.fossify.messages.extensions.loadProviderHistoryPage
import org.fossify.messages.models.Message
import org.fossify.messages.models.MessageIdentity
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Test

class ProviderHistoryTest {
    @Test
    fun independentProviderCursorsPageSameSecondAndSkipEntireFilteredBatches() {
        val hidden = listOf(
            key(HistorySource.SMS, 501_000, 95),
            key(HistorySource.SMS, 501_000, 94),
            key(HistorySource.SMS, 501_000, 93),
            key(HistorySource.SMS, 499_999, 7),
            key(HistorySource.MMS, 501, 90),
            key(HistorySource.MMS, 501, 89),
        )
        val visibleInOrder = listOf(
            key(HistorySource.SMS, 500_999, 80),
            key(HistorySource.SMS, 500_001, 1),
            key(HistorySource.MMS, 500, 80),
            key(HistorySource.MMS, 500, 2),
            key(HistorySource.MMS, 500, 1),
            key(HistorySource.SMS, 499_999, 8),
            key(HistorySource.SMS, 499_999, 3),
        )
        val deleted = hidden.map { it.identity() }.toSet()
        DriverManager.getConnection("jdbc:sqlite::memory:").use { db ->
            db.createStatement().use { it.execute("CREATE TABLE provider_rows (source INT, raw_date INT, id INT)") }
            db.prepareStatement("INSERT INTO provider_rows VALUES (?, ?, ?)").use { insert ->
                for (row in (hidden + visibleInOrder).shuffled(java.util.Random(4))) {
                    insert.setInt(1, row.source.ordinal)
                    insert.setLong(2, row.rawDate)
                    insert.setLong(3, row.id)
                    insert.executeUpdate()
                }
            }

            val scans = ArrayList<Pair<HistorySource, HistoryCutoff?>>()
            fun readBatch(source: HistorySource, cutoff: HistoryCutoff?, batchSize: Int): List<ProviderHistoryRow> {
                scans.add(source to cutoff)
                val (where, args) = cutoff?.selection("raw_date", "id") ?: ("1 = 1" to emptyList())
                val query = "SELECT raw_date, id FROM provider_rows WHERE source = ? AND $where " +
                    "ORDER BY raw_date DESC, id DESC LIMIT ?"
                return db.prepareStatement(query).use { statement ->
                    statement.setInt(1, source.ordinal)
                    args.forEachIndexed { index, value -> statement.setLong(index + 2, value.toLong()) }
                    statement.setInt(args.size + 2, batchSize)
                    statement.executeQuery().use { rows ->
                        buildList {
                            while (rows.next()) {
                                val row = key(source, rows.getLong("raw_date"), rows.getLong("id"))
                                add(ProviderHistoryRow(row, if (row.identity() in deleted) null else row.message()))
                            }
                        }
                    }
                }
            }

            val found = ArrayList<MessageIdentity>()
            var cursor: ProviderHistoryCursor? = null
            repeat(4) {
                val page = loadProviderHistoryPage(cursor, 2, ::readBatch)
                found.addAll(page.messages.asReversed().map { it.identity })
                cursor = page.next
                if (it == 0) {
                    assertEquals(HistoryCutoff(500_001, 1), cursor?.sms?.cutoff)
                    assertEquals(HistoryCutoff(501, 89), cursor?.mms?.cutoff)
                }
                if (it < 3) assertNotNull(cursor)
            }

            assertNull(cursor)
            assertEquals(visibleInOrder.map { it.identity() }, found)
            assertEquals(1, scans.count { it == HistorySource.MMS to null })
            assertEquals(found.size, found.toSet().size)
        }
    }

    @Test
    fun aProviderThatIgnoresRangeCannotReturnDuplicatesOrLoop() {
        val hidden = key(HistorySource.SMS, 600, 9)
        var smsReads = 0
        val page = loadProviderHistoryPage(null, 1) { source, _, _ ->
            if (source == HistorySource.SMS) {
                smsReads++
                listOf(ProviderHistoryRow(hidden, null))
            } else {
                emptyList()
            }
        }
        assertEquals(2, smsReads)
        assertEquals(emptyList<Message>(), page.messages)
        assertNull(page.next)
    }

    @Test
    fun filteredFirstBatchDoesNotDiscardTheRemainderOfAShortFinalBatch() {
        val rows = (1L..7L).reversed().map { id ->
            val key = key(HistorySource.SMS, 1000, id)
            ProviderHistoryRow(key, if (id == 6L) null else key.message())
        }
        fun page(before: ProviderHistoryCursor?) = loadProviderHistoryPage(before, 4) { source, cutoff, limit ->
            if (source == HistorySource.MMS) emptyList() else
                rows.filter { cutoff?.isAfter(it.key) != false }.take(limit)
        }
        val first = page(null)
        assertEquals(listOf(3L, 4L, 5L, 7L), first.messages.map { it.id })
        assertNotNull(first.next)
        val second = page(first.next)
        assertEquals(listOf(1L, 2L), second.messages.map { it.id })
        assertNull(second.next)
    }

    private fun key(source: HistorySource, rawDate: Long, id: Long) = ProviderHistoryKey(source, rawDate, id)

    private fun ProviderHistoryKey.identity() = MessageIdentity(id, source == HistorySource.MMS)

    private fun ProviderHistoryKey.message() = Message(
        id = id, body = "fixture", type = 1, status = 0, participants = arrayListOf(),
        date = (millis / 1_000).toInt(), read = true, threadId = 1, isMMS = source == HistorySource.MMS,
        attachment = null, senderPhoneNumber = "1001", senderName = "Fixture", senderPhotoUri = "", subscriptionId = 1,
    )
}
