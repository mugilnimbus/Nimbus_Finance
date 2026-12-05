package com.venusta.app

import com.venusta.app.data.AccountTransfer
import com.venusta.app.data.FinanceState
import org.junit.Assert.assertEquals
import org.junit.Test

/** A transfer leaves the total unchanged, but its row still shows how much moved. */
class TransferActivityTest {
    @Test
    fun aTransferShowsTheMovedAmountButAddsNothing() {
        val state = FinanceState(transfers = listOf(AccountTransfer("t1", 5_000, "bank", "cash", 20_000)))
        val row = financeActivity(state).single { it.transferId == "t1" }
        assertEquals(0L, row.signedAmountMinor)
        assertEquals(5_000L, row.movedAmountMinor)
    }
}
