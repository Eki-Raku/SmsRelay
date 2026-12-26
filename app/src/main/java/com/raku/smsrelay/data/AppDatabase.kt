package com.raku.smsrelay.data

import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase

private const val SCHEMA_VERSION_WITH_ROUTE_PAUSE = 3

@Database(
    entities = [ForwardMessageEntity::class],
    version = SCHEMA_VERSION_WITH_ROUTE_PAUSE,
    exportSchema = true,
)
abstract class AppDatabase : RoomDatabase() {
    abstract fun forwardMessageDao(): ForwardMessageDao
    abstract fun historyDao(): HistoryDao

    companion object {
        fun create(context: Context): AppDatabase = create(context, "sms-relay.db")

        internal fun create(context: Context, name: String): AppDatabase =
            Room.databaseBuilder(
                context.applicationContext,
                AppDatabase::class.java,
                name,
            ).addMigrations(MIGRATION_1_2, MIGRATION_2_3)
                .addCallback(object : Callback() {
                    override fun onOpen(db: SupportSQLiteDatabase) {
                        enableSecureDelete(db)
                    }
                }).build()

        internal fun enableSecureDelete(db: SupportSQLiteDatabase) {
            db.query("PRAGMA secure_delete = ON").use { cursor ->
                cursor.moveToFirst()
            }
        }

        internal val MIGRATION_2_3 = object : Migration(2, SCHEMA_VERSION_WITH_ROUTE_PAUSE) {
            override fun migrate(db: SupportSQLiteDatabase) {
                enableSecureDelete(db)
                db.execSQL("ALTER TABLE forward_messages ADD COLUMN configVersion INTEGER NOT NULL DEFAULT 0")
                db.execSQL("ALTER TABLE forward_messages ADD COLUMN generation INTEGER NOT NULL DEFAULT 0")
                db.execSQL("""
                    UPDATE forward_messages
                    SET body = '', sender = '', subscriptionId = NULL, simLabel = NULL,
                        lastError = CASE WHEN status = 'SENDING' THEN 'SMTP_UNKNOWN' END,
                        status = CASE
                            WHEN status = 'SENDING' THEN 'UNKNOWN'
                            WHEN status IN ('PENDING', 'RETRY', 'FAILED') THEN 'INVALIDATED'
                            ELSE status
                        END
                """.trimIndent())
            }
        }

        private val MIGRATION_1_2 = object : Migration(1, 2) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    "CREATE INDEX index_forward_messages_receivedAtEpochMs " +
                        "ON forward_messages(receivedAtEpochMs DESC)",
                )
            }
        }
    }
}

