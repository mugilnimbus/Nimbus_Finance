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
        return when (value.requireShortString("type", 24)) {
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

private class ToolContractException(
    val code: String,
    val mistake: String,
    val correction: String,
    val retryable: Boolean = true
) : IllegalArgumentException(mistake)

/**
 * Bounded Finance tool registry. Read tools calculate all values inside Finance. The one write-related
 * tool, propose_entry, only prepares a checked draft; the user saves it from a card in the chat.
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
                "query_activity" -> queryActivity(arguments)
                "current_financial_status" -> currentFinancialStatus(arguments)
                "query_loans" -> queryLoans(arguments)
                "query_credit_cards" -> queryCreditCards(arguments)
                "query_schedules" -> querySchedules(arguments)
                "query_investments" -> queryInvestments(arguments)
                "query_groups" -> queryGroups(arguments)
                "propose_entry" -> proposeEntry(arguments)
                "propose_loan" -> proposeLoan(arguments)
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

    private fun queryActivity(args: JSONObject): AssistantToolResult {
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
        return AssistantToolResult(ok("query_activity").put("data", data).toString())
    }

    private fun currentFinancialStatus(args: JSONObject): AssistantToolResult {
        args.requireOnly("asOf")
        val state = currentState()
        val asOf = args.optionalDate("asOf") ?: LocalDate.now()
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
        val asOf = args.optionalDate("asOf") ?: LocalDate.now()
        val needle = args.optionalReference("query")?.lowercase()
        val loans = state.loans.filter { loan -> nameMatches(needle, loan.id, loan.counterparty) }
            .requireFound(needle, "loan", state.loans.map { it.counterparty })
        val items = loans.take(20).map { loan ->
            val payments = state.loanPayments.filter { it.loanId == loan.id && it.epochDay <= asOf.toEpochDay() }.sortedByDescending { it.epochDay }
            val next = nextLoanDue(loan, state)
            JSONObject().put("id", loan.id).put("counterparty", loan.counterparty).put("direction", loan.direction.name)
                .put("purpose", loan.purpose.name).put("planType", loan.planType.name).put("account", state.accountName(loan.account))
                .put("principal", toolMoney(loan.principalMinor, state.currencyCode))
                .put("outstandingPrincipal", toolMoney(loanOutstandingPrincipal(loan, state), state.currencyCode))
                .put("accruedInterest", toolMoney(loanAccruedInterest(loan, state, asOf), state.currencyCode))
                .put("totalOutstanding", toolMoney(loanBalanceWithAccruedInterest(loan, state, asOf), state.currencyCode))
                .put("annualInterestBps", loan.annualInterestBps).put("start", LocalDate.ofEpochDay(loan.startEpochDay).toString())
                .put("nextDue", next?.toString()).put("nextExpectedAmount", next?.let { toolMoney(expectedLoanPayment(loan, state, it), state.currencyCode) })
                .put("payments", JSONArray(payments.take(10).map { payment ->
                    JSONObject().put("id", payment.id).put("date", LocalDate.ofEpochDay(payment.epochDay).toString())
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
        val asOf = args.optionalDate("asOf") ?: LocalDate.now()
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
        val from = args.optionalDate("from") ?: LocalDate.now()
        val to = args.optionalDate("to") ?: from.plusYears(1)
        if (to.isBefore(from)) throw ToolContractException("INVALID_DATE_RANGE", "to is before from.", "Use ISO dates with from on or before to.")
        val needle = args.optionalReference("query")?.lowercase()
        val schedules = state.scheduledPayments.filter { payment ->
            nameMatches(needle, payment.id, payment.title, payment.category)
        }.requireFound(needle, "schedule", state.scheduledPayments.map { it.title })
        val scheduleItems = schedules.take(50).map { payment ->
            val next = nextScheduledDue(payment)
            JSONObject().put("id", payment.id).put("title", payment.title).put("active", payment.active)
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
        val asOf = args.optionalDate("asOf") ?: LocalDate.now()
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

    /** Prepares one expense or income. Finance checks every field; the user confirms on a card. */
    private fun proposeEntry(args: JSONObject): AssistantToolResult {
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
        val result = JSONObject().put("status", "OK").put("tool", "propose_entry").put("readOnly", false).put("saved", false)
            .put("proposal", JSONObject()
                .put("type", type.name).put("amount", toolMoney(amount, state.currencyCode)).put("category", category)
                .put("account", account.name).put("date", date.toString()).put("note", note))
            .put("warnings", JSONArray(warnings))
            .put("next", "Return type=final. Say the entry is ready on a card for the user to check and save. Never say it was saved.")
        return AssistantToolResult(result.toString(), draft = draft)
    }

    /** Prepares one loan: money borrowed or lent is debt, never income or spending. The user confirms on a card. */
    private fun proposeLoan(args: JSONObject): AssistantToolResult {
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
            "MISSING_ARGUMENT", "counterparty is required.", "Send the person or lender the user named, or ask the user with a clarification."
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
        val result = JSONObject().put("status", "OK").put("tool", "propose_loan").put("readOnly", false).put("saved", false)
            .put("proposal", JSONObject().put("direction", direction.name).put("counterparty", counterparty)
                .put("amount", toolMoney(amount, state.currencyCode)).put("account", account.name)
                .put("date", date.toString()).put("due", dueDate.toString()).put("note", note))
            .put("warnings", JSONArray(warnings))
            .put("next", "Return type=final. Say the loan is ready on a card for the user to check and save. Never say it was saved.")
        return AssistantToolResult(result.toString(), draft = draft)
    }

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
        val account = active.firstOrNull() ?: throw ToolContractException("NOT_FOUND", "There is no active account.", "Give a final answer asking the user to add an account.", retryable = false)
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
        val TOOL_NAMES = linkedSetOf(
            "query_activity", "current_financial_status", "query_loans", "query_credit_cards",
            "query_schedules", "query_investments", "query_groups", "propose_entry", "propose_loan"
        )
        private const val MAX_ENTRY_MINOR = 100_000_000_000L

        fun systemPrompt(): String = """
            You are a natural, concise on-device finance assistant. Finance read tools calculate all values and are your only access to user data; never claim no access. Resolve short follow-ups from retained conversation.
            Output ONE compact JSON object only. No labels, Markdown, or second object.
            Before an OK tool result, a finance request requires type=tool_call with id,name,arguments.
            After status=OK, return type=final with message using exact data; do not repeat the tool.
            After status=ERROR: if retryable, follow error.correction with a corrected tool_call; otherwise return final.
            Greeting: final. Missing user choice: clarification. No Settings access. Omitted asOf means session_context.today.
            The ledger overview below (and any ledger_update) lists accounts, balances, loans, investments, groups and categories; use its names and copy its amounts exactly.
            Venusta tracks: income and expenses, accounts and transfers, loans (borrowed or lent), credit cards, scheduled payments and subscriptions, investments, shared groups.
            Add spending/income: propose_entry. Money borrowed or lent is a loan, never income: propose_loan. The user saves the card; never say saved.
            Shapes: {"type":"tool_call","id":"1","name":"tool","arguments":{}} or {"type":"final","message":"answer"} or {"type":"clarification","message":"question"}.
            Tools:
            current_financial_status(asOf?): current cash, balances, cycle, commitments, dues.
            query_activity(period?,start?,endInclusive?,directions?,types?,account?,category?,loan?,schedule?,investment?,group?,text?,groupBy?,sort?,offset?,limit?,minimumAmount?,maximumAmount?): transactions and flows, not current balance. Amounts are plain numbers like 500. For this month, last month, this cycle, last 30 days or this year use period=THIS_MONTH|LAST_MONTH|THIS_CYCLE|LAST_30_DAYS|THIS_YEAR; never invent dates. For spending use directions=["ECONOMIC_EXPENSE"]; for a category such as food use category="Food".
            query_loans(query?,asOf?): balances/payments/due. query_credit_cards(query?,asOf?,start?,endInclusive?): balances/activity.
            query_schedules(query?,from?,to?): subscriptions/upcoming. query_investments(query?,asOf?): investment/business position.
            query_groups(query?): shared balances/entries.
            propose_entry(type,amount,category,account?,date?,note?,paymentMethod?): type=EXPENSE|INCOME.
            propose_loan(direction,counterparty,amount,account?,date?,due?,months?,note?): BORROWED=user received the money, LENT=user gave it; needs months or due.
            Money strings are final: copy exactly, never rescale. A missing amount field is zero. Dates: YYYY-MM-DD. Enums: uppercase. Supply start and endInclusive together.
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
            "an entry exists only after propose_entry or propose_loan returns OK. " +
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
