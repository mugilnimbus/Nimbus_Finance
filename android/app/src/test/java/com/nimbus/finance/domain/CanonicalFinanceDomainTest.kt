package com.nimbus.finance.domain

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate
import java.util.UUID

class CanonicalFinanceDomainTest {
    private val eur = CurrencyUnit.iso("EUR")
    private fun id(name: String) = CanonicalId(UUID.nameUUIDFromBytes(name.toByteArray()).toString())
    private fun moment(day: String) = BusinessMoment(LocalDate.parse(day).toEpochDay(), 600, 1_777_000_000_000L, "Europe/Dublin")

    @Test
    fun `money parses exactly and never mixes currencies`() {
        assertEquals(1_234L, Money.fromMajor("12.34", eur).minor)
        assertEquals("12.34", Money(1_234, eur).toMajorString())
        assertTrue(runCatching { Money.fromMajor("12.345", eur) }.isFailure)
        assertTrue(runCatching { Money(100, eur) + Money(100, CurrencyUnit.iso("USD")) }.isFailure)
        assertTrue(runCatching { Money(Long.MAX_VALUE, eur) + Money(1, eur) }.isFailure)
    }

    @Test
    fun `ledger currency stores hundredths for every ISO currency`() {
        assertEquals(2, CurrencyUnit.ledger("JPY").minorUnitDigits)
        assertEquals(2, CurrencyUnit.ledger("KWD").minorUnitDigits)
        assertEquals("EUR", CurrencyUnit.ledger(" eur ").code)
        assertEquals("1000.00", Money(100_000, CurrencyUnit.ledger("JPY")).toMajorString())
    }

    @Test
    fun `ledger currency rejects codes that are not ISO 4217 money`() {
        assertTrue(runCatching { CurrencyUnit.ledger("ABC") }.isFailure)
        assertTrue(runCatching { CurrencyUnit.ledger("EURO") }.isFailure)
        assertTrue(runCatching { CurrencyUnit.ledger("XXX") }.isFailure)
        assertEquals("JPY", ledgerCurrencyCodeOrNull(" jpy "))
        assertNull(ledgerCurrencyCodeOrNull("ABC"))
        assertNull(ledgerCurrencyCodeOrNull("EURO"))
    }

    @Test
    fun `money bag conserves exact totals across repeated additions and subtraction`() {
        var bag = MoneyBag()
        repeat(1_000) { index ->
            bag = bag.plus(Money(index.toLong() + 1L, eur))
        }
        assertEquals(500_500L, bag.amount(eur).minor)
        assertTrue((bag - bag).isZero())
    }

    @Test
    fun `journal balances per book and currency and derives account balances`() {
        val owner = id("owner")
        val book = LedgerBook(id("book"), LedgerBookType.PERSONAL, ScopeRef(ScopeType.PERSONAL, owner), "Personal", eur)
        val bank = LedgerAccount(id("bank"), book.id, "ASSET.BANK", "Bank", LedgerAccountClass.ASSET, LedgerAccountSubtype.BANK, eur)
        val food = LedgerAccount(id("food"), book.id, "EXPENSE.FOOD", "Food", LedgerAccountClass.EXPENSE, LedgerAccountSubtype.CATEGORY_EXPENSE, eur)
        val accounts = listOf(bank, food).associateBy { it.id }
        val draft = JournalDraft(
            id("grocery-entry"), book.id, moment("2026-08-26"), "Groceries", JournalSourceType.TRANSACTION, id("grocery"),
            listOf(
                JournalPostingDraft(id("grocery-debit"), food.id, Money(2_500, eur)),
                JournalPostingDraft(id("grocery-credit"), bank.id, Money(-2_500, eur))
            )
        )

        val journal = LedgerJournal(mapOf(book.id to book), accounts).post(draft, 1_777_000_000_100L)

        assertEquals(-2_500L, journal.accountBalance(bank.id).minor)
        assertEquals(2_500L, journal.accountBalance(food.id).minor)
        assertTrue(runCatching {
            draft.copy(id = id("bad-entry"), postings = draft.postings.dropLast(1)).validate(accounts)
        }.isFailure)
    }

    @Test
    fun `credit card purchase creates expense and liability without cash`() {
        val owner = id("owner")
        val book = LedgerBook(id("book"), LedgerBookType.PERSONAL, ScopeRef(ScopeType.PERSONAL, owner), "Personal", eur)
        val card = LedgerAccount(id("card"), book.id, "LIABILITY.CARD", "Visa", LedgerAccountClass.LIABILITY, LedgerAccountSubtype.CREDIT_CARD, eur)
        val food = LedgerAccount(id("food"), book.id, "EXPENSE.FOOD", "Food", LedgerAccountClass.EXPENSE, LedgerAccountSubtype.CATEGORY_EXPENSE, eur)
        val accounts = listOf(card, food).associateBy { it.id }
        val purchase = JournalDraft(
            id("card-entry"), book.id, moment("2026-08-26"), "Card purchase", JournalSourceType.CREDIT_CARD_PURCHASE, id("card-purchase"),
            listOf(
                JournalPostingDraft(id("card-expense"), food.id, Money(7_500, eur)),
                JournalPostingDraft(id("card-liability"), card.id, Money(-7_500, eur))
            )
        )

        val journal = LedgerJournal(mapOf(book.id to book), accounts).post(purchase, 1_777_000_000_100L)

        assertEquals(7_500L, journal.accountBalance(card.id).minor)
        assertEquals(7_500L, journal.accountBalance(food.id).minor)
    }

    @Test
    fun `posted history is corrected with an exact linked reversal`() {
        val owner = id("owner")
        val book = LedgerBook(id("book"), LedgerBookType.PERSONAL, ScopeRef(ScopeType.PERSONAL, owner), "Personal", eur)
        val bank = LedgerAccount(id("bank"), book.id, "ASSET.BANK", "Bank", LedgerAccountClass.ASSET, LedgerAccountSubtype.BANK, eur)
        val food = LedgerAccount(id("food"), book.id, "EXPENSE.FOOD", "Food", LedgerAccountClass.EXPENSE, LedgerAccountSubtype.CATEGORY_EXPENSE, eur)
        val accounts = listOf(bank, food).associateBy { it.id }
        val original = JournalDraft(
            id("original"), book.id, moment("2026-08-25"), "Wrong expense", JournalSourceType.TRANSACTION, id("transaction"),
            listOf(
                JournalPostingDraft(id("original-1"), food.id, Money(1_000, eur)),
                JournalPostingDraft(id("original-2"), bank.id, Money(-1_000, eur))
            )
        )
        val posted = original.post(accounts, 1_777_000_000_000L)
        val reversal = posted.reversal(id("reversal"), id("reversal-source"), listOf(id("reversal-1"), id("reversal-2")), moment("2026-08-26"))

        val journal = LedgerJournal(mapOf(book.id to book), accounts)
            .post(original, 1_777_000_000_000L)
            .reverse(original.id, reversal, 1_777_000_000_100L)

        assertEquals(0L, journal.accountBalance(bank.id).minor)
        assertEquals(reversal.id, journal.entries[original.id]?.reversedByEntryId)
        assertTrue(runCatching { journal.reverse(original.id, reversal.copy(id = id("second-reversal")), 1_777_000_000_200L) }.isFailure)
    }

    @Test
    fun `domain records enforce exact allocations payments and occurrence links`() {
        val transactionId = id("transaction")
        val allocation = TransactionAllocationRecord(id("allocation"), transactionId, 0, id("category"), Money(1_500, eur), "Food")
        TransactionRecord(
            transactionId, id("book"), id("account"), TransactionDirection.EXPENSE, Money(1_500, eur), moment("2026-08-26"),
            id("journal"), allocations = listOf(allocation)
        )
        LoanPaymentRecord(
            id("payment"), id("loan"), id("account"), Money(10_000, eur), Money(8_500, eur), Money(1_500, eur),
            moment("2026-08-26"), id("payment-journal")
        )
        ScheduleOccurrenceRecord(
            id("occurrence"), id("schedule"), LocalDate.parse("2026-08-26").toEpochDay(), Money(1_500, eur),
            ScheduleOccurrenceStatus.PAID, linkedTransactionId = transactionId, completedAtEpochMillis = 1_777_000_000_100L
        )

        assertTrue(runCatching {
            TransactionRecord(
                transactionId, id("book"), id("account"), TransactionDirection.EXPENSE, Money(1_499, eur), moment("2026-08-26"),
                id("journal"), allocations = listOf(allocation)
            )
        }.isFailure)
        assertTrue(runCatching {
            LoanPaymentRecord(
                id("bad-payment"), id("loan"), id("account"), Money(10_000, eur), Money(8_500, eur), Money(1_499, eur),
                moment("2026-08-26"), id("payment-journal")
            )
        }.isFailure)
    }

    @Test
    fun `canonical snapshot rejects orphaned and unbalanced persisted records`() {
        val owner = id("snapshot-owner")
        val book = LedgerBook(id("snapshot-book"), LedgerBookType.PERSONAL, ScopeRef(ScopeType.PERSONAL, owner), "Personal", eur)
        val bank = LedgerAccount(id("snapshot-bank-ledger"), book.id, "ASSET.BANK", "Bank", LedgerAccountClass.ASSET, LedgerAccountSubtype.BANK, eur)
        val income = LedgerAccount(id("snapshot-income-ledger"), book.id, "INCOME.SALARY", "Salary", LedgerAccountClass.INCOME, LedgerAccountSubtype.CATEGORY_INCOME, eur)
        val entry = JournalDraft(
            id("snapshot-journal"), book.id, moment("2026-08-26"), "Salary", JournalSourceType.TRANSACTION, id("snapshot-transaction"),
            listOf(
                JournalPostingDraft(id("snapshot-posting-bank"), bank.id, Money(100_000, eur)),
                JournalPostingDraft(id("snapshot-posting-income"), income.id, Money(-100_000, eur))
            )
        ).post(mapOf(bank.id to bank, income.id to income), 1_777_000_000_100L)
        val category = CategoryRecord(id("snapshot-category"), book.id, income.id, CategoryKind.INCOME, "Salary")
        val account = FinancialAccountRecord(
            id("snapshot-account"), book.id, bank.id, "Bank", CanonicalAccountType.BANK,
            CanonicalAccountNature.ASSET, CanonicalAccountLiquidity.LIQUID, eur, moment("2026-08-26").epochDay
        )
        val transaction = TransactionRecord(
            id("snapshot-transaction"), book.id, account.id, TransactionDirection.INCOME, Money(100_000, eur),
            moment("2026-08-26"), entry.id, categoryId = category.id
        )

        CanonicalFinanceSnapshot(
            generatedAtEpochMillis = 1_777_000_000_200L,
            currencies = listOf(eur), books = listOf(book), ledgerAccounts = listOf(bank, income),
            journalEntries = listOf(entry), categories = listOf(category), financialAccounts = listOf(account),
            transactions = listOf(transaction)
        )

        assertTrue(runCatching {
            CanonicalFinanceSnapshot(
                generatedAtEpochMillis = 1_777_000_000_200L,
                currencies = listOf(eur), books = listOf(book), ledgerAccounts = listOf(bank, income),
                journalEntries = listOf(entry), categories = listOf(category), financialAccounts = emptyList(),
                transactions = listOf(transaction)
            )
        }.isFailure)
        assertTrue(runCatching {
            CanonicalFinanceSnapshot(
                generatedAtEpochMillis = 1_777_000_000_200L,
                currencies = listOf(eur), books = listOf(book), ledgerAccounts = listOf(bank, income),
                journalEntries = listOf(entry.copy(postings = entry.postings.dropLast(1)))
            )
        }.isFailure)
    }
}
