package com.nimbus.finance

import com.nimbus.finance.data.FinanceState
import com.nimbus.finance.data.Loan
import com.nimbus.finance.data.LoanDirection
import com.nimbus.finance.data.LoanPayment
import com.nimbus.finance.data.LoanPaymentOrigin
import com.nimbus.finance.data.LoanPlanType
import com.nimbus.finance.data.LoanCashTreatment
import com.nimbus.finance.data.ScheduleIntervalUnit
import com.nimbus.finance.data.ScheduledPayment
import com.nimbus.finance.ui.calculateEmiPaymentMinor
import java.time.LocalDate
import java.time.YearMonth
import java.time.temporal.ChronoUnit
import java.util.UUID
import kotlin.math.roundToLong

data class MonthlyCycle(val start: LocalDate, val endInclusive: LocalDate)

enum class UpcomingPaymentKind { LOAN, SCHEDULED }

data class UpcomingPayment(
    val key: String,
    val title: String,
    val amountMinor: Long,
    val account: String,
    val dueDate: LocalDate,
    val reminderDaysBefore: Int,
    val kind: UpcomingPaymentKind,
    val referenceId: String,
    val incoming: Boolean = false
)

data class CycleCashRequirement(
    val cycle: MonthlyCycle,
    val paidSoFarMinor: Long,
    val loanPaymentsDueMinor: Long,
    val scheduledPaymentsDueMinor: Long,
    val groupAmountsOwedMinor: Long,
    val stillDueMinor: Long,
    val expectedOutgoMinor: Long,
    val availableAfterCommitmentsMinor: Long,
    val dueOccurrenceCount: Int
)

fun monthlyCycle(today: LocalDate, requestedStartDay: Int): MonthlyCycle {
    val day = requestedStartDay.coerceIn(1, 31)
    fun startOf(month: YearMonth) = month.atDay(day.coerceAtMost(month.lengthOfMonth()))
    val thisMonth = YearMonth.from(today)
    val candidate = startOf(thisMonth)
    val start = if (today.isBefore(candidate)) startOf(thisMonth.minusMonths(1)) else candidate
    val end = startOf(YearMonth.from(start).plusMonths(1)).minusDays(1)
    return MonthlyCycle(start, end)
}

fun loanScheduleDates(loan: Loan): List<LocalDate> = when (loan.planType) {
    LoanPlanType.ONE_TIME -> listOf(
        loan.firstDueEpochDay?.let(LocalDate::ofEpochDay)
            ?: LocalDate.ofEpochDay(loan.startEpochDay).plusMonths(loan.termMonths.toLong())
    )
    LoanPlanType.CUSTOM -> loan.customRepayments.map { LocalDate.ofEpochDay(it.dueEpochDay) }.sorted()
    LoanPlanType.MONTHLY, LoanPlanType.EMI -> {
        val start = loan.firstDueEpochDay?.let(LocalDate::ofEpochDay) ?: run {
            val month = YearMonth.from(LocalDate.ofEpochDay(loan.startEpochDay)).plusMonths(1)
            month.atDay(loan.dueDay.coerceIn(1, month.lengthOfMonth()))
        }
        (0 until loan.termMonths).map { start.plusMonths(it.toLong()) }
    }
}

fun loanOutstandingPrincipal(loan: Loan, state: FinanceState): Long {
    val reconciledOn = loan.reconciledEpochDay
    val opening = if (loan.reconciledBalanceMinor != null && reconciledOn != null) loan.reconciledBalanceMinor else loan.principalMinor
    val repaid = state.loanPayments.filter {
        it.loanId == loan.id && (reconciledOn == null || loan.reconciledBalanceMinor == null || it.epochDay > reconciledOn)
    }.sumOf { it.principalMinor }
    return (opening - repaid).coerceAtLeast(0L)
}

/** Interest accrued to a date, less interest explicitly recorded as paid. */
fun loanAccruedInterest(loan: Loan, state: FinanceState, asOf: LocalDate = LocalDate.now()): Long {
    if (loan.annualInterestBps <= 0 || asOf.toEpochDay() <= loan.startEpochDay) return 0L
    val reconciledOn = loan.reconciledEpochDay?.takeIf { loan.reconciledBalanceMinor != null && it <= asOf.toEpochDay() }
    var outstanding = if (reconciledOn != null) loan.reconciledBalanceMinor!! else loan.principalMinor
    var cursor = LocalDate.ofEpochDay(reconciledOn ?: loan.startEpochDay)
    var accrued = 0L
    state.loanPayments.filter {
        it.loanId == loan.id && it.epochDay <= asOf.toEpochDay() && (reconciledOn == null || it.epochDay > reconciledOn)
    }
        .sortedBy { it.epochDay }
        .forEach { payment ->
            val paidOn = LocalDate.ofEpochDay(payment.epochDay)
            val days = ChronoUnit.DAYS.between(cursor, paidOn).coerceAtLeast(0)
            accrued += dailyInterest(outstanding, loan.annualInterestBps, days)
            accrued = (accrued - payment.interestMinor).coerceAtLeast(0L)
            outstanding = (outstanding - payment.principalMinor).coerceAtLeast(0L)
            cursor = paidOn
        }
    accrued += dailyInterest(outstanding, loan.annualInterestBps, ChronoUnit.DAYS.between(cursor, asOf).coerceAtLeast(0))
    return accrued.coerceAtLeast(0L)
}

private fun dailyInterest(principalMinor: Long, annualInterestBps: Int, days: Long): Long =
    (principalMinor * (annualInterestBps / 10_000.0) * days / 365.0).roundToLong().coerceAtLeast(0L)

fun loanBalanceWithAccruedInterest(loan: Loan, state: FinanceState, asOf: LocalDate = LocalDate.now()): Long =
    loanOutstandingPrincipal(loan, state) + loanAccruedInterest(loan, state, asOf)

fun nextScheduledDue(payment: ScheduledPayment): LocalDate? {
    if (!payment.active) return null
    val start = LocalDate.ofEpochDay(payment.startEpochDay)
    if (payment.completedDueEpochDays.isEmpty() && payment.lastCompletedDueEpochDay != null) {
        for (occurrence in 0 until 20_000) {
            val due = occurrenceFrom(start, occurrence, payment.intervalCount, payment.intervalUnit)
            if (due.toEpochDay() > payment.lastCompletedDueEpochDay) return due
        }
        return null
    }
    val completed = (payment.completedDueEpochDays + listOfNotNull(payment.lastCompletedDueEpochDay)).toSet()
    for (occurrence in 0 until 20_000) {
        val due = occurrenceFrom(start, occurrence, payment.intervalCount, payment.intervalUnit)
        if (due.toEpochDay() !in completed) return due
    }
    return null
}

/**
 * Keeps paid occurrences paid when an edit moves the start date or changes the interval.
 * Each date already paid marks the new occurrence nearest to it, if that occurrence is less than half an
 * interval away. An edit that keeps the timing keeps the completed dates unchanged.
 */
fun rebaseScheduledCompletions(previous: ScheduledPayment, edited: ScheduledPayment): ScheduledPayment {
    val timingChanged = previous.startEpochDay != edited.startEpochDay ||
        previous.intervalCount != edited.intervalCount || previous.intervalUnit != edited.intervalUnit
    val paidDates = (previous.completedDueEpochDays + listOfNotNull(previous.lastCompletedDueEpochDay)).distinct()
    if (!timingChanged) return edited.copy(
        completedDueEpochDays = previous.completedDueEpochDays,
        lastCompletedDueEpochDay = previous.lastCompletedDueEpochDay
    )
    val paidThrough = paidDates.maxOrNull() ?: return edited.copy(completedDueEpochDays = emptyList(), lastCompletedDueEpochDay = null)
    val start = LocalDate.ofEpochDay(edited.startEpochDay)
    val paid = buildList {
        for (occurrence in 0 until 20_000) {
            val due = occurrenceFrom(start, occurrence, edited.intervalCount, edited.intervalUnit).toEpochDay()
            val next = occurrenceFrom(start, occurrence + 1, edited.intervalCount, edited.intervalUnit).toEpochDay()
            val halfInterval = (next - due) / 2.0
            if (due - halfInterval > paidThrough) break
            if (paidDates.any { kotlin.math.abs(it - due) < halfInterval }) add(due)
        }
    }
    return edited.copy(completedDueEpochDays = paid, lastCompletedDueEpochDay = paid.maxOrNull())
}

fun completeScheduledOccurrence(payment: ScheduledPayment, dueEpochDay: Long): ScheduledPayment {
    val completed = (payment.completedDueEpochDays + listOfNotNull(payment.lastCompletedDueEpochDay) + dueEpochDay).distinct().sorted()
    return payment.copy(completedDueEpochDays = completed, lastCompletedDueEpochDay = completed.maxOrNull())
}

fun reopenScheduledOccurrence(payment: ScheduledPayment, dueEpochDay: Long): ScheduledPayment {
    val completed = (payment.completedDueEpochDays + listOfNotNull(payment.lastCompletedDueEpochDay))
        .filterNot { it == dueEpochDay }.distinct().sorted()
    return payment.copy(completedDueEpochDays = completed, lastCompletedDueEpochDay = completed.maxOrNull())
}

private fun occurrenceFrom(start: LocalDate, occurrence: Int, count: Int, unit: ScheduleIntervalUnit): LocalDate = when (unit) {
    ScheduleIntervalUnit.DAYS -> start.plusDays(count.toLong() * occurrence)
    ScheduleIntervalUnit.WEEKS -> start.plusWeeks(count.toLong() * occurrence)
    ScheduleIntervalUnit.MONTHS -> start.plusMonths(count.toLong() * occurrence)
    ScheduleIntervalUnit.YEARS -> start.plusYears(count.toLong() * occurrence)
}

private fun scheduledOccurrencesThrough(payment: ScheduledPayment, endInclusive: LocalDate): List<LocalDate> {
    if (!payment.active) return emptyList()
    val start = LocalDate.ofEpochDay(payment.startEpochDay)
    val completed = (payment.completedDueEpochDays + listOfNotNull(payment.lastCompletedDueEpochDay)).toSet()
    val legacyCompletedThrough = payment.lastCompletedDueEpochDay.takeIf { payment.completedDueEpochDays.isEmpty() }
    return buildList {
        for (occurrence in 0 until 20_000) {
            val due = occurrenceFrom(start, occurrence, payment.intervalCount, payment.intervalUnit)
            if (due.isAfter(endInclusive)) break
            if ((legacyCompletedThrough == null || due.toEpochDay() > legacyCompletedThrough) && due.toEpochDay() !in completed) add(due)
        }
    }
}

private fun unpaidLoanScheduleDates(loan: Loan, state: FinanceState): List<LocalDate> {
    if (loanOutstandingPrincipal(loan, state) <= 0) return emptyList()
    val payments = state.loanPayments.filter { it.loanId == loan.id }
    val explicitlyCompleted = payments.mapNotNull { it.scheduledDueEpochDay }.toSet()
    var unmatchedLegacy = payments.count { it.scheduledDueEpochDay == null }
    return loanScheduleDates(loan).filter { due ->
        when {
            due.toEpochDay() in explicitlyCompleted -> false
            unmatchedLegacy > 0 -> { unmatchedLegacy--; false }
            else -> true
        }
    }
}

fun nextLoanDue(loan: Loan, state: FinanceState): LocalDate? {
    return unpaidLoanScheduleDates(loan, state).firstOrNull()
}

fun expectedLoanPayment(loan: Loan, state: FinanceState, due: LocalDate): Long {
    val principal = loanOutstandingPrincipal(loan, state)
    val interest = loanAccruedInterest(loan, state, due)
    return when (loan.planType) {
        LoanPlanType.ONE_TIME -> principal + interest
        LoanPlanType.CUSTOM -> loan.customRepayments.firstOrNull { it.dueEpochDay == due.toEpochDay() }?.amountMinor ?: principal + interest
        LoanPlanType.MONTHLY -> loan.monthlyPaymentMinor.coerceAtLeast(1L).coerceAtMost(principal + interest)
        LoanPlanType.EMI -> loan.monthlyPaymentMinor.takeIf { it > 0 }
            ?.coerceAtMost(principal + interest)
            ?: calculateEmiPaymentMinor(loan.principalMinor, loan.annualInterestBps, loan.termMonths).coerceAtMost(principal + interest)
    }
}

fun upcomingPayments(state: FinanceState, today: LocalDate = LocalDate.now()): List<UpcomingPayment> = buildList {
    state.loans.forEach { loan ->
        nextLoanDue(loan, state)?.let { due ->
            add(UpcomingPayment(
                key = "loan:${loan.id}:${due.toEpochDay()}",
                title = if (loan.direction == LoanDirection.BORROWED) "Payment to ${loan.counterparty}" else "Payment from ${loan.counterparty}",
                amountMinor = expectedLoanPayment(loan, state, due), account = loan.account, dueDate = due,
                reminderDaysBefore = loan.reminderDaysBefore, kind = UpcomingPaymentKind.LOAN,
                referenceId = loan.id, incoming = loan.direction == LoanDirection.LENT
            ))
        }
    }
    state.scheduledPayments.forEach { payment ->
        nextScheduledDue(payment)?.let { due ->
            add(UpcomingPayment(
                key = "scheduled:${payment.id}:${due.toEpochDay()}", title = payment.title,
                amountMinor = payment.amountMinor, account = payment.account, dueDate = due,
                reminderDaysBefore = payment.reminderDaysBefore, kind = UpcomingPaymentKind.SCHEDULED,
                referenceId = payment.id
            ))
        }
    }
}.sortedWith(compareBy<UpcomingPayment> { it.dueDate }.thenBy { it.title.lowercase() })

/**
 * Conservative cash planning for the user's current custom monthly cycle.
 *
 * Paid is external cash already posted in the cycle. Still due contains every
 * unpaid outgoing loan/schedule occurrence through cycle end, including arrears,
 * plus the user's current unsettled shared-group payable. Incoming repayments
 * are not used to reduce the requirement. Completed occurrences are excluded,
 * so marking a schedule paid moves the amount from due to paid exactly once.
 */
fun cycleCashRequirement(
    state: FinanceState,
    today: LocalDate = LocalDate.now()
): CycleCashRequirement {
    val cycle = monthlyCycle(today, state.monthStartDay)
    val paid = cashRequirementPaidMinor(state, cycle.start, today)

    var loanDue = 0L
    var loanOccurrences = 0
    state.loans.filter { it.direction == LoanDirection.BORROWED }.forEach { loan ->
        var scratch = state
        unpaidLoanScheduleDates(loan, state).filter { !it.isAfter(cycle.endInclusive) }.forEachIndexed { index, due ->
            val expected = expectedLoanPayment(loan, scratch, due)
            if (expected <= 0L) return@forEachIndexed
            val outstanding = loanOutstandingPrincipal(loan, scratch)
            val interest = loanAccruedInterest(loan, scratch, due).coerceAtMost(expected)
            val principal = (expected - interest).coerceIn(0L, outstanding)
            val actual = principal + interest
            if (actual <= 0L) return@forEachIndexed
            loanDue += actual
            loanOccurrences++
            val planned = LoanPayment(
                id = "cash-plan:${loan.id}:${due.toEpochDay()}:$index",
                loanId = loan.id,
                amountMinor = actual,
                principalMinor = principal,
                interestMinor = interest,
                account = loan.account,
                epochDay = due.toEpochDay(),
                scheduledDueEpochDay = due.toEpochDay(),
                affectsCashBalance = false
            )
            scratch = scratch.copy(loanPayments = scratch.loanPayments + planned)
        }
    }

    var scheduledOccurrences = 0
    val scheduledDue = state.scheduledPayments.sumOf { payment ->
        val count = scheduledOccurrencesThrough(payment, cycle.endInclusive).size
        scheduledOccurrences += count
        payment.amountMinor * count
    }
    val groupDue = totalGroupPayables(state)
    val stillDue = loanDue + scheduledDue + groupDue
    return CycleCashRequirement(
        cycle = cycle,
        paidSoFarMinor = paid,
        loanPaymentsDueMinor = loanDue,
        scheduledPaymentsDueMinor = scheduledDue,
        groupAmountsOwedMinor = groupDue,
        stillDueMinor = stillDue,
        expectedOutgoMinor = paid + stillDue,
        availableAfterCommitmentsMinor = overallBalance(state) - stillDue,
        dueOccurrenceCount = loanOccurrences + scheduledOccurrences + if (groupDue > 0L) 1 else 0
    )
}

/** Creates only instalments the user explicitly confirms were already paid. */
fun historicalLoanPayments(loan: Loan, paidInstallments: Int, today: LocalDate = LocalDate.now()): List<LoanPayment> {
    if (paidInstallments <= 0) return emptyList()
    val generated = mutableListOf<LoanPayment>()
    val calculationLoan = loan.copy(reconciledBalanceMinor = null, reconciledEpochDay = null)
    var scratch = FinanceState(loans = listOf(calculationLoan))
    loanScheduleDates(calculationLoan).filter { !it.isAfter(today) }.take(paidInstallments).forEachIndexed { index, due ->
        val outstanding = loanOutstandingPrincipal(calculationLoan, scratch)
        if (outstanding <= 0) return@forEachIndexed
        val interest = loanAccruedInterest(calculationLoan, scratch, due)
        val total = expectedLoanPayment(calculationLoan, scratch, due).coerceAtLeast(interest + 1L)
        val principal = (total - interest).coerceIn(0L, outstanding)
        val actualTotal = principal + interest
        val payment = LoanPayment(
            id = UUID.nameUUIDFromBytes("loan:${loan.id}:paid:${due.toEpochDay()}".toByteArray()).toString(),
            loanId = loan.id, amountMinor = actualTotal, principalMinor = principal, interestMinor = interest,
            account = loan.account, epochDay = due.toEpochDay(),
            note = "Historical instalment ${index + 1} confirmed paid during loan setup",
            scheduledDueEpochDay = due.toEpochDay(),
            affectsCashBalance = loan.cashTreatment == LoanCashTreatment.FULL_HISTORY,
            origin = LoanPaymentOrigin.HISTORICAL_RECONCILIATION
        )
        generated += payment
        scratch = scratch.copy(loanPayments = generated.toList())
    }
    return generated
}
