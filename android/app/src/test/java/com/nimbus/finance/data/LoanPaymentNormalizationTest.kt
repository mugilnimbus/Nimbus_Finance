package com.nimbus.finance.data

import org.junit.Assert.assertEquals
import org.junit.Test

class LoanPaymentNormalizationTest {
    @Test
    fun totalIsCanonicalAndOneCentInterestMismatchIsRepaired() {
        val payment = LoanPayment(
            id = "payment",
            loanId = "loan",
            amountMinor = 11_035,
            principalMinor = 9_652,
            interestMinor = 1_384,
            account = "Bank",
            epochDay = 0
        )

        val balanced = balanceLoanPaymentComponents(payment)

        assertEquals(9_652L, balanced.principalMinor)
        assertEquals(1_383L, balanced.interestMinor)
        assertEquals(balanced.amountMinor, balanced.principalMinor + balanced.interestMinor)
    }
}
