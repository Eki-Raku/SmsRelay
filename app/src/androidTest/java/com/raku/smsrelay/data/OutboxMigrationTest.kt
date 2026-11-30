package com.raku.smsrelay.data

import android.content.Context
import androidx.test.platform.app.InstrumentationRegistry
import java.util.UUID
import kotlin.random.Random
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class OutboxMigrationTest {
    @Test
    fun preservesQueuedRowsDedupeAndRecentOrderWhenUpgrading() = runBlocking {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val name = "outbox-migration-${UUID.randomUUID()}.db"
        val random = Random(5231)
        val rows = List(257) { id -> id.toString() to random.nextLong(100) }
        val oldOrder = context.openOrCreateDatabase(name, Context.MODE_PRIVATE, null).use { legacy ->
            legacy.execSQL(
                """
                CREATE TABLE forward_messages (
                    id TEXT NOT NULL PRIMARY KEY, dedupeKey TEXT NOT NULL, sender TEXT NOT NULL,
                    body TEXT NOT NULL, receivedAtEpochMs INTEGER NOT NULL, subscriptionId INTEGER,
                    simLabel TEXT, status TEXT NOT NULL, attempts INTEGER NOT NULL, lastError TEXT,
                    createdAtEpochMs INTEGER NOT NULL, sentAtEpochMs INTEGER, isTest INTEGER NOT NULL
                )
                """.trimIndent(),
            )
            legacy.execSQL("CREATE UNIQUE INDEX index_forward_messages_dedupeKey ON forward_messages(dedupeKey)")
            rows.forEach { (id, receivedAt) ->
                legacy.execSQL(
                    """
                    INSERT INTO forward_messages VALUES (
                        ?, ?, '10086', 'sample body', ?, 1, 'SIM 1', 'RETRY', 2,
                        'retry reason', 700, NULL, 0
                    )
                    """.trimIndent(),
                    arrayOf<Any>(id, "key-$id", receivedAt),
                )
            }
            legacy.version = 1
            legacy.rawQuery(
                "SELECT * FROM forward_messages ORDER BY receivedAtEpochMs DESC LIMIT ?",
                arrayOf(rows.size.toString()),
            ).use { cursor ->
                buildList { while (cursor.moveToNext()) add(cursor.getString(0)) }
            }
        }

        val database = AppDatabase.create(context, name)
        try {
            val dao = database.forwardMessageDao()
            val migrated = dao.observeRecent(rows.size).first()
            assertEquals(oldOrder, migrated.map { it.id })
            assertEquals(rows.toMap(), migrated.associate { it.id to it.receivedAtEpochMs })
            assertTrue(migrated.all { it.status == ForwardStatus.RETRY && it.attempts == 2 })
            assertEquals(-1L, dao.insert(migrated.first().copy(id = "new-id")))
            for (limit in listOf(0, 1, 200, rows.size, rows.size + 1)) {
                assertEquals(oldOrder.take(limit), dao.observeRecent(limit).first().map { it.id })
            }
        } finally {
            database.close()
            context.deleteDatabase(name)
        }
    }
}
