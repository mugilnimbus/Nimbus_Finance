package com.nimbus.finance

import android.view.View
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsFocused
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTextInput
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test

class AssistantUiDeviceTest {
    @get:Rule
    val compose = createAndroidComposeRule<MainActivity>()

    @Test
    fun assistantIsFullScreenAndComposerRemainsVisibleWithIme() {
        compose.onNodeWithContentDescription("Open finance assistant").performClick()
        compose.onNodeWithText("Finance assistant").assertIsDisplayed()
        compose.onAllNodesWithText("Home").assertCountEquals(0)
        compose.onAllNodesWithText("Activity").assertCountEquals(0)
        compose.onAllNodesWithText("Reports").assertCountEquals(0)

        val composer = compose.onNodeWithText("Ask about your finances…")
        composer.performClick()
        composer.assertIsFocused()
        compose.waitUntil(timeoutMillis = 5_000) { imeIsVisible(compose.activity.findViewById(android.R.id.content)) }
        assertTrue("The software keyboard should be visible", imeIsVisible(compose.activity.findViewById(android.R.id.content)))
        compose.onNodeWithText("Ask about your finances…").assertIsDisplayed()
    }

    @Test
    fun privateServerSpendingQueryReturnsNewGroundedAnswer() {
        compose.onNodeWithContentDescription("Open finance assistant").performClick()
        val authoritativeBefore = compose.onAllNodesWithText("Calculated by Finance").fetchSemanticsNodes().size
        val emptyBefore = compose.onAllNodesWithText("The private model returned an empty response").fetchSemanticsNodes().size

        compose.onNodeWithText("Ask about your finances…").performClick().performTextInput("How much did I spend this cycle?")
        compose.onNodeWithContentDescription("Send").performClick()

        compose.waitUntil(timeoutMillis = 120_000) {
            compose.onAllNodesWithText("Calculated by Finance").fetchSemanticsNodes().size > authoritativeBefore
        }
        assertEquals(
            emptyBefore,
            compose.onAllNodesWithText("The private model returned an empty response").fetchSemanticsNodes().size
        )
    }

    private fun imeIsVisible(root: View): Boolean = ViewCompat.getRootWindowInsets(root)
        ?.isVisible(WindowInsetsCompat.Type.ime()) == true
}
