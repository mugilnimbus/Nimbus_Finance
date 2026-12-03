package com.nimbus.finance.domain

import kotlinx.serialization.Serializable

/**
 * Versioned, normalized finance contract shared by persistence adapters,
 * deterministic read models, synchronization, backup, and tests.
 *
 * This is intentionally a list-of-records transfer contract. Room and
 * PostgreSQL remain normalized tables and do not serialize this aggregate as
 * the primary database row.
 */
@Serializable
data class CanonicalFinanceSnapshot(
    val contractVersion: Int = 1,
    val projectionVersion: Int = 1,
    val generatedAtEpochMillis: Long,
    val currencies: List<CurrencyUnit>,
    val books: List<LedgerBook>,
    val ledgerAccounts: List<LedgerAccount>,
    val journalEntries: List<PostedJournalEntry>,
    val crossBookLinks: List<CrossBookJournalLink> = emptyList(),
    val categories: List<CategoryRecord> = emptyList(),
    val financialAccounts: List<FinancialAccountRecord> = emptyList(),
    val counterparties: List<CounterpartyRecord> = emptyList(),
    val expenseSets: List<ExpenseSetRecord> = emptyList(),
    val transactions: List<TransactionRecord> = emptyList(),
    val transfers: List<TransferRecord> = emptyList(),
    val budgets: List<BudgetRecord> = emptyList(),
    val loans: List<LoanContractRecord> = emptyList(),
    val loanPayments: List<LoanPaymentRecord> = emptyList(),
    val paymentSchedules: List<PaymentScheduleRecord> = emptyList(),
    val scheduleOccurrences: List<ScheduleOccurrenceRecord> = emptyList(),
    val creditCardProfiles: List<CreditCardProfileRecord> = emptyList(),
    val investments: List<InvestmentRecord> = emptyList(),
    val investmentEntries: List<InvestmentEntryRecord> = emptyList(),
    val investmentValuations: List<InvestmentValuationRecord> = emptyList(),
    val groups: List<FinanceGroupRecord> = emptyList(),
    val groupMembers: List<GroupMemberRecord> = emptyList(),
    val sharedEntries: List<SharedEntryRecord> = emptyList(),
    val settlements: List<SettlementRecord> = emptyList(),
    val attachments: List<AttachmentMetadataRecord> = emptyList(),
    val facts: List<FinanceFact> = emptyList()
) {
    init {
        require(contractVersion > 0 && projectionVersion > 0) { "finance contract versions must be positive" }
        validateUniqueIdentities()
        validateAccounting()
        validateDomainReferences()
        validateProjectionReferences()
    }

    private fun validateUniqueIdentities() {
        requireUnique("currency", currencies.map { "${it.code}:${it.minorUnitDigits}" })
        require(currencies.map { it.code }.distinct().size == currencies.size) {
            "one minor-unit definition is allowed per currency code"
        }
        listOf(
            "book" to books.map { it.id },
            "ledger account" to ledgerAccounts.map { it.id },
            "journal entry" to journalEntries.map { it.id },
            "cross-book link" to crossBookLinks.map { it.id },
            "category" to categories.map { it.id },
            "financial account" to financialAccounts.map { it.id },
            "counterparty" to counterparties.map { it.id },
            "expense set" to expenseSets.map { it.id },
            "transaction" to transactions.map { it.id },
            "transfer" to transfers.map { it.id },
            "budget" to budgets.map { it.id },
            "loan" to loans.map { it.id },
            "loan payment" to loanPayments.map { it.id },
            "payment schedule" to paymentSchedules.map { it.id },
            "schedule occurrence" to scheduleOccurrences.map { it.id },
            "investment" to investments.map { it.id },
            "investment entry" to investmentEntries.map { it.id },
            "investment valuation" to investmentValuations.map { it.id },
            "group" to groups.map { it.id },
            "group member" to groupMembers.map { it.id },
            "shared entry" to sharedEntries.map { it.id },
            "settlement" to settlements.map { it.id },
            "attachment" to attachments.map { it.id },
            "finance fact" to facts.map { it.id }
        ).forEach { (label, ids) -> requireUnique(label, ids) }
        requireUnique("transaction allocation", transactions.flatMap { item -> item.allocations.map { it.id } })
        requireUnique("shared split", sharedEntries.flatMap { item -> item.splits.map { it.id } })
        requireUnique("credit-card profile", creditCardProfiles.map { it.accountId })
    }

    private fun validateAccounting() {
        val currenciesSet = currencies.toSet()
        val booksById = books.associateBy { it.id }
        val accountsById = ledgerAccounts.associateBy { it.id }
        val entriesById = journalEntries.associateBy { it.id }
        books.forEach { require(it.baseCurrency in currenciesSet) { "book currency is not registered" } }
        ledgerAccounts.forEach { account ->
            require(account.bookId in booksById) { "ledger account book does not exist" }
            require(account.currency in currenciesSet) { "ledger account currency is not registered" }
        }
        journalEntries.forEach { entry ->
            require(entry.bookId in booksById) { "journal entry book does not exist" }
            require(entry.postings.size >= 2) { "posted journal entry needs at least two postings" }
            requireUnique("journal posting", entry.postings.map { it.id })
            entry.postings.forEach { posting ->
                require(posting.journalEntryId == entry.id) { "journal posting parent does not match" }
                val account = accountsById[posting.accountId] ?: error("journal posting account does not exist")
                require(account.bookId == entry.bookId) { "journal entry cannot cross books" }
                require(account.currency == posting.amount.currency) { "journal posting currency does not match account" }
            }
            require(MoneyBag.of(entry.postings.map { it.amount }).isZero()) {
                "posted journal entry is not balanced per currency"
            }
            entry.reversesEntryId?.let { originalId ->
                val original = entriesById[originalId] ?: error("reversed journal entry does not exist")
                require(original.reversedByEntryId == entry.id) { "journal reversal links are not reciprocal" }
            }
            entry.reversedByEntryId?.let { reversalId ->
                val reversal = entriesById[reversalId] ?: error("journal reversal does not exist")
                require(reversal.reversesEntryId == entry.id) { "journal reversal links are not reciprocal" }
            }
        }
        crossBookLinks.forEach { link ->
            val from = entriesById[link.fromJournalEntryId] ?: error("cross-book source entry does not exist")
            val to = entriesById[link.toJournalEntryId] ?: error("cross-book destination entry does not exist")
            require(from.bookId != to.bookId) { "cross-book link must connect different books" }
        }
    }

    private fun validateDomainReferences() {
        val booksById = books.associateBy { it.id }
        val ledgerAccountsById = ledgerAccounts.associateBy { it.id }
        val journalIds = journalEntries.mapTo(hashSetOf()) { it.id }
        val categoryById = categories.associateBy { it.id }
        val accountById = financialAccounts.associateBy { it.id }
        val counterpartyIds = counterparties.mapTo(hashSetOf()) { it.id }
        val expenseSetIds = expenseSets.mapTo(hashSetOf()) { it.id }
        val transactionIds = transactions.mapTo(hashSetOf()) { it.id }
        val loanById = loans.associateBy { it.id }
        val loanPaymentIds = loanPayments.mapTo(hashSetOf()) { it.id }
        val scheduleById = paymentSchedules.associateBy { it.id }
        val occurrenceIds = scheduleOccurrences.mapTo(hashSetOf()) { it.id }
        val investmentIds = investments.mapTo(hashSetOf()) { it.id }
        val groupById = groups.associateBy { it.id }
        val memberById = groupMembers.associateBy { it.id }

        categories.forEach { category ->
            require(category.bookId in booksById) { "category book does not exist" }
            val ledgerAccount = ledgerAccountsById[category.ledgerAccountId] ?: error("category ledger account does not exist")
            require(ledgerAccount.bookId == category.bookId) { "category ledger account belongs to another book" }
            val expected = if (category.kind == CategoryKind.INCOME) LedgerAccountClass.INCOME else LedgerAccountClass.EXPENSE
            require(ledgerAccount.accountClass == expected) { "category ledger account class is incorrect" }
        }
        financialAccounts.forEach { account ->
            require(account.bookId in booksById) { "financial account book does not exist" }
            val ledgerAccount = ledgerAccountsById[account.ledgerAccountId] ?: error("financial account ledger account does not exist")
            require(ledgerAccount.bookId == account.bookId && ledgerAccount.currency == account.currency) {
                "financial account and ledger account do not agree"
            }
            val expected = if (account.nature == CanonicalAccountNature.ASSET) LedgerAccountClass.ASSET else LedgerAccountClass.LIABILITY
            require(ledgerAccount.accountClass == expected) { "financial account ledger class is incorrect" }
        }
        expenseSets.forEach { require(it.bookId in booksById) { "expense-set book does not exist" } }
        transactions.forEach { transaction ->
            val account = accountById[transaction.accountId] ?: error("transaction account does not exist")
            require(account.bookId == transaction.bookId && account.currency == transaction.amount.currency) {
                "transaction account, book, and currency do not agree"
            }
            require(transaction.journalEntryId in journalIds) { "transaction journal entry does not exist" }
            transaction.categoryId?.let { require(it in categoryById) { "transaction category does not exist" } }
            transaction.counterpartyId?.let { require(it in counterpartyIds) { "transaction counterparty does not exist" } }
            transaction.expenseSetId?.let { require(it in expenseSetIds) { "transaction expense set does not exist" } }
            transaction.scheduleOccurrenceId?.let { require(it in occurrenceIds) { "transaction occurrence does not exist" } }
            transaction.allocations.forEach { require(it.categoryId in categoryById) { "allocation category does not exist" } }
        }
        transfers.forEach { transfer ->
            val from = accountById[transfer.fromAccountId] ?: error("transfer source account does not exist")
            val to = accountById[transfer.toAccountId] ?: error("transfer destination account does not exist")
            require(from.bookId == transfer.bookId && to.bookId == transfer.bookId) { "same-book transfer references another book" }
            require(from.currency == transfer.amount.currency && to.currency == transfer.amount.currency) {
                "transfer account currencies do not match"
            }
            require(transfer.journalEntryId in journalIds) { "transfer journal entry does not exist" }
        }
        budgets.forEach { budget ->
            require(budget.bookId in booksById && budget.categoryId in categoryById) { "budget reference does not exist" }
            require(categoryById.getValue(budget.categoryId).bookId == budget.bookId) { "budget category belongs to another book" }
        }
        loans.forEach { loan ->
            require(loan.bookId in booksById && loan.counterpartyId in counterpartyIds) { "loan reference does not exist" }
            loan.fundingAccountId?.let { accountId ->
                val account = accountById[accountId] ?: error("loan funding account does not exist")
                require(account.bookId == loan.bookId && account.currency == loan.principal.currency) {
                    "loan funding account, book, and currency do not agree"
                }
            }
        }
        loanPayments.forEach { payment ->
            val loan = loanById[payment.loanId] ?: error("loan payment loan does not exist")
            require(payment.total.currency == loan.principal.currency) { "loan payment currency does not match loan" }
            payment.accountId?.let { require(it in accountById) { "loan payment account does not exist" } }
            payment.journalEntryId?.let { require(it in journalIds) { "loan payment journal entry does not exist" } }
            payment.scheduleOccurrenceId?.let { require(it in occurrenceIds) { "loan payment occurrence does not exist" } }
        }
        paymentSchedules.forEach { schedule ->
            require(schedule.bookId in booksById) { "payment schedule book does not exist" }
            schedule.defaultAccountId?.let { require(it in accountById) { "schedule account does not exist" } }
            schedule.defaultCategoryId?.let { require(it in categoryById) { "schedule category does not exist" } }
            schedule.counterpartyId?.let { require(it in counterpartyIds) { "schedule counterparty does not exist" } }
        }
        scheduleOccurrences.forEach { occurrence ->
            val schedule = scheduleById[occurrence.scheduleId] ?: error("schedule occurrence parent does not exist")
            require(occurrence.expectedAmount.currency == schedule.expectedAmount.currency) { "occurrence currency does not match schedule" }
            occurrence.linkedTransactionId?.let { require(it in transactionIds) { "occurrence transaction does not exist" } }
            occurrence.linkedLoanPaymentId?.let { require(it in loanPaymentIds) { "occurrence loan payment does not exist" } }
        }
        creditCardProfiles.forEach { profile ->
            val account = accountById[profile.accountId] ?: error("credit-card account does not exist")
            require(account.type == CanonicalAccountType.CREDIT_CARD) { "credit-card profile requires a credit-card account" }
            listOfNotNull(profile.creditLimit, profile.minimumPaymentFixed).forEach {
                require(it.currency == account.currency) { "credit-card profile currency does not match account" }
            }
        }
        investments.forEach { investment ->
            require(investment.personalBookId in booksById) { "investment personal book does not exist" }
            investment.businessBookId?.let { require(it in booksById) { "investment business book does not exist" } }
        }
        investmentEntries.forEach { entry ->
            require(entry.investmentId in investmentIds) { "investment entry parent does not exist" }
            entry.personalAccountId?.let { require(it in accountById) { "investment personal account does not exist" } }
            entry.businessAccountId?.let { require(it in accountById) { "investment business account does not exist" } }
            entry.categoryId?.let { require(it in categoryById) { "investment category does not exist" } }
            require(entry.journalEntryIds.all { it in journalIds }) { "investment journal evidence does not exist" }
        }
        investmentValuations.forEach { require(it.investmentId in investmentIds) { "investment valuation parent does not exist" } }
        groups.forEach { group ->
            val book = booksById[group.bookId] ?: error("group book does not exist")
            require(book.type == LedgerBookType.GROUP && book.baseCurrency == group.baseCurrency) { "group and group book do not agree" }
        }
        groupMembers.forEach { require(it.groupId in groupById) { "group member parent does not exist" } }
        sharedEntries.forEach { entry ->
            val group = groupById[entry.groupId] ?: error("shared entry group does not exist")
            require(memberById[entry.payerMemberId]?.groupId == entry.groupId) { "shared-entry payer belongs to another group" }
            require(categoryById[entry.categoryId]?.bookId == group.bookId) { "shared-entry category belongs to another book" }
            require(entry.journalEntryId in journalIds) { "shared-entry journal does not exist" }
            require(entry.splits.all { memberById[it.memberId]?.groupId == entry.groupId }) { "shared split belongs to another group" }
        }
        settlements.forEach { settlement ->
            val group = groupById[settlement.groupId] ?: error("settlement group does not exist")
            require(memberById[settlement.fromMemberId]?.groupId == group.id) { "settlement sender belongs to another group" }
            require(memberById[settlement.toMemberId]?.groupId == group.id) { "settlement receiver belongs to another group" }
            require(settlement.groupJournalEntryId in journalIds) { "settlement group journal does not exist" }
            settlement.personalJournalEntryId?.let { require(it in journalIds) { "settlement personal journal does not exist" } }
        }
    }

    private fun validateProjectionReferences() {
        val booksById = books.associateBy { it.id }
        val journalIds = journalEntries.mapTo(hashSetOf()) { it.id }
        val accountIds = financialAccounts.mapTo(hashSetOf()) { it.id }
        val categoryIds = categories.mapTo(hashSetOf()) { it.id }
        val counterpartyIds = counterparties.mapTo(hashSetOf()) { it.id }
        val domainRecordIds = buildSet {
            addAll(categories.map { it.id }); addAll(financialAccounts.map { it.id }); addAll(counterparties.map { it.id })
            addAll(expenseSets.map { it.id }); addAll(transactions.map { it.id }); addAll(transfers.map { it.id })
            addAll(budgets.map { it.id }); addAll(loans.map { it.id }); addAll(loanPayments.map { it.id })
            addAll(paymentSchedules.map { it.id }); addAll(scheduleOccurrences.map { it.id }); addAll(investments.map { it.id })
            addAll(investmentEntries.map { it.id }); addAll(investmentValuations.map { it.id }); addAll(groups.map { it.id })
            addAll(sharedEntries.map { it.id }); addAll(settlements.map { it.id })
        }
        facts.forEach { fact ->
            val book = booksById[fact.bookId] ?: error("finance fact book does not exist")
            require(fact.scope == book.ownerScope) { "finance fact scope does not match its book" }
            require(fact.currency in currencies) { "finance fact currency is not registered" }
            require(fact.evidenceJournalEntryIds.all { it in journalIds }) { "finance fact journal evidence does not exist" }
            require(fact.evidenceRecordIds.all { it in domainRecordIds }) { "finance fact domain evidence does not exist" }
            require(fact.references.allAccountIds.all { it in accountIds }) { "finance fact account reference does not exist" }
            fact.references.categoryId?.let { require(it in categoryIds) { "finance fact category does not exist" } }
            fact.references.counterpartyId?.let { require(it in counterpartyIds) { "finance fact counterparty does not exist" } }
        }
    }

    private fun requireUnique(label: String, values: List<Any>) {
        require(values.distinct().size == values.size) { "$label IDs must be unique" }
    }
}
