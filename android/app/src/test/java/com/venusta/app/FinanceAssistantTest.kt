package com.venusta.app

import com.venusta.app.data.FinanceState
import com.venusta.app.data.FriendGroup
import com.venusta.app.data.SharedExpense
import com.venusta.app.data.Transaction
import com.venusta.app.data.TransactionType
import com.venusta.app.domain.FinanceQuery
import com.venusta.app.domain.FinanceQueryEngine
import com.venusta.app.domain.QueryDateRange
import com.venusta.app.domain.QueryDirection
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate

class FinanceAssistantTest {
    @Test
    fun `assistant offers add, change and read tools but nothing that saves without the user`() {
        assertEquals(
            setOf(
                "add_expense", "add_income", "add_transfer", "add_loan", "add_loan_payment", "add_investment",
                "add_shared_expense", "add_settlement", "add_schedule", "set_budget",
                "edit_entry", "delete_entry", "change_setting",
                "find_activity", "get_details"
            ),
            FinanceAssistantTools.TOOL_NAMES
        )
        // No tool reaches security: sign-in, server, sync, backups, app lock, or erasing data.
        assertFalse(FinanceAssistantTools.TOOL_NAMES.any { name -> listOf("write", "save", "sync", "backup", "erase", "password", "server", "lock").any { name.contains(it) } })
    }

    @Test
    fun `system prompt is compact and delegates all finance facts`() {
        val prompt = FinanceAssistantTools.systemPrompt()

        // Tool list plus the limits; defaultResultsFitTheDefaultOnDeviceContext checks the whole budget.
        assertTrue(prompt.length < 3_400)
        assertTrue(prompt.contains("only from tool results"))
        assertTrue(prompt.contains("status=OK"))
        assertTrue(prompt.contains("ONE JSON object"))
        assertTrue(prompt.contains("can be undone"))
        assertTrue(prompt.contains("stay with the user"))
        assertFalse(prompt.contains("CURRENT_MONTH"))
        assertFalse(prompt.contains("OCR"))
    }

    @Test
    fun `parser preserves an unknown tool so gateway can explain and repair it`() {
        val parsed = AssistantDirectiveParser.parse(
            "{\"type\":\"tool_call\",\"id\":\"call-1\",\"name\":\"period_summary\",\"arguments\":{}}"
        ) as AssistantModelDirective.ToolCall

        assertEquals("call-1", parsed.id)
        assertEquals("period_summary", parsed.name)
    }

    @Test
    fun `parser rejects multiple directives in one model turn`() {
        val value = "{\"type\":\"tool_call\",\"id\":\"1\",\"name\":\"query_activity\",\"arguments\":{}} " +
            "{\"type\":\"final\",\"message\":\"done\"}"

        assertTrue(runCatching { AssistantDirectiveParser.parse(value) }.isFailure)
    }

    @Test
    fun `tool mismatch feedback names the mistake and exact correction`() {
        val value = assistantToolError(
            "query_activity", "INVALID_DATE", "start 'yesterday' is not an ISO date.", "Send start as YYYY-MM-DD."
        )

        assertEquals("ERROR", value.getString("status"))
        assertTrue(value.getBoolean("retryable"))
        assertEquals("INVALID_DATE", value.getJSONObject("error").getString("code"))
        assertTrue(value.toString().contains("yesterday"))
        assertTrue(value.toString().contains("YYYY-MM-DD"))
    }

    @Test
    fun `malformed directives receive bounded same-session repair guidance`() {
        val request = directiveRepairRequest(IllegalArgumentException("Incomplete JSON"))

        assertTrue(request.contains("protocol_error"))
        assertTrue(request.contains("Retry the same request"))
        assertTrue(request.length < 400)
    }

    @Test
    fun `assistant display messages allow newlines but reject hidden controls`() {
        assertEquals("First line\nSecond line", validateAssistantMessage("First line\nSecond line", 100))
        assertTrue(runCatching { validateAssistantMessage("bad\u0000value", 100) }.isFailure)
    }

    @Test
    fun `canonical activity projection counts personal and shared records on the same day`() {
        val date = LocalDate.of(2026, 8, 25)
        val state = FinanceState(
            ownerName = "You",
            transactions = listOf(Transaction("personal", 2_100, TransactionType.EXPENSE, "Other", "Bank", date.toEpochDay())),
            groups = listOf(
                FriendGroup(
                    id = "group", name = "Home", members = listOf("You", "Sam"),
                    expenses = listOf(SharedExpense("shared", "Groceries", 4_000, "Sam", listOf("You", "Sam"), date.toEpochDay()))
                )
            )
        )

        val result = FinanceQueryEngine.query(
            CanonicalFinanceProjection().facts(state),
            FinanceQuery(
                dateRange = QueryDateRange(date.toEpochDay(), date.toEpochDay()),
                directions = setOf(QueryDirection.ECONOMIC_EXPENSE)
            )
        )

        assertEquals(2, result.totalMatchingCount)
        assertEquals(2, result.evidenceRecordIds.size)
        assertEquals(4_100, result.totals.economicExpense.amounts().single().minor)
    }

    @Test
    fun `canonical projection reads JPY ledger amounts as hundredths like the screens`() {
        val date = LocalDate.of(2026, 8, 25)
        val state = FinanceState(
            currencyCode = "JPY",
            transactions = listOf(Transaction("yen", 100_000, TransactionType.EXPENSE, "Other", "Bank", date.toEpochDay()))
        )

        val result = FinanceQueryEngine.query(
            CanonicalFinanceProjection().facts(state),
            FinanceQuery(
                dateRange = QueryDateRange(date.toEpochDay(), date.toEpochDay()),
                directions = setOf(QueryDirection.ECONOMIC_EXPENSE)
            )
        )

        assertEquals("1000.00", result.totals.economicExpense.amounts().single().toMajorString())
    }

    @Test
    fun `session context is small and contains no database entities`() {
        val context = FinanceAssistantTools.contextJson(FinanceState(), "HOME", LocalDate.of(2026, 8, 26), 2)

        assertTrue(context.length < 500)
        assertEquals("2026-08-26", JSONObject(context).getString("today"))
        assertFalse(context.contains("accounts"))
        assertFalse(context.contains("categories"))
    }

    @Test
    fun toolResultsAreSizedToTheSessionContext() {
        val limit = assistantToolResultLimit(contextTokens = 4_096, maxOutputTokens = 384, systemPromptCharacters = 3_000)
        assertTrue(limit < 20_000)
        assertEquals((((4_096 - 384) * 4) - 3_000) / 2, limit)
        val large = org.json.JSONObject().put("status", "OK").put("tool", "query_activity").put("data", "x".repeat(limit)).toString()
        val delivered = org.json.JSONObject(compactAssistantToolResult(large, limit))
        assertEquals("ERROR", delivered.getString("status"))
        assertEquals("RESULT_TOO_LARGE", delivered.getJSONObject("error").getString("code"))
        assertEquals(20_000, assistantToolResultLimit(16_384, 384, 3_000))
    }

    @Test
    fun financeLabelRequiresEveryNumberToComeFromToolResults() {
        val results = """{"status":"OK","data":{"overallAvailable":"INR 123456.00","dueOccurrenceCount":2}}"""
        assertTrue(numbersAreGrounded("You have INR 1,23,456.00 available and 2 payments due.", results))
        assertTrue(numbersAreGrounded("No amounts here.", results))
        assertFalse(numbersAreGrounded("You have INR 1,25,000.00 available.", results))
    }
}
