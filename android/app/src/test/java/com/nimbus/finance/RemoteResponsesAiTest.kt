package com.nimbus.finance

import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Test

class RemoteResponsesAiTest {
    @Test
    fun extractsStandardResponsesOutputText() {
        val response = JSONObject().put(
            "output",
            JSONArray().put(
                JSONObject().put(
                    "content",
                    JSONArray()
                        .put(JSONObject().put("type", "output_text").put("text", "EUR 10"))
                        .put(JSONObject().put("type", "refusal").put("text", "ignored"))
                        .put(JSONObject().put("type", "output_text").put("text", " remaining"))
                )
            )
        )

        assertEquals("EUR 10 remaining", responsesOutputText(response))
    }

    @Test
    fun prefersConvenienceOutputTextWhenPresent() {
        assertEquals("ready", responsesOutputText(JSONObject().put("output_text", "ready")))
    }
}
