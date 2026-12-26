package com.raku.smsrelay.data

import androidx.sqlite.db.SupportSQLiteDatabase
import java.lang.reflect.Proxy
import java.sql.Connection
import java.sql.DriverManager
import org.fossify.messages.databases.MessagesDatabase
import org.junit.Assert.assertEquals
import org.junit.Test

class DatabaseMigrationTest {
    @Test
    fun migrationQuarantinesLegacyRecycleMarkersAndAllowsSameIdBySource() = withDatabase { connection ->
        connection.exec("""
            CREATE TABLE messages (
                id INTEGER NOT NULL PRIMARY KEY, body TEXT NOT NULL, type INTEGER NOT NULL,
                status INTEGER NOT NULL, participants TEXT NOT NULL, date INTEGER NOT NULL,
                read INTEGER NOT NULL, thread_id INTEGER NOT NULL, is_mms INTEGER NOT NULL,
                attachment TEXT, sender_phone_number TEXT NOT NULL, sender_name TEXT NOT NULL,
                sender_photo_uri TEXT NOT NULL, subscription_id INTEGER NOT NULL, is_scheduled INTEGER NOT NULL
            )
        """)
        connection.exec("CREATE INDEX index_messages_thread_id_date ON messages(thread_id, date)")
        connection.exec("""
            CREATE TABLE recycle_bin_messages (id INTEGER NOT NULL PRIMARY KEY, deleted_ts INTEGER NOT NULL)
        """)
        connection.exec(
            "CREATE TABLE drafts (thread_id INTEGER PRIMARY KEY, body TEXT NOT NULL, date INTEGER NOT NULL)",
        )
        connection.exec("INSERT INTO drafts VALUES (5, 'draft', 10)")
        connection.exec("INSERT INTO messages VALUES (45,'scheduled',1,0,'[]',4,1,5,0,NULL,'','','',12,1)")
        connection.exec("INSERT INTO messages VALUES (51,'sms',1,0,'[]',1,1,5,0,NULL,'','','',12,0)")
        connection.exec("""
            INSERT INTO messages SELECT 0,body,type,status,participants,date,read,thread_id,is_mms,
                attachment,sender_phone_number,sender_name,sender_photo_uri,subscription_id,is_scheduled
            FROM messages WHERE id = 51
        """)
        connection.exec("INSERT INTO recycle_bin_messages VALUES (51,1)")

        MessagesDatabase.MIGRATION_11_12.migrate(connection.asAndroidDatabase())
        assertEquals("-1", connection.scalar("SELECT source FROM recycle_bin_messages"))
        assertEquals("0", connection.scalar("SELECT count(*) FROM messages WHERE id = 0"))
        connection.exec("INSERT INTO messages VALUES (51,'mms',1,0,'[]',2,1,5,1,NULL,'','','',12,0)")
        connection.exec("INSERT INTO sms_send_receipts VALUES (45,'receipt','[]',5)")
        MessagesDatabase.MIGRATION_12_13.migrate(connection.asAndroidDatabase())
        connection.exec("INSERT INTO sms_group_recipients VALUES (3,'example',45,46,'child','[]','queued',1)")
        assertEquals("draft", connection.scalar("SELECT body FROM drafts WHERE thread_id = 5"))
        assertEquals("scheduled", connection.scalar("SELECT body FROM messages WHERE is_scheduled = 1"))
        assertEquals("receipt", connection.scalar("SELECT token FROM sms_send_receipts WHERE messageId = 45"))
        assertEquals("45", connection.scalar("SELECT scheduledId FROM sms_group_recipients WHERE groupId = 3"))
        assertEquals("-1", connection.scalar("SELECT source FROM recycle_bin_messages"))
        assertEquals("2", connection.scalar("SELECT count(*) FROM messages WHERE id = 51"))
        assertEquals("0", connection.scalar("""
            SELECT count(*) FROM messages JOIN recycle_bin_messages
                ON messages.id = recycle_bin_messages.id AND messages.is_mms = recycle_bin_messages.source
            WHERE messages.is_scheduled = 0
        """))
    }

    @Test
    fun forwardMigrationClearsLegacyPayloadsAndDoesNotRequeueInterruptedDelivery() = withDatabase { connection ->
        connection.exec("""
            CREATE TABLE forward_messages (
                id TEXT NOT NULL PRIMARY KEY, dedupeKey TEXT NOT NULL, sender TEXT NOT NULL,
                body TEXT NOT NULL, receivedAtEpochMs INTEGER NOT NULL, subscriptionId INTEGER,
                simLabel TEXT, status TEXT NOT NULL, attempts INTEGER NOT NULL, lastError TEXT,
                createdAtEpochMs INTEGER NOT NULL, sentAtEpochMs INTEGER, isTest INTEGER NOT NULL
            )
        """)
        listOf("PENDING", "SENDING", "FILTERED", "SENT", "FAILED").forEach { status ->
            connection.exec("""INSERT INTO forward_messages VALUES (
                '$status','$status','sender','verification code',1,8,'SIM 1','$status',1,'private detail',1,NULL,0
            )""")
        }
        AppDatabase.enableSecureDelete(connection.asAndroidDatabase())
        AppDatabase.MIGRATION_2_3.migrate(connection.asAndroidDatabase())
        assertEquals("5", connection.scalar("SELECT count(*) FROM forward_messages WHERE body = '' AND sender = ''"))
        assertEquals("0", connection.scalar("""
            SELECT count(*) FROM forward_messages WHERE status IN ('PENDING','RETRY','SENDING')
        """))
        assertEquals("UNKNOWN", connection.scalar("SELECT status FROM forward_messages WHERE id = 'SENDING'"))
        assertEquals("INVALIDATED", connection.scalar("SELECT status FROM forward_messages WHERE id = 'FAILED'"))
        assertEquals("0", connection.scalar("SELECT count(*) FROM forward_messages WHERE lastError = 'private detail'"))
    }

    private fun withDatabase(block: (Connection) -> Unit) {
        DriverManager.getConnection("jdbc:sqlite::memory:").use(block)
    }

    private fun Connection.exec(sql: String) {
        createStatement().use { it.execute(sql) }
    }

    private fun Connection.scalar(sql: String): String {
        return createStatement().use { statement ->
            statement.executeQuery(sql).use { result ->
                check(result.next())
                result.getString(1)
            }
        }
    }

    private fun Connection.asAndroidDatabase(): SupportSQLiteDatabase =
        Proxy.newProxyInstance(
            SupportSQLiteDatabase::class.java.classLoader,
            arrayOf(SupportSQLiteDatabase::class.java)
        ) { _, method, args ->
            when (method.name) {
                "execSQL" -> {
                    val sql = args.single() as String
                    require(!sql.trimStart().startsWith("PRAGMA", ignoreCase = true)) {
                        "PRAGMA statements return rows on Android SQLite and must use query(): $sql"
                    }
                    exec(sql)
                    null
                }
                "query" -> {
                    val sql = args.first() as String
                    val stmt = createStatement()
                    val rs = stmt.executeQuery(sql)
                    val hasRow = rs.next()
                    Proxy.newProxyInstance(
                        android.database.Cursor::class.java.classLoader,
                        arrayOf(android.database.Cursor::class.java)
                    ) { _, cursorMethod, _ ->
                        when (cursorMethod.name) {
                            "moveToFirst" -> hasRow
                            "close" -> {
                                rs.close()
                                stmt.close()
                                Unit
                            }
                            else -> null
                        }
                    }
                }
                else -> error("Unsupported method ${method.name}")
            }
        } as SupportSQLiteDatabase
}
