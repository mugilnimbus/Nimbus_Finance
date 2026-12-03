package com.nimbus.finance.domain

import kotlinx.serialization.Serializable

@Serializable
enum class CategoryKind { INCOME, EXPENSE }

@Serializable
data class CategoryRecord(
    val id: CanonicalId,
    val bookId: CanonicalId,
    val ledgerAccountId: CanonicalId,
    val kind: CategoryKind,
    val name: String,
    val semanticKey: String? = null,
    val active: Boolean = true
) {
    init {
        require(name.isNotBlank() && name.length <= 80) { "category name is required" }
        require(semanticKey == null || semanticKey.matches(Regex("[a-z][a-z0-9_.-]{0,79}"))) {
            "category semantic key is invalid"
        }
    }
}

@Serializable
enum class CanonicalAccountType {
    BANK, CASH, SAVINGS, CREDIT_CARD, DIGITAL_WALLET, INVESTMENT, RECEIVABLE, PAYABLE, OTHER
}

@Serializable
enum class CanonicalAccountNature { ASSET, LIABILITY }

@Serializable
enum class CanonicalAccountLiquidity { LIQUID, NON_LIQUID }

@Serializable
data class FinancialAccountRecord(
    val id: CanonicalId,
    val bookId: CanonicalId,
    val ledgerAccountId: CanonicalId,
    val name: String,
    val type: CanonicalAccountType,
    val nature: CanonicalAccountNature,
    val liquidity: CanonicalAccountLiquidity,
    val currency: CurrencyUnit,
    val openedEpochDay: Long,
    val archivedAtEpochMillis: Long? = null
) {
    init {
        require(name.isNotBlank() && name.length <= 120) { "financial account name is required" }
        if (type == CanonicalAccountType.CREDIT_CARD) {
            require(nature == CanonicalAccountNature.LIABILITY) { "credit cards must be liability accounts" }
            require(liquidity == CanonicalAccountLiquidity.NON_LIQUID) { "credit cards are not available cash" }
        }
    }
}

@Serializable
enum class CounterpartyType { PERSON, MERCHANT, EMPLOYER, LENDER, BORROWER, ORGANIZATION, GOVERNMENT, OTHER }

@Serializable
data class CounterpartyRecord(
    val id: CanonicalId,
    val scope: ScopeRef,
    val type: CounterpartyType,
    val displayName: String,
    val normalizedSearchName: String,
    val active: Boolean = true
) {
    init {
        require(displayName.isNotBlank() && displayName.length <= 160) { "counterparty name is required" }
        require(normalizedSearchName.isNotBlank() && normalizedSearchName.length <= 200) { "normalized counterparty name is required" }
    }
}

@Serializable
data class ExpenseSetRecord(
    val id: CanonicalId,
    val bookId: CanonicalId,
    val name: String,
    val description: String = "",
    val active: Boolean = true
) {
    init {
        require(name.isNotBlank() && name.length <= 120) { "expense-set name is required" }
        require(description.length <= 1_000) { "expense-set description is too long" }
    }
}

@Serializable
enum class TransactionDirection { INCOME, EXPENSE }

@Serializable
data class TransactionAllocationRecord(
    val id: CanonicalId,
    val transactionId: CanonicalId,
    val position: Int,
    val categoryId: CanonicalId,
    val amount: Money,
    val description: String = ""
) {
    init {
        require(position >= 0) { "allocation position cannot be negative" }
        require(amount.minor > 0L) { "allocation amount must be positive" }
        require(description.length <= 160) { "allocation description is too long" }
    }
}

@Serializable
data class TransactionRecord(
    val id: CanonicalId,
    val bookId: CanonicalId,
    val accountId: CanonicalId,
    val direction: TransactionDirection,
    val amount: Money,
    val moment: BusinessMoment,
    val journalEntryId: CanonicalId,
    val categoryId: CanonicalId? = null,
    val counterpartyId: CanonicalId? = null,
    val merchant: String = "",
    val paymentMethod: String = "",
    val note: String = "",
    val expenseSetId: CanonicalId? = null,
    val scheduleOccurrenceId: CanonicalId? = null,
    val allocations: List<TransactionAllocationRecord> = emptyList(),
    val reversedByTransactionId: CanonicalId? = null
) {
    init {
        require(amount.minor > 0L) { "transaction amount must be positive" }
        require(merchant.length <= 160 && paymentMethod.length <= 80 && note.length <= 2_000) {
            "transaction text exceeds its bound"
        }
        require(allocations.all { it.transactionId == id }) { "allocations must reference their parent transaction" }
        require(allocations.map { it.id }.distinct().size == allocations.size) { "allocation IDs must be unique" }
        require(allocations.map { it.position }.distinct().size == allocations.size) { "allocation positions must be unique" }
        require(allocations.all { it.amount.currency == amount.currency }) { "allocation currency must match transaction" }
        if (allocations.isEmpty()) {
            require(categoryId != null) { "an unallocated transaction requires a category" }
        } else {
            val allocated = allocations.fold(0L) { total, item -> Math.addExact(total, item.amount.minor) }
            require(allocated == amount.minor) { "transaction allocations must exactly equal the parent amount" }
        }
    }
}

@Serializable
data class TransferRecord(
    val id: CanonicalId,
    val bookId: CanonicalId,
    val fromAccountId: CanonicalId,
    val toAccountId: CanonicalId,
    val amount: Money,
    val moment: BusinessMoment,
    val journalEntryId: CanonicalId,
    val note: String = ""
) {
    init {
        require(fromAccountId != toAccountId) { "transfer accounts must be different" }
        require(amount.minor > 0L) { "transfer amount must be positive" }
        require(note.length <= 2_000) { "transfer note is too long" }
    }
}

@Serializable
enum class BudgetCycle { WEEKLY, MONTHLY, PERSONAL_CYCLE, YEARLY, CUSTOM }

@Serializable
data class BudgetRecord(
    val id: CanonicalId,
    val bookId: CanonicalId,
    val categoryId: CanonicalId,
    val limit: Money,
    val cycle: BudgetCycle,
    val activeFromEpochDay: Long,
    val activeUntilEpochDay: Long? = null,
    val active: Boolean = true
) {
    init {
        require(limit.minor > 0L) { "budget limit must be positive" }
        require(activeUntilEpochDay == null || activeUntilEpochDay >= activeFromEpochDay) { "budget date range is invalid" }
    }
}

@Serializable
enum class LoanDirection { BORROWED, LENT }

@Serializable
enum class LoanPurpose { CASH, VEHICLE, PROPERTY, PRODUCT, EDUCATION, BUSINESS, OTHER }

@Serializable
enum class LoanRateMode { FIXED, DERIVED, VARIABLE, INTEREST_FREE }

@Serializable
enum class LoanPlanType { ONE_TIME, FIXED_PAYMENT, EMI, CUSTOM }

@Serializable
enum class LoanStatus { ACTIVE, SETTLED, DEFAULTED, CANCELLED }

@Serializable
data class LoanContractRecord(
    val id: CanonicalId,
    val bookId: CanonicalId,
    val counterpartyId: CanonicalId,
    val direction: LoanDirection,
    val purpose: LoanPurpose,
    val principal: Money,
    val fundingAccountId: CanonicalId?,
    val startEpochDay: Long,
    val rateMode: LoanRateMode,
    val annualRateBps: Int,
    val planType: LoanPlanType,
    val termMonths: Int? = null,
    val regularPayment: Money? = null,
    val firstDueEpochDay: Long? = null,
    val reconciliationBalance: Money? = null,
    val reconciliationEpochDay: Long? = null,
    val status: LoanStatus = LoanStatus.ACTIVE
) {
    init {
        require(principal.minor > 0L) { "loan principal must be positive" }
        require(annualRateBps in 0..1_000_000) { "annual rate is outside the supported range" }
        require(termMonths == null || termMonths > 0) { "loan term must be positive" }
        require(regularPayment == null || regularPayment.minor > 0L) { "regular payment must be positive" }
        require(regularPayment == null || regularPayment.currency == principal.currency) { "loan payment currency must match principal" }
        require(reconciliationBalance == null || reconciliationBalance.currency == principal.currency) { "reconciliation currency must match principal" }
        require((reconciliationBalance == null) == (reconciliationEpochDay == null)) {
            "reconciliation balance and date must be supplied together"
        }
    }
}

@Serializable
data class LoanPaymentRecord(
    val id: CanonicalId,
    val loanId: CanonicalId,
    val accountId: CanonicalId?,
    val total: Money,
    val principal: Money,
    val interest: Money,
    val moment: BusinessMoment,
    val journalEntryId: CanonicalId?,
    val scheduleOccurrenceId: CanonicalId? = null,
    val affectsCash: Boolean = true
) {
    init {
        require(total.minor > 0L && principal.minor >= 0L && interest.minor >= 0L) { "loan payment components are invalid" }
        require(total.currency == principal.currency && total.currency == interest.currency) { "loan payment currencies must match" }
        require(Math.addExact(principal.minor, interest.minor) == total.minor) { "principal plus interest must equal payment total" }
        require(!affectsCash || accountId != null) { "a cash-affecting loan payment requires an account" }
        require(!affectsCash || journalEntryId != null) { "a cash-affecting loan payment requires a journal entry" }
    }
}

@Serializable
enum class ScheduleKind { SUBSCRIPTION, UTILITY_BILL, INSURANCE, RENT, MEMBERSHIP, LOAN_PAYMENT, TAX, INCOME, OTHER }

@Serializable
enum class RecurrenceUnit { DAY, WEEK, MONTH, YEAR }

@Serializable
data class RecurrenceRule(
    val interval: Int,
    val unit: RecurrenceUnit,
    val anchorEpochDay: Long,
    val endEpochDay: Long? = null
) {
    init {
        require(interval in 1..10_000) { "recurrence interval is invalid" }
        require(endEpochDay == null || endEpochDay >= anchorEpochDay) { "recurrence end precedes its anchor" }
    }
}

@Serializable
data class PaymentScheduleRecord(
    val id: CanonicalId,
    val bookId: CanonicalId,
    val kind: ScheduleKind,
    val title: String,
    val expectedAmount: Money,
    val defaultAccountId: CanonicalId?,
    val defaultCategoryId: CanonicalId?,
    val counterpartyId: CanonicalId?,
    val recurrence: RecurrenceRule,
    val reminderDaysBefore: Int,
    val active: Boolean = true
) {
    init {
        require(title.isNotBlank() && title.length <= 160) { "schedule title is required" }
        require(expectedAmount.minor > 0L) { "scheduled amount must be positive" }
        require(reminderDaysBefore in 0..365) { "schedule reminder is invalid" }
    }
}

@Serializable
enum class ScheduleOccurrenceStatus { DUE, PAID, SKIPPED, CANCELLED }

@Serializable
data class ScheduleOccurrenceRecord(
    val id: CanonicalId,
    val scheduleId: CanonicalId,
    val dueEpochDay: Long,
    val expectedAmount: Money,
    val status: ScheduleOccurrenceStatus,
    val linkedTransactionId: CanonicalId? = null,
    val linkedLoanPaymentId: CanonicalId? = null,
    val completedAtEpochMillis: Long? = null
) {
    init {
        require(expectedAmount.minor > 0L) { "occurrence amount must be positive" }
        if (status == ScheduleOccurrenceStatus.PAID) {
            require(linkedTransactionId != null || linkedLoanPaymentId != null) { "a paid occurrence requires its posted payment" }
            require(completedAtEpochMillis != null) { "a paid occurrence requires a completion instant" }
        } else {
            require(linkedTransactionId == null && linkedLoanPaymentId == null) { "an unpaid occurrence cannot link a payment" }
        }
    }
}

@Serializable
enum class MinimumPaymentKind { FIXED, PERCENTAGE, GREATER_OF_FIXED_OR_PERCENTAGE, FULL_BALANCE }

@Serializable
data class CreditCardProfileRecord(
    val accountId: CanonicalId,
    val creditLimit: Money?,
    val statementDay: Int?,
    val paymentDueDay: Int?,
    val annualRateBps: Int?,
    val minimumPaymentKind: MinimumPaymentKind? = null,
    val minimumPaymentFixed: Money? = null,
    val minimumPaymentBps: Int? = null,
    val gracePeriodDays: Int? = null
) {
    init {
        require(statementDay == null || statementDay in 1..31) { "statement day is invalid" }
        require(paymentDueDay == null || paymentDueDay in 1..31) { "payment due day is invalid" }
        require(annualRateBps == null || annualRateBps in 0..1_000_000) { "card annual rate is invalid" }
        require(minimumPaymentBps == null || minimumPaymentBps in 0..10_000) { "minimum payment rate is invalid" }
        require(gracePeriodDays == null || gracePeriodDays in 0..365) { "card grace period is invalid" }
        require(creditLimit == null || creditLimit.minor > 0L) { "credit limit must be positive" }
        require(minimumPaymentFixed == null || minimumPaymentFixed.minor > 0L) { "fixed minimum payment must be positive" }
        require(creditLimit == null || minimumPaymentFixed == null || creditLimit.currency == minimumPaymentFixed.currency) {
            "card limits and payment rules must use one currency"
        }
    }
}

@Serializable
enum class InvestmentKind { PASSIVE, BUSINESS }

@Serializable
enum class InvestmentLedgerScope { WHOLE_ENTITY, OWNERS_SHARE }

@Serializable
enum class InvestmentStatus { ACTIVE, EXITED, ARCHIVED }

@Serializable
data class InvestmentRecord(
    val id: CanonicalId,
    val personalBookId: CanonicalId,
    val businessBookId: CanonicalId?,
    val name: String,
    val kind: InvestmentKind,
    val ownershipBps: Int,
    val ledgerScope: InvestmentLedgerScope,
    val startEpochDay: Long,
    val status: InvestmentStatus = InvestmentStatus.ACTIVE
) {
    init {
        require(name.isNotBlank() && name.length <= 160) { "investment name is required" }
        require(ownershipBps in 1..10_000) { "investment ownership must be between 0.01% and 100%" }
        require((kind == InvestmentKind.BUSINESS) == (businessBookId != null)) { "business investments require a business book" }
    }
}

@Serializable
data class InvestmentValuationRecord(
    val id: CanonicalId,
    val investmentId: CanonicalId,
    val effectiveEpochDay: Long,
    val stakeValue: Money,
    val source: String = "",
    val note: String = ""
) {
    init {
        require(stakeValue.minor >= 0L) { "investment valuation cannot be negative" }
        require(source.length <= 120 && note.length <= 2_000) { "valuation text exceeds its bound" }
    }
}

@Serializable
enum class InvestmentEntryType {
    CONTRIBUTION, PURCHASE, SALE, DIVIDEND, DISTRIBUTION, OWNER_SALARY,
    BUSINESS_INCOME, BUSINESS_EXPENSE, FEE, WITHDRAWAL, ADJUSTMENT
}

@Serializable
data class InvestmentEntryRecord(
    val id: CanonicalId,
    val investmentId: CanonicalId,
    val type: InvestmentEntryType,
    val amount: Money,
    val moment: BusinessMoment,
    val personalAccountId: CanonicalId? = null,
    val businessAccountId: CanonicalId? = null,
    val categoryId: CanonicalId? = null,
    val journalEntryIds: List<CanonicalId>,
    val crossBookLinkId: CanonicalId? = null,
    val note: String = ""
) {
    init {
        require(amount.minor > 0L) { "investment entry amount must be positive" }
        require(journalEntryIds.isNotEmpty() && journalEntryIds.distinct().size == journalEntryIds.size) {
            "investment entries require unique journal evidence"
        }
        require(note.length <= 2_000) { "investment entry note is too long" }
    }
}

@Serializable
enum class GroupMemberRole { OWNER, ADMIN, MEMBER }

@Serializable
data class FinanceGroupRecord(
    val id: CanonicalId,
    val bookId: CanonicalId,
    val name: String,
    val baseCurrency: CurrencyUnit,
    val active: Boolean = true
) {
    init {
        require(name.isNotBlank() && name.length <= 120) { "group name is required" }
    }
}

@Serializable
data class GroupMemberRecord(
    val id: CanonicalId,
    val groupId: CanonicalId,
    val userId: CanonicalId,
    val role: GroupMemberRole,
    val displayName: String,
    val joinedAtEpochMillis: Long,
    val leftAtEpochMillis: Long? = null
) {
    init {
        require(displayName.isNotBlank() && displayName.length <= 120) { "group member display name is required" }
    }
}

@Serializable
data class SharedSplitRecord(
    val id: CanonicalId,
    val sharedEntryId: CanonicalId,
    val memberId: CanonicalId,
    val amount: Money
) {
    init {
        require(amount.minor >= 0L) { "shared split cannot be negative" }
    }
}

@Serializable
data class SharedEntryRecord(
    val id: CanonicalId,
    val groupId: CanonicalId,
    val direction: TransactionDirection,
    val payerMemberId: CanonicalId,
    val amount: Money,
    val categoryId: CanonicalId,
    val moment: BusinessMoment,
    val journalEntryId: CanonicalId,
    val splits: List<SharedSplitRecord>,
    val title: String,
    val note: String = ""
) {
    init {
        require(amount.minor > 0L) { "shared entry amount must be positive" }
        require(title.isNotBlank() && title.length <= 160 && note.length <= 2_000) { "shared entry text is invalid" }
        require(splits.isNotEmpty() && splits.all { it.sharedEntryId == id }) { "shared entry requires linked splits" }
        require(splits.map { it.memberId }.distinct().size == splits.size) { "a group member may appear only once in a split" }
        require(splits.all { it.amount.currency == amount.currency }) { "split currency must match shared entry" }
        require(splits.fold(0L) { total, split -> Math.addExact(total, split.amount.minor) } == amount.minor) {
            "shared splits must exactly equal the parent amount"
        }
    }
}

@Serializable
data class SettlementRecord(
    val id: CanonicalId,
    val groupId: CanonicalId,
    val fromMemberId: CanonicalId,
    val toMemberId: CanonicalId,
    val amount: Money,
    val moment: BusinessMoment,
    val groupJournalEntryId: CanonicalId,
    val personalJournalEntryId: CanonicalId? = null
) {
    init {
        require(fromMemberId != toMemberId) { "settlement members must be different" }
        require(amount.minor > 0L) { "settlement amount must be positive" }
    }
}

/** Bytes are encrypted files/objects; only immutable metadata belongs in finance rows. */
@Serializable
data class AttachmentMetadataRecord(
    val id: CanonicalId,
    val scope: ScopeRef,
    val ownerType: String,
    val ownerId: CanonicalId,
    val fileName: String,
    val mimeType: String,
    val sizeBytes: Long,
    val sha256Hex: String,
    val storageKey: String,
    val encryptionVersion: Int
) {
    init {
        require(ownerType.matches(Regex("[A-Z][A-Z0-9_]{0,63}"))) { "attachment owner type is invalid" }
        require(fileName.isNotBlank() && fileName.length <= 240) { "attachment filename is invalid" }
        require(mimeType.isNotBlank() && mimeType.length <= 120) { "attachment MIME type is invalid" }
        require(sizeBytes in 1..5L * 1024L * 1024L) { "attachment size is outside the supported limit" }
        require(sha256Hex.matches(Regex("[0-9a-f]{64}"))) { "attachment SHA-256 is invalid" }
        require(storageKey.isNotBlank() && storageKey.length <= 500) { "attachment storage key is invalid" }
        require(encryptionVersion > 0) { "attachment encryption version is invalid" }
    }
}

@Serializable
enum class ObligationKind { LOAN, CREDIT_CARD, SUBSCRIPTION, SCHEDULE, GROUP_PAYABLE, TAX, OTHER }

@Serializable
data class UpcomingObligation(
    val id: CanonicalId,
    val kind: ObligationKind,
    val title: String,
    val dueEpochDay: Long,
    val amount: Money,
    val incoming: Boolean,
    val sourceId: CanonicalId
) {
    init {
        require(title.isNotBlank() && amount.minor > 0L) { "upcoming obligation is invalid" }
    }
}

/** Stable read model for Home and the assistant's current-status tool. */
@Serializable
data class CurrentFinancialStatus(
    val asOfEpochDay: Long,
    val cycleStartEpochDay: Long,
    val cycleEndInclusiveEpochDay: Long,
    val overallAvailable: Money,
    val personalEconomicPosition: Money,
    val owedToUser: Money,
    val owedByUser: Money,
    val lifetimeIncome: Money,
    val cycleIncome: Money,
    val cycleEconomicSpending: Money,
    val cycleAccountOut: Money,
    val paidSoFar: Money,
    val loanPaymentsDue: Money,
    val schedulesDue: Money,
    val groupPayablesDue: Money,
    val stillDue: Money,
    val expectedOutgo: Money,
    val availableAfterCommitments: Money,
    val upcoming: List<UpcomingObligation>
) {
    init {
        val money = listOf(
            overallAvailable, personalEconomicPosition, owedToUser, owedByUser, lifetimeIncome, cycleIncome,
            cycleEconomicSpending, cycleAccountOut, paidSoFar, loanPaymentsDue, schedulesDue,
            groupPayablesDue, stillDue, expectedOutgo, availableAfterCommitments
        )
        require(money.map { it.currency }.distinct().size == 1) { "one status snapshot must use one currency" }
        require(cycleStartEpochDay <= asOfEpochDay && asOfEpochDay <= cycleEndInclusiveEpochDay) { "status as-of date is outside its cycle" }
        require(listOf(owedToUser, owedByUser, lifetimeIncome, cycleIncome, cycleEconomicSpending, cycleAccountOut, paidSoFar,
            loanPaymentsDue, schedulesDue, groupPayablesDue, stillDue, expectedOutgo).all { it.minor >= 0L }) {
            "status magnitude fields cannot be negative"
        }
        require(Math.addExact(paidSoFar.minor, stillDue.minor) == expectedOutgo.minor) {
            "expected outgo must equal paid plus still due"
        }
        require(Math.subtractExact(overallAvailable.minor, stillDue.minor) == availableAfterCommitments.minor) {
            "available after commitments must equal overall available minus still due"
        }
    }
}
