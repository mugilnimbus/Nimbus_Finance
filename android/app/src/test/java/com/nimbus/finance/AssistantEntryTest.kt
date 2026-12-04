package com.nimbus.finance

import com.nimbus.finance.data.*
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate

class AssistantEntryTest {
    private val today = LocalDate.now()
    private val state = FinanceState(
        currencyCode = "INR",
        financialAccounts = listOf(
            FinancialAccount(DEFAULT_BANK_ACCOUNT_ID, "Bank", FinancialAccountType.BANK),
            FinancialAccount(DEFAULT_CASH_ACCOUNT_ID, "Cash", FinancialAccountType.CASH)
        ),
        transactions = listOf(Transaction("t", 25_000, TransactionType.EXPENSE, "Food", DEFAULT_BANK_ACCOUNT_ID, today.toEpochDay()))
    )
    private val tools = FinanceAssistantTools({ state })

    private fun propose(args: String) = tools.execute("c", "propose_entry", JSONObject(args))

    @Test
    fun aCleanExpenseIsReadyToSave() {
        val result = propose("""{"type":"expense","amount":120,"category":"food","account":"Cash"}""")
        val draft = assertNotNull(result.draft).let { result.draft!! }
        assertEquals(12_000L, draft.amountMinor)
        assertEquals("Food", draft.category)
        assertEquals(DEFAULT_CASH_ACCOUNT_ID, draft.accountId)
        assertTrue(draft.canSaveDirectly)
        assertFalse(JSONObject(result.resultJson).getBoolean("saved"))
    }

    @Test
    fun aLikelyDuplicateNeedsReview() {
        val draft = propose("""{"type":"expense","amount":250,"category":"Food","account":"Bank"}""").draft!!
        assertFalse(draft.canSaveDirectly)
    }

    @Test
    fun anUnnamedAccountIsChosenWithAWarning() {
        val draft = propose("""{"type":"expense","amount":90,"category":"Food"}""").draft!!
        assertTrue(draft.warnings.any { "No account" in it })
    }

    @Test
    fun badArgumentsAreRefusedWithoutADraft() {
        listOf(
            """{"type":"gift","amount":10,"category":"Food"}""",
            """{"type":"expense","amount":0,"category":"Food"}""",
            """{"type":"expense","amount":10,"category":"Rockets"}""",
            """{"type":"expense","amount":10,"category":"Food","date":"${today.plusDays(1)}"}"""
        ).forEach { args ->
            val result = propose(args)
            assertNull(args, result.draft)
            assertEquals(args, "ERROR", JSONObject(result.resultJson).getString("status"))
        }
    }

    @Test
    fun incomeUsesIncomeCategoriesOnly() {
        assertNull(propose("""{"type":"income","amount":10,"category":"Food"}""").draft)
        assertEquals(TransactionType.INCOME, propose("""{"type":"received","amount":10,"category":"Salary","account":"Bank"}""").draft!!.type)
    }

    @Test
    fun plainWordsMapToEntryTypes() {
        assertEquals(TransactionType.EXPENSE, entryTypeFrom("spent"))
        assertEquals(TransactionType.INCOME, entryTypeFrom(" Salary "))
        assertNull(entryTypeFrom("transfer"))
    }

    @Test
    fun theReadyMessageNeverClaimsASave() {
        val draft = propose("""{"type":"expense","amount":120,"category":"Food","account":"Cash"}""").draft!!
        val message = entryReadyMessage(draft) { "₹${it / 100}" }
        assertTrue("nothing is saved yet" in message)
    }
}
