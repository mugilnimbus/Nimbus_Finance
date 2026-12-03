package com.nimbus.finance

import androidx.test.ext.junit.runners.AndroidJUnit4
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class FinanceAssistantProtocolDeviceTest {
    @Test
    fun typedDirectiveParserPreservesCallsForGatewayValidation() {
        val parsed = AssistantDirectiveParser.parse(
            "<think>not user-visible</think>{\"type\":\"tool_call\",\"id\":\"call-1\",\"name\":\"query_activity\",\"arguments\":{\"start\":\"2026-07-01\",\"endInclusive\":\"2026-07-31\",\"directions\":[\"ECONOMIC_EXPENSE\"]}}"
        ) as AssistantModelDirective.ToolCall
        assertEquals("query_activity", parsed.name)
        assertEquals("2026-07-01", parsed.arguments.getString("start"))

        val invalidTool = AssistantDirectiveParser.parse(
            "{\"type\":\"tool_call\",\"id\":\"x\",\"name\":\"update_settings\",\"arguments\":{}}"
        ) as AssistantModelDirective.ToolCall
        assertEquals("update_settings", invalidTool.name)
    }
}
