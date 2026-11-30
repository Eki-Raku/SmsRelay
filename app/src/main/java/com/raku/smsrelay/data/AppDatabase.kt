package com.raku.smsrelay.data

import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase

@Database(
    entities = [ForwardMessageEntity::class],
    version = 2,
    exportSchema = false,
)
abstract class AppDatabase : RoomDatabase() {
    abstract fun forwardMessageDao(): ForwardMessageDao

    companion object {
        fun create(context: Context): AppDatabase = create(context, "sms-relay.db")

        internal fun create(context: Context, name: String): AppDatabase =
            Room.databaseBuilder(
                context.applicationContext,
                AppDatabase::class.java,
                name,
            ).addMigrations(MIGRATION_1_2).build()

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

