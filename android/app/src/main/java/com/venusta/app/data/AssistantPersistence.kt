package com.venusta.app.data

import android.content.Context
import androidx.room.Dao
import androidx.room.Entity
import androidx.room.Index
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.PrimaryKey
import androidx.room.Query

@Entity(tableName = "assistant_conversations", indices = [Index("updatedAtMillis")])
data class AssistantConversationEntity(
    @PrimaryKey val id: String,
    val titleCiphertext: String,
    val createdAtMillis: Long,
    val updatedAtMillis: Long,
    val closedAtMillis: Long? = null
)

@Entity(
    tableName = "assistant_messages",
    indices = [Index(value = ["conversationId", "createdAtMillis"]), Index(value = ["requestId"], unique = true)]
)
data class AssistantMessageEntity(
    @PrimaryKey val id: String,
    val conversationId: String,
    val role: String,
    val contentCiphertext: String,
    val deliveryState: String,
    val requestId: String? = null,
    val createdAtMillis: Long,
    /** The ledger record this message saved, as "KIND:id", so the chat can show and edit it later. */
    val savedRecord: String? = null,
    /** What Undo puts back for this message's change, encrypted; kept until the chat is cleared. */
    val undoCiphertext: String? = null
)

@Entity(
    tableName = "assistant_pending_confirmations",
    indices = [Index(value = ["commandId"], unique = true), Index(value = ["conversationId", "state"])]
)
data class AssistantPendingConfirmationEntity(
    @PrimaryKey val id: String,
    val conversationId: String,
    val commandId: String,
    val toolName: String,
    val argumentsCiphertext: String,
    val previewCiphertext: String,
    val expiresAtMillis: Long,
    val state: String,
    val createdAtMillis: Long
)

@Entity(tableName = "assistant_action_receipts", indices = [Index(value = ["conversationId", "createdAtMillis"])])
data class AssistantActionReceiptEntity(
    @PrimaryKey val commandId: String,
    val conversationId: String,
    val toolName: String,
    val argumentsHash: String,
    val previewCiphertext: String,
    val state: String,
    val resultCiphertext: String,
    val affectedEntityIds: String,
    val reversalCommandId: String? = null,
    val createdAtMillis: Long,
    val updatedAtMillis: Long
)

@Entity(tableName = "journal_entries", indices = [Index(value = ["commandId"], unique = true)])
data class JournalEntryEntity(
    @PrimaryKey val id: String,
    val commandId: String,
    val descriptionCiphertext: String,
    val epochDay: Long,
    val createdAtMillis: Long
)

@Entity(tableName = "journal_postings", indices = [Index("journalEntryId")])
data class JournalPostingEntity(
    @PrimaryKey val id: String,
    val journalEntryId: String,
    val accountRef: String,
    val direction: String,
    val amountMinor: Long
)

@Dao
interface AssistantDao {
    @Insert(onConflict = OnConflictStrategy.REPLACE)
    fun saveConversation(value: AssistantConversationEntity)

    @Query("SELECT * FROM assistant_conversations WHERE closedAtMillis IS NULL ORDER BY updatedAtMillis DESC LIMIT 1")
    fun latestOpenConversation(): AssistantConversationEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    fun saveMessage(value: AssistantMessageEntity)

    @Query("UPDATE assistant_messages SET undoCiphertext = :undoCiphertext WHERE id = :id")
    fun updateUndo(id: String, undoCiphertext: String)

    @Query("SELECT * FROM assistant_messages WHERE conversationId = :conversationId ORDER BY createdAtMillis ASC")
    fun messages(conversationId: String): List<AssistantMessageEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    fun savePending(value: AssistantPendingConfirmationEntity)

    @Query("SELECT * FROM assistant_pending_confirmations WHERE id = :id LIMIT 1")
    fun pending(id: String): AssistantPendingConfirmationEntity?

    @Query("SELECT * FROM assistant_pending_confirmations WHERE conversationId = :conversationId AND state = 'AWAITING_CONFIRMATION' ORDER BY createdAtMillis DESC LIMIT 1")
    fun activePending(conversationId: String): AssistantPendingConfirmationEntity?

    @Query("UPDATE assistant_pending_confirmations SET state = :state WHERE id = :id")
    fun updatePendingState(id: String, state: String)

    @Insert(onConflict = OnConflictStrategy.ABORT)
    fun insertReceipt(value: AssistantActionReceiptEntity)

    @Query("SELECT * FROM assistant_action_receipts WHERE commandId = :commandId LIMIT 1")
    fun receipt(commandId: String): AssistantActionReceiptEntity?

    @Insert(onConflict = OnConflictStrategy.ABORT)
    fun insertJournalEntry(value: JournalEntryEntity)

    @Insert(onConflict = OnConflictStrategy.ABORT)
    fun insertJournalPostings(values: List<JournalPostingEntity>)

    @Query("UPDATE assistant_conversations SET closedAtMillis = :closedAt, updatedAtMillis = :closedAt WHERE id = :conversationId")
    fun closeConversation(conversationId: String, closedAt: Long)

    @Query("DELETE FROM assistant_messages WHERE conversationId = :conversationId")
    fun deleteMessages(conversationId: String)

    @Query("DELETE FROM assistant_pending_confirmations WHERE conversationId = :conversationId")
    fun deletePending(conversationId: String)
}

data class StoredAssistantMessage(val id: String, val role: String, val content: String, val state: String, val createdAtMillis: Long, val savedRecord: String? = null, val undo: String? = null)
data class StoredPendingConfirmation(val id: String, val conversationId: String, val commandId: String, val toolName: String, val argumentsJson: String, val preview: String, val expiresAtMillis: Long)

data class AssistantJournalPostingDraft(
    val accountRef: String,
    val direction: String,
    val amountMinor: Long
)

data class AssistantCommandSpec(
    val commandId: String,
    val conversationId: String,
    val pendingConfirmationId: String,
    val toolName: String,
    val argumentsHash: String,
    val preview: String,
    val resultJson: String,
    val affectedEntityIds: List<String>,
    val journalDescription: String,
    val journalEpochDay: Long,
    val postings: List<AssistantJournalPostingDraft>
)

data class AssistantCommandReceipt(
    val commandId: String,
    val resultJson: String,
    val affectedEntityIds: List<String>,
    val duplicate: Boolean
)

internal fun validateAssistantJournal(postings: List<AssistantJournalPostingDraft>) {
    require(postings.all { it.amountMinor > 0L && it.direction in setOf("DEBIT", "CREDIT") }) {
        "Journal postings must use positive minor-unit amounts and valid directions"
    }
    val debits = postings.filter { it.direction == "DEBIT" }.sumOf { it.amountMinor }
    val credits = postings.filter { it.direction == "CREDIT" }.sumOf { it.amountMinor }
    require(debits == credits) { "Journal is unbalanced" }
}

class AssistantLocalStore(context: Context) {
    private val database = FinanceDatabase.get(context)
    private val dao = database.assistant()
    private val cipher = LocalCipher()

    fun openConversation(id: String, title: String, now: Long) {
        dao.saveConversation(AssistantConversationEntity(id, cipher.encrypt(title.take(120)), now, now))
    }

    fun latestConversationId(): String? = dao.latestOpenConversation()?.id

    fun saveMessage(id: String, conversationId: String, role: String, content: String, state: String, requestId: String?, now: Long, savedRecord: String? = null, undo: String? = null) {
        dao.saveMessage(AssistantMessageEntity(id, conversationId, role, cipher.encrypt(content.take(20_000)), state, requestId, now, savedRecord, undo?.let(cipher::encrypt)))
        dao.latestOpenConversation()?.takeIf { it.id == conversationId }?.let { dao.saveConversation(it.copy(updatedAtMillis = now)) }
    }

    fun messages(conversationId: String): List<StoredAssistantMessage> = dao.messages(conversationId).map {
        StoredAssistantMessage(it.id, it.role, cipher.decrypt(it.contentCiphertext), it.deliveryState, it.createdAtMillis, it.savedRecord,
            it.undoCiphertext?.let { value -> runCatching { cipher.decrypt(value) }.getOrNull() })
    }

    fun savePending(id: String, conversationId: String, commandId: String, toolName: String, argumentsJson: String, preview: String, expiresAt: Long, now: Long) {
        dao.savePending(AssistantPendingConfirmationEntity(id, conversationId, commandId, toolName, cipher.encrypt(argumentsJson), cipher.encrypt(preview), expiresAt, "AWAITING_CONFIRMATION", now))
    }

    fun pending(id: String): StoredPendingConfirmation? = dao.pending(id)?.takeIf { it.state == "AWAITING_CONFIRMATION" }?.let {
        StoredPendingConfirmation(it.id, it.conversationId, it.commandId, it.toolName, cipher.decrypt(it.argumentsCiphertext), cipher.decrypt(it.previewCiphertext), it.expiresAtMillis)
    }

    fun activePending(conversationId: String): StoredPendingConfirmation? = dao.activePending(conversationId)?.let {
        StoredPendingConfirmation(it.id, it.conversationId, it.commandId, it.toolName, cipher.decrypt(it.argumentsCiphertext), cipher.decrypt(it.previewCiphertext), it.expiresAtMillis)
    }

    fun setPendingState(id: String, state: String) = dao.updatePendingState(id, state)

    /** Marks a message's change as undone, so its Undo button turns into "Undone". */
    fun saveUndo(messageId: String, undo: String) = dao.updateUndo(messageId, cipher.encrypt(undo))

    fun closeAndClear(conversationId: String, now: Long) {
        database.runInTransaction {
            dao.deleteMessages(conversationId)
            dao.deletePending(conversationId)
            dao.closeConversation(conversationId, now)
        }
    }
}
