package com.venusta.app.data

import android.content.Context
import androidx.room.Dao
import androidx.room.Database
import androidx.room.Entity
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.PrimaryKey
import androidx.room.Query
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase

@Entity(tableName = "app_snapshot")
data class AppSnapshot(
    @PrimaryKey val id: Int = 1,
    val financeStateJson: String,
    val syncStateJson: String,
    val financeStateCiphertext: String? = null,
    val syncStateCiphertext: String? = null
)

@Dao
interface SnapshotDao {
    @Query("SELECT * FROM app_snapshot WHERE id = 1")
    fun load(): AppSnapshot?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    fun save(snapshot: AppSnapshot)
}

@Database(
    entities = [
        AppSnapshot::class,
        AssistantConversationEntity::class,
        AssistantMessageEntity::class,
        AssistantPendingConfirmationEntity::class,
        AssistantActionReceiptEntity::class,
        JournalEntryEntity::class,
        JournalPostingEntity::class
    ],
    version = 5,
    exportSchema = true
)
abstract class FinanceDatabase : RoomDatabase() {
    abstract fun snapshots(): SnapshotDao
    abstract fun assistant(): AssistantDao

    companion object {
        @Volatile private var instance: FinanceDatabase? = null
        fun get(context: Context): FinanceDatabase = instance ?: synchronized(this) {
            instance ?: Room.databaseBuilder(context.applicationContext, FinanceDatabase::class.java, "venusta.db")
                .addMigrations(MIGRATION_1_2, MIGRATION_2_3, MIGRATION_3_4, MIGRATION_4_5)
                .build().also { instance = it }
        }

        private val MIGRATION_1_2 = object : Migration(1, 2) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE app_snapshot ADD COLUMN financeStateCiphertext TEXT")
                db.execSQL("ALTER TABLE app_snapshot ADD COLUMN syncStateCiphertext TEXT")
            }
        }

        /** A saved-entry message keeps a link to its record, so it can show as a card after a restart. */
        private val MIGRATION_3_4 = object : Migration(3, 4) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE assistant_messages ADD COLUMN savedRecord TEXT")
            }
        }

        private val MIGRATION_4_5 = object : Migration(4, 5) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE assistant_messages ADD COLUMN undoCiphertext TEXT")
            }
        }

        private val MIGRATION_2_3 = object : Migration(2, 3) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("CREATE TABLE IF NOT EXISTS assistant_conversations (id TEXT NOT NULL, titleCiphertext TEXT NOT NULL, createdAtMillis INTEGER NOT NULL, updatedAtMillis INTEGER NOT NULL, closedAtMillis INTEGER, PRIMARY KEY(id))")
                db.execSQL("CREATE INDEX IF NOT EXISTS index_assistant_conversations_updatedAtMillis ON assistant_conversations(updatedAtMillis)")
                db.execSQL("CREATE TABLE IF NOT EXISTS assistant_messages (id TEXT NOT NULL, conversationId TEXT NOT NULL, role TEXT NOT NULL, contentCiphertext TEXT NOT NULL, deliveryState TEXT NOT NULL, requestId TEXT, createdAtMillis INTEGER NOT NULL, PRIMARY KEY(id))")
                db.execSQL("CREATE INDEX IF NOT EXISTS index_assistant_messages_conversationId_createdAtMillis ON assistant_messages(conversationId, createdAtMillis)")
                db.execSQL("CREATE UNIQUE INDEX IF NOT EXISTS index_assistant_messages_requestId ON assistant_messages(requestId)")
                db.execSQL("CREATE TABLE IF NOT EXISTS assistant_pending_confirmations (id TEXT NOT NULL, conversationId TEXT NOT NULL, commandId TEXT NOT NULL, toolName TEXT NOT NULL, argumentsCiphertext TEXT NOT NULL, previewCiphertext TEXT NOT NULL, expiresAtMillis INTEGER NOT NULL, state TEXT NOT NULL, createdAtMillis INTEGER NOT NULL, PRIMARY KEY(id))")
                db.execSQL("CREATE UNIQUE INDEX IF NOT EXISTS index_assistant_pending_confirmations_commandId ON assistant_pending_confirmations(commandId)")
                db.execSQL("CREATE INDEX IF NOT EXISTS index_assistant_pending_confirmations_conversationId_state ON assistant_pending_confirmations(conversationId, state)")
                db.execSQL("CREATE TABLE IF NOT EXISTS assistant_action_receipts (commandId TEXT NOT NULL, conversationId TEXT NOT NULL, toolName TEXT NOT NULL, argumentsHash TEXT NOT NULL, previewCiphertext TEXT NOT NULL, state TEXT NOT NULL, resultCiphertext TEXT NOT NULL, affectedEntityIds TEXT NOT NULL, reversalCommandId TEXT, createdAtMillis INTEGER NOT NULL, updatedAtMillis INTEGER NOT NULL, PRIMARY KEY(commandId))")
                db.execSQL("CREATE INDEX IF NOT EXISTS index_assistant_action_receipts_conversationId_createdAtMillis ON assistant_action_receipts(conversationId, createdAtMillis)")
                db.execSQL("CREATE TABLE IF NOT EXISTS journal_entries (id TEXT NOT NULL, commandId TEXT NOT NULL, descriptionCiphertext TEXT NOT NULL, epochDay INTEGER NOT NULL, createdAtMillis INTEGER NOT NULL, PRIMARY KEY(id))")
                db.execSQL("CREATE UNIQUE INDEX IF NOT EXISTS index_journal_entries_commandId ON journal_entries(commandId)")
                db.execSQL("CREATE TABLE IF NOT EXISTS journal_postings (id TEXT NOT NULL, journalEntryId TEXT NOT NULL, accountRef TEXT NOT NULL, direction TEXT NOT NULL, amountMinor INTEGER NOT NULL, PRIMARY KEY(id))")
                db.execSQL("CREATE INDEX IF NOT EXISTS index_journal_postings_journalEntryId ON journal_postings(journalEntryId)")
            }
        }
    }
}
