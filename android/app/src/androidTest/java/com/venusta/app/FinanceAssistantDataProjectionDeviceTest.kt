package com.venusta.app

import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.venusta.app.data.FinanceRepository
import com.venusta.app.domain.FinanceQuery
import com.venusta.app.domain.FinanceQueryEngine
import com.venusta.app.domain.QueryDateRange
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class FinanceAssistantDataProjectionDeviceTest {
    @Test
    fun aPopulatedDayUsesTheCompleteActivityProjectionFromRestoredData() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val state = FinanceRepository.get(context).state.value
        val activityByDay = financeActivity(state).groupBy { it.epochDay }
        assertTrue("The restored ledger must contain at least one Activity entry", activityByDay.isNotEmpty())
        val (epochDay, activity) = activityByDay.maxBy { it.value.size }
        val assistant = FinanceQueryEngine.query(
            CanonicalFinanceProjection().facts(state),
            FinanceQuery(dateRange = QueryDateRange(epochDay, epochDay))
        )

        assertTrue(activity.isNotEmpty())
        assertEquals(activity.size, assistant.evidenceRecordIds.size)
    }
}
