package com.venusta.app

import com.venusta.app.data.FinanceRepository
import com.venusta.app.data.FinanceState
import com.venusta.app.data.FinancialAccount
import com.venusta.app.data.FinancialAccountType
import com.venusta.app.data.LoanDirection
import com.venusta.app.data.StoredPendingConfirmation
import com.venusta.app.data.TransactionType
import com.venusta.app.data.incomeCategories
import com.venusta.app.data.accountName
import com.venusta.app.domain.FinanceFact
import com.venusta.app.domain.FinanceFactType
import com.venusta.app.domain.FinanceQuery
import com.venusta.app.domain.FinanceQueryEngine
import com.venusta.app.domain.FinanceQueryResult
import com.venusta.app.domain.CurrencyUnit
import com.venusta.app.domain.MoneyBag
import com.venusta.app.domain.Money
import com.venusta.app.domain.QueryDateRange
import com.venusta.app.domain.QueryDirection
import com.venusta.app.domain.QueryGroupBy
import com.venusta.app.domain.QuerySort
import org.json.JSONArray
import org.json.JSONObject
import java.time.LocalDate
import java.time.ZoneId

sealed interface AssistantModelDirective {
    data class ToolCall(val id: String, val name: String, val arguments: JSONObject) : AssistantModelDirective
    data class Final(val message: String) : AssistantModelDirective
    data class Clarification(val message: String) : AssistantModelDirective
}

internal object AssistantDirectiveParser {
    fun parse(raw: String): AssistantModelDirective {
        val clean = raw.replace(Regex("(?s)<think>.*?</think>"), "").trim()
        val objectText = extractObject(clean)
        val start = clean.indexOf(objectText)
        require(clean.substring(0, start).isBlank() && clean.substring(start + objectText.length).isBlank()) {
            "Response must contain exactly one JSON object and no other text"
        }
        val value = JSONObject(objectText)
        return when (val type = value.requireShortString("type", 24)) {
            // Small models sometimes put the tool's name in "type"; the intent is plain, so accept it.
            in FinanceAssistantTools.TOOL_NAMES -> AssistantModelDirective.ToolCall(
                value.optString("id").ifBlank { "1" }.take(100), type, value.optJSONObject("arguments") ?: JSONObject()
            )
            "tool_call" -> AssistantModelDirective.ToolCall(
                value.requireShortString("id", 100),
                value.requireShortString("name", 80),
                value.optJSONObject("arguments") ?: JSONObject()
            )
            "final" -> AssistantModelDirective.Final(validateAssistantMessage(value.getString("message"), 4_000))
            "clarification" -> AssistantModelDirective.Clarification(validateAssistantMessage(value.getString("message"), 1_000))
            else -> error("type must be tool_call, final, or clarification")
        }
    }

    private fun extractObject(value: String): String {
        val start = value.indexOf('{')
        require(start >= 0) { "Response did not contain a JSON directive" }
        var depth = 0
        var quoted = false
        var escaped = false
        for (index in start until value.length) {
            val char = value[index]
            if (escaped) escaped = false
            else if (char == '\\' && quoted) escaped = true
            else if (char == '"') quoted = !quoted
            else if (!quoted && char == '{') depth++
            else if (!quoted && char == '}' && --depth == 0) return value.substring(start, index + 1)
        }
        error("Response contained incomplete JSON")
    }
}

data class AssistantToolResult(
    val resultJson: String,
    val displayText: String = "",
    val pending: StoredPendingConfirmation? = null,
    val authoritative: Boolean = true,
    /** A prepared entry; the user saves it from a card, never the model. */
    val draft: AssistantEntryDraft? = null
)

/** Settings the assistant must never touch; asking for them ends in an answer, not a retry. */
private val SECURITY_WORDS = listOf("lock", "password", "biometric", "fingerprint", "server", "sync", "backup", "restore", "import", "erase", "wipe", "reset", "sign", "login", "logout", "account", "privacy", "security", "cloud")

private class ToolContractException(
    val code: String,
    val mistake: String,
    val correction: String,
    val retryable: Boolean = true
) : IllegalArgumentException(mistake)

/**
 * Bounded Finance tool registry. Read tools calculate all values inside Finance. Add, edit and delete
 * tools only prepare a checked change; the user confirms it on a card in the chat. change_setting
 * applies a basic setting at once and records the old value for Undo.
 */
class FinanceAssistantTools(
    private val currentState: () -> FinanceState,
    private val today: () -> LocalDate = { LocalDate.now() }
) {
    constructor(repository: FinanceRepository) : this({ repository.state.value })

    private val projection = CanonicalFinanceProjection()

    fun execute(conversationId: String, name: String, arguments: JSONObject): AssistantToolResult {
        @Suppress("UNUSED_VARIABLE") val retainedConversation = conversationId
        return try {
            val arguments = arguments.withoutNulls()
            when (name) {
                "add_expense" -> proposeEntry(arguments.withValue("type", "EXPENSE"), name)
                "add_income" -> proposeEntry(arguments.withValue("type", "INCOME"), name)
                "add_transfer" -> addTransfer(arguments)
                "add_loan" -> proposeLoan(arguments.renamed("person", "counterparty"), name)
                "add_loan_payment" -> addLoanPayment(arguments)
                "add_investment" -> addInvestment(arguments)
                "find_activity" -> findActivity(arguments)
                "get_details" -> getDetails(arguments)
                "edit_entry" -> editEntry(arguments)
                "delete_entry" -> deleteEntry(arguments)
                "add_shared_expense" -> addSharedExpense(arguments)
                "add_settlement" -> addSettlement(arguments)
                "add_schedule" -> addSchedule(arguments)
                "set_budget" -> setBudget(arguments)
                "change_setting" -> changeSetting(arguments)
                // Earlier tool names, still accepted from an older prompt or a model that remembers them.
                "query_activity" -> queryActivity(arguments)
                "current_financial_status" -> currentFinancialStatus(arguments)
                "query_loans" -> queryLoans(arguments)
                "query_credit_cards" -> queryCreditCards(arguments)
                "query_schedules" -> querySchedules(arguments)
                "query_investments" -> queryInvestments(arguments)
                "query_groups" -> queryGroups(arguments)
                "propose_entry" -> proposeEntry(arguments, name)
                "propose_loan" -> proposeLoan(arguments, name)
                else -> throw ToolContractException(
                    "UNKNOWN_TOOL",
                    "You called '$name', but that tool does not exist.",
                    "Call one of: ${TOOL_NAMES.joinToString()}"
                )
            }
        } catch (failure: ToolContractException) {
            AssistantToolResult(assistantToolError(name, failure.code, failure.mistake, failure.correction, failure.retryable).toString(), authoritative = false)
        } catch (failure: Exception) {
            AssistantToolResult(
                assistantToolError(
                    name,
                    "INTERNAL_TOOL_ERROR",
                    "Venusta could not complete the validated read operation.",
                    "Do not repeat the tool call. Give a brief final response saying the financial data is temporarily unavailable.",
                    retryable = false
                ).toString(),
                authoritative = false
            )
        }
    }

    /** The simple activity search: plain words become the full query. */
    private fun findActivity(args: JSONObject): AssistantToolResult {
        args.requireOnly("period", "start", "end", "kind", "category", "account", "text", "group_by")
        val forward = JSONObject()
        args.optionalReference("period")?.let { forward.put("period", it.uppercase().replace(' ', '_')) }
        args.optionalReference("start")?.let { forward.put("start", it).put("endInclusive", args.optionalReference("end") ?: today().toString()) }
            ?: args.optionalReference("end")?.let { throw ToolContractException("INCOMPLETE_DATE_RANGE", "end was sent without start.", "Send start and end, or a period.") }
        listOf("category", "account", "text").forEach { key -> args.optionalReference(key)?.let { forward.put(key, it) } }
        when (val kind = args.optionalReference("kind")?.lowercase()) {
            null, "all", "any" -> Unit
            "spending", "spent", "expense", "expenses" -> forward.put("directions", JSONArray().put("ECONOMIC_EXPENSE"))
            "income", "earnings" -> forward.put("directions", JSONArray().put("ECONOMIC_INCOME"))
            "transfer", "transfers" -> forward.put("types", JSONArray().put("TRANSFER"))
            "loan", "loans" -> forward.put("types", JSONArray().put("LOAN_STARTED").put("LOAN_PAYMENT"))
            "investment", "investments" -> forward.put("types", JSONArray().put("INVESTMENT_CONTRIBUTION").put("INVESTMENT_DISTRIBUTION"))
            else -> throw ToolContractException("INVALID_ENUM", "kind '$kind' is not valid.", "Use kind=spending, income, transfer, loan or investment, or omit it.")
        }
        args.optionalReference("group_by")?.let { word ->
            val group = when (word.lowercase()) { "week" -> "ISO_WEEK"; "type" -> "FACT_TYPE"; else -> word.uppercase() }
            if (QueryGroupBy.entries.none { it.name == group }) throw ToolContractException(
                "INVALID_ENUM", "group_by '$word' is not valid.", "Use group_by=category, account, month, day or year, or omit it."
            )
            forward.put("groupBy", group)
        }
        return queryActivity(forward, "find_activity")
    }

    /** One read tool for everything that is not a list of entries. */
    private fun getDetails(args: JSONObject): AssistantToolResult {
        args.requireOnly("area", "name")
        val area = args.optionalReference("area")?.lowercase()?.replace(' ', '_') ?: "status"
        val forward = JSONObject().apply { args.optionalReference("name")?.let { put("query", it) } }
        return when (area) {
            "status", "balance", "balances", "account", "accounts", "overview", "totals", "net_worth" -> currentFinancialStatus(JSONObject())
            "loans", "loan", "debts", "debt" -> queryLoans(forward)
            "cards", "card", "credit_cards", "credit_card" -> queryCreditCards(forward)
            "schedules", "schedule", "subscriptions", "subscription", "bills", "upcoming" -> querySchedules(forward)
            "investments", "investment" -> queryInvestments(forward)
            "groups", "group" -> queryGroups(forward)
            "budgets", "budget", "limits" -> queryBudgets()
            "settings", "setting", "preferences" -> querySettings()
            else -> throw ToolContractException("INVALID_ENUM", "area '$area' is not valid.", "Use area=status, loans, cards, schedules, investments, groups, budgets or settings.")
        }
    }

    private fun queryActivity(args: JSONObject, tool: String = "query_activity"): AssistantToolResult {
        args.requireOnly(
            "period", "start", "endInclusive", "directions", "types", "account", "category", "loan", "schedule", "investment", "group", "text",
            "groupBy", "sort", "offset", "limit", "minimumAmount", "maximumAmount"
        )
        val state = currentState()
        val range = activityRange(args, state, today())
        val account = args.optionalReference("account")?.let { resolveAccount(state, it) }
        val category = args.optionalReference("category")?.let { ref ->
            resolveReference("category", ref, state.categories.filter { it.active }.map { it.id to it.name })
        }
        val loan = args.optionalReference("loan")?.let { resolveReference("loan", it, state.loans.map { loan -> loan.id to loan.counterparty }) }
        val schedule = args.optionalReference("schedule")?.let { resolveReference("schedule", it, state.scheduledPayments.map { schedule -> schedule.id to schedule.title }) }
        val investment = args.optionalReference("investment")?.let { resolveReference("investment", it, state.investments.map { investment -> investment.id to investment.name }) }
        val group = args.optionalReference("group")?.let { resolveReference("group", it, state.groups.map { group -> group.id to group.name }) }
        val query = FinanceQuery(
            dateRange = range?.let { QueryDateRange(it.first.toEpochDay(), it.second.toEpochDay()) },
            factTypes = args.enumSet<FinanceFactType>("types", ignore = DIRECTION_WORDS.keys),
            directions = args.enumSet<QueryDirection>("directions", ignore = DIRECTION_WORDS.keys) + args.directionWords(),
            accountIds = account?.let { setOf(canonicalId("account", it.id)) } ?: emptySet(),
            categoryIds = category?.let { setOf(canonicalId("category", it.first)) } ?: emptySet(),
            loanIds = loan?.let { setOf(canonicalId("loan", it.first)) } ?: emptySet(),
            scheduleIds = schedule?.let { setOf(canonicalId("schedule", it.first)) } ?: emptySet(),
            investmentIds = investment?.let { setOf(canonicalId("investment", it.first)) } ?: emptySet(),
            groupIds = group?.let { setOf(canonicalId("group", it.first)) } ?: emptySet(),
            text = args.optionalReference("text")?.take(160),
            minimumGrossMinor = args.optionalAmount("minimumAmount", state.currencyCode),
            maximumGrossMinor = args.optionalAmount("maximumAmount", state.currencyCode),
            groupBy = args.optionalEnum("groupBy", QueryGroupBy.NONE),
            sort = args.optionalEnum("sort", QuerySort.NEWEST_FIRST),
            offset = args.optionalBoundedInt("offset", 0, 0, 1_000_000),
            limit = args.optionalBoundedInt("limit", 10, 1, 25)
        )
        val result = FinanceQueryEngine.query(projection.facts(state), query)
        val data = result.toSafeJson()
        if (range != null) data.put("range", JSONObject().put("start", range.first.toString()).put("endInclusive", range.second.toString()))
        if (result.totalMatchingCount == 0 && range != null) {
            // Small models often guess the wrong year or month; say so plainly.
            data.put("note", "No records between ${range.first} and ${range.second}. Today is ${today()}. For relative dates use period.")
        }
        return AssistantToolResult(ok(tool).put("data", data).toString())
    }

    private fun currentFinancialStatus(args: JSONObject): AssistantToolResult {
        args.requireOnly("asOf")
        val state = currentState()
        val asOf = args.optionalDate("asOf") ?: today()
        val cycle = monthlyCycle(asOf, state.monthStartDay)
        val factsThroughAsOf = projection.facts(state).filter { it.moment.epochDay <= asOf.toEpochDay() }
        val cycleFacts = FinanceQueryEngine.query(
            factsThroughAsOf,
            FinanceQuery(dateRange = QueryDateRange(cycle.start.toEpochDay(), asOf.toEpochDay()), limit = 1)
        )
        val lifetimeFacts = FinanceQueryEngine.query(
            factsThroughAsOf,
            FinanceQuery(limit = 1)
        )
        val requirement = cycleCashRequirement(state, asOf)
        val balances = accountBalances(state, asOf)
        val overallAsOf = state.financialAccounts.filter { it.nature.name == "ASSET" && it.liquidity.name == "LIQUID" }
            .sumOf { balances[it.id] ?: 0L }
        val cardLiabilities = state.financialAccounts.filter { it.active && it.type == FinancialAccountType.CREDIT_CARD }
            .sumOf { (balances[it.id] ?: 0L).coerceAtLeast(0L) }
        val groupPayables = totalGroupPayables(state)
        val loanLiabilities = totalLoanLiabilities(state, asOf)
        val status = JSONObject()
            .put("asOf", asOf.toString())
            .put("currency", state.currencyCode)
            .put("overallAvailable", toolMoney(overallAsOf, state.currencyCode))
            .put("personalNetWorth", toolMoney(personalNetWorth(state, asOf), state.currencyCode))
            .put("owedToYou", toolMoney(amountOwedToUser(state, asOf), state.currencyCode))
            .put("owedByYou", toolMoney(groupPayables + loanLiabilities + cardLiabilities, state.currencyCode))
            .put("groupPayables", toolMoney(groupPayables, state.currencyCode))
            .put("loanLiabilities", toolMoney(loanLiabilities, state.currencyCode))
            .put("creditCardLiabilities", toolMoney(cardLiabilities, state.currencyCode))
            .put("earnedIncomeToDate", lifetimeFacts.totals.economicIncome.toJson())
            .put("cycle", JSONObject()
                .put("start", cycle.start.toString()).put("endInclusive", cycle.endInclusive.toString())
                .put("income", cycleFacts.totals.economicIncome.toJson())
                .put("economicSpending", cycleFacts.totals.economicExpense.toJson())
                .put("cashIn", cycleFacts.totals.cashIn.toJson())
                .put("cashOut", cycleFacts.totals.cashOut.toJson())
                .put("accountOut", toolMoney(accountOutflowMinor(state, cycle.start, asOf), state.currencyCode))
                .put("paidSoFar", toolMoney(requirement.paidSoFarMinor, state.currencyCode))
                .put("stillDue", toolMoney(requirement.stillDueMinor, state.currencyCode))
                .put("expectedOutgo", toolMoney(requirement.expectedOutgoMinor, state.currencyCode))
                .put("availableAfterCommitments", toolMoney(overallAsOf - requirement.stillDueMinor, state.currencyCode))
                .put("loanPaymentsDue", toolMoney(requirement.loanPaymentsDueMinor, state.currencyCode))
                .put("scheduledPaymentsDue", toolMoney(requirement.scheduledPaymentsDueMinor, state.currencyCode))
                .put("groupAmountsOwed", toolMoney(requirement.groupAmountsOwedMinor, state.currencyCode))
                .put("dueOccurrenceCount", requirement.dueOccurrenceCount))
            .put("accounts", JSONArray(state.financialAccounts.filter { it.active }.map { account ->
                JSONObject().put("id", account.id).put("name", account.name).put("type", account.type.name)
                    .put("nature", account.nature.name).put("liquidity", account.liquidity.name)
                    .put("balance", toolMoney(balances[account.id] ?: 0L, state.currencyCode))
            }))
            .put("upcoming", upcomingPaymentsJson(state, asOf))
        return AssistantToolResult(ok("current_financial_status").put("data", status).toString())
    }

    private fun queryLoans(args: JSONObject): AssistantToolResult {
        args.requireOnly("query", "asOf")
        val state = currentState()
        val asOf = args.optionalDate("asOf") ?: today()
        val needle = args.optionalReference("query")?.lowercase()
        val loans = state.loans.filter { loan -> nameMatches(needle, loan.id, loan.counterparty) }
            .requireFound(needle, "loan", state.loans.map { it.counterparty })
        val items = loans.take(20).map { loan ->
            val payments = state.loanPayments.filter { it.loanId == loan.id && it.epochDay <= asOf.toEpochDay() }.sortedByDescending { it.epochDay }
            val next = nextLoanDue(loan, state)
            JSONObject().put("ref", "loan:${loan.id}").put("counterparty", loan.counterparty).put("direction", loan.direction.name)
                .put("purpose", loan.purpose.name).put("planType", loan.planType.name).put("account", state.accountName(loan.account))
                .put("principal", toolMoney(loan.principalMinor, state.currencyCode))
                .put("outstandingPrincipal", toolMoney(loanOutstandingPrincipal(loan, state), state.currencyCode))
                .put("accruedInterest", toolMoney(loanAccruedInterest(loan, state, asOf), state.currencyCode))
                .put("totalOutstanding", toolMoney(loanBalanceWithAccruedInterest(loan, state, asOf), state.currencyCode))
                .put("annualInterestBps", loan.annualInterestBps).put("start", LocalDate.ofEpochDay(loan.startEpochDay).toString())
                .put("nextDue", next?.toString()).put("nextExpectedAmount", next?.let { toolMoney(expectedLoanPayment(loan, state, it), state.currencyCode) })
                .put("payments", JSONArray(payments.take(10).map { payment ->
                    JSONObject().put("ref", "loan-payment:${payment.id}").put("date", LocalDate.ofEpochDay(payment.epochDay).toString())
                        .put("total", toolMoney(payment.amountMinor, state.currencyCode))
                        .put("principal", toolMoney(payment.principalMinor, state.currencyCode))
                        .put("interest", toolMoney(payment.interestMinor, state.currencyCode)).put("affectsCash", payment.affectsCashBalance)
                }))
        }
        return AssistantToolResult(ok("query_loans").put("data", JSONObject().put("asOf", asOf.toString()).put("currency", state.currencyCode).put("count", loans.size).put("returnedCount", items.size).put("loans", JSONArray(items))).toString())
    }

    private fun queryCreditCards(args: JSONObject): AssistantToolResult {
        args.requireOnly("query", "asOf", "start", "endInclusive")
        val state = currentState()
        val asOf = args.optionalDate("asOf") ?: today()
        val range = args.optionalRange("start", "endInclusive")
        val needle = args.optionalReference("query")?.lowercase()
        val cards = state.financialAccounts.filter { it.active && it.type == FinancialAccountType.CREDIT_CARD }
            .filter { nameMatches(needle, it.id, it.name) }
            .requireFound(needle, "credit card", state.financialAccounts.filter { it.active && it.type == FinancialAccountType.CREDIT_CARD }.map { it.name })
        val balances = accountBalances(state, asOf)
        val facts = projection.facts(state)
        val items = cards.take(10).map { card ->
            val activity = FinanceQueryEngine.query(facts, FinanceQuery(
                dateRange = range?.let { QueryDateRange(it.first.toEpochDay(), it.second.toEpochDay()) },
                creditCardAccountIds = setOf(canonicalId("account", card.id)), limit = 10
            ))
            JSONObject().put("id", card.id).put("name", card.name)
                .put("balanceOwed", toolMoney(balances[card.id] ?: 0L, state.currencyCode))
                .put("activity", activity.toSafeJson())
                .put("unavailableFields", JSONArray(listOf("creditLimit", "statementDay", "paymentDueDay", "minimumPayment")))
        }
        return AssistantToolResult(ok("query_credit_cards").put("data", JSONObject().put("asOf", asOf.toString()).put("currency", state.currencyCode).put("count", cards.size).put("returnedCount", items.size).put("cards", JSONArray(items))).toString())
    }

    private fun querySchedules(args: JSONObject): AssistantToolResult {
        args.requireOnly("query", "from", "to")
        val state = currentState()
        val from = args.optionalDate("from") ?: today()
        val to = args.optionalDate("to") ?: from.plusYears(1)
        if (to.isBefore(from)) throw ToolContractException("INVALID_DATE_RANGE", "to is before from.", "Use ISO dates with from on or before to.")
        val needle = args.optionalReference("query")?.lowercase()
        val schedules = state.scheduledPayments.filter { payment ->
            nameMatches(needle, payment.id, payment.title, payment.category)
        }.requireFound(needle, "schedule", state.scheduledPayments.map { it.title })
        val scheduleItems = schedules.take(50).map { payment ->
            val next = nextScheduledDue(payment)
            JSONObject().put("ref", "schedule:${payment.id}").put("title", payment.title).put("active", payment.active)
                .put("amount", toolMoney(payment.amountMinor, state.currencyCode)).put("category", payment.category)
                .put("account", state.accountName(payment.account)).put("intervalCount", payment.intervalCount)
                .put("intervalUnit", payment.intervalUnit.name).put("nextDue", next?.toString())
                .put("nextDueInRange", next?.takeIf { !it.isBefore(from) && !it.isAfter(to) }?.toString())
                .put("completedOccurrenceCount", payment.completedDueEpochDays.distinct().size)
                .put("completedDueDates", JSONArray(payment.completedDueEpochDays.distinct().sortedDescending().take(20).map {
                    LocalDate.ofEpochDay(it).toString()
                }))
        }
        val upcoming = upcomingPayments(state, from).filter { !it.dueDate.isAfter(to) }.take(50)
        return AssistantToolResult(ok("query_schedules").put("data", JSONObject()
            .put("from", from.toString()).put("to", to.toString()).put("currency", state.currencyCode)
            .put("count", schedules.size).put("returnedCount", scheduleItems.size).put("schedules", JSONArray(scheduleItems))
            .put("upcomingObligations", JSONArray(upcoming.map { it.toJson(state) }))).toString())
    }

    private fun queryInvestments(args: JSONObject): AssistantToolResult {
        args.requireOnly("query", "asOf")
        val state = currentState()
        val asOf = args.optionalDate("asOf") ?: today()
        val needle = args.optionalReference("query")?.lowercase()
        val matches = investmentSummaries(state, asOf).filter { summary ->
            nameMatches(needle, summary.investment.id, summary.investment.name)
        }.requireFound(needle, "investment", state.investments.map { it.name })
        val items = matches.take(50).map { summary ->
            JSONObject().put("id", summary.investment.id).put("name", summary.investment.name)
                .put("kind", summary.investment.kind.name).put("archived", summary.investment.archived)
                .put("ownershipBps", summary.investment.ownershipBps).put("costBasis", toolMoney(summary.costBasisMinor, state.currencyCode))
                .put("currentValue", toolMoney(summary.currentValueMinor, state.currencyCode))
                .put("unrealizedGain", toolMoney(summary.unrealizedGainMinor, state.currencyCode))
                .put("realizedGain", toolMoney(summary.realizedGainMinor, state.currencyCode))
                .put("distributions", toolMoney(summary.distributionsMinor, state.currencyCode))
                .put("ownerSalary", toolMoney(summary.ownerSalaryMinor, state.currencyCode))
                .put("businessCash", toolMoney(summary.businessCashMinor, state.currencyCode))
                .put("businessProfit", toolMoney(summary.businessProfitMinor, state.currencyCode))
                .put("businessAssets", toolMoney(summary.businessAssetsMinor, state.currencyCode))
                .put("businessLiabilities", toolMoney(summary.businessLiabilitiesMinor, state.currencyCode))
        }
        return AssistantToolResult(ok("query_investments").put("data", JSONObject().put("asOf", asOf.toString()).put("currency", state.currencyCode).put("count", matches.size).put("returnedCount", items.size).put("investments", JSONArray(items))).toString())
    }

    private fun queryGroups(args: JSONObject): AssistantToolResult {
        args.requireOnly("query")
        val state = currentState()
        val needle = args.optionalReference("query")?.lowercase()
        val matches = state.groups.filter { group -> nameMatches(needle, group.id, group.name) }
            .requireFound(needle, "group", state.groups.map { it.name })
        val items = matches.take(50).map { group ->
                val balances = groupBalances(group)
                JSONObject().put("id", group.id).put("name", group.name).put("members", JSONArray(group.members))
                    .put("entryCount", group.expenses.size).put("settlementCount", group.settlements.size)
                    .put("yourBalance", toolMoney(balances[state.ownerName] ?: 0L, state.currencyCode))
                    .put("balances", JSONArray(balances.entries.sortedBy { it.key }.map { (member, amount) ->
                        JSONObject().put("member", member).put("balance", toolMoney(amount, state.currencyCode))
                    }))
            }
        return AssistantToolResult(ok("query_groups").put("data", JSONObject().put("currency", state.currencyCode).put("count", matches.size).put("returnedCount", items.size).put("groups", JSONArray(items))).toString())
    }

    // ---- Changes to existing records, new record kinds and settings ----
    // Every ledger change becomes a card; the user confirms it, and Undo stays on it until the chat is cleared.

    private fun shown(minor: Long, state: FinanceState) = com.venusta.app.ui.money(minor, state.currencyCode)
    private fun shownDay(epochDay: Long) = LocalDate.ofEpochDay(epochDay).toString()

    private fun changeResult(tool: String, change: AssistantRecordChange, warnings: List<String> = emptyList()): AssistantToolResult {
        val draft = AssistantEntryDraft(
            source = AssistantEntrySource.CHAT, type = TransactionType.EXPENSE, amountMinor = 0, category = "", accountId = "", accountName = "",
            date = today(), note = "", warnings = warnings, change = change
        )
        val card = JSONObject().put("title", change.title).put("subject", change.subject)
            .put("changes", JSONArray(change.rows.map { "${it.label}: ${it.before ?: "-"} -> ${it.after ?: "-"}" }))
        return AssistantToolResult(
            JSONObject().put("status", "OK").put("tool", tool).put("saved", false).put("card", card).put("warnings", JSONArray(warnings))
                .put("next", "The card is ready; nothing has changed yet. The user confirms it on the card. If the user asked for more, call the next tool; otherwise return type=final.")
                .toString(),
            draft = draft
        )
    }

    private fun requireRef(args: JSONObject): String = (args.optionalReference("ref") ?: throw ToolContractException(
        "MISSING_ARGUMENT", "ref is required.",
        "First call find_activity or get_details, then send the entry's ref exactly as it appears there, such as ref=\"transfer:...\"."
    )).let { ref -> if (ref.startsWith("transaction:")) "personal:" + ref.removePrefix("transaction:") else ref }

    private fun unknownRef(ref: String): Nothing = throw ToolContractException(
        "NOT_FOUND", "No entry has ref '$ref'.", "Call find_activity or get_details again and copy the ref of the entry the user means."
    )

    /** A category name from the ledger when one matches, otherwise the user's own words as a new category. */
    private fun categoryName(state: FinanceState, value: String): String =
        state.categories.firstOrNull { it.active && it.name.equals(value.trim(), true) }?.name ?: value.trim().take(80)

    private fun memberName(group: com.venusta.app.data.FriendGroup, value: String, state: FinanceState): String {
        val clean = value.trim()
        // Groups name the owner either by name or as "You" / "Me".
        if (clean.lowercase() in setOf("me", "i", "myself", "you", "user")) {
            group.members.firstOrNull { it.equals(state.ownerName, true) || it.equals("you", true) || it.equals("me", true) }?.let { return it }
        }
        return group.members.firstOrNull { it.equals(clean, true) } ?: throw ToolContractException(
            "NOT_FOUND", "'$clean' is not in ${group.name}.", "Use one of the members: ${group.members.joinToString()}."
        )
    }

    private fun findGroup(state: FinanceState, value: String) =
        resolveReference("group", value, state.groups.map { it.id to it.name }).let { (id, _) -> state.groups.first { it.id == id } }

    private fun editDate(args: JSONObject): LocalDate? = if (args.has("date")) entryDate(args) else null

    /** Changes chosen fields of one saved record. Fields left out stay as they are. */
    private fun editEntry(args: JSONObject): AssistantToolResult {
        args.requireOnly("ref", "amount", "category", "account", "date", "note", "title", "from", "to", "person", "paid_by", "active")
        val state = currentState()
        val ref = requireRef(args)
        val prefix = ref.substringBefore(':')
        val key = ref.substringAfter(':', "")
        val amount = args.optionalAmount("amount", state.currencyCode)?.also {
            if (it <= 0L || it > MAX_ENTRY_MINOR) throw ToolContractException("INVALID_ARGUMENT", "amount must be more than zero.", "Send the new amount as a positive number.")
        }
        val date = editDate(args)
        val note = args.optionalReference("note")?.take(2_000)
        val account = args.optionalReference("account")?.let { resolveAccount(state, it) }
        val category = args.optionalReference("category")?.let { categoryName(state, it) }
        val rows = mutableListOf<AssistantChangeRow>()
        fun <T> row(label: String, before: T, after: T, text: (T) -> String = { it.toString() }) {
            if (before != after) rows += AssistantChangeRow(label, text(before), text(after))
        }
        val money = { minor: Long -> shown(minor, state) }
        val (what, subject, command) = when (prefix) {
            "personal" -> {
                val t = state.transactions.firstOrNull { it.id == key } ?: unknownRef(ref)
                if (amount != null && t.lineItems.isNotEmpty() && amount != t.amountMinor) throw ToolContractException(
                    "NOT_ALLOWED", "This entry is split into items, so its amount comes from them.", "Give a final answer: the user changes the items in the app.", retryable = false
                )
                val after = t.copy(
                    amountMinor = amount ?: t.amountMinor, category = category ?: t.category, account = account?.id ?: t.account,
                    epochDay = date?.toEpochDay() ?: t.epochDay, note = note ?: t.note
                )
                row("Amount", t.amountMinor, after.amountMinor, money); row("Category", t.category, after.category)
                row("Account", state.accountName(t.account), state.accountName(after.account)); row("Date", shownDay(t.epochDay), shownDay(after.epochDay))
                row("Note", t.note, after.note)
                Triple(if (t.type == TransactionType.INCOME) "Income" else "Expense", "${t.note.lineSequence().firstOrNull()?.takeIf { it.isNotBlank() } ?: t.category} · ${money(t.amountMinor)} · ${shownDay(t.epochDay)}", LedgerCommand.SaveTransaction(after))
            }
            "transfer" -> {
                val t = state.transfers.firstOrNull { it.id == key } ?: unknownRef(ref)
                val from = args.optionalReference("from")?.let { resolveAccount(state, it) }
                val to = args.optionalReference("to")?.let { resolveAccount(state, it) }
                val after = t.copy(amountMinor = amount ?: t.amountMinor, fromAccount = from?.id ?: t.fromAccount, toAccount = to?.id ?: t.toAccount,
                    epochDay = date?.toEpochDay() ?: t.epochDay, note = note ?: t.note)
                if (after.fromAccount == after.toAccount) throw ToolContractException("INVALID_ARGUMENT", "from and to would be the same account.", "Send two different accounts.")
                row("Amount", t.amountMinor, after.amountMinor, money); row("From", state.accountName(t.fromAccount), state.accountName(after.fromAccount))
                row("To", state.accountName(t.toAccount), state.accountName(after.toAccount)); row("Date", shownDay(t.epochDay), shownDay(after.epochDay)); row("Note", t.note, after.note)
                Triple("Transfer", "${state.accountName(t.fromAccount)} → ${state.accountName(t.toAccount)} · ${money(t.amountMinor)}", LedgerCommand.SaveTransfer(after))
            }
            "loan-payment" -> {
                val p = state.loanPayments.firstOrNull { it.id == key } ?: unknownRef(ref)
                val loan = state.loans.firstOrNull { it.id == p.loanId } ?: unknownRef(ref)
                val total = amount ?: p.amountMinor
                // Principal first, up to what was still owed before this payment; the rest is interest.
                val principal = minOf(total, loanOutstanding(loan, state) + p.principalMinor)
                val after = p.copy(amountMinor = total, principalMinor = principal, interestMinor = total - principal, account = account?.id ?: p.account,
                    epochDay = date?.toEpochDay() ?: p.epochDay, note = note ?: p.note)
                row("Amount", p.amountMinor, after.amountMinor, money); row("Interest", p.interestMinor, after.interestMinor, money)
                row("Account", state.accountName(p.account), state.accountName(after.account)); row("Date", shownDay(p.epochDay), shownDay(after.epochDay)); row("Note", p.note, after.note)
                Triple("Loan payment", "${loan.counterparty} · ${money(p.amountMinor)} · ${shownDay(p.epochDay)}", LedgerCommand.SaveLoanPayment(after))
            }
            "loan" -> {
                val loan = state.loans.firstOrNull { it.id == key } ?: unknownRef(ref)
                if (amount != null || date != null || account != null) throw ToolContractException(
                    "NOT_ALLOWED", "A loan's amount, account and dates change its whole repayment plan.",
                    "Give a final answer: only the person and note change here; the rest changes under Loans in the app.", retryable = false
                )
                val after = loan.copy(counterparty = args.optionalReference("person")?.take(120) ?: loan.counterparty, note = note ?: loan.note)
                row("Person", loan.counterparty, after.counterparty); row("Note", loan.note, after.note)
                Triple("Loan", "${loan.counterparty} · ${money(loan.principalMinor)}", LedgerCommand.SaveLoanDetails(after))
            }
            "investment" -> {
                val e = state.investmentEntries.firstOrNull { it.id == key } ?: unknownRef(ref)
                val name = state.investments.firstOrNull { it.id == e.investmentId }?.name ?: "Investment"
                val after = e.copy(amountMinor = amount ?: e.amountMinor, epochDay = date?.toEpochDay() ?: e.epochDay, note = note ?: e.note,
                    personalAccountId = if (e.personalAccountId != null && account != null) account.id else e.personalAccountId)
                row("Amount", e.amountMinor, after.amountMinor, money); row("Date", shownDay(e.epochDay), shownDay(after.epochDay)); row("Note", e.note, after.note)
                row("Account", e.personalAccountId?.let { state.accountName(it) }.orEmpty(), after.personalAccountId?.let { state.accountName(it) }.orEmpty())
                Triple("Investment entry", "$name · ${money(e.amountMinor)} · ${shownDay(e.epochDay)}", LedgerCommand.SaveInvestmentEntry(after))
            }
            "group" -> {
                val group = state.groups.firstOrNull { it.id == key.substringBefore(':') } ?: unknownRef(ref)
                val e = group.expenses.firstOrNull { it.id == key.substringAfter(':') } ?: unknownRef(ref)
                val after = e.copy(title = args.optionalReference("title")?.take(160) ?: e.title, amountMinor = amount ?: e.amountMinor, category = category ?: e.category,
                    epochDay = date?.toEpochDay() ?: e.epochDay, note = note ?: e.note,
                    paidBy = args.optionalReference("paid_by")?.let { memberName(group, it, state) } ?: e.paidBy)
                row("Title", e.title, after.title); row("Amount", e.amountMinor, after.amountMinor, money); row("Category", e.category, after.category)
                row("Paid by", e.paidBy, after.paidBy); row("Date", shownDay(e.epochDay), shownDay(after.epochDay)); row("Note", e.note, after.note)
                Triple("Shared expense", "${e.title} · ${group.name} · ${money(e.amountMinor)}", LedgerCommand.SaveSharedEntry(group.id, after))
            }
            "settlement" -> {
                val group = state.groups.firstOrNull { it.id == key.substringBefore(':') } ?: unknownRef(ref)
                val s = group.settlements.firstOrNull { it.id == key.substringAfter(':') } ?: unknownRef(ref)
                val after = s.copy(amountMinor = amount ?: s.amountMinor, epochDay = date?.toEpochDay() ?: s.epochDay)
                row("Amount", s.amountMinor, after.amountMinor, money); row("Date", shownDay(s.epochDay), shownDay(after.epochDay))
                Triple("Settlement", "${s.from} → ${s.to} · ${group.name} · ${money(s.amountMinor)}", LedgerCommand.SaveSettlement(group.id, after))
            }
            "schedule" -> {
                val s = state.scheduledPayments.firstOrNull { it.id == key } ?: unknownRef(ref)
                val active = args.optionalReference("active")?.lowercase()?.let { it in setOf("true", "yes", "on", "active", "resume") }
                val after = s.copy(title = args.optionalReference("title")?.take(160) ?: s.title, amountMinor = amount ?: s.amountMinor, category = category ?: s.category,
                    account = account?.id ?: s.account, note = note ?: s.note, active = active ?: s.active)
                row("Title", s.title, after.title); row("Amount", s.amountMinor, after.amountMinor, money); row("Category", s.category, after.category)
                row("Account", state.accountName(s.account), state.accountName(after.account)); row("Note", s.note, after.note)
                row("Status", s.active, after.active) { if (it) "active" else "paused" }
                Triple("Scheduled payment", "${s.title} · ${money(s.amountMinor)}", LedgerCommand.SaveSchedule(after))
            }
            "budget" -> {
                val b = state.budgets.firstOrNull { it.category.equals(key, true) } ?: unknownRef(ref)
                val after = b.copy(category = category ?: b.category, monthlyLimitMinor = amount ?: b.monthlyLimitMinor)
                row("Category", b.category, after.category); row("Monthly limit", b.monthlyLimitMinor, after.monthlyLimitMinor, money)
                Triple("Budget", "${b.category} · ${money(b.monthlyLimitMinor)} a month", LedgerCommand.SaveBudget(b.category, after))
            }
            else -> unknownRef(ref)
        }
        if (rows.isEmpty()) throw ToolContractException(
            "NO_CHANGE", "Nothing would change.", "Send the ref and only the fields the user wants changed, with their new values."
        )
        return changeResult("edit_entry", AssistantRecordChange(AssistantChangeAction.EDIT, what, subject, rows, command))
    }

    /** Prepares the removal of one saved record. The user confirms it on the card, and Undo brings it back. */
    private fun deleteEntry(args: JSONObject): AssistantToolResult {
        args.requireOnly("ref")
        val state = currentState()
        val ref = requireRef(args)
        val key = ref.substringAfter(':', "")
        val money = { minor: Long -> shown(minor, state) }
        fun rows(vararg pairs: Pair<String, String>) = pairs.filter { it.second.isNotBlank() }.map { AssistantChangeRow(it.first, it.second, null) }
        val warnings = mutableListOf<String>()
        val change = when (ref.substringBefore(':')) {
            "personal" -> state.transactions.firstOrNull { it.id == key }?.let { t ->
                if (t.scheduledPaymentId != null) warnings += "This payment was marked paid on a schedule; deleting it makes that due date unpaid again."
                AssistantRecordChange(AssistantChangeAction.DELETE, if (t.type == TransactionType.INCOME) "Income" else "Expense",
                    "${t.note.lineSequence().firstOrNull()?.takeIf { it.isNotBlank() } ?: t.category} · ${money(t.amountMinor)} · ${shownDay(t.epochDay)}",
                    rows("Amount" to money(t.amountMinor), "Category" to t.category, "Account" to state.accountName(t.account), "Date" to shownDay(t.epochDay)), LedgerCommand.Delete(ref))
            }
            "transfer" -> state.transfers.firstOrNull { it.id == key }?.let { t ->
                AssistantRecordChange(AssistantChangeAction.DELETE, "Transfer", "${state.accountName(t.fromAccount)} → ${state.accountName(t.toAccount)} · ${money(t.amountMinor)}",
                    rows("Amount" to money(t.amountMinor), "Date" to shownDay(t.epochDay)), LedgerCommand.Delete(ref))
            }
            "loan" -> state.loans.firstOrNull { it.id == key }?.let { loan ->
                val payments = state.loanPayments.count { it.loanId == loan.id }
                if (payments > 0) warnings += "This also removes its $payments payment${if (payments == 1) "" else "s"}."
                AssistantRecordChange(AssistantChangeAction.DELETE, "Loan", "${loan.counterparty} · ${money(loan.principalMinor)}",
                    rows("Amount" to money(loan.principalMinor), "Started" to shownDay(loan.startEpochDay)), LedgerCommand.Delete(ref))
            }
            "loan-payment" -> state.loanPayments.firstOrNull { it.id == key }?.let { p ->
                val loan = state.loans.firstOrNull { it.id == p.loanId }
                AssistantRecordChange(AssistantChangeAction.DELETE, "Loan payment", "${loan?.counterparty ?: "Loan"} · ${money(p.amountMinor)} · ${shownDay(p.epochDay)}",
                    rows("Amount" to money(p.amountMinor), "Date" to shownDay(p.epochDay)), LedgerCommand.Delete(ref))
            }
            "investment" -> state.investmentEntries.firstOrNull { it.id == key }?.let { e ->
                val name = state.investments.firstOrNull { it.id == e.investmentId }?.name ?: "Investment"
                AssistantRecordChange(AssistantChangeAction.DELETE, "Investment entry", "$name · ${money(e.amountMinor)} · ${shownDay(e.epochDay)}",
                    rows("Type" to e.type.label, "Amount" to money(e.amountMinor), "Date" to shownDay(e.epochDay)), LedgerCommand.Delete(ref))
            }
            "group" -> state.groups.firstOrNull { it.id == key.substringBefore(':') }?.let { group ->
                group.expenses.firstOrNull { it.id == key.substringAfter(':') }?.let { e ->
                    AssistantRecordChange(AssistantChangeAction.DELETE, "Shared expense", "${e.title} · ${group.name} · ${money(e.amountMinor)}",
                        rows("Amount" to money(e.amountMinor), "Paid by" to e.paidBy, "Date" to shownDay(e.epochDay)), LedgerCommand.Delete(ref))
                }
            }
            "settlement" -> state.groups.firstOrNull { it.id == key.substringBefore(':') }?.let { group ->
                group.settlements.firstOrNull { it.id == key.substringAfter(':') }?.let { s ->
                    AssistantRecordChange(AssistantChangeAction.DELETE, "Settlement", "${s.from} → ${s.to} · ${group.name} · ${money(s.amountMinor)}",
                        rows("Amount" to money(s.amountMinor), "Date" to shownDay(s.epochDay)), LedgerCommand.Delete(ref))
                }
            }
            "schedule" -> state.scheduledPayments.firstOrNull { it.id == key }?.let { s ->
                AssistantRecordChange(AssistantChangeAction.DELETE, "Scheduled payment", "${s.title} · ${money(s.amountMinor)}",
                    rows("Amount" to money(s.amountMinor), "Category" to s.category), LedgerCommand.Delete(ref))
            }
            "budget" -> state.budgets.firstOrNull { it.category.equals(key, true) }?.let { b ->
                AssistantRecordChange(AssistantChangeAction.DELETE, "Budget", "${b.category} · ${money(b.monthlyLimitMinor)} a month",
                    rows("Monthly limit" to money(b.monthlyLimitMinor)), LedgerCommand.Delete("budget:${b.category}"))
            }
            else -> null
        } ?: unknownRef(ref)
        return changeResult("delete_entry", change, warnings)
    }

    private fun addSharedExpense(args: JSONObject): AssistantToolResult {
        args.requireOnly("group", "title", "amount", "paid_by", "split_between", "category", "account", "date", "note")
        val state = currentState()
        val group = findGroup(state, args.optionalReference("group") ?: throw ToolContractException(
            "MISSING_ARGUMENT", "group is required.", "Send the group name: ${state.groups.joinToString { it.name }.ifBlank { "there are no groups yet" }}."
        ))
        val amount = requiredEntryAmount(args, state)
        val title = args.optionalReference("title")?.take(160) ?: throw ToolContractException("MISSING_ARGUMENT", "title is required.", "Send what it was for, such as title=\"Dinner\".")
        val paidBy = args.optionalReference("paid_by")?.let { memberName(group, it, state) } ?: group.members.firstOrNull { it.equals(state.ownerName, true) || it.equals("you", true) || it.equals("me", true) } ?: group.members.first()
        val split = when (val raw = args.opt("split_between")) {
            is JSONArray -> (0 until raw.length()).map { memberName(group, raw.getString(it), state) }
            is String -> raw.split(',').filter { it.isNotBlank() }.map { memberName(group, it, state) }
            else -> group.members
        }.distinct().ifEmpty { group.members }
        val date = entryDate(args)
        val (account, _) = entryAccount(args, state)
        val item = com.venusta.app.data.SharedExpense(
            id = java.util.UUID.randomUUID().toString(), title = title, amountMinor = amount, paidBy = paidBy, participants = split,
            epochDay = date.toEpochDay(), note = args.optionalReference("note")?.take(2_000).orEmpty(),
            category = args.optionalReference("category")?.let { categoryName(state, it) } ?: "Other", account = account.id
        )
        val money = { minor: Long -> shown(minor, state) }
        val rows = listOf(
            AssistantChangeRow("Amount", null, money(amount)), AssistantChangeRow("Paid by", null, paidBy),
            AssistantChangeRow("Split", null, "${split.joinToString()} · ${money(amount / split.size)} each"),
            AssistantChangeRow("Account", null, account.name), AssistantChangeRow("Date", null, date.toString())
        )
        return changeResult("add_shared_expense", AssistantRecordChange(AssistantChangeAction.ADD, "Shared expense", "$title · ${group.name} · ${money(amount)}", rows,
            LedgerCommand.SaveSharedEntry(group.id, item)))
    }

    private fun addSettlement(args: JSONObject): AssistantToolResult {
        args.requireOnly("group", "from", "to", "amount", "date")
        val state = currentState()
        val group = findGroup(state, args.optionalReference("group") ?: throw ToolContractException("MISSING_ARGUMENT", "group is required.", "Send the group name."))
        val from = memberName(group, args.optionalReference("from") ?: throw ToolContractException("MISSING_ARGUMENT", "from is required.", "Send who paid."), state)
        val to = memberName(group, args.optionalReference("to") ?: throw ToolContractException("MISSING_ARGUMENT", "to is required.", "Send who received it."), state)
        if (from == to) throw ToolContractException("INVALID_ARGUMENT", "from and to are the same person.", "Send two different members.")
        val amount = requiredEntryAmount(args, state)
        val date = entryDate(args)
        val item = com.venusta.app.data.Settlement(java.util.UUID.randomUUID().toString(), from, to, amount, date.toEpochDay())
        val money = shown(amount, state)
        return changeResult("add_settlement", AssistantRecordChange(AssistantChangeAction.ADD, "Settlement", "$from → $to · ${group.name} · $money",
            listOf(AssistantChangeRow("Amount", null, money), AssistantChangeRow("Date", null, date.toString())), LedgerCommand.SaveSettlement(group.id, item)))
    }

    private fun addSchedule(args: JSONObject): AssistantToolResult {
        args.requireOnly("title", "amount", "category", "account", "repeats", "first_due", "note")
        val state = currentState()
        val title = args.optionalReference("title")?.take(160) ?: throw ToolContractException("MISSING_ARGUMENT", "title is required.", "Send the bill's name, such as title=\"Internet\".")
        val amount = requiredEntryAmount(args, state)
        val (count, unit) = when (args.optionalReference("repeats")?.lowercase() ?: "monthly") {
            "monthly", "month", "every month" -> 1 to com.venusta.app.data.ScheduleIntervalUnit.MONTHS
            "quarterly", "quarter" -> 3 to com.venusta.app.data.ScheduleIntervalUnit.MONTHS
            "yearly", "annual", "annually", "year" -> 1 to com.venusta.app.data.ScheduleIntervalUnit.YEARS
            "weekly", "week" -> 1 to com.venusta.app.data.ScheduleIntervalUnit.WEEKS
            else -> throw ToolContractException("INVALID_ENUM", "repeats is not valid.", "Send repeats=monthly, quarterly, yearly or weekly.")
        }
        val firstDue = args.optionalDate("first_due") ?: today().plusMonths(1)
        val (account, _) = entryAccount(args, state)
        val item = com.venusta.app.data.ScheduledPayment(
            id = java.util.UUID.randomUUID().toString(), title = title, amountMinor = amount,
            category = args.optionalReference("category")?.let { categoryName(state, it) } ?: "Bills", account = account.id,
            startEpochDay = firstDue.toEpochDay(), intervalCount = count, intervalUnit = unit, note = args.optionalReference("note")?.take(2_000).orEmpty()
        )
        val money = shown(amount, state)
        return changeResult("add_schedule", AssistantRecordChange(AssistantChangeAction.ADD, "Scheduled payment", "$title · $money", listOf(
            AssistantChangeRow("Amount", null, money), AssistantChangeRow("Repeats", null, args.optionalReference("repeats")?.lowercase() ?: "monthly"),
            AssistantChangeRow("First due", null, firstDue.toString()), AssistantChangeRow("Account", null, account.name)
        ), LedgerCommand.SaveSchedule(item)))
    }

    private fun setBudget(args: JSONObject): AssistantToolResult {
        args.requireOnly("category", "amount")
        val state = currentState()
        val category = args.optionalReference("category")?.let { categoryName(state, it) }
            ?: throw ToolContractException("MISSING_ARGUMENT", "category is required.", "Send the category, such as category=\"Food\".")
        val amount = requiredEntryAmount(args, state)
        val old = state.budgets.firstOrNull { it.category.equals(category, true) }
        val item = com.venusta.app.data.Budget(old?.category ?: category, amount)
        val money = { minor: Long -> shown(minor, state) }
        val change = if (old == null) AssistantRecordChange(AssistantChangeAction.ADD, "Budget", "$category · ${money(amount)} a month",
            listOf(AssistantChangeRow("Monthly limit", null, money(amount))), LedgerCommand.SaveBudget(null, item))
        else {
            if (old.monthlyLimitMinor == amount) throw ToolContractException("NO_CHANGE", "The ${old.category} budget is already ${money(amount)}.", "Reply final; nothing needs to change.", retryable = false)
            AssistantRecordChange(AssistantChangeAction.EDIT, "Budget", "${old.category} budget",
                listOf(AssistantChangeRow("Monthly limit", money(old.monthlyLimitMinor), money(amount))), LedgerCommand.SaveBudget(old.category, item))
        }
        return changeResult("set_budget", change)
    }

    /** A basic app setting. It changes at once (no card), and the chat shows Undo. */
    private fun changeSetting(args: JSONObject): AssistantToolResult {
        args.requireOnly("setting", "value")
        val state = currentState()
        var key = args.optionalReference("setting")?.lowercase()?.replace(' ', '_')?.replace('-', '_')
            ?.let { word -> when (word) { "theme", "colour", "colour_theme", "color_theme" -> "color"; "dark_mode", "light_mode", "appearance" -> "mode"; "currency_code" -> "currency"; "owner_name", "my_name" -> "name"; else -> word } }
        if (key != null && SECURITY_WORDS.any { key!!.contains(it) }) throw ToolContractException(
            "NOT_ALLOWED", "'$key' is a security setting, which only the user changes.",
            "Give a final answer: the user changes it in Settings. Do not say it changed.", retryable = false
        )
        var raw = args.optionalReference("value") ?: throw ToolContractException("MISSING_ARGUMENT", "value is required.", "Send the new value.")
        if (key in setOf("home_panel", "panel", "home", "home_panels")) {
            val parts = raw.lowercase().split('|', ' ', ':', '=', ',').filter { it.isNotBlank() }
            val panel = parts.firstOrNull { it in AssistantSettings.panels } ?: throw ToolContractException(
                "INVALID_ENUM", "Name the panel.", "Send setting=<panel> value=on|off, where panel is ${AssistantSettings.panels.keys.joinToString("|")}."
            )
            key = panel
            raw = parts.lastOrNull { it != panel } ?: raw
        }
        if (key == null || key !in AssistantSettings.keys) throw ToolContractException(
            "INVALID_ENUM", "setting '${key.orEmpty()}' cannot be changed by the assistant.",
            "Use setting=${AssistantSettings.keys.joinToString("|")}. Sign-in, server, sync, backup, app lock and erasing data stay with the user in Settings."
        )
        // "Theme: dark" means light or dark mode, not a colour.
        if (key == "color" && raw.trim().lowercase() in setOf("light", "dark", "system", "auto", "pearl", "night")) key = "mode"
        val after = AssistantSettings.normalize(key, raw).getOrElse { throw ToolContractException("INVALID_ARGUMENT", "value '$raw' is not valid for $key.", it.message ?: "Send a valid value.") }
        val before = AssistantSettings.current(state, key)
        if (before == after) throw ToolContractException("NO_CHANGE", "${AssistantSettings.label(key)} is already ${AssistantSettings.text(key, after)}.", "Reply final and say so.", retryable = false)
        val change = AssistantSettingChange(key, AssistantSettings.label(key), before, after)
        val draft = AssistantEntryDraft(
            source = AssistantEntrySource.CHAT, type = TransactionType.EXPENSE, amountMinor = 0, category = "", accountId = "", accountName = "",
            date = today(), note = "", setting = change
        )
        return AssistantToolResult(
            JSONObject().put("status", "OK").put("tool", "change_setting").put("applied", true)
                .put("setting", key).put("from", AssistantSettings.text(key, before)).put("to", AssistantSettings.text(key, after))
                .put("next", "Venusta applies it now, and the user can undo it. Reply type=final in one short sentence.").toString(),
            draft = draft
        )
    }

    private fun queryBudgets(): AssistantToolResult {
        val state = currentState()
        val items = state.budgets.map {
            JSONObject().put("ref", "budget:${it.category}").put("category", it.category).put("monthlyLimit", toolMoney(it.monthlyLimitMinor, state.currencyCode))
        }
        return AssistantToolResult(ok("get_details").put("data", JSONObject().put("count", items.size).put("budgets", JSONArray(items))).toString())
    }

    private fun querySettings(): AssistantToolResult {
        val state = currentState()
        val data = JSONObject()
        AssistantSettings.keys.forEach { data.put(it, AssistantSettings.current(state, it)) }
        return AssistantToolResult(ok("get_details").put("data", data).put("note", "change_setting can change these; security settings stay with the user.").toString())
    }

    /** Prepares one expense or income. Finance checks every field; the user confirms on a card. */
    private fun proposeEntry(args: JSONObject, tool: String): AssistantToolResult {
        args.requireOnly("type", "amount", "category", "account", "date", "note", "paymentMethod")
        val state = currentState()
        val typeWord = args.optionalReference("type") ?: throw ToolContractException(
            "MISSING_ARGUMENT", "type is required.", "Send type=EXPENSE for money spent or type=INCOME for money received."
        )
        val type = entryTypeFrom(typeWord) ?: throw ToolContractException(
            "INVALID_ENUM", "type '$typeWord' is not valid.", "Use type=EXPENSE or type=INCOME."
        )
        val amount = args.optionalAmount("amount", state.currencyCode) ?: throw ToolContractException(
            "MISSING_ARGUMENT", "amount is required.", "Ask the user for the amount with a clarification, or send amount as a plain number such as 250."
        )
        if (amount <= 0L) throw ToolContractException("INVALID_ARGUMENT", "amount must be more than zero.", "Send the amount the user named as a positive number.")
        if (amount > MAX_ENTRY_MINOR) throw ToolContractException("OUT_OF_RANGE", "amount is unrealistically large.", "Check the amount with the user.")
        val allowed = if (type == TransactionType.EXPENSE) state.availableExpenseCategories()
        else (incomeCategories + state.categories.filter { it.active && it.type == TransactionType.INCOME }.map { it.name }).distinctBy { it.lowercase() }
        val category = args.optionalReference("category")?.let { name ->
            resolveReference("category", name, allowed.map { it to it }).second
        } ?: throw ToolContractException(
            "MISSING_ARGUMENT", "category is required.", "Pick the closest of: ${allowed.take(20).joinToString()}."
        )
        val active = state.financialAccounts.filter { it.active }
        val account = args.optionalReference("account")?.let { resolveAccount(state, it) }
            ?: active.firstOrNull() ?: throw ToolContractException("NOT_FOUND", "There is no active account.", "Give a final answer asking the user to add an account.", retryable = false)
        val date = args.optionalDate("date") ?: today()
        if (date.isAfter(today())) throw ToolContractException(
            "FUTURE_DATE", "date $date is in the future.", "Future payments belong in Scheduled payments; use today or an earlier date."
        )
        if (date.isBefore(today().minusYears(10))) throw ToolContractException("OUT_OF_RANGE", "date $date is more than 10 years ago.", "Check the date with the user.")
        val note = args.optionalReference("note")?.take(160).orEmpty()
        val paymentMethod = args.optionalReference("paymentMethod")?.take(80).orEmpty()
        val warnings = buildList {
            state.transactions.firstOrNull {
                it.type == type && it.amountMinor == amount && it.epochDay == date.toEpochDay() && it.category.equals(category, true)
            }?.let { add("A ${category.lowercase()} entry of the same amount already exists on $date. Check that this is not a duplicate.") }
            if (args.optionalReference("account") == null && active.size > 1) add("No account was named, so ${account.name} was chosen. Change it in Review if needed.")
        }
        val draft = AssistantEntryDraft(
            source = AssistantEntrySource.CHAT, type = type, amountMinor = amount, category = category,
            accountId = account.id, accountName = account.name, date = date, note = note, paymentMethod = paymentMethod, warnings = warnings
        )
        return cardResult(tool, JSONObject()
            .put("type", type.name).put("amount", toolMoney(amount, state.currencyCode)).put("category", category)
            .put("account", account.name).put("date", date.toString()).put("note", note), draft)
    }

    /** Prepares one loan: money borrowed or lent is debt, never income or spending. The user confirms on a card. */
    private fun proposeLoan(args: JSONObject, tool: String): AssistantToolResult {
        args.requireOnly("direction", "counterparty", "amount", "account", "date", "due", "months", "note")
        val state = currentState()
        val directionWord = args.optionalReference("direction") ?: throw ToolContractException(
            "MISSING_ARGUMENT", "direction is required.", "Send direction=BORROWED if the user received the money, or LENT if the user gave it."
        )
        val direction = when (directionWord.uppercase()) {
            "BORROWED", "BORROW", "OWE", "I_OWE" -> LoanDirection.BORROWED
            "LENT", "LEND", "LOANED", "OWED_TO_ME" -> LoanDirection.LENT
            else -> throw ToolContractException("INVALID_ENUM", "direction '$directionWord' is not valid.", "Use direction=BORROWED or direction=LENT.")
        }
        val counterparty = args.optionalReference("counterparty")?.take(80) ?: throw ToolContractException(
            "MISSING_ARGUMENT", "person is required.", "Send the person or lender the user named, or ask the user with a clarification."
        )
        val amount = requiredEntryAmount(args, state)
        val (account, accountWarning) = entryAccount(args, state)
        val date = entryDate(args)
        val due = args.optionalDate("due")
        val months = if (args.has("months") && !args.isNull("months")) args.optionalBoundedInt("months", 1, 1, 1_200) else null
        val dueDate = due ?: months?.let { date.plusMonths(it.toLong()) } ?: throw ToolContractException(
            "MISSING_ARGUMENT", "due or months is required.", "Ask the user when it will be repaid with a clarification, then send months or due."
        )
        if (!dueDate.isAfter(date)) throw ToolContractException("INVALID_ARGUMENT", "due $dueDate is not after the loan date $date.", "Send a repayment date after the loan date.")
        val note = args.optionalReference("note")?.take(160).orEmpty()
        val warnings = listOfNotNull(accountWarning) + listOfNotNull(
            state.loans.firstOrNull { it.counterparty.equals(counterparty, true) && it.direction == direction && it.principalMinor == amount && it.startEpochDay == date.toEpochDay() }
                ?.let { "A loan with $counterparty for the same amount already starts on $date. Check that this is not a duplicate." }
        )
        val draft = AssistantEntryDraft(
            source = AssistantEntrySource.CHAT,
            type = if (direction == LoanDirection.BORROWED) TransactionType.INCOME else TransactionType.EXPENSE,
            amountMinor = amount, category = "Loan", accountId = account.id, accountName = account.name, date = date, note = note,
            warnings = warnings, loan = AssistantLoanTerms(direction, counterparty, dueDate)
        )
        return cardResult(tool, JSONObject().put("direction", direction.name).put("person", counterparty)
            .put("amount", toolMoney(amount, state.currencyCode)).put("account", account.name)
            .put("date", date.toString()).put("due", dueDate.toString()).put("note", note), draft)
    }

    /** Money moved between two of the user's own accounts: neither income nor spending. */
    private fun addTransfer(args: JSONObject): AssistantToolResult {
        args.requireOnly("amount", "from", "to", "date", "note")
        val state = currentState()
        val amount = requiredEntryAmount(args, state)
        fun account(key: String, meaning: String) = args.optionalReference(key)?.let { resolveAccount(state, it) } ?: throw ToolContractException(
            "MISSING_ARGUMENT", "$key is required.", "Send $key as the account the money $meaning, such as $key=\"${state.financialAccounts.firstOrNull { it.active }?.name ?: "Bank"}\"."
        )
        val from = account("from", "left")
        val to = account("to", "went into")
        if (from.id == to.id) throw ToolContractException("INVALID_ARGUMENT", "from and to are the same account.", "Send two different accounts.")
        val date = entryDate(args)
        val note = args.optionalReference("note")?.take(160).orEmpty()
        val warnings = listOfNotNull(state.transfers.firstOrNull {
            it.fromAccount == from.id && it.toAccount == to.id && it.amountMinor == amount && it.epochDay == date.toEpochDay()
        }?.let { "The same transfer already exists on $date. Check that this is not a duplicate." })
        val draft = AssistantEntryDraft(
            source = AssistantEntrySource.CHAT, type = TransactionType.EXPENSE, amountMinor = amount, category = "Transfer",
            accountId = from.id, accountName = from.name, date = date, note = note, warnings = warnings,
            toAccountId = to.id, toAccountName = to.name
        )
        return cardResult("add_transfer", JSONObject().put("amount", toolMoney(amount, state.currencyCode))
            .put("from", from.name).put("to", to.name).put("date", date.toString()), draft)
    }

    /** A payment on an existing loan: paying back what the user borrowed, or getting back what they lent. */
    private fun addLoanPayment(args: JSONObject): AssistantToolResult {
        args.requireOnly("person", "amount", "account", "date", "note")
        val state = currentState()
        val person = args.optionalReference("person") ?: throw ToolContractException(
            "MISSING_ARGUMENT", "person is required.", "Send the person on the loan: ${state.loans.take(12).joinToString { it.counterparty }.ifBlank { "there are no loans" }}."
        )
        val loanId = resolveReference("loan", person, state.loans.map { it.id to it.counterparty }).first
        val loan = state.loans.first { it.id == loanId }
        val amount = requiredEntryAmount(args, state)
        val date = entryDate(args)
        val outstanding = loanBalanceWithAccruedInterest(loan, state, date)
        if (outstanding <= 0L) throw ToolContractException(
            "NOTHING_OWED", "The loan with ${loan.counterparty} is already paid off.", "Give a final answer saying so.", retryable = false
        )
        if (amount > outstanding) throw ToolContractException(
            "OUT_OF_RANGE", "${toolMoney(amount, state.currencyCode)} is more than the ${toolMoney(outstanding, state.currencyCode)} still owed.",
            "Ask the user to check the amount with a clarification.", retryable = false
        )
        val account = args.optionalReference("account")?.let { resolveAccount(state, it) }
            ?: state.financialAccounts.firstOrNull { it.id == loan.account && it.active }
            ?: entryAccount(args, state).first
        val draft = AssistantEntryDraft(
            source = AssistantEntrySource.CHAT,
            type = if (loan.direction == LoanDirection.BORROWED) TransactionType.EXPENSE else TransactionType.INCOME,
            amountMinor = amount, category = "Loan", accountId = account.id, accountName = account.name, date = date,
            note = args.optionalReference("note")?.take(160).orEmpty(),
            loanPayment = AssistantLoanPaymentTerms(loan.id, loan.counterparty, loan.direction)
        )
        return cardResult("add_loan_payment", JSONObject().put("person", loan.counterparty)
            .put("direction", if (loan.direction == LoanDirection.BORROWED) "you pay back" else "you are paid back")
            .put("amount", toolMoney(amount, state.currencyCode)).put("account", account.name).put("date", date.toString())
            .put("stillOwedBefore", toolMoney(outstanding, state.currencyCode)), draft)
    }

    /** Money put into an investment: an existing one when the name matches, otherwise a new one. */
    private fun addInvestment(args: JSONObject): AssistantToolResult {
        args.requireOnly("name", "amount", "account", "date", "note")
        val state = currentState()
        val name = args.optionalReference("name")?.take(80) ?: throw ToolContractException(
            "MISSING_ARGUMENT", "name is required.", "Send the investment's name, such as name=\"${state.investments.firstOrNull()?.name ?: "Index fund"}\"."
        )
        val open = state.investments.filterNot { it.archived }
        val matches = open.filter { it.name.equals(name, true) }.ifEmpty { open.filter { nameMatches(name, it.id, it.name) } }
        if (matches.size > 1) throw ToolContractException(
            "AMBIGUOUS_REFERENCE", "'$name' matches more than one investment: ${matches.take(8).joinToString { it.name }}.", "Retry with one exact investment name."
        )
        val existing = matches.singleOrNull()
        val amount = requiredEntryAmount(args, state)
        val (account, accountWarning) = entryAccount(args, state)
        val date = entryDate(args)
        val draft = AssistantEntryDraft(
            source = AssistantEntrySource.CHAT, type = TransactionType.EXPENSE, amountMinor = amount, category = "Investment",
            accountId = account.id, accountName = account.name, date = date, note = args.optionalReference("note")?.take(160).orEmpty(),
            warnings = listOfNotNull(accountWarning), investment = AssistantInvestmentTerms(existing?.id, existing?.name ?: name)
        )
        return cardResult("add_investment", JSONObject().put("investment", existing?.name ?: name).put("new", existing == null)
            .put("amount", toolMoney(amount, state.currencyCode)).put("account", account.name).put("date", date.toString()), draft)
    }

    /** Every add tool answers the same way: the card is ready, not saved, and the model may add the next entry. */
    private fun cardResult(tool: String, card: JSONObject, draft: AssistantEntryDraft) = AssistantToolResult(
        JSONObject().put("status", "OK").put("tool", tool).put("saved", false).put("card", card)
            .put("warnings", JSONArray(draft.warnings))
            .put("next", "The card is ready, not saved. If the user's message names another entry, call its add tool now; otherwise return type=final.")
            .toString(),
        draft = draft
    )

    private fun requiredEntryAmount(args: JSONObject, state: FinanceState): Long {
        val amount = args.optionalAmount("amount", state.currencyCode) ?: throw ToolContractException(
            "MISSING_ARGUMENT", "amount is required.", "Ask the user for the amount with a clarification, or send amount as a plain number such as 250."
        )
        if (amount <= 0L) throw ToolContractException("INVALID_ARGUMENT", "amount must be more than zero.", "Send the amount the user named as a positive number.")
        if (amount > MAX_ENTRY_MINOR) throw ToolContractException("OUT_OF_RANGE", "amount is unrealistically large.", "Check the amount with the user.")
        return amount
    }

    /** The named account, or the first active one with a warning to check it. */
    private fun entryAccount(args: JSONObject, state: FinanceState, key: String = "account"): Pair<FinancialAccount, String?> {
        val active = state.financialAccounts.filter { it.active }
        args.optionalReference(key)?.let { return resolveAccount(state, it) to null }
        // The main bank account first; the order of the list says nothing about which one the user uses most.
        val account = active.firstOrNull { it.id == com.venusta.app.data.DEFAULT_BANK_ACCOUNT_ID } ?: active.firstOrNull()
            ?: throw ToolContractException("NOT_FOUND", "There is no active account.", "Give a final answer asking the user to add an account.", retryable = false)
        return account to if (active.size > 1) "No account was named, so ${account.name} was chosen. Change it in Review if needed." else null
    }

    private fun entryDate(args: JSONObject): LocalDate {
        val date = args.optionalDate("date") ?: today()
        if (date.isAfter(today())) throw ToolContractException(
            "FUTURE_DATE", "date $date is in the future.", "Future payments belong in Scheduled payments; use today or an earlier date."
        )
        if (date.isBefore(today().minusYears(10))) throw ToolContractException("OUT_OF_RANGE", "date $date is more than 10 years ago.", "Check the date with the user.")
        return date
    }

    private fun resolveAccount(state: FinanceState, value: String): FinancialAccount {
        val (id, _) = resolveReference("account", value, state.financialAccounts.filter { it.active }.map { it.id to it.name })
        return state.financialAccounts.first { it.id == id }
    }

    private fun resolveReference(kind: String, value: String, values: List<Pair<String, String>>): Pair<String, String> {
        values.firstOrNull { it.first == value || it.second.equals(value, true) }?.let { return it }
        // "bank account" finds Bank, and "Bank" finds Bank account; a short name must match whole.
        val candidates = values.filter { it.second.contains(value, true) || (it.second.length >= 3 && value.contains(it.second, true)) }
        if (candidates.size == 1) return candidates.single()
        if (candidates.isEmpty()) throw ToolContractException(
            "NOT_FOUND", "No $kind matches '$value'.",
            if (values.isEmpty()) "There are no ${kind}s." else "Known ${kind}s: ${values.take(12).joinToString { it.second }}.",
            retryable = values.isNotEmpty()
        )
        throw ToolContractException(
            "AMBIGUOUS_REFERENCE", "'$value' matches more than one $kind: ${candidates.take(8).joinToString { it.second }}.",
            "Retry with one exact $kind name or ID."
        )
    }

    companion object {
        /** The tools the prompt offers. Older names still work but are not offered. */
        val TOOL_NAMES = linkedSetOf(
            "add_expense", "add_income", "add_transfer", "add_loan", "add_loan_payment", "add_investment",
            "add_shared_expense", "add_settlement", "add_schedule", "set_budget",
            "edit_entry", "delete_entry", "change_setting", "find_activity", "get_details"
        )
        private const val MAX_ENTRY_MINOR = 100_000_000_000L

        fun systemPrompt(): String = """
            You are Venusta's finance assistant. Reply with ONE JSON object and nothing else:
            {"type":"tool_call","id":"1","name":"TOOL","arguments":{}} or {"type":"final","message":"TEXT"} or {"type":"clarification","message":"QUESTION"}
            Answer questions about the user's money only from tool results; copy amounts exactly. After status=OK, reply final. After a retryable ERROR, send the corrected tool_call.
            To record money, call one add tool per entry. Each item the user names is its own entry with its own amount; never add amounts together. Example: "tea 2 and cake 4" is add_expense amount 2, then add_expense amount 4. The user confirms each card, so never say saved or done.
            add_expense(amount,category,account?,date?,note?): money spent.
            add_income(amount,category,account?,date?,note?): money earned. Never for borrowed money.
            add_transfer(amount,from,to,date?,note?): money moved between the user's own accounts.
            add_loan(direction,person,amount,account?,date?,months?,due?): BORROWED = the user got money they must repay, LENT = the user gave money to be repaid. Needs months or due; if unknown, ask.
            add_loan_payment(person,amount,account?,date?): money paid back on an existing loan, either way.
            add_investment(name,amount,account?,date?): money put into an investment, new or existing.
            add_shared_expense(group,title,amount,paid_by?,split_between?,category?,date?): an expense shared in a group. split_between lists everyone who shares it; include "me" when the user shares it too ("split with Alex" = me and Alex). Leave it out to split between all members.
            add_settlement(group,from,to,amount,date?): one member paid another back in a group.
            add_schedule(title,amount,repeats?,first_due?,category?,account?): a bill or subscription. repeats=monthly|quarterly|yearly|weekly.
            set_budget(category,amount): a monthly spending limit.
            find_activity(period?,start?,end?,kind?,category?,account?,text?,group_by?): past entries and totals; text matches words or an exact amount. period=THIS_MONTH|LAST_MONTH|LAST_30_DAYS|THIS_YEAR. kind=spending|income|transfer|loan|investment. group_by=category|account|month.
            get_details(area,name?): area=status (balances, totals, upcoming)|loans|cards|schedules|investments|groups|budgets|settings.
            To change or remove a saved entry, first find it with find_activity or get_details, then copy its ref:
            edit_entry(ref,amount?,category?,account?,date?,note?,title?,from?,to?,person?,paid_by?,active?): send only the fields that change.
            delete_entry(ref): call it once the entry is found; the card asks the user to confirm, so never ask first.
            change_setting(setting,value): setting=name|currency|color|mode|month_start|scan_mode, or a home panel name as the setting (cash_needed|upcoming|investments|balances|credit_cards|loans|subscriptions|budgets|spending_chart) with value=on|off. It applies at once.
            Every change can be undone from the chat. Sign-in, server, sync, backups, app lock and erasing data stay with the user; you cannot move real money.
            A required detail is missing: clarification. Greeting: final, no numbers.
            Amounts are plain numbers like 12.50. Dates are YYYY-MM-DD; leave date out for today; a date without a year is in today's year. Use the account, loan and category names in the ledger overview.
        """.trimIndent()

        /**
         * A compact, app-calculated picture of the ledger for the start of a conversation, so the model
         * knows which accounts, loans and investments exist and can tell what the user means.
         * Every amount is final; the model copies it and never recalculates.
         */
        fun ledgerOverview(state: FinanceState, today: LocalDate): String {
            val money = { minor: Long -> toolMoney(minor, state.currencyCode) }
            val balances = accountBalances(state, today)
            val active = state.financialAccounts.filter { it.active }
            val available = state.financialAccounts.filter { it.nature.name == "ASSET" && it.liquidity.name == "LIQUID" }.sumOf { balances[it.id] ?: 0L }
            val cardDebt = active.filter { it.type == FinancialAccountType.CREDIT_CARD }.sumOf { (balances[it.id] ?: 0L).coerceAtLeast(0L) }
            val accounts = active.take(30).joinToString("; ") { account ->
                val balance = balances[account.id] ?: 0L
                if (account.type == FinancialAccountType.CREDIT_CARD) "${account.name} (credit card) owes ${money(balance.coerceAtLeast(0L))}"
                else "${account.name} (${account.type.label.lowercase()}) ${money(balance)}"
            }
            val loans = state.loans.mapNotNull { loan ->
                val outstanding = loanBalanceWithAccruedInterest(loan, state, today)
                if (outstanding <= 0L) null else buildString {
                    append(if (loan.direction == LoanDirection.BORROWED) "owe ${loan.counterparty} " else "${loan.counterparty} owes ")
                    append(money(outstanding))
                    nextLoanDue(loan, state)?.let { append(", due ").append(it) }
                }
            }.take(20).joinToString("; ")
            val investments = investmentSummaries(state, today).filterNot { it.investment.archived }.take(20)
                .joinToString("; ") { "${it.investment.name} ${money(it.currentValueMinor)}" }
            val income = (incomeCategories + state.categories.filter { it.active && it.type == TransactionType.INCOME }.map { it.name })
                .distinctBy { it.lowercase() }.take(20)
            return listOf(
                "As of $today. Amounts are final.",
                "Totals: available ${money(available)}; net worth ${money(personalNetWorth(state, today))}; owed to you ${money(amountOwedToUser(state, today))}; " +
                    "you owe ${money(totalGroupPayables(state) + totalLoanLiabilities(state, today) + cardDebt)}",
                "Accounts: ${accounts.ifBlank { "none" }}",
                "Loans: ${loans.ifBlank { "none" }}",
                "Investments: ${investments.ifBlank { "none" }}",
                "Groups: ${state.groups.take(20).joinToString { it.name }.ifBlank { "none" }}",
                "Expense categories: ${state.availableExpenseCategories().take(40).joinToString()}",
                "Income categories: ${income.joinToString()}"
            ).joinToString("\n")
        }

        fun contextJson(state: FinanceState, screen: String, today: LocalDate, pendingSyncCount: Int): String = JSONObject()
            .put("today", today.toString())
            .put("timezone", ZoneId.systemDefault().id)
            .put("currency", state.currencyCode)
            .put("screen", screen.take(80))
            .put("pendingSyncCount", pendingSyncCount.coerceAtLeast(0))
            .toString()
    }
}

/**
 * A query matches when it contains a name or a name contains it, ignoring case, so
 * "Payment to Friend" finds the loan with Friend. An ID must match exactly.
 */
internal fun nameMatches(query: String?, id: String, vararg names: String): Boolean {
    if (query == null) return true
    val needle = query.trim().lowercase()
    if (needle == id.lowercase()) return true
    return names.map { it.trim().lowercase() }.filter { it.length >= 2 }.any { it in needle || needle in it }
}

/** An empty result for a named search is a correctable mistake, not a true "none". */
private fun <T> List<T>.requireFound(query: String?, kind: String, known: List<String>): List<T> {
    if (query == null || isNotEmpty()) return this
    val names = known.distinct().take(12)
    throw ToolContractException(
        "NOT_FOUND", "No $kind matches '$query'.",
        if (names.isEmpty()) "There is no $kind. Give a final answer saying so." else "Retry with one of: ${names.joinToString()}; or omit query to list all.",
        retryable = names.isNotEmpty()
    )
}

internal enum class ActivityPeriod { THIS_MONTH, LAST_MONTH, THIS_CYCLE, LAST_30_DAYS, THIS_YEAR }

/** A named period is worked out by Finance; explicit dates are used only when no period is given. */
private fun activityRange(args: JSONObject, state: FinanceState, today: LocalDate): Pair<LocalDate, LocalDate>? {
    val periodName = args.optionalReference("period") ?: return args.optionalRange("start", "endInclusive")
    if (args.has("start") || args.has("endInclusive")) throw ToolContractException(
        "CONFLICTING_DATES", "You sent period and dates together.", "Send period alone, or start and endInclusive without period."
    )
    val period = ActivityPeriod.entries.firstOrNull { it.name == periodName.uppercase() } ?: throw ToolContractException(
        "INVALID_ENUM", "period '$periodName' is not valid.", "Use one of: ${ActivityPeriod.entries.joinToString { it.name }}."
    )
    return when (period) {
        ActivityPeriod.THIS_MONTH -> today.withDayOfMonth(1) to today
        ActivityPeriod.LAST_MONTH -> today.minusMonths(1).withDayOfMonth(1).let { it to it.withDayOfMonth(it.lengthOfMonth()) }
        ActivityPeriod.THIS_CYCLE -> monthlyCycle(today, state.monthStartDay).start to today
        ActivityPeriod.LAST_30_DAYS -> today.minusDays(29) to today
        ActivityPeriod.THIS_YEAR -> today.withDayOfYear(1) to today
    }
}

private fun ok(tool: String) = JSONObject().put("status", "OK").put("tool", tool).put("readOnly", true)

internal fun assistantToolError(tool: String, code: String, mistake: String, correction: String, retryable: Boolean = true) = JSONObject()
    .put("status", "ERROR").put("tool", tool).put("retryable", retryable)
    .put("error", JSONObject().put("code", code).put("mistake", mistake.take(300)).put("correction", correction.take(500)))

internal fun ungroundedFinalAuditRequest(latestUserRequest: String): String = JSONObject()
    .put("protocol_error", "A final answer was produced before any Finance tool returned data for this turn.")
    .put("latest_user_request", latestUserRequest.take(2_000))
    .put(
        "instruction",
        "Re-read this request and the retained conversation. If it asks about the user's finances, or to add or record something, output the appropriate tool_call now; " +
            "an entry exists only after an add tool returns OK. " +
            "The Finance read tools provide data access, so never claim that access is unavailable. Names of groups, loans, accounts and investments can be looked up with a tool. Otherwise repeat your previous response."
    )
    .toString()

private fun JSONObject.requireOnly(vararg allowed: String) {
    val unknown = buildList {
        val iterator = keys()
        while (iterator.hasNext()) add(iterator.next())
    }.filterNot { it in allowed }
    if (unknown.isNotEmpty()) throw ToolContractException(
        "UNKNOWN_ARGUMENT", "Unknown argument(s): ${unknown.joinToString()}.", "Allowed arguments: ${allowed.joinToString()}."
    )
}

private fun JSONObject.optionalReference(key: String): String? {
    if (!has(key) || isNull(key)) return null
    val value = optString(key).trim()
    if (value.isBlank()) throw ToolContractException("INVALID_ARGUMENT", "$key was blank.", "Omit $key or provide a non-empty value.")
    return value
}

private fun JSONObject.optionalDate(key: String): LocalDate? {
    val raw = optionalReference(key) ?: return null
    return runCatching { LocalDate.parse(raw) }.getOrElse {
        throw ToolContractException("INVALID_DATE", "$key '$raw' is not an ISO date.", "Send $key as YYYY-MM-DD.")
    }
}

private fun JSONObject.optionalRange(startKey: String, endKey: String): Pair<LocalDate, LocalDate>? {
    val hasStart = has(startKey) && !isNull(startKey)
    val hasEnd = has(endKey) && !isNull(endKey)
    if (hasStart != hasEnd) throw ToolContractException(
        "INCOMPLETE_DATE_RANGE", "You supplied only one date boundary.", "Send both $startKey and $endKey as YYYY-MM-DD, or omit both."
    )
    if (!hasStart) return null
    val start = optionalDate(startKey)!!
    val end = optionalDate(endKey)!!
    if (end.isBefore(start)) throw ToolContractException("INVALID_DATE_RANGE", "$endKey is before $startKey.", "Use a start date on or before the end date.")
    return start to end
}

/** An amount in normal units, such as 500 or "12.50", stored as ledger hundredths. */
private fun JSONObject.optionalAmount(key: String, currencyCode: String): Long? {
    if (!has(key) || isNull(key)) return null
    val minor = runCatching { Money.fromMajor(get(key).toString(), CurrencyUnit.ledger(currencyCode)).minor }.getOrElse {
        throw ToolContractException("INVALID_ARGUMENT", "$key is not an amount with at most 2 decimals.", "Send $key as a plain number such as 500 or 12.50.")
    }
    if (minor < 0) throw ToolContractException("INVALID_ARGUMENT", "$key was negative.", "Send a non-negative amount.")
    return minor
}

private fun JSONObject.optionalBoundedInt(key: String, default: Int, minimum: Int, maximum: Int): Int {
    if (!has(key) || isNull(key)) return default
    val value = runCatching { getInt(key) }.getOrElse {
        throw ToolContractException("INVALID_ARGUMENT", "$key is not an integer.", "Send $key as an integer from $minimum to $maximum.")
    }
    if (value !in minimum..maximum) throw ToolContractException(
        "OUT_OF_RANGE", "$key was $value, outside $minimum to $maximum.", "Retry with $key from $minimum to $maximum."
    )
    return value
}

private inline fun <reified T : Enum<T>> JSONObject.optionalEnum(key: String, default: T): T {
    val value = optionalReference(key) ?: return default
    return enumValues<T>().firstOrNull { it.name == value.uppercase() } ?: throw ToolContractException(
        "INVALID_ENUM", "$key '$value' is not valid.", "Use one of: ${enumValues<T>().joinToString { it.name }}."
    )
}

private inline fun <reified T : Enum<T>> JSONObject.enumSet(key: String, ignore: Set<String> = emptySet()): Set<T> =
    enumWords(key).filterNot { it in ignore }.map { value ->
        enumValues<T>().firstOrNull { it.name == value } ?: throw ToolContractException(
            "INVALID_ENUM", "$key contains invalid value '$value'.", "Use only: ${enumValues<T>().joinToString { it.name }}."
        )
    }.toSet()

/** The upper-case words in [key], which may be one string or an array of strings. */
private fun JSONObject.enumWords(key: String): List<String> {
    if (!has(key)) return emptyList()
    val array = optJSONArray(key) ?: return listOf(optString(key).trim().uppercase())
    return (0 until array.length()).map { array.optString(it).trim().uppercase() }
}

/** Plain words small models use for a direction, sent in types or directions. */
private val DIRECTION_WORDS = mapOf(
    "EXPENSE" to QueryDirection.ECONOMIC_EXPENSE, "EXPENSES" to QueryDirection.ECONOMIC_EXPENSE,
    "SPENDING" to QueryDirection.ECONOMIC_EXPENSE, "SPENT" to QueryDirection.ECONOMIC_EXPENSE,
    "INCOME" to QueryDirection.ECONOMIC_INCOME, "EARNINGS" to QueryDirection.ECONOMIC_INCOME
)

private fun JSONObject.directionWords(): Set<QueryDirection> =
    (enumWords("types") + enumWords("directions")).mapNotNull { DIRECTION_WORDS[it] }.toSet()

/** A copy with [key] set, so a simple tool can reuse a fuller one. */
private fun JSONObject.withValue(key: String, value: Any): JSONObject = JSONObject(toString()).put(key, value)

/** A copy with [from] renamed to [to], so plain argument names reach the same checks. */
private fun JSONObject.renamed(from: String, to: String): JSONObject = JSONObject(toString()).also { copy ->
    if (copy.has(from) && !copy.has(to)) copy.put(to, copy.remove(from))
}

/** A JSON null is the same as leaving the argument out. */
private fun JSONObject.withoutNulls(): JSONObject = JSONObject().also { copy ->
    keys().forEach { key -> if (!isNull(key)) copy.put(key, get(key)) }
}

/** One money string for a one-currency total, "0.00" for none, or an array of strings. */
private fun MoneyBag.toJson(): Any {
    val values = amounts().map { "${it.currency.code} ${it.toMajorString()}" }
    return when (values.size) {
        0 -> "0.00"
        1 -> values.single()
        else -> JSONArray(values)
    }
}

private fun toolMoney(minor: Long, currencyCode: String): String {
    val currency = CurrencyUnit.ledger(currencyCode)
    return "${currency.code} ${Money(minor, currency).toMajorString()}"
}

private fun FinanceQueryResult.toSafeJson(): JSONObject = JSONObject()
    .put("recordCount", totalMatchingRecordCount)
    .put("factCount", totalMatchingCount)
    .put("returnedFactCount", entries.size)
    .put("nextOffset", nextOffset)
    .put("totals", JSONObject()
        .put("gross", totals.gross.toJson()).put("economicIncome", totals.economicIncome.toJson())
        .put("economicExpense", totals.economicExpense.toJson()).put("economicNet", totals.economicNet.toJson())
        .put("cashIn", totals.cashIn.toJson()).put("cashOut", totals.cashOut.toJson()).put("cashNet", totals.cashNet.toJson())
        .put("accountDelta", totals.accountDelta.toJson()))
    .put("groups", JSONArray(buckets.take(50).map { bucket ->
        JSONObject().put("key", bucket.key).put("label", bucket.label).put("factCount", bucket.matchingCount)
            .put("economicIncome", bucket.totals.economicIncome.toJson()).put("economicExpense", bucket.totals.economicExpense.toJson())
            .put("cashIn", bucket.totals.cashIn.toJson()).put("cashOut", bucket.totals.cashOut.toJson())
    }))
    .put("entries", JSONArray(entries.map(FinanceFact::toSafeJson)))

/** Compact entry: zero amounts, the personal scope and repeated labels are left out to fit a small context. */
private fun FinanceFact.toSafeJson(): JSONObject = JSONObject()
    .put("date", LocalDate.ofEpochDay(moment.epochDay).toString()).put("timeMinute", moment.minuteOfDay)
    .put("type", type.name).put("title", title)
    .apply {
        if (sourceRef.isNotBlank()) put("ref", sourceRef)
        if (scope.type.name != "PERSONAL") put("scope", scope.type.name)
        if (categoryLabel != title) put("category", categoryLabel)
        if (accountLabel.isNotBlank()) put("account", accountLabel)
        if (merchantOrCounterparty.isNotBlank() && !merchantOrCounterparty.startsWith(accountLabel.ifBlank { "\u0000" })) {
            put("counterparty", merchantOrCounterparty)
        }
        put("gross", toolMoney(grossMinor, currency.code))
        listOf(
            "economicIncome" to economicIncomeMinor, "economicExpense" to economicExpenseMinor,
            "cashIn" to cashInMinor, "cashOut" to cashOutMinor, "accountDelta" to accountDeltaMinor
        ).forEach { (key, minor) -> if (minor != 0L) put(key, toolMoney(minor, currency.code)) }
    }

private fun upcomingPaymentsJson(state: FinanceState, asOf: LocalDate): JSONArray =
    JSONArray(upcomingPayments(state, asOf).take(50).map { it.toJson(state) })

private fun UpcomingPayment.toJson(state: FinanceState): JSONObject = JSONObject()
    .put("kind", kind.name).put("referenceId", referenceId).put("title", title)
    .put("amount", toolMoney(amountMinor, state.currencyCode))
    .put("account", state.accountName(account)).put("dueDate", dueDate.toString())
    .put("incoming", incoming).put("reminderDaysBefore", reminderDaysBefore)

internal fun validateAssistantMessage(value: String, maxLength: Int): String {
    val clean = value.trim()
    require(clean.isNotBlank() && clean.length <= maxLength) { "Assistant message is empty or too long" }
    require(clean.none { it.code in 0..8 || it.code in 11..12 || it.code in 14..31 }) { "Assistant message contains hidden control characters" }
    return clean
}

/**
 * Largest tool result, in characters, that leaves room in the session for the
 * system prompt, the answer and the rest of the turn. About 4 characters per token.
 */
internal fun assistantToolResultLimit(contextTokens: Int, maxOutputTokens: Int, systemPromptCharacters: Int): Int =
    (((contextTokens - maxOutputTokens) * 4 - systemPromptCharacters) / 2).coerceIn(2_000, 20_000)

internal fun compactAssistantToolResult(value: String, maxCharacters: Int = 20_000): String {
    if (value.length <= maxCharacters) return value
    val tool = runCatching { JSONObject(value).optString("tool", "unknown") }.getOrDefault("unknown")
    return assistantToolError(
        tool,
        "RESULT_TOO_LARGE",
        "The requested result exceeded the safe model-context bound.",
        "Retry with a narrower date range, a more specific query, or a smaller limit."
    ).toString()
}

private fun JSONObject.requireShortString(key: String, maxLength: Int): String {
    val value = getString(key).trim()
    require(value.isNotBlank() && value.length <= maxLength) { "$key is empty or too long" }
    return value
}
