package com.nimbus.finance

import com.nimbus.finance.data.*
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate

/** Read tools run against a synthetic ledger sized like a real month of use. */
class AssistantToolsTest {
    private val today = LocalDate.now()
    private val bank = DEFAULT_BANK_ACCOUNT_ID

    private fun ledger(groupName: String = "Goa trip"): FinanceState {
        val accounts = listOf(
            FinancialAccount(bank, "Bank", FinancialAccountType.BANK, openingBalanceMinor = 5_000_000),
            FinancialAccount(DEFAULT_CASH_ACCOUNT_ID, "Cash", FinancialAccountType.CASH),
            FinancialAccount("card", "Visa Card", FinancialAccountType.CREDIT_CARD),
            FinancialAccount("upi", "Wallet", FinancialAccountType.DIGITAL_WALLET)
        )
        val transactions = (0 until 60).map { i ->
            Transaction(
                "t$i", 10_000L + i * 137, if (i % 7 == 0) TransactionType.INCOME else TransactionType.EXPENSE,
                listOf("Food", "Transport", "Shopping", "Bills", "Salary")[i % 5], listOf(bank, "card", "upi")[i % 3],
                today.minusDays(i.toLong()).toEpochDay(), note = "Synthetic entry $i"
            )
        }
        val group = FriendGroup(
            "g", groupName, listOf("You", "Asha", "Ben"),
            expenses = (0 until 3).map {
                SharedExpense("e$it", "Dinner $it", 300_000, "You", listOf("You", "Asha", "Ben"), today.minusDays(it.toLong()).toEpochDay())
            }
        )
        return FinanceState(currencyCode = "INR", financialAccounts = accounts, transactions = transactions, groups = listOf(group))
    }

    private fun run(state: FinanceState, name: String, args: String = "{}"): JSONObject =
        JSONObject(FinanceAssistantTools({ state }).execute("c", name, JSONObject(args)).resultJson)

    @Test
    fun defaultResultsFitTheDefaultOnDeviceContext() {
        val limit = assistantToolResultLimit(4_096, 384, FinanceAssistantTools.systemPrompt().length + 200)
        val state = ledger()
        FinanceAssistantTools.TOOL_NAMES.forEach { name ->
            val size = FinanceAssistantTools({ state }).execute("c", name, JSONObject()).resultJson.length
            assertTrue("$name returned $size characters, limit $limit", size <= limit)
        }
    }

    @Test
    fun aGroupNamedPersonalDoesNotAbsorbPersonalRecords() {
        val entries = run(ledger(groupName = "Personal"), "query_activity", """{"types":["SHARED_EXPENSE"],"limit":25}""")
            .getJSONObject("data")
        assertEquals(3, entries.getInt("factCount"))
    }

    @Test
    fun sharedExpensesKeepTheirTitle() {
        val entry = run(ledger(), "query_activity", """{"types":["SHARED_EXPENSE"],"limit":1}""")
            .getJSONObject("data").getJSONArray("entries").getJSONObject(0)
        assertTrue(entry.getString("title").startsWith("Dinner"))
    }

    @Test
    fun amountFiltersUseNormalUnits() {
        // Personal entries are below 200.00; each dinner share is 1,000.00.
        val data = run(ledger(), "query_activity", """{"minimumAmount":"500","limit":25}""").getJSONObject("data")
        assertEquals(3, data.getInt("factCount"))
        val bad = run(ledger(), "query_activity", """{"minimumAmount":"12.345"}""")
        assertEquals("ERROR", bad.getString("status"))
    }

    @Test
    fun entriesLeaveOutZeroAmountsAndNotes() {
        val text = run(ledger(), "query_activity").toString()
        assertFalse(text.contains("INR 0.00"))
        assertFalse(text.contains("Synthetic entry"))
    }

    @Test
    fun namedSearchesMatchEitherWayAndReportMisses() {
        val loan = Loan("l", "Friend", LoanDirection.BORROWED, 50_000, bank, today.toEpochDay())
        val state = ledger().copy(loans = listOf(loan))
        // The model copied an upcoming-payment title instead of the counterparty name.
        val found = run(state, "query_loans", """{"query":"Payment to Friend"}""")
        assertEquals("OK", found.getString("status"))
        assertEquals(1, found.getJSONObject("data").getInt("count"))
        val missed = run(state, "query_loans", """{"query":"Bank of Mars"}""")
        assertEquals("NOT_FOUND", missed.getJSONObject("error").getString("code"))
        assertTrue(missed.getBoolean("retryable"))
        assertTrue(missed.getJSONObject("error").getString("correction").contains("Friend"))
        val noLoans = run(ledger(), "query_loans", """{"query":"Friend"}""")
        assertFalse(noLoans.getBoolean("retryable"))
        assertEquals(1, run(state, "query_groups", """{"query":"Goa trip expenses"}""").getJSONObject("data").getInt("count"))
    }

    @Test
    fun periodsAreWorkedOutByFinanceAndEmptyRangesSaySo() {
        val fixedToday = LocalDate.of(2026, 12, 4)
        val tools = FinanceAssistantTools({ ledger() }, { fixedToday })
        val month = JSONObject(tools.execute("c", "query_activity", JSONObject("""{"period":"THIS_MONTH"}""")).resultJson).getJSONObject("data")
        assertEquals("2026-12-01", month.getJSONObject("range").getString("start"))
        assertEquals("2026-12-04", month.getJSONObject("range").getString("endInclusive"))
        val guessed = JSONObject(tools.execute("c", "query_activity", JSONObject("""{"start":"2024-05-01","endInclusive":"2024-05-31"}""")).resultJson).getJSONObject("data")
        assertTrue(guessed.getString("note").contains("Today is 2026-12-04"))
        val both = JSONObject(tools.execute("c", "query_activity", JSONObject("""{"period":"THIS_MONTH","start":"2026-12-01","endInclusive":"2026-12-04"}""")).resultJson)
        assertEquals("CONFLICTING_DATES", both.getJSONObject("error").getString("code"))
    }

    @Test
    fun smallModelArgumentHabitsAreAccepted() {
        val state = ledger()
        // JSON nulls mean "not sent", so they do not clash with period.
        assertEquals("OK", run(state, "query_activity", """{"period":"THIS_MONTH","start":null,"account":null}""").getString("status"))
        // Plain words for spending map to the expense direction, and one string works like a list.
        val words = run(state, "query_activity", """{"types":"EXPENSES"}""")
        val direction = run(state, "query_activity", """{"directions":["ECONOMIC_EXPENSE"]}""")
        assertEquals("OK", words.getString("status"))
        assertEquals(direction.getJSONObject("data").toString(), words.getJSONObject("data").toString())
        // A wrong category name is answered with the real names.
        val missing = run(state, "query_activity", """{"category":"Groceries"}""")
        assertTrue(missing.getJSONObject("error").getString("correction").contains("Food"))
    }
}
