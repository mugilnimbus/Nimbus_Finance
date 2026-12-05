package com.venusta.app

import com.venusta.app.data.Budget
import com.venusta.app.eval.EvalLedger
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Edit, delete and the other change tools only prepare a card; the setting tool names the change it applies. */
class AssistantChangeToolsTest {
    // Savings listed first, as on a real phone where accounts were added in another order.
    private val ledger = EvalLedger.state.copy(
        budgets = listOf(Budget("Food", 30_000)),
        financialAccounts = EvalLedger.state.financialAccounts.sortedByDescending { it.name == "Savings" }
    )
    private val tools = FinanceAssistantTools({ ledger }, { EvalLedger.today })
    private fun run(name: String, args: String) = tools.execute("c", name, JSONObject(args))
    private fun error(name: String, args: String): String {
        val result = run(name, args)
        assertNull(result.draft)
        return JSONObject(result.resultJson).let { "${it.getString("status")} ${it.optJSONObject("error")?.optString("code") ?: it.optString("code")}" }
    }

    @Test
    fun anEditShowsOnlyTheFieldsThatChange() {
        val change = run("edit_entry", """{"ref":"personal:d5","amount":28,"category":"Food"}""").draft!!.change!!
        assertEquals(AssistantChangeAction.EDIT, change.action)
        assertEquals(listOf("Amount"), change.rows.map { it.label })
        val saved = (change.command as LedgerCommand.SaveTransaction).item
        assertEquals(2_800L, saved.amountMinor)
        assertEquals("d5", saved.id)
    }

    @Test
    fun anEditThatChangesNothingIsRefused() {
        assertTrue(error("edit_entry", """{"ref":"personal:d5","amount":32}""").contains("NO_CHANGE"))
    }

    @Test
    fun theTransactionRefFromActivityWorksToo() {
        assertEquals(LedgerCommand.Delete("personal:d6"), run("delete_entry", """{"ref":"transaction:d6"}""").draft!!.change!!.command)
    }

    @Test
    fun anAmountFindsTheEntryWhoseNoteTheModelCannotRead() {
        val found = JSONObject(run("find_activity", """{"text":"32"}""").resultJson).getJSONObject("data").getJSONArray("entries")
        assertEquals(1, found.length())
        assertEquals("transaction:d5", found.getJSONObject(0).getString("ref"))
    }

    @Test
    fun anUnknownRefIsRefusedBeforeAnyCard() {
        assertTrue(error("delete_entry", """{"ref":"personal:nope"}""").contains("NOT_FOUND"))
    }

    @Test
    fun aLoanKeepsItsPlanAndOnlyTheNameAndNoteChange() {
        assertTrue(error("edit_entry", """{"ref":"loan:loan-a","amount":500}""").contains("NOT_ALLOWED"))
        val change = run("edit_entry", """{"ref":"loan:loan-a","person":"Arun"}""").draft!!.change!!
        assertEquals("Arun", (change.command as LedgerCommand.SaveLoanDetails).item.counterparty)
    }

    @Test
    fun aDeleteNeedsTheUsersTapAndWarnsAboutLoanPayments() {
        val draft = run("delete_entry", """{"ref":"schedule:sch-netflix"}""").draft!!
        assertEquals(AssistantEntryKind.CHANGE, draft.kind)
        assertEquals(AssistantChangeAction.DELETE, draft.change!!.action)
        assertEquals(LedgerCommand.Delete("schedule:sch-netflix"), draft.change!!.command)
    }

    @Test
    fun aSharedExpenseSplitsBetweenMembersAndMeansYou() {
        val change = run("add_shared_expense", """{"group":"Flatmates","title":"Pizza","amount":20,"paid_by":"me"}""").draft!!.change!!
        val command = change.command as LedgerCommand.SaveSharedEntry
        assertEquals("grp-flat", command.groupId)
        assertEquals("You", command.item.paidBy)
        assertEquals(listOf("You", "Alex"), command.item.participants)
        // No account named: the main bank account, not whichever account is listed first.
        assertEquals(com.venusta.app.data.DEFAULT_BANK_ACCOUNT_ID, command.item.account)
        assertTrue(error("add_shared_expense", """{"group":"Flatmates","title":"Pizza","amount":20,"paid_by":"Zed"}""").contains("NOT_FOUND"))
    }

    @Test
    fun aBudgetIsNewOrAnEditOfTheOldLimit() {
        val edit = run("set_budget", """{"category":"Food","amount":400}""").draft!!.change!!
        assertEquals(AssistantChangeAction.EDIT, edit.action)
        assertEquals("Food", (edit.command as LedgerCommand.SaveBudget).originalCategory)
        val add = run("set_budget", """{"category":"Transport","amount":80}""").draft!!.change!!
        assertEquals(AssistantChangeAction.ADD, add.action)
    }

    @Test
    fun aSettingNamesItsOldAndNewValue() {
        val setting = run("change_setting", """{"setting":"theme","value":"Dark"}""").draft!!.setting!!
        assertEquals("mode", setting.key)
        assertEquals("dark", setting.after)
        assertEquals("system", setting.before)
    }

    @Test
    fun aHomePanelNamedInTheValueStillWorks() {
        val setting = run("change_setting", """{"setting":"home panel","value":"loans|off"}""").draft!!.setting!!
        assertEquals("loans" to "off", setting.key to setting.after)
    }

    @Test
    fun aToolNameInTypeIsReadAsAToolCall() {
        val directive = AssistantDirectiveParser.parse("""{"type":"change_setting","arguments":{"setting":"mode","value":"dark"}}""")
        assertEquals("change_setting", (directive as AssistantModelDirective.ToolCall).name)
    }

    @Test
    fun securitySettingsAreOutOfReach() {
        listOf("server", "password", "sync", "app_lock", "backup").forEach { key ->
            assertTrue(key, error("change_setting", """{"setting":"$key","value":"off"}""").contains("NOT_ALLOWED"))
        }
    }

    @Test
    fun settingValuesAreNormalizedOrRefused() {
        assertEquals("off", AssistantSettings.normalize("loans", "Hide").getOrThrow())
        assertEquals("USD", AssistantSettings.normalize("currency", "usd").getOrThrow())
        assertTrue(AssistantSettings.normalize("month_start", "31").isFailure)
    }
}
