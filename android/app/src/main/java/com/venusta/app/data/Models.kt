package com.venusta.app.data

import kotlinx.serialization.Serializable

@Serializable
enum class TransactionType { EXPENSE, INCOME }

@Serializable
data class LedgerCategory(
    val id: String,
    val name: String,
    val type: TransactionType,
    val active: Boolean = true
)

@Serializable
data class EntryAttachment(
    val id: String,
    val fileName: String,
    val mimeType: String,
    val sizeBytes: Long,
    val base64Data: String
)

/** A reporting allocation inside one real payment. Line items never move money
 * independently; their sum explains the parent transaction amount. */
@Serializable
data class TransactionLineItem(
    val id: String,
    val description: String,
    val amountMinor: Long,
    val category: String
)

@Serializable
enum class AppColorTheme(val label: String) {
    VENUS("Venus"),
    AURORA("Aurora"),
    PURPLE("Purple"),
    EMERALD("Emerald"),
    OCEAN("Ocean"),
    SUNSET("Sunset")
}

@Serializable
enum class AppBaseTheme(val label: String) {
    SYSTEM("System default"),
    LIGHT("Pearl (light)"),
    DARK("Night (dark)")
}

@Serializable
enum class FinancialAccountType(val label: String) {
    BANK("Bank account"),
    CASH("Cash"),
    SAVINGS("Savings"),
    CREDIT_CARD("Credit card"),
    DIGITAL_WALLET("Digital wallet"),
    OTHER("Other")
}

@Serializable
enum class AccountNature(val label: String) { ASSET("Asset"), LIABILITY("Liability") }

@Serializable
enum class AccountLiquidity(val label: String) { LIQUID("Available to use"), NON_LIQUID("Not available cash") }

/** A user-owned source of money. Ledger entries store this stable ID, not the editable name. */
@Serializable
data class FinancialAccount(
    val id: String,
    val name: String,
    val type: FinancialAccountType,
    val active: Boolean = true,
    /** Positive opening asset value or positive amount already owed for a liability. */
    val openingBalanceMinor: Long = 0,
    val openingEpochDay: Long? = null,
    val nature: AccountNature = if (type == FinancialAccountType.CREDIT_CARD) AccountNature.LIABILITY else AccountNature.ASSET,
    val liquidity: AccountLiquidity = if (type == FinancialAccountType.CREDIT_CARD) AccountLiquidity.NON_LIQUID else AccountLiquidity.LIQUID
)

@Serializable
data class Transaction(
    val id: String,
    val amountMinor: Long,
    val type: TransactionType,
    val category: String,
    val account: String,
    val epochDay: Long,
    val note: String = "",
    val expenseSetId: String? = null,
    val attachments: List<EntryAttachment> = emptyList(),
    val lineItems: List<TransactionLineItem> = emptyList(),
    val scheduledPaymentId: String? = null,
    val scheduledDueEpochDay: Long? = null,
    /** Optional local transaction time, 0..1439, independent of phone timezone. */
    val minuteOfDay: Int? = null,
    val paymentMethod: String = ""
)

@Serializable
data class Budget(
    val category: String,
    val monthlyLimitMinor: Long
)

@Serializable
data class SharedExpense(
    val id: String,
    val title: String,
    val amountMinor: Long,
    val paidBy: String,
    val participants: List<String>,
    val epochDay: Long,
    val note: String = "",
    val type: TransactionType = TransactionType.EXPENSE,
    val category: String = "Other",
    val account: String = "Bank",
    val attachments: List<EntryAttachment> = emptyList(),
    /** Stable cloud identities; display names remain cached for offline readability. */
    val paidByUserId: String? = null,
    val participantUserIds: List<String> = emptyList()
)

@Serializable
data class ExpenseSet(
    val id: String,
    val name: String,
    val description: String = ""
)

@Serializable
data class AccountTransfer(
    val id: String,
    val amountMinor: Long,
    val fromAccount: String,
    val toAccount: String,
    val epochDay: Long,
    val note: String = ""
)

@Serializable
enum class LoanDirection(val label: String) {
    BORROWED("I borrowed"),
    LENT("I lent")
}

@Serializable
enum class LoanPlanType(val label: String) {
    ONE_TIME("One-time repayment"),
    CUSTOM("Custom repayments"),
    MONTHLY("Stable monthly repayment"),
    EMI("EMI with interest")
}

@Serializable
enum class LoanCashTreatment(val label: String) {
    FULL_HISTORY("Import full cash history"),
    LIABILITY_ONLY("Track remaining debt only"),
    CURRENT_REMAINDER("Add only cash still available")
}

@Serializable
enum class LoanPurpose(val label: String) {
    CASH("Cash loan"),
    VEHICLE("Vehicle finance"),
    PROPERTY("Property / mortgage"),
    PRODUCT("Product EMI"),
    EDUCATION("Education loan"),
    OTHER("Other financed purchase")
}

@Serializable
enum class LoanInterestMode(val label: String) {
    KNOWN_RATE("I know the rate"),
    DERIVED_FROM_PAYMENT("Calculate from payment"),
    VARIABLE_RATE("Variable or changing rate")
}

@Serializable
data class PlannedLoanPayment(
    val id: String,
    val dueEpochDay: Long,
    val amountMinor: Long
)

/**
 * A loan principal is a liability or receivable, never income or spending.
 * Cash moves when the loan starts and when a repayment is recorded. Only the
 * interest part of a repayment contributes to income/expense reports.
 */
@Serializable
data class Loan(
    val id: String,
    val counterparty: String,
    val direction: LoanDirection,
    val principalMinor: Long,
    val account: String,
    val startEpochDay: Long,
    val planType: LoanPlanType = LoanPlanType.ONE_TIME,
    val annualInterestBps: Int = 0,
    val interestMode: LoanInterestMode = LoanInterestMode.KNOWN_RATE,
    val termMonths: Int = 1,
    val dueDay: Int = 1,
    val monthlyPaymentMinor: Long = 0,
    val note: String = "",
    val firstDueEpochDay: Long? = null,
    val reminderDaysBefore: Int = 1,
    val customRepayments: List<PlannedLoanPayment> = emptyList(),
    val cashTreatment: LoanCashTreatment = LoanCashTreatment.FULL_HISTORY,
    val initialCashImpactMinor: Long = principalMinor,
    val reconciledBalanceMinor: Long? = null,
    val reconciledEpochDay: Long? = null,
    val purpose: LoanPurpose = LoanPurpose.CASH,
    val downPaymentMinor: Long = 0,
    /** Signed change to the selected account. Positive adds usable cash; negative removes it. */
    val initialAccountChangeMinor: Long = if (direction == LoanDirection.BORROWED) initialCashImpactMinor else -initialCashImpactMinor
)

@Serializable
enum class InvoiceScanMode(val label: String) {
    ENHANCED_OCR("Enhanced on-device OCR"),
    LOCAL_VISION_AI("Send image to local vision AI")
}

@Serializable
data class HomePanelPreferences(
    val showCashRequirement: Boolean = true,
    val showUpcomingPayments: Boolean = true,
    val showInvestments: Boolean = true,
    val showAccountBalances: Boolean = true,
    val showCreditCards: Boolean = true,
    val showLoans: Boolean = true,
    val showSubscriptions: Boolean = true,
    val showCurrentCycleBudgets: Boolean = true,
    val showSpendingChart: Boolean = true
)

@Serializable
data class PrivacyPreferences(
    val appLockEnabled: Boolean = false,
    val hideInRecents: Boolean = true,
    val blockScreenshots: Boolean = false,
    val relockAfterSeconds: Int = 30
) {
    init { require(relockAfterSeconds in 0..300) }
}

@Serializable
enum class LoanPaymentOrigin { MANUAL, HISTORICAL_RECONCILIATION }

@Serializable
data class LoanPayment(
    val id: String,
    val loanId: String,
    val amountMinor: Long,
    val principalMinor: Long,
    val interestMinor: Long,
    val account: String,
    val epochDay: Long,
    val note: String = "",
    val scheduledDueEpochDay: Long? = null,
    val affectsCashBalance: Boolean = true,
    val origin: LoanPaymentOrigin = LoanPaymentOrigin.MANUAL
)

@Serializable
enum class ScheduleIntervalUnit(val label: String) {
    DAYS("Days"), WEEKS("Weeks"), MONTHS("Months"), YEARS("Years")
}

/** A reminder plan. It changes cash only after the user records it as paid. */
@Serializable
data class ScheduledPayment(
    val id: String,
    val title: String,
    val amountMinor: Long,
    val category: String,
    val account: String,
    val startEpochDay: Long,
    val intervalCount: Int = 1,
    val intervalUnit: ScheduleIntervalUnit = ScheduleIntervalUnit.MONTHS,
    val reminderDaysBefore: Int = 1,
    val note: String = "",
    val active: Boolean = true,
    val lastCompletedDueEpochDay: Long? = null,
    /** Exact paid occurrences. The legacy last-completed value is also honoured during migration. */
    val completedDueEpochDays: List<Long> = emptyList()
)

@Serializable
enum class InvestmentKind(val label: String) {
    PASSIVE("Passive investment"), STARTUP("Startup / small business")
}

@Serializable
enum class BusinessLedgerScope(val label: String) {
    WHOLE_COMPANY("Whole company"), OWNERS_SHARE("Only my share")
}

@Serializable
data class Investment(
    val id: String,
    val name: String,
    val kind: InvestmentKind,
    /** Ownership in basis points: 10,000 = 100%. */
    val ownershipBps: Int = 10_000,
    val startEpochDay: Long,
    val description: String = "",
    val archived: Boolean = false,
    /** Whether startup operating entries represent the whole business or only this owner's portion. */
    val ledgerScope: BusinessLedgerScope = BusinessLedgerScope.WHOLE_COMPANY
)

@Serializable
enum class InvestmentAccountType(val label: String) {
    BANK("Business bank"), CASH("Business cash"), DIGITAL_WALLET("Digital wallet"), OTHER("Other")
}

@Serializable
data class InvestmentAccount(
    val id: String,
    val investmentId: String,
    val name: String,
    val type: InvestmentAccountType,
    val active: Boolean = true
)

@Serializable
enum class InvestmentEntryType(val label: String) {
    CONTRIBUTION("Capital contributed"),
    OPERATING_INCOME("Business income"),
    OPERATING_EXPENSE("Business expense"),
    DIVIDEND("Dividend received"),
    OWNER_SALARY("Salary received"),
    CAPITAL_RETURN("Capital returned"),
    INVESTMENT_SALE("Investment sold"),
    INVESTMENT_FEE("Investment fee"),
    ASSET_PURCHASE("Business asset purchased"),
    ASSET_SALE("Business asset sold"),
    BUSINESS_LOAN_RECEIVED("Business loan received"),
    BUSINESS_LOAN_PAYMENT("Business loan payment"),
    BUSINESS_TRANSFER("Business account transfer")
}

@Serializable
data class InvestmentEntry(
    val id: String,
    val investmentId: String,
    val type: InvestmentEntryType,
    val amountMinor: Long,
    val category: String,
    /** Personal account used only when money crosses the personal/business boundary. */
    val personalAccountId: String? = null,
    val investmentAccountId: String? = null,
    val toInvestmentAccountId: String? = null,
    /** Cost basis disposed or returned; also the disposed asset book value for an asset sale. */
    val basisMinor: Long = 0,
    /** Principal part of a business-loan payment. */
    val principalMinor: Long = 0,
    val counterparty: String = "",
    val epochDay: Long,
    val note: String = "",
    val attachments: List<EntryAttachment> = emptyList()
)

@Serializable
data class InvestmentValuation(
    val id: String,
    val investmentId: String,
    /** The value of this user's stake, not the whole company valuation. */
    val valueMinor: Long,
    val epochDay: Long,
    val note: String = ""
)

@Serializable
data class Settlement(
    val id: String,
    val from: String,
    val to: String,
    val amountMinor: Long,
    val epochDay: Long,
    val fromUserId: String? = null,
    val toUserId: String? = null,
    /** The recorder's own account that paid or received the money. Null keeps the default Bank account. */
    val account: String? = null
)

@Serializable
data class GroupMemberAccount(
    val userId: String,
    val username: String,
    val displayName: String
)

@Serializable
data class FriendGroup(
    val id: String,
    val name: String,
    val members: List<String>,
    val memberAccounts: List<GroupMemberAccount> = emptyList(),
    val expenses: List<SharedExpense> = emptyList(),
    val settlements: List<Settlement> = emptyList()
)

@Serializable
data class FinanceState(
    val schemaVersion: Int = 3,
    val ownerName: String = "You",
    val currencyCode: String = "EUR",
    val monthStartDay: Int = 1,
    val baseTheme: AppBaseTheme = AppBaseTheme.SYSTEM,
    val colorTheme: AppColorTheme = AppColorTheme.VENUS,
    val homePanels: HomePanelPreferences = HomePanelPreferences(),
    val privacy: PrivacyPreferences = PrivacyPreferences(),
    val invoiceScanMode: InvoiceScanMode = InvoiceScanMode.ENHANCED_OCR,
    val financialAccounts: List<FinancialAccount> = defaultFinancialAccounts,
    val transactions: List<Transaction> = emptyList(),
    val categories: List<LedgerCategory> = defaultCategories,
    val budgets: List<Budget> = defaultBudgets,
    val groups: List<FriendGroup> = emptyList(),
    val expenseSets: List<ExpenseSet> = emptyList(),
    val transfers: List<AccountTransfer> = emptyList(),
    val loans: List<Loan> = emptyList(),
    val loanPayments: List<LoanPayment> = emptyList(),
    val scheduledPayments: List<ScheduledPayment> = emptyList(),
    val investments: List<Investment> = emptyList(),
    val investmentAccounts: List<InvestmentAccount> = emptyList(),
    val investmentEntries: List<InvestmentEntry> = emptyList(),
    val investmentValuations: List<InvestmentValuation> = emptyList()
) {
    companion object {
        val defaultFinancialAccounts = listOf(
            FinancialAccount(DEFAULT_BANK_ACCOUNT_ID, "Bank", FinancialAccountType.BANK),
            FinancialAccount(DEFAULT_CASH_ACCOUNT_ID, "Cash", FinancialAccountType.CASH),
            FinancialAccount(DEFAULT_CREDIT_CARD_ACCOUNT_ID, "Credit card", FinancialAccountType.CREDIT_CARD),
            FinancialAccount(DEFAULT_SAVINGS_ACCOUNT_ID, "Savings", FinancialAccountType.SAVINGS)
        )
        val defaultBudgets = listOf(
            Budget("Food", 40_000),
            Budget("Transport", 15_000),
            Budget("Shopping", 20_000)
        )
        val defaultCategories = expenseCategories.map {
            LedgerCategory(java.util.UUID.nameUUIDFromBytes("expense-category:$it".toByteArray()).toString(), it, TransactionType.EXPENSE)
        } + incomeCategories.map {
            LedgerCategory(java.util.UUID.nameUUIDFromBytes("income-category:$it".toByteArray()).toString(), it, TransactionType.INCOME)
        }
    }
}

data class Debt(
    val from: String,
    val to: String,
    val amountMinor: Long
)

val expenseCategories = listOf(
    "Food", "Transport", "Housing", "Bills", "Shopping", "Health", "Fun", "Travel", "Other"
)

val incomeCategories = listOf("Salary", "Freelance", "Gift", "Refund", "Investment", "Other")

const val DEFAULT_BANK_ACCOUNT_ID = "00000000-0000-4000-8000-000000000001"
const val DEFAULT_CASH_ACCOUNT_ID = "00000000-0000-4000-8000-000000000002"
const val DEFAULT_CREDIT_CARD_ACCOUNT_ID = "00000000-0000-4000-8000-000000000003"
const val DEFAULT_SAVINGS_ACCOUNT_ID = "00000000-0000-4000-8000-000000000004"

/** Kept for source compatibility; new editors use [FinanceState.activeFinancialAccounts]. */
val accountNames = listOf("Bank", "Cash", "Credit card", "Savings")

fun FinanceState.activeFinancialAccounts(): List<FinancialAccount> =
    financialAccounts.filter { it.active }.sortedWith(compareBy<FinancialAccount> { it.type.ordinal }.thenBy { it.name.lowercase() })

fun FinanceState.accountName(reference: String): String =
    financialAccounts.firstOrNull { it.id == reference }?.name
        ?: if (reference.length == 36 && reference.count { it == '-' } == 4) "Member account" else reference

fun FinanceState.accountType(reference: String): FinancialAccountType? =
    financialAccounts.firstOrNull { it.id == reference }?.type
