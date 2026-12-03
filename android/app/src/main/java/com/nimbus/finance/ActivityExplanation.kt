package com.nimbus.finance

import com.nimbus.finance.data.FinanceState
import com.nimbus.finance.data.AccountLiquidity
import com.nimbus.finance.data.AccountNature
import com.nimbus.finance.data.LoanDirection
import com.nimbus.finance.data.LoanPurpose
import com.nimbus.finance.data.TransactionType
import com.nimbus.finance.data.accountName
import java.time.LocalDate
import java.time.format.DateTimeFormatter

enum class CalculationTone { NEUTRAL, POSITIVE, NEGATIVE, ACCENT }

data class CalculationLine(
    val label: String,
    val explanation: String,
    val amountMinor: Long? = null,
    val tone: CalculationTone = CalculationTone.NEUTRAL,
    val showSign: Boolean = true
)

data class CalculationSection(
    val title: String,
    val description: String? = null,
    val lines: List<CalculationLine>
)

data class ActivityExplanation(
    val title: String,
    val subtitle: String,
    val summary: String,
    val headlineLabel: String,
    val headlineAmountMinor: Long,
    val headlineTone: CalculationTone,
    val headlineShowSign: Boolean = true,
    val headlineZeroText: String = "No change",
    val sections: List<CalculationSection>
)

private val fullDate = DateTimeFormatter.ofPattern("d MMMM yyyy")
private val shortDate = DateTimeFormatter.ofPattern("d MMM yyyy")

private fun signedTone(amountMinor: Long) = when {
    amountMinor > 0 -> CalculationTone.POSITIVE
    amountMinor < 0 -> CalculationTone.NEGATIVE
    else -> CalculationTone.NEUTRAL
}

private fun reportCycleLine(
    income: Boolean,
    amountMinor: Long,
    date: LocalDate,
    cycle: MonthlyCycle
): CalculationLine = if (income) {
    CalculationLine(
        "Income",
        "This is earned income, so it is included in Home Income and income reports.",
        amountMinor,
        CalculationTone.POSITIVE,
        showSign = false
    )
} else if (date in cycle.start..cycle.endInclusive) {
    CalculationLine(
        "Current Spent",
        "Included in the current spending cycle, ${cycle.start.format(shortDate)}–${cycle.endInclusive.format(shortDate)}.",
        amountMinor,
        CalculationTone.NEGATIVE,
        showSign = false
    )
} else {
    CalculationLine(
        "Historical spending",
        "Kept in reports for ${date.format(shortDate)}, but not included in the current Home Spent total.",
        amountMinor,
        CalculationTone.NEGATIVE,
        showSign = false
    )
}

fun explainActivity(activity: FinanceActivity, state: FinanceState, today: LocalDate = LocalDate.now()): ActivityExplanation {
    val date = LocalDate.ofEpochDay(activity.epochDay)
    val dateText = date.format(fullDate)
    val cycle = monthlyCycle(today, state.monthStartDay)

    return when {
        activity.personalTransactionId != null -> {
            val item = state.transactions.first { it.id == activity.personalTransactionId }
            val income = item.type == TransactionType.INCOME
            val signed = if (income) item.amountMinor else -item.amountMinor
            val accountName = state.accountName(item.account)
            val account = state.financialAccounts.firstOrNull { it.id == item.account }
            val accountDelta = when (account?.nature ?: AccountNature.ASSET) {
                AccountNature.ASSET -> signed
                AccountNature.LIABILITY -> -signed
            }
            val availableDelta = if (account?.nature != AccountNature.LIABILITY && account?.liquidity != AccountLiquidity.NON_LIQUID) signed else 0L
            val accountMeaning = when (account?.nature) {
                AccountNature.LIABILITY -> if (income) "This reduced the amount owed on this account." else "This increased the amount owed on this account."
                else -> if (income) "Money was added to this account." else "Money was taken from this account."
            }
            val details = mutableListOf(
                CalculationLine("Date", dateText),
                CalculationLine("Category", item.category),
                CalculationLine("Account", accountName)
            )
            val timeText = item.minuteOfDay?.let { "%02d:%02d".format(it / 60, it % 60) }
            details += CalculationLine("Time", timeText ?: "Not recorded")
            item.paymentMethod.takeIf(String::isNotBlank)?.let { details += CalculationLine("Payment method", it) }
            item.expenseSetId?.let { id ->
                state.expenseSets.firstOrNull { it.id == id }?.let {
                    details += CalculationLine("Expense set", it.name)
                }
            }
            if (item.attachments.isNotEmpty()) {
                details += CalculationLine("Receipts and files", "${item.attachments.size} attachment(s) saved with this entry")
            }
            val itemizedSection = item.lineItems.takeIf { it.isNotEmpty() }?.let { lines ->
                CalculationSection(
                    "Items in this payment",
                    "These lines explain the categories. Together they equal the one ${if (income) "income" else "payment"} recorded above.",
                    lines.map { line -> CalculationLine(line.description, line.category, line.amountMinor, CalculationTone.NEUTRAL, showSign = false) }
                )
            }

            ActivityExplanation(
                title = activity.title,
                subtitle = "${if (income) "Income" else "Expense"} • $dateText${timeText?.let { " • $it" }.orEmpty()}",
                summary = when {
                    account?.nature == AccountNature.LIABILITY && income -> "You recorded a credit or repayment against $accountName. The amount owed decreased and Personal increased; usable cash did not change."
                    account?.nature == AccountNature.LIABILITY -> "You bought this using $accountName. The amount owed increased, Personal decreased, and it counts as spending; usable cash will fall only when you repay the account."
                    account?.liquidity == AccountLiquidity.NON_LIQUID && income -> "This increased your $accountName asset and Personal, but it is not counted as money immediately available to use."
                    account?.liquidity == AccountLiquidity.NON_LIQUID -> "This reduced your $accountName asset and Personal, but it did not change immediately available cash."
                    income -> "You received money into $accountName. It increased the money available to use, increased Personal, and is counted as earned income."
                    else -> "You paid for this from $accountName. It reduced the money available to use, reduced Personal, and is counted as your spending."
                },
                headlineLabel = if (account?.nature != AccountNature.LIABILITY && account?.liquidity != AccountLiquidity.NON_LIQUID) "Cash change" else "Available cash change",
                headlineAmountMinor = availableDelta,
                headlineTone = signedTone(availableDelta),
                headlineZeroText = "No immediate cash change",
                sections = listOfNotNull(
                    CalculationSection("Recorded details", "The information saved with this entry", details),
                    itemizedSection,
                    CalculationSection(
                        "What changed on Home",
                        "How this one entry contributes to the totals you see",
                        listOf(
                            CalculationLine(if (account?.nature == AccountNature.LIABILITY) "$accountName amount owed" else "$accountName balance", accountMeaning, accountDelta, signedTone(accountDelta)),
                            CalculationLine("Overall balance", if (availableDelta == 0L) "This account is not immediately available cash, so Overall does not change now." else if (income) "You have this much more money available to use." else "You have this much less money available to use.", availableDelta, signedTone(availableDelta)),
                            CalculationLine("Personal", if (income) "Earned income increases Personal." else "Your own spending reduces Personal.", signed, if (income) CalculationTone.POSITIVE else CalculationTone.NEGATIVE)
                        )
                    ),
                    CalculationSection("Where it appears", "The report or Home counter affected by this entry", listOf(reportCycleLine(income, item.amountMinor, date, cycle)))
                )
            )
        }

        activity.transferId != null -> {
            val item = state.transfers.first { it.id == activity.transferId }
            val fromName = state.accountName(item.fromAccount)
            val toName = state.accountName(item.toAccount)
            val from = state.financialAccounts.firstOrNull { it.id == item.fromAccount }
            val to = state.financialAccounts.firstOrNull { it.id == item.toAccount }
            val fromLedgerDelta = if (from?.nature == AccountNature.LIABILITY) item.amountMinor else -item.amountMinor
            val toLedgerDelta = if (to?.nature == AccountNature.LIABILITY) -item.amountMinor else item.amountMinor
            val fromAvailable = if (from?.nature != AccountNature.LIABILITY && from?.liquidity != AccountLiquidity.NON_LIQUID) -item.amountMinor else 0L
            val toAvailable = if (to?.nature != AccountNature.LIABILITY && to?.liquidity != AccountLiquidity.NON_LIQUID) item.amountMinor else 0L
            val availableDelta = fromAvailable + toAvailable
            ActivityExplanation(
                title = activity.title,
                subtitle = "Transfer • $dateText",
                summary = when {
                    availableDelta == 0L -> "You moved value from $fromName to $toName. The account balances changed, but total available money, Personal, Income, and Spent did not change."
                    to?.nature == AccountNature.LIABILITY -> "You paid down $toName from $fromName. Available cash decreased and the amount you owe decreased by the same value, so Personal did not change."
                    from?.nature == AccountNature.LIABILITY -> "You moved borrowed value from $fromName into $toName. Available cash increased and the amount you owe increased by the same value, so Personal did not change."
                    else -> "You moved value between available and non-available accounts. Overall changed because it shows only money currently available to use; Personal did not change."
                },
                headlineLabel = "Amount moved",
                headlineAmountMinor = item.amountMinor,
                headlineTone = CalculationTone.ACCENT,
                headlineShowSign = false,
                sections = listOf(
                    CalculationSection(
                        "What happened",
                        "The same money left one account and entered another",
                        listOf(
                            CalculationLine("Date", dateText),
                            CalculationLine(fromName, if (from?.nature == AccountNature.LIABILITY) "The amount owed on this account increased." else "Money left this account.", fromLedgerDelta, signedTone(fromLedgerDelta)),
                            CalculationLine(toName, if (to?.nature == AccountNature.LIABILITY) "The amount owed on this account decreased." else "The same amount entered this account.", toLedgerDelta, signedTone(toLedgerDelta))
                        )
                    ),
                    CalculationSection(
                        if (availableDelta == 0L) "What stayed the same" else "Effect on your totals",
                        "Transfers are not new income or spending; Overall shows only immediately usable cash",
                        listOf(
                            CalculationLine("Overall balance", if (availableDelta == 0L) "The available portions cancel each other, so usable cash is unchanged." else "Overall includes only liquid asset accounts, so this transfer changes usable cash.", availableDelta, signedTone(availableDelta)),
                            CalculationLine("Personal", "You still own the same total value.", 0L),
                            CalculationLine("Income and Spent", "Transfers are excluded from income and expense reports.", 0L)
                        )
                    )
                )
            )
        }

        activity.loanPaymentId != null && activity.loanId != null -> {
            val loan = state.loans.first { it.id == activity.loanId }
            val payment = state.loanPayments.first { it.id == activity.loanPaymentId }
            val borrowed = loan.direction == LoanDirection.BORROWED
            val paymentAccountName = state.accountName(payment.account)
            val cash = if (!payment.affectsCashBalance) 0L else if (borrowed) -payment.amountMinor else payment.amountMinor
            val personal = if (borrowed) payment.principalMinor - payment.interestMinor else payment.interestMinor - payment.principalMinor
            val remaining = loanBalanceWithAccruedInterest(loan, state, today)
            val summary = when {
                !payment.affectsCashBalance -> "This records a payment made in the past. It reduces the remaining loan and records the interest, but it does not remove money from today's account balance again."
                borrowed -> "You paid ${loan.counterparty} from $paymentAccountName. The principal reduced what you owe; the interest is the only part counted as spending."
                else -> "You received a payment from ${loan.counterparty} into $paymentAccountName. The principal reduced what they owe you; the interest is counted as income."
            }

            ActivityExplanation(
                title = activity.title,
                subtitle = "Loan payment • $dateText",
                summary = summary,
                headlineLabel = if (payment.affectsCashBalance) "Cash change" else "Historical cash",
                headlineAmountMinor = cash,
                headlineTone = signedTone(cash),
                headlineZeroText = "Not changed again",
                sections = listOf(
                    CalculationSection(
                        "How the payment was divided",
                        "Total payment = principal + interest",
                        listOf(
                            CalculationLine("Total payment", "The complete amount recorded for this payment.", payment.amountMinor, CalculationTone.ACCENT, showSign = false),
                            CalculationLine("Principal", "This reduces the remaining ${if (borrowed) "debt" else "amount owed to you"}.", payment.principalMinor, CalculationTone.POSITIVE, showSign = false),
                            CalculationLine("Interest", if (borrowed) "This is the borrowing cost and counts as spending." else "This is earned interest and counts as income.", payment.interestMinor, if (borrowed) CalculationTone.NEGATIVE else CalculationTone.POSITIVE, showSign = false)
                        )
                    ),
                    CalculationSection(
                        "What changed on Home",
                        "Cash and debt are tracked separately",
                        listOf(
                            CalculationLine("Overall balance", if (payment.affectsCashBalance) { if (borrowed) "The complete payment left $paymentAccountName." else "The complete payment entered $paymentAccountName." } else "This past cash movement is not applied to today's account balance again.", cash, signedTone(cash)),
                            CalculationLine("Personal", if (borrowed) "Principal reduction improves Personal; interest cost reduces it. Net change = principal − interest." else "Interest improves Personal; repaid principal reduces the receivable. Net change = interest − principal.", personal, signedTone(personal)),
                            CalculationLine("Still ${if (borrowed) "owed" else "owed to you"}", "Remaining principal plus accrued interest after all recorded payments.", remaining, CalculationTone.ACCENT, showSign = false)
                        )
                    ),
                    CalculationSection(
                        "Where it appears",
                        "Principal is not income or spending",
                        listOf(CalculationLine(if (borrowed) "Interest in Spent" else "Interest in Income", if (borrowed) "Only the interest portion is added to expense reports." else "Only the interest portion is added to income reports.", payment.interestMinor, if (borrowed) CalculationTone.NEGATIVE else CalculationTone.POSITIVE, showSign = false))
                    )
                )
            )
        }

        activity.loanId != null -> {
            val loan = state.loans.first { it.id == activity.loanId }
            val borrowed = loan.direction == LoanDirection.BORROWED
            val cash = loan.initialAccountChangeMinor
            val accountName = state.accountName(loan.account)
            val financedPurchase = loan.purpose != LoanPurpose.CASH
            val principalLeft = loanOutstandingPrincipal(loan, state)
            val interest = loanAccruedInterest(loan, state, today)
            val remaining = principalLeft + interest
            val summary = when {
                financedPurchase && cash < 0 -> "You financed a ${loan.purpose.label.lowercase()}. The financed amount became debt and was not added to your cash. Only the recorded down payment left $accountName."
                financedPurchase -> "This records the remaining ${loan.purpose.label.lowercase()} debt without replaying the old purchase or adding the financed amount as cash. Overall is unchanged."
                borrowed && cash == 0L -> "This records what you still owe without adding old borrowed money to today's account. The debt reduces Personal, but Overall is unchanged."
                borrowed -> "The selected borrowed cash was added to $accountName, so Overall increased. It is not income, and the remaining debt plus interest reduces Personal."
                cash == 0L -> "This records money still owed to you without removing historical cash from today's account again. The receivable increases Personal."
                else -> "You lent money from $accountName, so Overall decreased. The remaining amount owed to you is kept as a receivable in Personal."
            }
            val contractLines = mutableListOf(
                CalculationLine("Date recorded", dateText),
                CalculationLine(if (financedPurchase) "Financed amount" else "Original loan amount", if (financedPurchase) "This amount became debt; it was not deposited into an account." else "The principal in the loan agreement.", loan.principalMinor, CalculationTone.NEUTRAL, showSign = false),
                CalculationLine("Loan type", loan.purpose.label),
                CalculationLine("Cash-history choice", loan.cashTreatment.label)
            )
            if (financedPurchase) contractLines += CalculationLine("Initial / down payment", if (cash < 0) "Recorded as paid from $accountName." else "Saved for reference only; historical cash was not replayed.", loan.downPaymentMinor, if (cash < 0) CalculationTone.NEGATIVE else CalculationTone.NEUTRAL, showSign = false)
            loan.reconciledBalanceMinor?.let {
                val reconciledDate = loan.reconciledEpochDay?.let(LocalDate::ofEpochDay)?.format(shortDate).orEmpty()
                contractLines += CalculationLine("Lender balance used", "The balance entered from the lender on $reconciledDate is the starting point for later calculations.", it, CalculationTone.ACCENT, showSign = false)
            }

            ActivityExplanation(
                title = activity.title,
                subtitle = "${if (borrowed) "Borrowed money" else "Money lent"} • $dateText",
                summary = summary,
                headlineLabel = "Cash change",
                headlineAmountMinor = cash,
                headlineTone = signedTone(cash),
                headlineZeroText = "No cash added",
                sections = listOf(
                    CalculationSection("What was recorded", "The loan agreement and the cash-history choice", contractLines),
                    CalculationSection(
                        "What changed on Home",
                        "Available cash and the loan balance are intentionally separate",
                        listOf(
                            CalculationLine("Overall balance", when { cash == 0L -> "No historical cash was added to or removed from today's account."; financedPurchase -> "Only the down payment left $accountName; financed principal was not added."; borrowed -> "The selected borrowed cash was added to $accountName."; else -> "The selected amount lent was removed from $accountName." }, cash, signedTone(cash)),
                            CalculationLine("Personal", if (borrowed) "The remaining debt reduces Personal${if (financedPurchase && cash < 0) ", and the recorded down payment also counts as spending" else ""}." else "The amount still owed to you increases Personal.", if (borrowed) (-remaining + if (financedPurchase) cash else 0L) else remaining, if (borrowed) CalculationTone.NEGATIVE else CalculationTone.POSITIVE),
                            CalculationLine("Income and Spent", if (financedPurchase && cash < 0) "The financed principal is excluded. The down payment is included in Spent; interest is included when paid." else "Loan principal is excluded from both. Interest is counted only when it is earned or paid.", if (financedPurchase && cash < 0) loan.downPaymentMinor else 0L, if (financedPurchase && cash < 0) CalculationTone.NEGATIVE else CalculationTone.NEUTRAL, showSign = false)
                        )
                    ),
                    CalculationSection(
                        "How the remaining amount is calculated",
                        if (borrowed) "This is why the amount still owed may be higher than the original principal" else "This is the amount the borrower still needs to return",
                        listOf(
                            CalculationLine("Remaining principal", "Original or reconciled principal minus recorded principal payments.", principalLeft, CalculationTone.NEUTRAL, showSign = false),
                            CalculationLine("Accrued interest", "Interest accumulated up to today and not yet included in a payment.", interest, if (interest > 0) CalculationTone.NEGATIVE else CalculationTone.NEUTRAL, showSign = false),
                            CalculationLine(if (borrowed) "Still owed" else "Still owed to you", "Remaining principal + accrued interest.", remaining, CalculationTone.ACCENT, showSign = false)
                        )
                    )
                )
            )
        }

        activity.investmentEntryId != null && activity.investmentId != null -> {
            val investment = state.investments.first { it.id == activity.investmentId }
            val entry = state.investmentEntries.first { it.id == activity.investmentEntryId }
            val cash = investmentPersonalCashImpact(entry)
            val summary = investmentSummary(state, investment, today)
            val personalMeaning = when (entry.type) {
                com.nimbus.finance.data.InvestmentEntryType.CONTRIBUTION -> "You moved personal cash into an asset. Overall fell, but Personal did not: the same value became investment cost basis."
                com.nimbus.finance.data.InvestmentEntryType.DIVIDEND, com.nimbus.finance.data.InvestmentEntryType.OWNER_SALARY -> "You received money from ${investment.name}. It entered personal cash and counts as earned income."
                com.nimbus.finance.data.InvestmentEntryType.INVESTMENT_SALE -> "Sale proceeds entered personal cash. Only proceeds minus the cost basis disposed are a realised gain or loss."
                com.nimbus.finance.data.InvestmentEntryType.CAPITAL_RETURN -> "Invested capital returned to personal cash. The disposed basis prevents returned capital being counted as income."
                com.nimbus.finance.data.InvestmentEntryType.INVESTMENT_FEE -> "You paid an investment fee from personal cash. It reduces Personal and is counted as investment spending."
                else -> "This is company activity. It stays inside ${investment.name} and does not directly change personal Overall, Income, or Spent."
            }
            ActivityExplanation(
                title = activity.title,
                subtitle = "Investment • ${investment.name} • $dateText",
                summary = personalMeaning,
                headlineLabel = if (cash == 0L) "Personal cash change" else "Cash change",
                headlineAmountMinor = cash,
                headlineTone = signedTone(cash),
                headlineZeroText = "Company only",
                sections = listOf(
                    CalculationSection("What was recorded", "The exact investment ledger fields", listOf(
                        CalculationLine("Date", dateText), CalculationLine("Category", entry.category),
                        CalculationLine("Amount", "Full ledger amount.", entry.amountMinor, CalculationTone.ACCENT, showSign = false),
                        CalculationLine("Cost basis disposed", "Used only for a sale, capital return or asset sale.", entry.basisMinor, showSign = false),
                        CalculationLine("Attachments", "${entry.attachments.size} saved file(s)")
                    )),
                    CalculationSection("What changed", "Personal cash and investment value are separate", listOf(
                        CalculationLine("Overall balance", if (cash == 0L) "No personal account was changed." else "This is the exact movement through your personal account.", cash, signedTone(cash)),
                        CalculationLine("Remaining cost basis", "Capital contributed minus basis already sold or returned.", summary.costBasisMinor, CalculationTone.ACCENT, showSign = false),
                        CalculationLine("Current stake value", "Latest manual valuation, or the app's derived fallback.", summary.currentValueMinor, CalculationTone.ACCENT, showSign = false),
                        CalculationLine("Unrealised gain", "Current stake value minus remaining cost basis. This is not income or cash.", summary.unrealizedGainMinor, signedTone(summary.unrealizedGainMinor))
                    )),
                    CalculationSection("Where it appears", "Only personal-boundary events enter personal reports", listOf(
                        CalculationLine("Personal reports", when (entry.type) {
                            com.nimbus.finance.data.InvestmentEntryType.DIVIDEND, com.nimbus.finance.data.InvestmentEntryType.OWNER_SALARY -> "Included as earned income."
                            com.nimbus.finance.data.InvestmentEntryType.INVESTMENT_SALE -> "Only the realised gain or loss is included."
                            com.nimbus.finance.data.InvestmentEntryType.INVESTMENT_FEE -> "Included as an investment expense."
                            else -> "Excluded from ordinary income and spending."
                        }),
                        CalculationLine("Investment report", "The full entry remains in ${investment.name}'s ledger, P&L, cash flow, category report and CSV.")
                    ))
                )
            )
        }

        activity.sharedEntryId != null && activity.sharedGroupId != null -> {
            val group = state.groups.first { it.id == activity.sharedGroupId }
            val entry = group.expenses.first { it.id == activity.sharedEntryId }
            val income = entry.type == TransactionType.INCOME
            val ownerUserId = group.memberAccounts.firstOrNull { it.displayName == state.ownerName }?.userId
            val ownerHandledCash = entry.paidByUserId?.let { it == ownerUserId } ?: (entry.paidBy == state.ownerName)
            val share = sharedEntryShare(entry, state.ownerName, group)
            val cash = if (!ownerHandledCash) 0L else if (income) entry.amountMinor else -entry.amountMinor
            val positionDelta = if (income) (if (ownerHandledCash) -entry.amountMinor else 0L) + share else (if (ownerHandledCash) entry.amountMinor else 0L) - share
            val personalShare = if (income) share else -share
            val groupMeaning = when {
                positionDelta > 0 -> "This increases what the group owes you."
                positionDelta < 0 -> "This increases what you owe the group."
                else -> "Your group balance does not change."
            }
            val summary = when {
                !income && ownerHandledCash -> "You paid the full group expense. Only your share counts as your spending; the other participants' shares increase what the group owes you."
                !income -> "${entry.paidBy} paid the group expense. No money left your account; your share counts as spending and increases what you owe in the group."
                ownerHandledCash -> "You received the full group income. Only your share counts as your income; the other participants' shares reduce your group position."
                else -> "${entry.paidBy} received the group income. No money entered your account; your share still counts as income and improves your group position."
            }

            ActivityExplanation(
                title = activity.title,
                subtitle = "${if (income) "Shared income" else "Shared expense"} • ${group.name} • $dateText",
                summary = summary,
                headlineLabel = "Your share",
                headlineAmountMinor = personalShare,
                headlineTone = if (income) CalculationTone.POSITIVE else CalculationTone.NEGATIVE,
                sections = listOf(
                    CalculationSection(
                        "How your share was calculated",
                        "The full amount is divided between the selected participants",
                        listOf(
                            CalculationLine("Full amount", "Shared by ${entry.participants.size} participant(s).", entry.amountMinor, CalculationTone.NEUTRAL, showSign = false),
                            CalculationLine("Participants", entry.participants.sorted().joinToString()),
                            CalculationLine("Your share", "Your part of the full amount after an exact minor-unit split.", share, CalculationTone.ACCENT, showSign = false)
                        )
                    ),
                    CalculationSection(
                        "What changed on Home",
                        "Cash paid, your group balance, and your own share are different values",
                        listOf(
                            CalculationLine("Overall balance", if (cash == 0L) "${entry.paidBy} handled the cash, so your available money did not change." else if (income) "The full amount entered ${state.accountName(entry.account)}." else "The full amount left ${state.accountName(entry.account)}.", cash, signedTone(cash)),
                            CalculationLine("Group balance", groupMeaning, positionDelta, signedTone(positionDelta)),
                            CalculationLine("Personal", "Only your share counts as your ${if (income) "income" else "spending"}.", personalShare, if (income) CalculationTone.POSITIVE else CalculationTone.NEGATIVE)
                        )
                    ),
                    CalculationSection("Where it appears", "Reports use your share, not necessarily the full cash amount", listOf(reportCycleLine(income, share, date, cycle)))
                )
            )
        }

        activity.settlementId != null && activity.sharedGroupId != null -> {
            val group = state.groups.first { it.id == activity.sharedGroupId }
            val settlement = group.settlements.first { it.id == activity.settlementId }
            val ownerUserId = group.memberAccounts.firstOrNull { it.displayName == state.ownerName }?.userId
            val ownerPaid = settlement.fromUserId?.let { it == ownerUserId } ?: (state.ownerName == settlement.from)
            val ownerReceived = settlement.toUserId?.let { it == ownerUserId } ?: (state.ownerName == settlement.to)
            val cash = when {
                ownerPaid -> -settlement.amountMinor
                ownerReceived -> settlement.amountMinor
                else -> 0L
            }
            val groupChange = -cash
            val summary = when {
                ownerPaid -> "You paid ${settlement.to} to clear an existing group debt. Overall decreased, and the amount you owed the group decreased by the same amount. This is not new spending."
                ownerReceived -> "You received money from ${settlement.from} for an existing group balance. Overall increased, and the amount owed to you decreased by the same amount. This is not new income."
                else -> "This settlement was between other group members. It did not change your cash, Personal, Income, or Spent."
            }

            ActivityExplanation(
                title = activity.title,
                subtitle = "Group settlement • ${group.name} • $dateText",
                summary = summary,
                headlineLabel = "Cash change",
                headlineAmountMinor = cash,
                headlineTone = signedTone(cash),
                sections = listOf(
                    CalculationSection(
                        "What happened",
                        "A previous group balance was paid back",
                        listOf(
                            CalculationLine("Payment", "${settlement.from} paid ${settlement.to}.", settlement.amountMinor, CalculationTone.ACCENT, showSign = false),
                            CalculationLine("Overall balance", if (ownerPaid) "Money left your available cash." else if (ownerReceived) "Money entered your available cash." else "You did not handle this cash.", cash, signedTone(cash)),
                            CalculationLine("Group balance", if (ownerPaid) "The amount you owe is reduced." else if (ownerReceived) "The amount owed to you is reduced." else "Your group balance is unchanged.", groupChange, signedTone(groupChange))
                        )
                    ),
                    CalculationSection(
                        "What stayed the same",
                        "The original shared entry already counted as income or spending",
                        listOf(
                            CalculationLine("Personal", "Settling an existing group balance does not create or remove value.", 0L),
                            CalculationLine("Income and Spent", "The settlement is excluded so the original entry is not counted twice.", 0L)
                        )
                    )
                )
            )
        }

        else -> ActivityExplanation(
            title = activity.title,
            subtitle = "Activity • $dateText",
            summary = "This activity has no additional calculation details.",
            headlineLabel = "Recorded change",
            headlineAmountMinor = activity.signedAmountMinor,
            headlineTone = signedTone(activity.signedAmountMinor),
            sections = listOf(CalculationSection("Recorded details", lines = listOf(CalculationLine("Date", dateText))))
        )
    }
}
