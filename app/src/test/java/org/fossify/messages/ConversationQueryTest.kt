package org.fossify.messages

import java.sql.Connection
import java.sql.DriverManager
import java.sql.PreparedStatement
import java.sql.ResultSet
import org.fossify.messages.extensions.literalPattern
import org.fossify.messages.extensions.matchPreview
import org.fossify.messages.extensions.summarySelection
import org.fossify.messages.interfaces.ARCHIVED_CONVERSATIONS
import org.fossify.messages.models.Conversation
import org.fossify.messages.interfaces.CACHED_HISTORY_PAGE
import org.fossify.messages.interfaces.CLEAR_CACHED_RECYCLED_SNIPPET
import org.fossify.messages.interfaces.DELETE_PROVIDER_MESSAGE
import org.fossify.messages.interfaces.DELETE_RECYCLE_MARKER
import org.fossify.messages.interfaces.LATEST_CACHED_CONVERSATION_MESSAGES
import org.fossify.messages.interfaces.NON_ARCHIVED_CONVERSATIONS
import org.fossify.messages.interfaces.RECYCLED_CONVERSATIONS
import org.fossify.messages.interfaces.RECYCLED_THREAD_ENTRIES
import org.fossify.messages.interfaces.SEARCH_VISIBLE_MESSAGES
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class ConversationQueryTest {
    @Test
    fun summariesRespectSourceAndDoNotFallBackToDeletedOrEmptyContent() = withDatabase { db ->
        db.exec(
            "INSERT INTO conversations VALUES (1, 'deleted SMS', 0), (2, 'indexed MMS', 1), (3, " +
            "'deleted archive', 1), (4, 'indexed only', 0), (5, 'old body', 0), (6, 'normal body', " +
            "0)",
        )
        db.message(7, 1, "deleted SMS", date = 120)
        db.message(8, 1, "visible SMS")
        db.message(7, 2, "visible MMS", mms = 1)
        db.message(7, 1, "visible plan", scheduled = 1, date = 110)
        db.message(9, 3, "deleted archive", mms = 1)
        db.message(10, 5, "old body")
        db.message(11, 5, "", mms = 1, date = 110)
        db.message(12, 6, "normal body")
        db.message(13, 6, "", mms = 1, date = 110)
        db.exec("INSERT INTO recycle_bin_messages VALUES (7, 0), (9, 1), (11, -1), (13, 1)")

        assertEquals(
            mapOf(1L to "visible plan", 4L to "indexed only", 5L to "", 6L to "normal body"),
            db.summaries(NON_ARCHIVED_CONVERSATIONS),
        )
        assertEquals(mapOf(2L to "visible MMS", 3L to ""), db.summaries(ARCHIVED_CONVERSATIONS))
        assertEquals(
            mapOf(1L to "deleted SMS", 3L to "deleted archive", 6L to ""), db.summaries(RECYCLED_CONVERSATIONS),
        )
    }

    @Test
    fun permanentRemovalTargetsOnlyRecycledRowsAndClearsStaleSnippet() = withDatabase { db ->
        db.exec(
            "INSERT INTO conversations VALUES (1, 'recycled in mixed thread', 0), (2, 'same id " +
            "MMS', 0), (3, 'recycled only', 0)",
        )
        db.message(7, 1, "recycled in mixed thread")
        db.message(8, 1, "normal arrival", date = 110)
        db.message(7, 2, "same id MMS", mms = 1)
        db.message(7, 1, "same id plan", scheduled = 1)
        db.message(9, 3, "recycled only")
        db.exec("INSERT INTO recycle_bin_messages VALUES (7, 0), (9, 0)")

        assertEquals(listOf(7L to 0), db.recycleTargets(1))
        assertEquals(emptyList<Pair<Long, Int>>(), db.recycleTargets(2))
        for (thread in listOf(1L, 3L)) {
            for ((id, source) in db.recycleTargets(thread)) {
                db.exec(CLEAR_CACHED_RECYCLED_SNIPPET, id, source)
                db.exec(DELETE_PROVIDER_MESSAGE, id, source)
                db.exec(DELETE_RECYCLE_MARKER, id, source)
            }
        }

        assertEquals(emptyMap<Long, String>(), db.summaries(RECYCLED_CONVERSATIONS))
        assertEquals(
            mapOf(1L to "normal arrival", 2L to "same id MMS", 3L to ""), db.summaries(NON_ARCHIVED_CONVERSATIONS),
        )
        assertEquals(
            setOf("normal arrival", "same id MMS", "same id plan"),
            db.query("SELECT body FROM messages") { it.getString(1) }.toSet(),
        )
    }

    @Test
    fun searchTreatsSqlWildcardsAsTextAndKeepsTheMatchVisible() = withDatabase { db ->
        db.message(1, 1, "sample 50%_! ticket")
        db.message(2, 1, "sample 50123! ticket")
        val pattern = literalPattern("50%_!")
        assertEquals(listOf(1L), db.query(SEARCH_VISIBLE_MESSAGES, pattern) { it.getLong("id") })
        val text = "before".repeat(100) + "Atlas732" + "after".repeat(100)
        assertEquals(true, matchPreview(text, "atlas732").contains("Atlas732"))
    }

    @Test
    fun fastPathPreservesMissingUnreadAndIncompleteThreads() = withDatabase { db ->
        val read = Conversation(1, "indexed", 1, true, "name", "", false, "sender")
        val rows = listOf(read, read.copy(threadId = 2, read = false), read.copy(threadId = 3, snippet = ""))
        for (id in 1L..4L) db.message(id, id, "test")
        val filtered = requireNotNull(summarySelection(null, rows, false))
        val sql = "SELECT thread_id FROM messages WHERE " + filtered.sql + " ORDER BY thread_id"
        assertEquals(listOf(2, 3, 4), db.query(sql, *filtered.args) { it.getInt(1) })
        assertNull(summarySelection(null, rows, true))
        assertEquals("thread_id = ?", summarySelection(1, rows, false)?.sql)
    }

    @Test
    fun searchAndHistoryChangeTogetherWhenRecycledIdentityIsRestored() = withDatabase { db ->
        db.message(7, 1, "sample recycled SMS")
        db.message(7, 1, "sample MMS", mms = 1)
        db.message(7, 1, "sample plan", scheduled = 1)
        db.message(6, 1, "sample older SMS")
        db.message(5, 1, "sample earlier recycled SMS", date = 99)
        db.exec("INSERT INTO recycle_bin_messages VALUES (7, 0), (5, 0)")

        fun search() = db.query(SEARCH_VISIBLE_MESSAGES, "%sample%") { it.getString("body") }.toSet()
        fun history(recycled: Boolean, date: Long, mms: Int, id: Long, limit: Int) =
            db.query(CACHED_HISTORY_PAGE, 1L, recycled, date, mms, id, limit) { it.getString("body") }

        assertEquals(setOf("sample MMS", "sample plan", "sample older SMS"), search())
        assertEquals(listOf("sample MMS"), history(false, Long.MAX_VALUE, 1, Long.MAX_VALUE, 1))
        assertEquals(listOf("sample older SMS"), history(false, 100, 1, 7, 4))
        assertEquals(listOf("sample recycled SMS"), history(true, Long.MAX_VALUE, 1, Long.MAX_VALUE, 1))
        assertEquals(listOf("sample earlier recycled SMS"), history(true, 100, 0, 7, 1))

        db.exec(DELETE_RECYCLE_MARKER, 7L, 0)

        assertEquals(setOf("sample MMS", "sample plan", "sample older SMS", "sample recycled SMS"), search())
        assertEquals(listOf("sample recycled SMS", "sample older SMS"), history(false, 100, 1, 7, 4))
        assertEquals(listOf("sample earlier recycled SMS"), history(true, Long.MAX_VALUE, 1, Long.MAX_VALUE, 4))
    }

    @Test
    fun cacheSupplementReturnsOnlyRequestedVisibleHeadsWithoutAttachments() = withDatabase { db ->
        repeat(500) { db.message(it.toLong(), 1, "long indexed thread history", date = it) }
        db.message(501, 2, "old fallback", date = 92)
        db.message(502, 2, "recycled fallback", date = 130)
        db.message(503, 2, "current fallback", date = 105)
        db.message(504, 2, "scheduled fallback", scheduled = 1, date = 150)
        db.message(505, 3, "fallback lacking a sender", sender = "")
        db.exec("INSERT INTO recycle_bin_messages VALUES (502, 0)")

        val columns = db.query(LATEST_CACHED_CONVERSATION_MESSAGES.replace(":threadIds", "?, ?"), 2L, 3L) { row ->
            val names = (1..row.metaData.columnCount).map { row.metaData.getColumnName(it) }
            assertEquals(
                listOf("id", "thread_id", "is_mms", "date", "read", "sender_phone_number", "body", "participants"),
                names,
            )
            if (row.getLong("thread_id") == 2L) assertNull(row.getString("participants"))
            row.getLong("thread_id") to row.getString("body")
        }
        assertEquals(mapOf(2L to "current fallback", 3L to "fallback lacking a sender"), columns.toMap())
    }

    private fun withDatabase(block: (Connection) -> Unit) {
        DriverManager.getConnection("jdbc:sqlite::memory:").use { db ->
            db.exec(
                "CREATE TABLE conversations (thread_id INTEGER PRIMARY KEY, snippet TEXT NOT NULL, " +
                "archived INTEGER NOT NULL)",
            )
            db.exec(
                """
                CREATE TABLE messages (id INTEGER NOT NULL, thread_id INTEGER NOT NULL, body TEXT NOT NULL,
                    date INTEGER NOT NULL, is_mms INTEGER NOT NULL, is_scheduled INTEGER NOT NULL,
                    read INTEGER NOT NULL,
                    sender_phone_number TEXT NOT NULL, participants TEXT NOT NULL, attachment TEXT,
                    PRIMARY KEY (id, is_mms, is_scheduled))
                """.trimIndent(),
            )
            db.exec("CREATE INDEX index_messages_thread_id_date ON messages (thread_id, date)")
            db.exec(
                "CREATE TABLE recycle_bin_messages (id INTEGER NOT NULL, source INTEGER NOT NULL, " +
                "PRIMARY KEY (id, source))",
            )
            block(db)
        }
    }

    private fun Connection.summaries(sql: String): Map<Long, String> = query(sql) { row ->
        row.getLong("thread_id") to (row.getString("new_snippet") ?: row.getString("snippet"))
    }.toMap()

    private fun Connection.recycleTargets(threadId: Long): List<Pair<Long, Int>> =
        query(RECYCLED_THREAD_ENTRIES, threadId) { it.getLong("id") to it.getInt("source") }

    private fun Connection.message(
        id: Long, threadId: Long, body: String, date: Int = 100,
        mms: Int = 0, scheduled: Int = 0, sender: String = "1001",
    ) {
        exec(
            "INSERT INTO messages VALUES (?, ?, ?, ?, ?, ?, 1, ?, '[]', 'fixture attachment')",
            id, threadId, body, date, mms, scheduled, sender,
        )
    }

    private fun Connection.exec(sql: String, vararg args: Any) {
        prepareStatement(sql).use { statement ->
            statement.bind(args)
            statement.executeUpdate()
        }
    }

    private fun PreparedStatement.bind(args: Array<out Any>) =
        args.forEachIndexed { index, value -> setObject(index + 1, value) }

    private fun <T> Connection.query(sql: String, vararg args: Any, read: (ResultSet) -> T): List<T> =
        prepareStatement(sql).use { statement ->
            statement.bind(args)
            statement.executeQuery().use { rows ->
                buildList { while (rows.next()) add(read(rows)) }
            }
        }
}
