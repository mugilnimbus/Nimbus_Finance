package com.nimbus.finance.domain

import kotlinx.serialization.Serializable
import java.util.UUID

@JvmInline
@Serializable
value class CanonicalId(val value: String) {
    init {
        require(runCatching { UUID.fromString(value) }.isSuccess) { "canonical IDs must be UUIDs" }
    }

    override fun toString(): String = value
}

@Serializable
enum class ScopeType { PERSONAL, GROUP, BUSINESS }

@Serializable
data class ScopeRef(val type: ScopeType, val id: CanonicalId)

@Serializable
enum class LedgerBookType { PERSONAL, GROUP, BUSINESS }

@Serializable
data class LedgerBook(
    val id: CanonicalId,
    val type: LedgerBookType,
    val ownerScope: ScopeRef,
    val name: String,
    val baseCurrency: CurrencyUnit,
    val active: Boolean = true
) {
    init {
        require(name.isNotBlank() && name.length <= 120) { "book name is required" }
        require(
            (type == LedgerBookType.PERSONAL && ownerScope.type == ScopeType.PERSONAL) ||
                (type == LedgerBookType.GROUP && ownerScope.type == ScopeType.GROUP) ||
                (type == LedgerBookType.BUSINESS && ownerScope.type == ScopeType.BUSINESS)
        ) { "book type and ownership scope must agree" }
    }
}

@Serializable
enum class LedgerAccountClass { ASSET, LIABILITY, EQUITY, INCOME, EXPENSE }

@Serializable
enum class LedgerAccountSubtype {
    BANK, CASH, SAVINGS, DIGITAL_WALLET, CREDIT_CARD,
    ACCOUNTS_RECEIVABLE, ACCOUNTS_PAYABLE, LOAN_RECEIVABLE, LOAN_PAYABLE,
    INVESTMENT_COST_BASIS, FIXED_ASSET, BUSINESS_ASSET, BUSINESS_LIABILITY,
    CATEGORY_INCOME, CATEGORY_EXPENSE, OPENING_EQUITY, RETAINED_EARNINGS,
    REALISED_GAIN, REALISED_LOSS, INTER_BOOK_CLEARING, FX_CLEARING, OTHER
}

@Serializable
data class LedgerAccount(
    val id: CanonicalId,
    val bookId: CanonicalId,
    val code: String,
    val name: String,
    val accountClass: LedgerAccountClass,
    val subtype: LedgerAccountSubtype,
    val currency: CurrencyUnit,
    val active: Boolean = true
) {
    init {
        require(code.matches(Regex("[A-Z0-9][A-Z0-9_.-]{0,63}"))) { "ledger account code is invalid" }
        require(name.isNotBlank() && name.length <= 120) { "ledger account name is required" }
    }

    /** Converts debit-positive postings into the account's normal positive balance. */
    fun normalBalance(debitPositiveMinor: Long): Long = when (accountClass) {
        LedgerAccountClass.ASSET, LedgerAccountClass.EXPENSE -> debitPositiveMinor
        LedgerAccountClass.LIABILITY, LedgerAccountClass.EQUITY, LedgerAccountClass.INCOME ->
            Math.negateExact(debitPositiveMinor)
    }
}

@Serializable
data class BusinessMoment(
    val epochDay: Long,
    val minuteOfDay: Int? = null,
    val recordedAtEpochMillis: Long,
    val zoneId: String
) {
    init {
        require(minuteOfDay == null || minuteOfDay in 0..1439) { "minuteOfDay must be between 0 and 1439" }
        require(zoneId.isNotBlank() && zoneId.length <= 80) { "zoneId is required" }
    }
}

@Serializable
enum class JournalSourceType {
    OPENING_BALANCE, TRANSACTION, TRANSFER, LOAN_ORIGINATION, LOAN_PAYMENT,
    CREDIT_CARD_PURCHASE, CREDIT_CARD_PAYMENT, SCHEDULED_PAYMENT,
    GROUP_ENTRY, GROUP_SETTLEMENT, INVESTMENT, BUSINESS_OPERATION,
    ADJUSTMENT, REVERSAL
}

/** Debit is positive and credit is negative. */
@Serializable
data class JournalPostingDraft(
    val id: CanonicalId,
    val accountId: CanonicalId,
    val amount: Money,
    val categoryId: CanonicalId? = null,
    val counterpartyId: CanonicalId? = null,
    val dimensionRefs: Map<String, CanonicalId> = emptyMap()
) {
    init {
        require(amount.minor != 0L) { "zero journal postings are forbidden" }
        require(dimensionRefs.keys.all { it.matches(Regex("[a-z][a-z0-9_]{0,39}")) }) {
            "posting dimension keys must be stable lower-snake-case codes"
        }
    }
}

@Serializable
data class JournalDraft(
    val id: CanonicalId,
    val bookId: CanonicalId,
    val moment: BusinessMoment,
    val description: String,
    val sourceType: JournalSourceType,
    val sourceId: CanonicalId,
    val postings: List<JournalPostingDraft>,
    val reversesEntryId: CanonicalId? = null
) {
    init {
        require(description.isNotBlank() && description.length <= 240) { "journal description is required" }
        require(postings.size >= 2) { "a journal entry needs at least two postings" }
        require(postings.map { it.id }.distinct().size == postings.size) { "posting IDs must be unique" }
    }

    fun validate(accounts: Map<CanonicalId, LedgerAccount>) {
        postings.forEach { posting ->
            val account = accounts[posting.accountId] ?: error("posting account does not exist")
            require(account.bookId == bookId) { "a journal entry cannot cross accounting books" }
            require(account.currency == posting.amount.currency) { "posting currency must match its account" }
        }
        val totals = MoneyBag.of(postings.map { it.amount })
        require(totals.isZero()) { "journal postings must balance independently in every currency" }
    }

    fun post(accounts: Map<CanonicalId, LedgerAccount>, postedAtEpochMillis: Long): PostedJournalEntry {
        validate(accounts)
        return PostedJournalEntry(
            id = id,
            bookId = bookId,
            moment = moment,
            description = description,
            sourceType = sourceType,
            sourceId = sourceId,
            postings = postings.map {
                JournalPosting(it.id, id, it.accountId, it.amount, it.categoryId, it.counterpartyId, it.dimensionRefs)
            },
            postedAtEpochMillis = postedAtEpochMillis,
            reversesEntryId = reversesEntryId
        )
    }
}

@Serializable
data class JournalPosting(
    val id: CanonicalId,
    val journalEntryId: CanonicalId,
    val accountId: CanonicalId,
    val amount: Money,
    val categoryId: CanonicalId? = null,
    val counterpartyId: CanonicalId? = null,
    val dimensionRefs: Map<String, CanonicalId> = emptyMap()
)

@Serializable
data class PostedJournalEntry(
    val id: CanonicalId,
    val bookId: CanonicalId,
    val moment: BusinessMoment,
    val description: String,
    val sourceType: JournalSourceType,
    val sourceId: CanonicalId,
    val postings: List<JournalPosting>,
    val postedAtEpochMillis: Long,
    val reversesEntryId: CanonicalId? = null,
    val reversedByEntryId: CanonicalId? = null
) {
    fun reversal(
        newEntryId: CanonicalId,
        newSourceId: CanonicalId,
        newPostingIds: List<CanonicalId>,
        moment: BusinessMoment,
        description: String = "Reversal: ${this.description}"
    ): JournalDraft {
        require(reversedByEntryId == null) { "a posted entry can be reversed only once" }
        require(newPostingIds.size == postings.size) { "one reversal posting ID is required per original posting" }
        return JournalDraft(
            id = newEntryId,
            bookId = bookId,
            moment = moment,
            description = description,
            sourceType = JournalSourceType.REVERSAL,
            sourceId = newSourceId,
            postings = postings.zip(newPostingIds).map { (posting, id) ->
                JournalPostingDraft(
                    id = id,
                    accountId = posting.accountId,
                    amount = -posting.amount,
                    categoryId = posting.categoryId,
                    counterpartyId = posting.counterpartyId,
                    dimensionRefs = posting.dimensionRefs
                )
            },
            reversesEntryId = id
        )
    }
}

/** Correlates separately balanced entries when value crosses accounting books. */
@Serializable
data class CrossBookJournalLink(
    val id: CanonicalId,
    val correlationType: String,
    val sourceEntityId: CanonicalId,
    val fromJournalEntryId: CanonicalId,
    val toJournalEntryId: CanonicalId
) {
    init {
        require(correlationType.matches(Regex("[A-Z][A-Z0-9_]{0,63}"))) { "cross-book correlation type is invalid" }
        require(fromJournalEntryId != toJournalEntryId) { "cross-book entries must be different" }
    }
}

/** Immutable aggregate used by command handlers and parity tests. */
@Serializable
data class LedgerJournal(
    val books: Map<CanonicalId, LedgerBook>,
    val accounts: Map<CanonicalId, LedgerAccount>,
    val entries: Map<CanonicalId, PostedJournalEntry> = emptyMap()
) {
    fun post(draft: JournalDraft, postedAtEpochMillis: Long): LedgerJournal {
        require(books.containsKey(draft.bookId)) { "journal book does not exist" }
        require(!entries.containsKey(draft.id)) { "journal entry ID already exists" }
        val posted = draft.post(accounts, postedAtEpochMillis)
        return copy(entries = entries + (posted.id to posted))
    }

    fun reverse(originalId: CanonicalId, reversal: JournalDraft, postedAtEpochMillis: Long): LedgerJournal {
        val original = entries[originalId] ?: error("journal entry does not exist")
        require(original.reversedByEntryId == null) { "journal entry is already reversed" }
        require(reversal.reversesEntryId == originalId) { "reversal must link to the original entry" }
        val posted = reversal.post(accounts, postedAtEpochMillis)
        return copy(entries = entries + (originalId to original.copy(reversedByEntryId = posted.id)) + (posted.id to posted))
    }

    fun accountBalance(accountId: CanonicalId, throughEpochDay: Long = Long.MAX_VALUE): Money {
        val account = accounts[accountId] ?: error("ledger account does not exist")
        val debitPositive = entries.values.asSequence()
            .filter { it.moment.epochDay <= throughEpochDay }
            .flatMap { it.postings.asSequence() }
            .filter { it.accountId == accountId }
            .fold(0L) { total, posting -> Math.addExact(total, posting.amount.minor) }
        return Money(account.normalBalance(debitPositive), account.currency)
    }
}
